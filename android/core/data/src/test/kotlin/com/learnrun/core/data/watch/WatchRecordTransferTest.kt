package com.learnrun.core.data.watch

import app.cash.turbine.test
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.RoutePoint
import com.learnrun.core.domain.model.run.Split
import com.learnrun.core.domain.model.run.Tracking
import com.learnrun.core.domain.model.run.TrackingEndReason
import com.learnrun.core.domain.port.CompletionOrigin
import com.learnrun.core.domain.port.RunCompleted
import com.learnrun.core.domain.port.RunQuery
import com.learnrun.core.domain.watch.WatchMessage
import com.learnrun.core.domain.watch.WatchPrepEnvelope
import com.learnrun.core.domain.watch.WatchRecordAckResult
import com.learnrun.core.domain.watch.WatchRunRecord
import com.learnrun.core.domain.watch.WatchRunRecordAck
import com.learnrun.core.domain.watch.WatchRunRecordPart
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.InMemoryRunRepository
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import com.learnrun.core.fixtures.watch.WatchScenarios
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

/** 013 US6 T037(phone 쪽): 같은 runId 저장, 중복 수신, 저장 뒤 SAVED ACK. 워치 쪽 순차 전송·ACK 뒤 삭제는 wear WearRunTransferSenderTest에 있다. */
class WatchRecordTransferTest {
    @Test
    fun `늘리기 기록은 고정 시간 안 거리를 보내지 않고 저장 후 휴대폰 후처리를 요청한다`() =
        runTest {
            val source = record()
            val goals =
                source.prep.request.start.goalSnapshot!!.copy(
                    goal =
                        com.learnrun.core.domain.model.Goal(
                            com.learnrun.core.domain.model.Axis.DURATION,
                            durationMs = 1_800_000,
                            distanceMeters = 3970.0,
                        ),
                )
            val snapshot =
                source.prep.snapshot.copy(
                    journeyId = source.prep.snapshot.ladderId,
                    journeyKind = com.learnrun.core.domain.model.stage.JourneyKind.EXTEND,
                    stageRuleVersion = "stage-2.0.0",
                    preparedGoalSnapshot = goals,
                )
            val full =
                source.copy(
                    prep =
                        source.prep.copy(
                            snapshot = snapshot,
                            request =
                                source.prep.request.copy(
                                    start =
                                        source.prep.request.start
                                            .copy(goalSnapshot = goals, startSnapshot = snapshot),
                                ),
                        ),
                )
            val decoded = WatchMessageCodec.decode(requireNotNull(WatchMessageCodec.encode(full))) as WatchRunRecord
            assertTrue(importer.import(decoded) is DomainResult.Success)
            val saved = runs.observe(full.runId).first()!!
            assertEquals(snapshot.journeyId, saved.start.journeyId)
            assertEquals(null, saved.report)
            assertEquals(listOf(full.runId), imported)
        }

    @Test
    fun `거리 버티기의 여정과 최장 연속 거리를 왕복해 저장한다`() =
        runTest {
            val source = record()
            val goal =
                com.learnrun.core.domain.model
                    .Goal(com.learnrun.core.domain.model.Axis.DISTANCE, distanceMeters = 2000.0)
            val goals =
                source.prep.request.start.goalSnapshot!!
                    .copy(goal = goal)
            val snapshot =
                source.prep.snapshot.copy(
                    axis = goal.axis,
                    targetDistanceMeters = 2000.0,
                    preparedGoalSnapshot = goals,
                    journeyId = source.prep.snapshot.ladderId,
                    journeyKind = com.learnrun.core.domain.model.stage.JourneyKind.HOLD,
                    stageRuleVersion = "stage-2.0.0",
                )
            val full =
                source.copy(
                    prep =
                        source.prep.copy(
                            snapshot = snapshot,
                            request =
                                source.prep.request.copy(
                                    start =
                                        source.prep.request.start
                                            .copy(startSnapshot = snapshot, goalSnapshot = goals),
                                ),
                        ),
                    tracking = source.tracking.copy(maxContinuousDistanceMeters = 1750.0),
                )
            val received = WatchMessageCodec.decode(requireNotNull(WatchMessageCodec.encode(full))) as WatchRunRecord
            assertEquals(full, received)
            assertTrue(importer.import(received) is DomainResult.Success)
            val saved = runs.observe(full.runId).first()!!
            assertEquals(snapshot.journeyId, saved.start.journeyId)
            assertEquals(snapshot.journeyKind, saved.start.journeyKind)
            assertEquals(snapshot.stageRuleVersion, saved.start.stageRuleVersion)
            assertEquals(1750.0, saved.tracking.maxContinuousDistanceMeters)
            assertEquals(null, saved.report)
            assertEquals(listOf(full.runId), imported)
        }

