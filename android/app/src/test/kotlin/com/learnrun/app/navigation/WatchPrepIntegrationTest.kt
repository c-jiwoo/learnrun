package com.learnrun.app.navigation

import android.app.Application
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import com.learnrun.app.watch.RunControllerHarness
import com.learnrun.core.data.db.mapper.toAggregate
import com.learnrun.core.data.db.mapper.toDomain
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
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.CheckInInput
import com.learnrun.core.domain.model.stage.JourneyEndReason
import com.learnrun.core.domain.stage.LadderCalculator
import com.learnrun.core.domain.stage.model.LadderSource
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

/** 005 → 실제 004 여정 적용·Room → 013 codec·영구 보관·ACK. 무선 통신만 프로세스 내 왕복으로 바꾼다. */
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

    // T129: 워치만으로 넘기는 출발 준비도 목표 변경 여정을 한 번만 적용하고, 그 새 여정 1단계 목표를 워치로 보낸다(FR-003, FR-042).
    // 시간 고정 30분 늘리기 여정 6단계에서 프로필을 거리 고정 5km로 바꾼 상태다.
    @Test(timeout = 60_000)
    fun `목표 변경 여정 목표를 보내고 ACK 누락은 초안을 유지하며 같은 runId 재시도 성공 뒤 정리한다`() =
        runBlocking {
            val clock = harness.clock
            val sample = SampleRunGenerator.generate(SampleScenario.STAGE_SECOND_RUN_CHALLENGE_PASS, 69, clock, owner)
            val previous = requireNotNull(sample.stageState)
            val db = harness.databases.require()
            db.withTransaction {
                db.userProfileDao().upsert(
                    sample.profile
                        .copy(
                            axis = Axis.DISTANCE,
                            goal = Goal(Axis.DISTANCE, distanceMeters = 5_000.0),
                            targetDistanceMeters = null,
                            defaultRunMode = RunMode.PHONE,
                        ).toEntity(null, null),
                )
                db.stageDao().upsertMeasurements(sample.measurements.map { it.toEntity() })
                db.stageDao().upsertReservations(sample.ladderReservations.map { it.toEntity() })
                sample.runs.forEach { db.runDao().upsertAggregate(it.toAggregate()) }
                sample.stageLadders.forEach { db.stageLadderDao().insert(it.toEntity()) }
                db.journeyDao().upsertJourneys(sample.journeys.map { it.toEntity() })
                sample.weeklyRunGuides.forEach { db.weeklyRunGuideDao().merge(it.toEntity()) }
                db.stageDao().upsertStage(previous.toEntity())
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
            val ladder =
                db
                    .stageLadderDao()
                    .get(stored.snapshot.ladderId.toString())!!
                    .toDomain()
            assertEquals(LadderSource.GOAL_CHANGE, ladder.source)
            // 워치 준비 payload의 journeyId·journeyKind 왕복은 013 T058이 더한다. 여기서는 저장된 상태로 새 여정을 확인한다.
            assertEquals(
                ladder.journeyId,
                db
                    .stageDao()
                    .getStage(owner.toString())!!
                    .toDomain()
                    .journeyId,
            )
            assertEquals(LadderCalculator().stepAt(ladder, 1)?.maintenanceGoal, stored.snapshot.preparedGoalSnapshot?.goal)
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
            // 재시도해도 여정은 한 번만 바뀐다. 이전 여정은 GOAL_CHANGE로 끝나고 진행 중인 여정은 새 여정 하나다.
            val journeys =
                db
                    .journeyDao()
                    .listJourneys(owner.toString())
                    .map { it.toDomain() }
            assertEquals(2, journeys.size)
            assertEquals(JourneyEndReason.GOAL_CHANGE, journeys.single { it.id == previous.journeyId }.endReason)
            assertNull(journeys.single { it.id == ladder.journeyId }.endedAt)
        }
}
