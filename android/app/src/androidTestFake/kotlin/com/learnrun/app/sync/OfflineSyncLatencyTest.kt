package com.learnrun.app.sync

import android.content.Context
import android.util.Log
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.work.Configuration
import androidx.work.ListenableWorker
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.WorkManagerTestInitHelper
import com.learnrun.core.data.db.LearnRunDatabase
import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.network.FakeFoundationApi
import com.learnrun.core.data.network.FoundationApi
import com.learnrun.core.data.network.dto.BatchResultDto
import com.learnrun.core.data.network.dto.ConsentCreateDto
import com.learnrun.core.data.network.dto.ConsentRecordDto
import com.learnrun.core.data.network.dto.ConsentViewDto
import com.learnrun.core.data.network.dto.ConsentWithdrawDto
import com.learnrun.core.data.network.dto.FoundationMutationDto
import com.learnrun.core.data.network.dto.FoundationStateDto
import com.learnrun.core.data.network.dto.ProfilePatchDto
import com.learnrun.core.data.network.dto.ProfileViewDto
import com.learnrun.core.data.network.dto.RunBatchDto
import com.learnrun.core.data.network.dto.RunPageDto
import com.learnrun.core.data.repository.ConsentRepositoryImpl
import com.learnrun.core.data.repository.RunCompletionNotifier
import com.learnrun.core.data.repository.RunRepositoryImpl
import com.learnrun.core.data.sync.ConsentDocumentStore
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.data.sync.SessionRefresher
import com.learnrun.core.data.sync.SyncCoordinatorImpl
import com.learnrun.core.data.sync.SyncWorker
import com.learnrun.core.data.sync.WorkManagerSyncScheduler
import com.learnrun.core.domain.common.RandomIdGenerator
import com.learnrun.core.domain.common.SystemClock
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.PhonePosition
import com.learnrun.core.domain.model.RunCalendar
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.CheckInInput
import com.learnrun.core.domain.model.run.GoalSnapshot
import com.learnrun.core.domain.model.run.GoalSnapshotKind
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.RunStartSnapshot
import com.learnrun.core.domain.model.run.Split
import com.learnrun.core.domain.model.run.SyncState
import com.learnrun.core.domain.model.run.Tracking
import com.learnrun.core.domain.model.run.TrackingEndReason
import com.learnrun.core.domain.model.run.WeightSource
import com.learnrun.core.domain.port.StartRequest
import com.learnrun.core.domain.port.SyncReason
import com.learnrun.core.domain.port.TrackingResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import retrofit2.Response
import java.io.IOException
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.UUID

/**
 * T134 SC-006 측정: 네트워크 없이 끝낸 run이 연결 복구 뒤 5분 안에 SYNCED가 되고 서버 유실이 0인지 잰다(quickstart 4-3).
 *
 * 구성: 계정 DB는 in-memory Room, 서버는 [FakeFoundationApi], 오프라인은 [NetworkSwitch]가 IOException을 던져 흉내 낸다.
 * WorkManager는 test helper로 바꾸고 실제 [WorkManagerSyncScheduler]·[SyncWorker]를 쓴다. 테스트 WorkManager는 시간을
 * 흘려 주지 않으므로 [driveWorkManager]가 실제 시계로 initial delay가 지난 작업만 풀어 준다. 그래서 측정값은
 * backoff 대기를 포함한 실제 경과 시간이다. Hilt 그래프는 쓰지 않는다(DataModule과 같은 생성자 인자로 직접 만든다).
 * 연결 복구는 ConnectivitySyncTrigger가 하는 것처럼 [SyncReason.CONNECTIVITY_RESTORED]를 한 번 요청해 흉내 낸다.
 * 이 요청이 네트워크 오류 backoff를 건너뛰고, 놓쳐도 backoff 상한(SyncBackoff.OFFLINE_MAX)과 예약 작업이 5분 안에 보낸다.
 *
 * "정상 실행 조건"만 잰다: 앱 프로세스가 살아 있고 Doze·앱 대기 버킷 제한이 없다.
 * Doze·강제 중지 지연은 SC-006과 따로 기록한다(quickstart 4-3 아래, research 5절). 실제 WorkManager로 기기에서 잰다.
 * - Doze: `adb shell dumpsys deviceidle force-idle` → 비행기 모드 해제 → `adb shell dumpsys deviceidle unforce` 시각과
 *   `adb logcat -s SC006 WM-WorkerWrapper`의 SyncWorker 실행 시각 차이를 verification.md에 적는다.
 * - 강제 중지: `adb shell am force-stop com.learnrun.fake` 뒤에는 사용자가 앱을 다시 열 때까지 WorkManager가 돌지 않는다.
 *   재실행 시각부터 SYNCED까지를 따로 적는다.
 */
@RunWith(AndroidJUnit4::class)
class OfflineSyncLatencyTest {
    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val userId = Id(UUID.fromString("44444444-4444-4444-8444-444444444444"))
    private val fake = FakeFoundationApi(SystemClock, userId = userId.value)
    private val network = NetworkSwitch(fake)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var databases: UserDatabaseProvider
    private lateinit var runs: RunRepositoryImpl