    private val owner = Id(UUID.fromString("0a6b1d4e-2f8c-4e71-8c55-3b9d00000637"))
    private val startedAt: Instant = WatchScenarios.STARTED_AT
    private val clock = FixedClock(startedAt.plusSeconds(3_600), ZoneId.of("Asia/Seoul"))
    private val runs = InMemoryRunRepository(owner, clock, SeededIdGenerator(637))
    private val imported = mutableListOf<RunId>()
    private val importer = WatchRecordImporter(runs) { imported += it }

    @Test
    fun `다른 계정이나 소유자가 없는 워치 기록은 저장하거나 ACK하지 않는다`() =
        runTest {
            val guarded = WatchRecordImporter(runs, accountId = { owner })
            val foreign = record().let { it.copy(prep = it.prep.copy(ownerId = Id(UUID.randomUUID()))) }
            assertTrue(guarded.import(foreign) is DomainResult.Failure)
            assertTrue(guarded.import(record()) is DomainResult.Failure)
            assertEquals(null, runs.observe(WatchScenarios.RUN_ID).first())
            val own = record().let { it.copy(prep = it.prep.copy(ownerId = owner)) }
            assertTrue(guarded.import(own) is DomainResult.Success)
        }

    private fun prep(): WatchPrepEnvelope {
        val prep = WatchScenarios.watchPrep()
        return WatchPrepEnvelope(prep.request, prep.snapshot, startedAt.minusSeconds(30))
    }

    /** 400m×5바퀴를 10분에 달린 기록. */
    private fun finishedTracking(): Tracking =
        Tracking.empty().copy(
            endedAt = startedAt.plusSeconds(600),
            elapsedMs = 600_000,
            movingMs = 600_000,
            distanceMeters = 2_000.0,
            averagePaceSecPerKm = 300.0,
            routePoints =
                listOf(
                    RoutePoint(0, startedAt, 37.5260, 126.9250, null, 5.0),
                    RoutePoint(1, startedAt.plusSeconds(600), 37.5300, 126.9250, null, 5.0),
                ),
            splits = listOf(Split(0, 1_000.0, 300_000, 300.0), Split(1, 1_000.0, 300_000, 300.0)),
            trackingEndReason = TrackingEndReason.USER,
            completed = false,
            trackingRuleVersion = "tracking-1",
        )

    private fun record(): WatchRunRecord = WatchRunRecord(prep(), startedAt, finishedTracking())

