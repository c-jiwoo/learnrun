package com.learnrun.app.navigation

import android.app.Application
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import com.learnrun.app.watch.RunControllerHarness
import com.learnrun.core.data.db.mapper.toAggregate
import com.learnrun.core.data.db.mapper.toEntity
import com.learnrun.core.data.prerun.PreRunDraftRepositoryImpl
import com.learnrun.core.data.repository.ProfileRepositoryImpl
import com.learnrun.core.data.stage.room.toEntity
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.data.watch.PhoneWatchPrepSender
import com.learnrun.core.data.watch.StoredWatchPrepStore
import com.learnrun.core.data.watch.WatchMessageCodec
import com.learnrun.core.data.watch.WatchMessageInbox
import com.learnrun.core.data.watch.WatchMessageOutbox
import com.learnrun.core.data.watch.WatchPrepReceiver
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.CheckInInput
import com.learnrun.core.domain.model.stage.LadderChoice
import com.learnrun.core.domain.model.stage.LadderReservationStatus
import com.learnrun.core.domain.model.stage.MeasurementType
import com.learnrun.core.domain.model.stage.ReservationBoundary
import com.learnrun.core.domain.stage.model.RunSelection
import com.learnrun.core.domain.stage.model.RunSlotKind
import com.learnrun.core.domain.tracking.RunStartRequest
import com.learnrun.core.domain.watch.WatchMessage
import com.learnrun.core.domain.watch.WatchPrepEnvelope
import com.learnrun.core.fixtures.SampleRunGenerator
import com.learnrun.core.fixtures.SampleScenario
import com.learnrun.core.fixtures.tracking.TrackingStarts
import com.learnrun.feature.prerun.PreRunRoute
import com.learnrun.feature.prerun.usecase.PreRunDraftSession
import com.learnrun.feature.prerun.usecase.SendToWatch
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.nio.file.Files
import java.time.Duration
import java.util.UUID

