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
import com.learnrun.core.data.sync.OutboxSections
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
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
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

    private fun at(second: Long) = TrackReplaySource.DEFAULT_START.plusSeconds(second)

    // 1.1.0 segment kind 4가지를 모두 싣는다. 끝나지 않은 구간(endedAt=null)과 수치가 없는 구간도 넣는다.
    private val segments =
        listOf(
            TrackSegment(0, TrackSegmentKind.SIGNAL_LOST, at(30), at(45), null, null, false),
            TrackSegment(1, TrackSegmentKind.STOPPED_EXCLUDED, at(120), at(180), null, null, false),
            TrackSegment(2, TrackSegmentKind.HEADWIND, at(300), at(340), 270.5, 6.25, true),
            TrackSegment(3, TrackSegmentKind.APP_GAP, at(900), null, null, null, false),
        )

    @Test
    fun `1_1_0 tracking 필드는 Room을 거쳐도 그대로이고 서버 형식에 실린다`() =
        runTest {
            val runId = store.startRun()
            val started = store.runs.observe(runId).first()!!
            assertEquals(TrackReplaySource.DEFAULT_START, started.startedAt)
            val endedAt = started.startedAt.plusSeconds(1_500)
            val tracking =
                started.tracking.copy(
                    endedAt = endedAt,
                    elapsedMs = 1_500_000,
                    movingMs = 1_500_000,
                    maxContinuousMovingMs = 1_500_000,
                    durationGoalAchieved = true,
                    distanceMeters = 3_600.0,
                    segments = segments,
                    cadenceValid = false,
                    completed = true,
                    goalCompletedAt = endedAt.minusSeconds(60),
                    trackingRuleVersion = "tracking-1",
                    trackingEndReason = TrackingEndReason.USER,
                )
            val finished = started.copy(tracking = tracking)

            val roundTrip = finished.toAggregate().toDomain().tracking
            assertEquals(segments, roundTrip.segments)
            assertEquals(false, roundTrip.cadenceValid)
            assertEquals(true, roundTrip.completed)
            assertEquals(tracking.goalCompletedAt, roundTrip.goalCompletedAt)
            assertEquals("tracking-1", roundTrip.trackingRuleVersion)

            val payload = finished.toMutationDto(RunSection.TRACKING, UUID.randomUUID(), 0).payload.jsonObject
            // 시각은 계약대로 UTC ISO-8601 문자열이다. 기대값은 직렬화 코드와 따로 적는다.
            assertEquals("2026-10-20T06:24:00Z", payload.getValue("goalCompletedAt").jsonPrimitive.content)
            assertEquals("false", payload.getValue("cadenceValid").jsonPrimitive.content)
            assertEquals("true", payload.getValue("completed").jsonPrimitive.content)
            assertEquals("tracking-1", payload.getValue("trackingRuleVersion").jsonPrimitive.content)

            val wire = payload.getValue("segments").jsonArray.map { it.jsonObject }
            assertEquals(
                listOf(
                    WireSegment(0, "SIGNAL_LOST", "2026-10-20T06:00:30Z", "2026-10-20T06:00:45Z", null, null, false),
                    WireSegment(1, "STOPPED_EXCLUDED", "2026-10-20T06:02:00Z", "2026-10-20T06:03:00Z", null, null, false),
                    WireSegment(2, "HEADWIND", "2026-10-20T06:05:00Z", "2026-10-20T06:05:40Z", 270.5, 6.25, true),
                    WireSegment(3, "APP_GAP", "2026-10-20T06:15:00Z", null, null, null, false),
                ),
                wire.map { it.toWireSegment() },
            )
        }

    /** 서버로 나가는 segment 한 건. null 값도 키는 남아 있어야 한다. */
    private data class WireSegment(
        val seq: Int,
        val kind: String,
        val startedAt: String,
        val endedAt: String?,
        val headingDegrees: Double?,
        val headwindMps: Double?,
        val announced: Boolean,
    )

    private fun JsonObject.toWireSegment(): WireSegment {
        assertEquals(setOf("seq", "kind", "startedAt", "endedAt", "headingDegrees", "headwindMps", "announced"), keys)

        fun text(key: String) = getValue(key).takeUnless { it is JsonNull }?.jsonPrimitive?.content
        return WireSegment(
            seq = getValue("seq").jsonPrimitive.int,
            kind = text("kind")!!,
            startedAt = text("startedAt")!!,
            endedAt = text("endedAt"),
            headingDegrees = text("headingDegrees")?.toDouble(),
            headwindMps = text("headwindMps")?.toDouble(),
            announced = getValue("announced").jsonPrimitive.boolean,
        )
    }

    @Test
    fun `진행 중 run의 tracking은 보내지 않고 종료 확정 뒤 한 번 보낸다`() =
        runTest {
            val runId = store.startRun()
            store.account.db
                .runSessionDao()
                .insert(store.session(runId).toEntity())
            store.writer.checkpoint(store.session(runId, 10_000), store.patch(0..9))
            store.writer.checkpoint(store.session(runId, 20_000), store.patch(10..19))
            // checkpoint는 Room에 쌓이고, outbox의 tracking 행은 안 보낸 행 하나를 덮어쓴다(OutboxWriter.run). 쌓이지 않는다.
            val saved = store.runs.observe(runId).first()!!
            assertEquals((0..19).toList(), saved.tracking.routePoints.map { it.seq })
            val pending = trackingOutbox(runId).single()
            val sync = coordinator()

            // SyncCoordinator는 endedAt이 없는 run의 tracking 행을 남겨 둔다. 몇 번 sync해도 같다.
            sync.syncNow()
            sync.syncNow()
            assertEquals(listOf(RunSection.START), mutations.map { it.section })
            assertEquals(listOf(pending.mutationId), trackingOutbox(runId).map { it.mutationId })

            val tracking =
                store.runs.observe(runId).first()!!.tracking.copy(
                    endedAt = store.clock.now().plusSeconds(20),
                    trackingEndReason = TrackingEndReason.USER,
                    trackingRuleVersion = "tracking-1",
                )
            store.writer.finish(store.session(runId, 20_000), TrackingResult(tracking))
            // 종료 확정도 같은 행을 종료 snapshot으로 바꿀 뿐 새 행을 만들지 않는다.
            assertEquals(listOf(pending.mutationId), trackingOutbox(runId).map { it.mutationId })
            sync.syncNow()

            assertEquals(listOf(RunSection.START, RunSection.TRACKING), mutations.map { it.section })
            // 보낸 tracking은 종료 snapshot이고 진행 중에 쌓은 점이 모두 실린다.
            val sent = mutations.last().payload.jsonObject
            assertEquals("2026-10-20T06:00:20Z", sent.getValue("endedAt").jsonPrimitive.content)
            val sentSeqs =
                sent.getValue("routePoints").jsonArray.map {
                    it.jsonObject
                        .getValue("seq")
                        .jsonPrimitive.int
                }
            assertEquals((0..19).toList(), sentSeqs)

            // 반영된 뒤 다시 sync해도 같은 tracking을 또 보내지 않는다.
            sync.syncNow()
            assertEquals(listOf(RunSection.START, RunSection.TRACKING), mutations.map { it.section })
        }

    private suspend fun trackingOutbox(runId: Id) =
        store.account.outbox().filter { it.entityId == runId.toString() && it.section == OutboxSections.TRACKING }
}