    // 앱 재실행을 흉내 내려고 바꿔 끼운다. SyncWorker는 만들 때마다 지금 값을 받는다.
    @Volatile
    private lateinit var coordinator: SyncCoordinatorImpl

    @Before
    fun setUp() {
        val factory =
            object : WorkerFactory() {
                override fun createWorker(
                    appContext: Context,
                    workerClassName: String,
                    workerParameters: WorkerParameters,
                ): ListenableWorker? =
                    if (workerClassName == SyncWorker::class.java.name) SyncWorker(appContext, workerParameters, coordinator) else null
            }
        WorkManagerTestInitHelper.initializeTestWorkManager(
            context,
            Configuration
                .Builder()
                .setWorkerFactory(factory)
                .setExecutor(SynchronousExecutor())
                .setMinimumLoggingLevel(Log.DEBUG)
                .build(),
        )
        databases =
            UserDatabaseProvider(context) { ctx, _ ->
                Room.inMemoryDatabaseBuilder(ctx, LearnRunDatabase::class.java).build()
            }
        runBlocking { databases.open(userId) }
        val outbox = OutboxWriter(RandomIdGenerator)
        val consents = ConsentRepositoryImpl(databases, outbox, SystemClock, RandomIdGenerator, ConsentDocumentStore(network))
        runs = RunRepositoryImpl(databases, outbox, SystemClock, RandomIdGenerator, RunCompletionNotifier(), consents)
        coordinator = newCoordinator()
    }

    @After
    fun tearDown() {
        scope.cancel()
        runBlocking { databases.lock() }
    }

    @Test
    fun offlineRunsAreSyncedWithinFiveMinutesAfterReconnectWithoutLoss() =
        runBlocking {
            // 1. 비행기 모드에서 달리기를 끝낸다. 매 종료마다 오프라인 backoff를 건너뛰는 사용자 재시도까지 실패시켜
            //    attempts를 쌓는다(오프라인이 길었던 상황). 상한이 없으면 backoff가 1시간까지 커진다.
            network.online = false
            val runIds =
                (0 until RUN_COUNT).map { i ->
                    val id = finishRun(Instant.now().truncatedTo(ChronoUnit.MILLIS).minus(Duration.ofHours((RUN_COUNT - i).toLong())))
                    coordinator.requestSync(SyncReason.LOCAL_CHANGE)
                    coordinator.syncNow(SyncReason.RUN_FINISHED)
                    repeat(OFFLINE_RETRIES) { coordinator.syncNow(SyncReason.MANUAL) }
                    id
                }
            assertTrue(runIds.all { runs.observe(it).first()!!.syncState != SyncState.SYNCED })
            assertTrue(
                databases
                    .require()
                    .outboxDao()
                    .listAll()
                    .isNotEmpty(),
            )

            // 2. 앱을 다시 띄운다. outbox는 계정 DB에 남아 있다.
            coordinator = newCoordinator()

            // 3. 연결 복구. 여기서부터 잰다.
            network.online = true
            val restoredAt = System.nanoTime()
            coordinator.requestSync(SyncReason.CONNECTIVITY_RESTORED)
            val deadline = restoredAt + SC_006_LIMIT.toNanos()
            while (!allSynced(runIds)) {
                if (System.nanoTime() > deadline) fail("연결 복구 뒤 ${SC_006_LIMIT.toMinutes()}분 안에 SYNCED가 안 됐다")
                driveWorkManager()
                Thread.sleep(POLL.toMillis())
            }
            val elapsed = Duration.ofNanos(System.nanoTime() - restoredAt)
            Log.i(TAG, "SC-006 normal: runs=$RUN_COUNT restored→SYNCED ${elapsed.toMillis()}ms")

            // 4. 유실 0: 서버에 모든 run이 종료된 tracking과 함께 있고 outbox가 비었다.
            assertTrue(elapsed <= SC_006_LIMIT)
            assertEquals(emptyList<Any>(), databases.require().outboxDao().listAll())
            runIds.forEach { id ->
                val stored = fake.storedRun(id.value)
                assertTrue("서버에 run $id 이 없다", stored != null)
                assertTrue("서버 run $id 의 tracking이 끝나지 않았다", stored!!.tracking?.endedAt != null)
            }
        }

    private fun newCoordinator() =
        SyncCoordinatorImpl(
            databases = databases,
            api = network,
            sessionRefresher = SessionRefresher { false },
            scheduler = WorkManagerSyncScheduler(context),
            clock = SystemClock,
            scope = scope,
        )

    private suspend fun allSynced(runIds: List<Id>): Boolean = runIds.all { runs.observe(it).first()?.syncState == SyncState.SYNCED }