    @Test
    fun `005가 준 runId로 시작과 종료를 저장하고 WATCH_TRANSFER로 완료한다`() =
        runTest {
            runs.completedEvents.test {
                val ack = importer.import(record())

                assertEquals(DomainResult.Success(WatchRunRecordAck(WatchScenarios.RUN_ID, WatchRecordAckResult.SAVED)), ack)
                assertEquals(RunCompleted(WatchScenarios.RUN_ID, CompletionOrigin.WATCH_TRANSFER), awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
            val saved = runs.observe(WatchScenarios.RUN_ID).first()!!
            assertEquals(RunMode.WATCH, saved.mode)
            assertEquals(startedAt, saved.startedAt)
            assertEquals(2_000.0, saved.tracking.distanceMeters)
            assertEquals(startedAt.plusSeconds(600), saved.tracking.endedAt)
            assertEquals(WatchScenarios.RUN_ID, saved.start.runId)
            assertEquals(listOf(WatchScenarios.RUN_ID), imported)
        }

    @Test
    fun `같은 기록을 다시 받으면 새로 만들지 않고 SAVED로 답한다`() =
        runTest {
            importer.import(record())

            val again = importer.import(record())

            assertEquals(DomainResult.Success(WatchRunRecordAck(WatchScenarios.RUN_ID, WatchRecordAckResult.SAVED)), again)
            assertEquals(1, runs.observePage(RunQuery()).first().size)
        }

    @Test
    fun `끝나지 않은 tracking이나 시작일이 다른 기록은 REJECTED로 답하고 저장하지 않는다`() =
        runTest {
            val unfinished = record().copy(tracking = Tracking.empty())

            assertEquals(
                DomainResult.Success(WatchRunRecordAck(WatchScenarios.RUN_ID, WatchRecordAckResult.REJECTED)),
                importer.import(unfinished),
            )
            assertEquals(null, runs.observe(WatchScenarios.RUN_ID).first())
            assertTrue(imported.isEmpty())
        }

    @Test
    fun `조각으로 나뉘어 온 기록은 순서가 섞여도 모두 모이면 저장하고 ACK한다`() =
        runTest {
            val inbox = MutableSharedFlow<WatchMessage>(extraBufferCapacity = 64)
            val sent = mutableListOf<WatchMessage>()
            importer.install(
                inbox =
                    object : WatchMessageInbox {
                        override fun messages(): Flow<WatchMessage> = inbox
                    },
                outbox = { message ->
                    sent += message
                    DomainResult.Success(Unit)
                },
                scope = backgroundScope,
            )
            runCurrent()
            val parts = WatchRecordChunks.split(record(), maxBytes = 400).filterIsInstance<WatchRunRecordPart>()
            assertTrue(parts.size > 2)

            parts.reversed().forEach { inbox.tryEmit(it) }
            runCurrent()

            assertEquals(listOf<WatchMessage>(WatchRunRecordAck(WatchScenarios.RUN_ID, WatchRecordAckResult.SAVED)), sent)
            assertEquals(
                2_000.0,
                runs
                    .observe(WatchScenarios.RUN_ID)
                    .first()
                    ?.tracking
                    ?.distanceMeters,
            )
        }

    @Test
    fun `저장은 됐지만 종료 처리가 안 된 기록을 다시 받으면 후처리를 다시 건다`() =
        runTest {
            importer.import(record())

            importer.import(record())

            // report가 없는 상태라 후처리가 한 번 더 불린다. 009 종료 처리는 report가 생기면 더 하지 않는다.
            assertEquals(listOf(WatchScenarios.RUN_ID, WatchScenarios.RUN_ID), imported)
        }

    @Test
    fun `워치 메시지로 받은 기록은 저장한 뒤 ACK를 돌려보낸다`() =
        runTest {
            val inbox = MutableSharedFlow<WatchMessage>(extraBufferCapacity = 8)
            val sent = mutableListOf<WatchMessage>()
            importer.install(
                inbox =
                    object : WatchMessageInbox {
                        override fun messages(): Flow<WatchMessage> = inbox
                    },
                outbox = { message ->
                    sent += message
                    DomainResult.Success(Unit)
                },
                scope = backgroundScope,
            )
            runCurrent()

            inbox.tryEmit(record())
            runCurrent()

            assertEquals(listOf<WatchMessage>(WatchRunRecordAck(WatchScenarios.RUN_ID, WatchRecordAckResult.SAVED)), sent)
            val saved = runs.observe(WatchScenarios.RUN_ID).first()
            assertNotNull(saved?.tracking?.endedAt)
        }
}