/** 005 → 실제 004 교체·Room → 013 codec·영구 보관·ACK. 무선 통신만 프로세스 내 왕복으로 바꾼다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class WatchPrepIntegrationTest {
    private val owner = Id(UUID.fromString("00500000-0000-4000-8000-000000000063"))
    private lateinit var harness: RunControllerHarness
    private val directory = Files.createTempDirectory("prerun-watch-integration").toFile()

    @Before fun setUp() =
        runBlocking {
            harness = RunControllerHarness(ApplicationProvider.getApplicationContext(), owner, 5063)
            harness.open()
        }

    @After fun tearDown() =
        runBlocking {
            harness.close()
            directory.deleteRecursively()
            Unit
        }

    @Test(timeout = 60_000)
    fun `예약 교체 목표를 보내고 ACK 누락은 초안을 유지하며 같은 runId 재시도 성공 뒤 정리한다`() =
        runBlocking {
            val clock = harness.clock
            val sample = SampleRunGenerator.generate(SampleScenario.STAGE_SECOND_RUN_CHALLENGE_PASS, 69, clock, owner)
            val reassessment = SampleRunGenerator.generate(SampleScenario.STAGE_LATE_OLD_JOURNEY_PASS, 169, clock, owner)
            val measurement = reassessment.measurements.single { it.type == MeasurementType.REASSESSMENT }
            val measuredRun = reassessment.runs.single { it.id == measurement.runId }
            val reserved =
                reassessment.ladderReservations.single { it.measurementId == measurement.id }.copy(
                    goal = sample.profile.goal,
                    choice = LadderChoice.EASIER,
                    recommendedFirstGoal = Goal(Axis.DURATION, durationMs = 1_440_000),
                    selectedFirstGoal = Goal(Axis.DURATION, durationMs = 1_020_000),
                    recommendedPace = PaceRange(403.0, 433.0),
                    boundary = ReservationBoundary.NEXT_STAGE_RUN,
                    status = LadderReservationStatus.RESERVED,
                    appliedLadderId = null,
                    startStageNumber = null,
                    appliedAt = null,
                    appliedWeek = null,
                )
            val db = harness.databases.require()
            db.withTransaction {
                db.userProfileDao().upsert(sample.profile.copy(defaultRunMode = RunMode.PHONE).toEntity(null, null))
                db.stageDao().upsertMeasurements((sample.measurements + measurement).map { it.toEntity() })
                db.stageDao().upsertReservations((sample.ladderReservations + reserved).map { it.toEntity() })
                (sample.runs + measuredRun).forEach { db.runDao().upsertAggregate(it.toAggregate()) }
                sample.stageLadders.forEach { db.stageLadderDao().insert(it.toEntity()) }
                sample.weeklyRunGuides.forEach { db.weeklyRunGuideDao().merge(it.toEntity()) }
                db.stageDao().upsertStage(sample.stageState!!.toEntity())
            }
            val profiles = ProfileRepositoryImpl(harness.databases, OutboxWriter(harness.ids), clock, harness.ids)
            val drafts = PreRunDraftRepositoryImpl(harness.databases, clock)
            val session = PreRunDraftSession(owner, PreRunRoute.stage(), drafts, clock, harness.ids)
            session.open()
            session.pain(false)
            session.fatigue(2)
            session.confirm()
            val draft = requireNotNull(session.draft.value)
            val input =
                RunStartRequest(
                    TrackingStarts.maintenance25Min(startedAt = clock.now(), mode = RunMode.WATCH).copy(
                        runId = null,
                        startSnapshot = null,
                        goalSnapshot = null,
                        selection = RunSelection(RunSlotKind.MAINTENANCE),
                        checkIn = CheckInInput(false, emptyList(), 2, clock.now()),
                    ),
                )
            val inbox = MutableSharedFlow<WatchMessage>()
            val receiver = WatchPrepReceiver(StoredWatchPrepStore(directory), clock)
            var acknowledge = false
            val sender =
                PhoneWatchPrepSender(
                    WatchMessageOutbox { message ->
                        val received = WatchMessageCodec.decode(requireNotNull(WatchMessageCodec.encode(message))) as WatchPrepEnvelope
                        val response = receiver.receive(received)
                        if (response is DomainResult.Failure) {
                            response
                        } else {
                            if (acknowledge) {
                                val ack = (response as DomainResult.Success).value
                                val bytes = requireNotNull(WatchMessageCodec.encode(ack))
                                inbox.emit(requireNotNull(WatchMessageCodec.decode(bytes)))
                            }
                            DomainResult.Success(Unit)
                        }
                    },
                    object : WatchMessageInbox {
                        override fun messages() = inbox
                    },
                    clock,
                    Duration.ofSeconds(2),
                )
            val send = SendToWatch(harness.stages, sender, drafts, profiles, harness.ids)
            assertTrue(send(draft.draftId, input) is DomainResult.Failure)
            assertNotNull(drafts.get().getOrNull())
            assertEquals(RunMode.PHONE, profiles.observe().first().defaultRunMode)
            val stored = requireNotNull(StoredWatchPrepStore(directory).read().getOrNull())
            assertEquals(reserved.selectedFirstGoal, stored.snapshot.preparedGoalSnapshot?.goal)
            assertEquals(stored.snapshot.runId, stored.request.start.runId)
            assertNull(harness.runs.observe(stored.snapshot.runId).first())
            acknowledge = true
            assertTrue(send(draft.draftId, input) is DomainResult.Success)
            assertEquals(
                stored.snapshot.runId,
                receiver
                    .loadForStart()
                    .getOrNull()
                    ?.snapshot
                    ?.runId,
            )
            assertNull(drafts.get().getOrNull())
            assertEquals(RunMode.WATCH, profiles.observe().first().defaultRunMode)
            assertEquals(
                1,
                db
                    .stageDao()
                    .observeHistory(owner.toString())
                    .first()
                    .count { it.newLadderId == stored.snapshot.ladderId.toString() },
            )
        }
}
