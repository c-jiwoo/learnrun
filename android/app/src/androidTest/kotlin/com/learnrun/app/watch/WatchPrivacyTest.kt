package com.learnrun.app.watch

import android.content.Context
import android.content.SharedPreferences
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.learnrun.core.data.health.HealthConnectSyncStore
import com.learnrun.core.data.watch.PendingWatchDeletionStore
import com.learnrun.core.data.watch.WatchAccountDeletionCoordinator
import com.learnrun.core.data.watch.WatchLinkStore
import com.learnrun.core.data.watch.WatchMessageCodec
import com.learnrun.core.data.watch.WatchMessageInbox
import com.learnrun.core.domain.common.RandomIdGenerator
import com.learnrun.core.domain.common.SystemClock
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.HeartRateSample
import com.learnrun.core.domain.model.run.HeartRateSource
import com.learnrun.core.domain.model.run.Tracking
import com.learnrun.core.domain.model.run.TrackingEndReason
import com.learnrun.core.domain.port.CompletionOrigin
import com.learnrun.core.domain.port.TrackingResult
import com.learnrun.core.domain.watch.DeleteAccountData
import com.learnrun.core.domain.watch.PendingWatchDeletion
import com.learnrun.core.domain.watch.WatchDeletionState
import com.learnrun.core.domain.watch.WatchMessage
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.InMemoryRunRepository
import com.learnrun.core.fixtures.tracking.TrackingStarts
import com.learnrun.core.fixtures.watch.FakeWatchDataLayer
import com.learnrun.core.fixtures.watch.WatchScenarios
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.ZoneId
import java.util.UUID

/**
 * T046 phone 쪽 개인정보(FR-032·FR-033, contracts/watch-transfer.md 6절).
 *
 * - 워치 삭제 요청과 tombstone(기기 SharedPreferences)에는 계정 식별자·심박·체중이 없다. 013 phone 코드는 심박·체중을 외부로 보내는 경로가 없고,
 *   외부 전송은 001 동기화와 010 AI 피드백이 각자의 동의 규칙으로 한다.
 * - 연결 해제(연결 의도 끔)는 이미 저장한 심박과 Health Connect 동기화 토큰을 지우지 않는다.
 * - 오프라인 계정 삭제 요청은 프로세스가 다시 떠도 남고, 재연결 때 같은 ID로 다시 보내며, ACK 뒤에만 지운다.
 *
 * 워치가 같은 요청을 반복 수신해도 한 번만 지우는 쪽은 US6(MR !177)가 dev에 들어온 뒤 wear 테스트로 더한다.
 */
