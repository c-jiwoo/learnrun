package com.learnrun.core.data.tracking

import com.learnrun.core.data.db.mapper.toAggregate
import com.learnrun.core.data.db.mapper.toDomain
import com.learnrun.core.data.network.FoundationApi
import com.learnrun.core.data.network.dto.BatchItemResultDto
import com.learnrun.core.data.network.dto.BatchResultDto
import com.learnrun.core.data.network.dto.RunBatchDto
import com.learnrun.core.data.network.dto.RunMutationDto
import com.learnrun.core.data.network.dto.RunPageDto
import com.learnrun.core.data.network.dto.RunSection
import com.learnrun.core.data.network.dto.toMutationDto
import com.learnrun.core.data.sync.SyncBackoff
import com.learnrun.core.data.sync.SyncCoordinatorImpl
import com.learnrun.core.data.sync.SyncScheduler
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.run.TrackSegment
import com.learnrun.core.domain.model.run.TrackSegmentKind
import com.learnrun.core.domain.model.run.TrackingEndReason
import com.learnrun.core.domain.port.TrackingResult
import com.learnrun.core.fixtures.tracking.TrackReplaySource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import retrofit2.Response
import java.lang.reflect.Proxy
import java.time.Duration
import java.util.UUID
import kotlin.random.Random

/**
 * T079: 006이 쓰는 001 계약 1.1.0 tracking 필드가 Room과 서버 형식(TrackingDto)에 그대로 실리고,
 * 진행 중 run의 tracking mutation은 보내지 않는다(contracts/run-record-output.md).
 * feature 모듈은 core:data를 볼 수 없어 tasks.md 경로(feature/tracking) 대신 core:data 테스트에 둔다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class TrackingOutputContractTest {
    private lateinit var store: TrackingStore
    private val mutations = mutableListOf<RunMutationDto>()

    private val api: FoundationApi =
        Proxy.newProxyInstance(FoundationApi::class.java.classLoader, arrayOf(FoundationApi::class.java)) { _, method, args ->
            when (method.name) {
                "syncRuns" -> {
                    val batch = args[0] as RunBatchDto
                    mutations += batch.items
                    Response.success(
                        BatchResultDto(batch.items.map { BatchItemResultDto(it.mutationId, it.runId, "APPLIED", 1, 1, null, null) }),
                    )
                }

                "listRuns" -> {
                    Response.success(RunPageDto(emptyList(), "0", hasMore = false))
                }

                else -> {
                    throw UnsupportedOperationException(method.name)
                }
            }
        } as FoundationApi

    private val noSchedule =
        object : SyncScheduler {
            override fun enqueue(
                userId: Id,
                delay: Duration,
            ) = Unit

            override fun cancel(userId: Id) = Unit
        }

    @Before
    fun setUp() {
        store = TrackingStore()
    }

    @After
    fun tearDown() = store.close()

    private fun coordinator() =
        SyncCoordinatorImpl(
            databases = store.account.databases,
            api = api,
            sessionRefresher = { false },
            scheduler = noSchedule,
            clock = store.clock,
            scope = CoroutineScope(SupervisorJob()),
            backoff = SyncBackoff(random = Random(6)),
            outbox = store.outbox,
        )

    private val segment =
        TrackSegment(0, TrackSegmentKind.HEADWIND, TrackReplaySource.DEFAULT_START.plusSeconds(60), null, 270.0, 6.0, true)

    @Test
    fun `1_1_0 tracking 필드는 Room을 거쳐도 그대로이고 서버 형식에 실린다`() =
        runTest {
            val runId = store.startRun()
            val started = store.runs.observe(runId).first()!!
            val endedAt = started.startedAt.plusSeconds(1_500)
            val tracking =
                started.tracking.copy(
                    endedAt = endedAt,
                    elapsedMs = 1_500_000,
                    movingMs = 1_500_000,
                    maxContinuousMovingMs = 1_500_000,
                    durationGoalAchieved = true,
                    distanceMeters = 3_600.0,
                    segments = listOf(segment.copy(endedAt = segment.startedAt.plusSeconds(40))),
                    cadenceValid = false,
                    completed = true,
                    goalCompletedAt = endedAt.minusSeconds(60),
                    trackingRuleVersion = "tracking-1",
                    trackingEndReason = TrackingEndReason.USER,
                )
            val finished = started.copy(tracking = tracking)

            val roundTrip = finished.toAggregate().toDomain().tracking
            assertEquals(tracking.segments, roundTrip.segments)
            assertEquals(false, roundTrip.cadenceValid)
            assertEquals(true, roundTrip.completed)
            assertEquals(tracking.goalCompletedAt, roundTrip.goalCompletedAt)
            assertEquals("tracking-1", roundTrip.trackingRuleVersion)

            val payload = finished.toMutationDto(RunSection.TRACKING, UUID.randomUUID(), 0).payload.jsonObject
            assertEquals(
                "HEADWIND",
                payload
                    .getValue("segments")
                    .jsonArray[0]
                    .jsonObject
                    .getValue("kind")
                    .jsonPrimitive.content,
            )
            assertEquals("false", payload.getValue("cadenceValid").jsonPrimitive.content)
            assertEquals("true", payload.getValue("completed").jsonPrimitive.content)
            assertTrue(payload.containsKey("goalCompletedAt"))
            assertEquals("tracking-1", payload.getValue("trackingRuleVersion").jsonPrimitive.content)
        }

    @Test
    fun `진행 중 run의 tracking은 보내지 않고 종료 확정 뒤 한 번 보낸다`() =
        runTest {
            val runId = store.startRun()
            store.account.db
                .runSessionDao()
                .insert(store.session(runId).toEntity())
            store.writer.checkpoint(store.session(runId, 10_000), store.patch(0..9))
            val sync = coordinator()

            sync.syncNow()
            assertEquals(listOf(RunSection.START), mutations.map { it.section })

            val tracking =
                store.runs.observe(runId).first()!!.tracking.copy(
                    endedAt = store.clock.now().plusSeconds(10),
                    trackingEndReason = TrackingEndReason.USER,
                    trackingRuleVersion = "tracking-1",
                )
            store.writer.finish(store.session(runId, 10_000), TrackingResult(tracking))
            sync.syncNow()

            assertEquals(listOf(RunSection.START, RunSection.TRACKING), mutations.map { it.section })
        }
}