    /** 네트워크 제약은 이미 풀렸고, initial delay(backoff 예약)는 실제 시계로 지난 것만 실행한다. */
    private fun driveWorkManager() {
        val driver = checkNotNull(WorkManagerTestInitHelper.getTestDriver(context))
        val workManager = WorkManager.getInstance(context)
        val now = System.currentTimeMillis()
        listOf("learnrun-sync-$userId", "learnrun-sync-retry-$userId")
            .flatMap { workManager.getWorkInfosForUniqueWork(it).get() }
            .filter { it.state == WorkInfo.State.ENQUEUED }
            .forEach { info ->
                driver.setAllConstraintsMet(info.id)
                if (info.nextScheduleTimeMillis <= now) driver.setInitialDelayMet(info.id)
            }
    }

    private suspend fun finishRun(startedAt: Instant): Id {
        val runId = Id(UUID.randomUUID())
        val placement = RunCalendar.placementOf(startedAt, SEOUL)
        val goal = Goal(Axis.DISTANCE, distanceMeters = 3000.0)
        val snapshot =
            RunStartSnapshot(
                runId = runId,
                axis = Axis.DISTANCE,
                targetDistanceMeters = null,
                ladderId = LADDER_ID,
                currentStageNumber = 3,
                selectedStageNumber = 3,
                challengeStageNumber = null,
                challengeGoal = null,
                targetPace = PaceRange(360.0, 420.0),
                zoneId = placement.zoneId,
                localDate = placement.localDate,
                belongingWeek = placement.belongingWeek,
                weightKg = 65.0,
                weightSource = WeightSource.DEFAULT,
                aiConsentId = null,
                trainingConsentId = null,
                autoPause = true,
            )
        val request =
            StartRequest(
                runId = runId,
                kind = RunKind.MAINTENANCE,
                goalSnapshot = GoalSnapshot(GoalSnapshotKind.STAGE, goal, LADDER_ID, 3, null, null),
                mode = RunMode.PHONE,
                phonePosition = PhonePosition.ARMBAND,
                checkIn = CheckInInput(pain = false, painAreas = emptyList(), fatigue = 2, recordedAt = startedAt.minusSeconds(60)),
                autoPause = true,
                startedAt = startedAt,
                startSnapshot = snapshot,
            )
        checkNotNull(runs.start(request).getOrNull()) { "run 시작 저장 실패" }
        val tracking =
            Tracking.empty().copy(
                endedAt = startedAt.plusSeconds(1200),
                elapsedMs = 1_200_000,
                movingMs = 1_150_000,
                distanceMeters = 3000.0,
                averagePaceSecPerKm = 383.333,
                splits = listOf(Split(0, 1000.0, 380_000, 380.0), Split(1, 1000.0, 385_000, 385.0), Split(2, 1000.0, 385_000, 385.0)),
                stepCount = 3600,
                trackingEndReason = TrackingEndReason.GOAL,
                completed = true,
                goalCompletedAt = startedAt.plusSeconds(1190),
                trackingRuleVersion = "006-1",
            )
        checkNotNull(runs.finish(runId, TrackingResult(tracking)).getOrNull()) { "run 종료 저장 실패" }
        return runId
    }

    /** 동기화가 부르는 endpoint만 오프라인일 때 IOException을 던진다. 나머지는 fake 그대로다. */
    private class NetworkSwitch(
        private val delegate: FakeFoundationApi,
    ) : FoundationApi by delegate {
        @Volatile
        var online = true

        private fun ensureOnline() {
            if (!online) throw IOException("offline")
        }

        override suspend fun getProfile(): Response<ProfileViewDto> = ensureOnline().let { delegate.getProfile() }

        override suspend fun patchProfile(body: ProfilePatchDto): Response<ProfileViewDto> =
            ensureOnline().let { delegate.patchProfile(body) }

        override suspend fun getConsents(): Response<ConsentViewDto> = ensureOnline().let { delegate.getConsents() }

        override suspend fun recordConsent(body: ConsentCreateDto): Response<ConsentRecordDto> =
            ensureOnline().let { delegate.recordConsent(body) }

        override suspend fun withdrawConsent(
            consentId: UUID,
            body: ConsentWithdrawDto,
        ): Response<ConsentRecordDto> = ensureOnline().let { delegate.withdrawConsent(consentId, body) }

        override suspend fun syncRuns(body: RunBatchDto): Response<BatchResultDto> = ensureOnline().let { delegate.syncRuns(body) }

        override suspend fun listRuns(
            cursor: String?,
            limit: Int?,
        ): Response<RunPageDto> = ensureOnline().let { delegate.listRuns(cursor, limit) }

        override suspend fun getFoundation(): Response<FoundationStateDto> = ensureOnline().let { delegate.getFoundation() }

        override suspend fun syncFoundation(body: FoundationMutationDto): Response<FoundationStateDto> =
            ensureOnline().let { delegate.syncFoundation(body) }
    }

    private companion object {
        const val TAG = "SC006"
        const val RUN_COUNT = 3
        const val OFFLINE_RETRIES = 4
        val SC_006_LIMIT: Duration = Duration.ofMinutes(5)
        val POLL: Duration = Duration.ofSeconds(1)
        val SEOUL: ZoneId = ZoneId.of("Asia/Seoul")
        val LADDER_ID = Id(UUID.fromString("22222222-2222-4222-8222-222222222222"))
    }
}