@RunWith(AndroidJUnit4::class)
class WatchPrivacyTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val userId = Id(UUID.fromString("7a1c2e3d-4b5f-4a6e-9d8c-000000000046"))
    private lateinit var deletionPrefs: SharedPreferences
    private lateinit var linkPrefs: SharedPreferences
    private lateinit var healthPrefs: SharedPreferences
    private val scope = CoroutineScope(Dispatchers.Default)

    @Before
    fun setUp() {
        deletionPrefs =
            context.getSharedPreferences("watch_privacy_test_deletion", Context.MODE_PRIVATE).also { it.edit().clear().commit() }
        linkPrefs = context.getSharedPreferences("watch_privacy_test_link", Context.MODE_PRIVATE).also { it.edit().clear().commit() }
        healthPrefs = context.getSharedPreferences("watch_privacy_test_health", Context.MODE_PRIVATE).also { it.edit().clear().commit() }
    }

    @After
    fun tearDown() {
        scope.cancel()
        listOf(deletionPrefs, linkPrefs, healthPrefs).forEach { it.edit().clear().commit() }
    }

    @Test
    fun deletionRequestAndTombstoneCarryNoAccountOrHealthData() {
        val store = PendingWatchDeletionStore(deletionPrefs)
        val pending =
            PendingWatchDeletion(WatchScenarios.DELETION_ID, WatchScenarios.NODE_ID, WatchDeletionState.PENDING, SystemClock.now())
        store.save(pending)

        val stored = deletionPrefs.all.values.joinToString { it.toString() }
        val wire = checkNotNull(WatchMessageCodec.encode(pending.command())).decodeToString()

        listOf(stored, wire).forEach { text ->
            assertFalse(text, text.contains(userId.toString()))
            listOf("userId", "runId", "bpm", "heartRate", "weight", "email").forEach { forbidden ->
                assertFalse("$forbidden in $text", text.contains(forbidden, ignoreCase = true))
            }
        }
        assertEquals(pending, store.all().single())
    }

    @Test
    fun disconnectKeepsStoredHeartRateAndSyncToken() =
        runBlocking {
            val runs = InMemoryRunRepository(userId, FixedClock(WatchScenarios.STARTED_AT, ZoneId.of("Asia/Seoul")), RandomIdGenerator)
            runs.start(
                TrackingStarts.maintenance25Min(
                    startedAt = WatchScenarios.STARTED_AT,
                    runId = WatchScenarios.RUN_ID,
                    mode = RunMode.PHONE_WATCH,
                ),
            )
            val samples = listOf(HeartRateSample(0, WatchScenarios.STARTED_AT.plusSeconds(1), 140, true, HeartRateSource.WATCH_LIVE))
            val tracking =
                Tracking.empty().copy(
                    endedAt = WatchScenarios.STARTED_AT.plusSeconds(600),
                    elapsedMs = 600_000,
                    movingMs = 600_000,
                    distanceMeters = 2_000.0,
                    trackingEndReason = TrackingEndReason.USER,
                    heartRateSamples = samples,
                )
            runs.finish(WatchScenarios.RUN_ID, TrackingResult(tracking), CompletionOrigin.LOCAL_FINISH)
            val links = WatchLinkStore(linkPrefs).apply { setLinked(true, owner = userId.toString()) }
            val health = HealthConnectSyncStore(healthPrefs).apply { saveWeightToken(userId, "token-1") }

            links.setLinked(false)

            assertFalse(WatchLinkStore(linkPrefs).current.linked)
            assertEquals(
                samples,
                runs
                    .observe(WatchScenarios.RUN_ID)
                    .first()
                    ?.tracking
                    ?.heartRateSamples,
            )
            assertEquals("token-1", HealthConnectSyncStore(healthPrefs).weightToken(userId))
            // 계정 삭제 훅만 토큰을 지운다.
            health.clear(userId)
            assertEquals(null, HealthConnectSyncStore(healthPrefs).weightToken(userId))
        }

    @Test
    fun offlineDeletionRequestSurvivesRestartAndIsRetriedUntilAck() =
        runBlocking {
            val layer = FakeWatchDataLayer(connected = false)
            val reconnects = MutableSharedFlow<Unit>(extraBufferCapacity = 4)

            fun coordinator() =
                WatchAccountDeletionCoordinator(
                    store = PendingWatchDeletionStore(deletionPrefs),
                    outbox = { _, message -> layer.sendToWatch(message) },
                    inbox =
                        object : WatchMessageInbox {
                            override fun messages(): Flow<WatchMessage> = layer.phoneMessages()
                        },
                    targetNode = { WatchScenarios.NODE_ID },
                    reconnects = reconnects,
                    clock = SystemClock,
                    scope = scope,
                )

            coordinator().onAccountDeleted()
            // 첫 전송(워치 꺼짐이라 실패)이 끝나기를 기다린다.
            delay(300)
            assertTrue(layer.receivedByWatch.isEmpty())
            // 프로세스가 다시 떠도 같은 prefs의 tombstone을 본다.
            val restarted = coordinator()
            assertTrue(restarted.hasPending())
            val id = PendingWatchDeletionStore(deletionPrefs).all().single().deletionRequestId

            restarted.install()
            delay(200)
            layer.connect()
            reconnects.emit(Unit)
            withTimeout(5_000) {
                while (restarted.hasPending()) delay(20)
            }

            assertEquals(listOf(DeleteAccountData(id)), layer.receivedByWatch.filterIsInstance<DeleteAccountData>())
            assertTrue(PendingWatchDeletionStore(deletionPrefs).all().isEmpty())
            // 같은 ACK가 늦게 한 번 더 와도 아무 일도 없다.
            layer.sendToPhone(layer.receivedByPhone.single())
            delay(200)
            assertFalse(restarted.hasPending())
        }
}
