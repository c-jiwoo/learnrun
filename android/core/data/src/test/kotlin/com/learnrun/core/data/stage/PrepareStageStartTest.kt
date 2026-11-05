package com.learnrun.core.data.stage

import com.learnrun.core.data.db.RunFixtures
import com.learnrun.core.data.db.mapper.toAggregate
import com.learnrun.core.data.db.mapper.toDomain
import com.learnrun.core.data.db.mapper.toEntity
import com.learnrun.core.data.repository.RepositoryFixtures
import com.learnrun.core.data.repository.RunCompletionNotifier
import com.learnrun.core.data.repository.RunRepositoryImpl
import com.learnrun.core.data.repository.StageRepositoryImpl
import com.learnrun.core.data.repository.TestAccount
import com.learnrun.core.data.stage.room.toEntity
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Experience
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.RunCalendar
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.consent.ConsentKind
import com.learnrun.core.domain.model.run.GoalSnapshot
import com.learnrun.core.domain.model.run.GoalSnapshotKind
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.WeightSource
import com.learnrun.core.domain.model.stage.AssessmentConfiguration
import com.learnrun.core.domain.model.stage.LadderChoice
import com.learnrun.core.domain.model.stage.LadderReservationStatus
import com.learnrun.core.domain.model.stage.ReservationBoundary
import com.learnrun.core.domain.stage.LadderCalculator
import com.learnrun.core.domain.stage.StageRuleEngineImpl
import com.learnrun.core.domain.stage.model.AppliedProfileGoal
import com.learnrun.core.domain.stage.model.LadderBasis
import com.learnrun.core.domain.stage.model.LadderSource
import com.learnrun.core.domain.stage.model.RunSelection
import com.learnrun.core.domain.stage.model.RunSlotKind
import com.learnrun.core.domain.stage.model.StageSelection
import com.learnrun.core.fixtures.SampleBundle
import com.learnrun.core.fixtures.SampleRunGenerator
import com.learnrun.core.fixtures.SampleScenario
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PrepareStageStartTest {
    private lateinit var account: TestAccount
    private val clock = FixedClock(Instant.parse("2026-10-19T00:00:00Z"), RunFixtures.SEOUL)
    private val ids = SeededIdGenerator(32)
    private val outbox = OutboxWriter(ids)
    private val calculator = LadderCalculator()
    private val week = LocalDate.of(2026, 10, 19)

    @Before
    fun setUp() {
        account = TestAccount.open()
    }

    @After
    fun tearDown() = account.close()

    private fun consents() = account.consents(outbox, clock, ids)

    private fun stages() = StageRepositoryImpl(account.databases, outbox, clock, StageRuleEngineImpl(), ids, consents())

    private fun runs() = RunRepositoryImpl(account.databases, outbox, clock, ids, RunCompletionNotifier(), consents())

    private fun request(kind: RunKind = RunKind.MAINTENANCE) =
        RepositoryFixtures.maintenanceStart(null, clock.now()).copy(
            kind = kind,
            startedAt = null,
            selection = RunSelection(if (kind == RunKind.CHALLENGE) RunSlotKind.CHALLENGE else RunSlotKind.MAINTENANCE),
        )

    private suspend fun seed(withGuide: Boolean = true): SampleBundle {
        val sample = SampleRunGenerator.generate(SampleScenario.STAGE_WEEK_3X_FRESH, 32, clock, account.userId)
        account.db.userProfileDao().upsert(sample.profile.toEntity(null, null))
        account.db.stageDao().upsertMeasurements(sample.measurements.map { it.toEntity() })
        account.db.stageDao().upsertReservations(sample.ladderReservations.map { it.toEntity() })
        sample.runs.forEach { account.db.runDao().upsertAggregate(it.toAggregate()) }
        sample.stageLadders.forEach { account.db.stageLadderDao().insert(it.toEntity()) }
        if (withGuide) sample.weeklyRunGuides.forEach { account.db.weeklyRunGuideDao().merge(it.toEntity()) }
        account.db.stageDao().upsertStage(sample.stageState!!.toEntity())
        return sample
    }

    @Test
    fun `늦은 승급 뒤 예전 요청 목표 대신 새 단계 목표와 페이스를 실제 run에 함께 저장한다`() =
        runTest {
            val sample = seed()
            val stale = request(RunKind.CHALLENGE).copy(preparedPlanVersion = 1)
            val next = calculator.stepAt(sample.stageLadders.single(), 6)!!
            account.db.stageDao().upsertStage(
                sample.stageState!!
                    .copy(
                        currentStageNumber = 6,
                        maintenanceGoal = next.maintenanceGoal,
                        challengeGoal = next.challengeGoal,
                        targetPace = next.paceRange,
                    ).toEntity(),
            )
            val target = calculator.stepAt(sample.stageLadders.single(), 7)!!
            val prepared = stages().prepareStart(stale).getOrNull()!!
            assertEquals(6, prepared.currentStageNumber)
            assertEquals(6, prepared.selectedStageNumber)
            assertEquals(7, prepared.challengeStageNumber)
            assertEquals(target.maintenanceGoal, prepared.challengeGoal)
            assertEquals(target.paceRange, prepared.targetPace)
            assertNotEquals(stale.goalSnapshot!!.goal, prepared.preparedGoalSnapshot!!.goal)

            val id = runs().start(stale.copy(startSnapshot = prepared)).getOrNull()!!
            val stored = runs().observe(id).first()!!
            assertEquals(target.maintenanceGoal, stored.goalSnapshot.goal)
            assertEquals(7, stored.goalSnapshot.stageNumber)
            assertEquals(prepared.ladderId, stored.goalSnapshot.ladderId)
            assertEquals(6, stored.start.currentStageNumber)
            assertEquals(7, stored.start.challengeStageNumber)
            assertEquals(target.paceRange, stored.start.targetPace)
            assertEquals(clock.now(), stored.startedAt)
            assertEquals(stale.startSnapshot!!.weightKg, stored.start.weightKg, 0.0)
            assertEquals(stale.checkIn!!.recordedAt, stored.checkIn!!.recordedAt)
            assertNull(stored.start.preparedGoalSnapshot)
            assertTrue(account.outbox().none { it.payload.contains("preparedGoalSnapshot") })
        }

    @Test
    fun `유효한 Current는 버전이 달라도 새 유지 목표로 출발한다`() =
        runTest {
            val sample = seed()
            val input = request().copy(preparedPlanVersion = Long.MAX_VALUE, goalSnapshot = null)
            val prepared = stages().prepareStart(input).getOrNull()!!
            val id = runs().start(input.copy(startSnapshot = prepared)).getOrNull()!!
            val stored = runs().observe(id).first()!!
            assertEquals(sample.stageState!!.currentStageNumber, stored.start.selectedStageNumber)
            assertEquals(sample.stageState!!.maintenanceGoal, stored.goalSnapshot.goal)
            assertNull(stored.start.challengeGoal)
            assertNull(stored.start.challengeStageNumber)
        }

    @Test
    fun `월요일 출발은 완료 수를 갱신하고 같은 주 재호출은 새 쓰기를 하지 않는다`() =
        runTest {
            val sample = seed()
            clock.advance(Duration.ofDays(7))
            val repository = stages()
            val first = repository.prepareStart(request()).getOrNull()!!
            val state = repository.observe().first()!!
            val cursor = account.db.stageRuleCursorDao().get(account.userId.toString())!!
            assertEquals(week.plusWeeks(1), state.belongingWeek)
            assertEquals(0, state.weeklyCompletedRuns)
            assertEquals(sample.stageState!!.currentStageNumber, first.currentStageNumber)
            val guide = account.db.weeklyRunGuideDao().get(account.userId.toString(), week.plusWeeks(1))!!
            assertEquals(3, guide.guide.weeklyFrequency)
            val before = account.outbox()
            account.failOn("stage_states")
            account.failOn("stage_states", "UPDATE")
            account.failOn("weekly_run_guides")
            account.failOn("weekly_run_guides", "UPDATE")
            account.failOn("stage_rule_cursor")
            account.failOn("stage_rule_cursor", "UPDATE")
            account.failOn("outbox")
            assertTrue(repository.prepareStart(request()) is DomainResult.Success)
            assertEquals(before, account.outbox())
            assertEquals(cursor, account.db.stageRuleCursorDao().get(account.userId.toString()))
        }

    @Test
    fun `이번 주 고정 빈도와 완료 기록은 현재 프로필 변경으로 덮어쓰지 않는다`() =
        runTest {
            val sample = seed()
            account.db.weeklyRunGuideDao().addRecognizedRuns(account.userId.toString(), week, setOf(RunFixtures.runId(71).toString()))
            account.db.userProfileDao().upsert(sample.profile.copy(weeklyFrequency = 5).toEntity(null, null))
            assertTrue(stages().prepareStart(request()) is DomainResult.Success)
            val guide = account.db.weeklyRunGuideDao().get(account.userId.toString(), week)!!
            assertEquals(3, guide.guide.weeklyFrequency)
            assertEquals(1, guide.recognizedRunIds.size)
            assertEquals(1, stages().observe().first()!!.weeklyCompletedRuns)
        }

    @Test
    fun `범위 안 낮은 단계는 새 주 평가 뒤 낮은 목표로 준비하고 현재 단계와 도달 시각은 유지한다`() =
        runTest {
            val sample = seed()
            clock.advance(Duration.ofDays(7))
            val input = request().copy(selection = RunSelection(RunSlotKind.MAINTENANCE, StageSelection.Lower(4)))
            val prepared = stages().prepareStart(input).getOrNull()!!
            val target = calculator.stepAt(sample.stageLadders.single(), 4)!!
            assertEquals(5, prepared.currentStageNumber)
            assertEquals(4, prepared.selectedStageNumber)
            assertEquals(target.maintenanceGoal, prepared.preparedGoalSnapshot!!.goal)
            assertEquals(target.paceRange, prepared.targetPace)
            assertEquals(sample.stageState!!.copy(belongingWeek = week.plusWeeks(1)), stages().observe().first())
            assertNotNull(account.db.weeklyRunGuideDao().get(account.userId.toString(), week.plusWeeks(1)))
            assertNotNull(account.db.stageRuleCursorDao().get(account.userId.toString()))
            assertEquals(1, account.outbox().size)
        }

    @Test
    fun `세 축과 연속 사다리의 낮은 출발 목표는 실제 run에 고정되고 이후 승급과 프로필 변경에도 보존된다`() =
        runTest {
            val sample = seed()
            for (axis in listOf(Axis.DURATION, Axis.DISTANCE, Axis.RECORD)) {
                for (first in listOf(1, 31)) {
                    val firstGoal =
                        when (axis) {
                            Axis.DURATION -> Goal(axis, durationMs = 720_000L)
                            Axis.DISTANCE -> Goal(axis, distanceMeters = 1_800.0)
                            Axis.RECORD -> Goal(axis, distanceMeters = 5_000.0, targetTimeMs = 2_160_000L)
                            Axis.WEIGHT -> error("체중 전용 사다리는 없다")
                        }
                    val ladder =
                        calculator.create(
                            source = if (first == 1) LadderSource.FIRST_ASSESSMENT else LadderSource.REASSESSMENT,
                            axis = axis,
                            targetDistanceMeters = if (axis == Axis.RECORD) firstGoal.distanceMeters else null,
                            firstGoal = firstGoal,
                            firstPace = PaceRange(417.0, 447.0),
                            firstStageNumber = first,
                            basis =
                                LadderBasis(
                                    account.userId,
                                    ladderReservationId = ids.newId(),
                                    basisMeasurementId = sample.stageState!!.assessmentId,
                                ),
                            clock = clock,
                            appliedProfileGoal = AppliedProfileGoal.from(axis, firstGoal, if (axis == Axis.RECORD) 5_000.0 else null),
                        )
                    account.db.stageLadderDao().insert(ladder.toEntity())
                    val current = calculator.stepAt(ladder, first + 5)!!
                    val state =
                        sample.stageState!!.copy(
                            axis = axis,
                            ladderId = ladder.id,
                            firstStageNumber = first,
                            firstStageGoal = firstGoal,
                            currentStageNumber = current.stageNumber,
                            maintenanceGoal = current.maintenanceGoal,
                            challengeGoal = current.challengeGoal,
                            targetPace = current.paceRange,
                        )
                    account.db.stageDao().upsertStage(state.toEntity())
                    // 낮은 단계 저장 검증이므로 사다리에 적용한 프로필을 함께 복원한다.
                    account.db.userProfileDao().upsert(
                        sample.profile
                            .copy(
                                axis = axis,
                                goal = firstGoal,
                                targetDistanceMeters = if (axis == Axis.RECORD) 5_000.0 else null,
                            ).toEntity(null, null),
                    )
                    val selection = RunSelection(RunSlotKind.MAINTENANCE, StageSelection.Lower(first + 4))
                    val input = request().copy(selection = selection, preparedPlanVersion = Long.MAX_VALUE)
                    val prepared = stages().prepareStart(input).getOrNull()!!
                    val lower = calculator.stepAt(ladder, first + 4)!!
                    assertEquals(state.currentStageNumber, prepared.currentStageNumber)
                    assertEquals(lower.stageNumber, prepared.selectedStageNumber)
                    assertEquals(lower.maintenanceGoal, prepared.preparedGoalSnapshot!!.goal)
                    assertEquals(lower.paceRange, prepared.targetPace)
                    assertEquals(ladder.id, prepared.ladderId)
                    assertEquals(axis, prepared.axis)
                    assertEquals(ladder.targetDistanceMeters, prepared.targetDistanceMeters)
                    assertNull(prepared.challengeGoal)
                    assertNull(prepared.challengeStageNumber)
                    assertEquals(state, stages().observe().first())

                    val runId = runs().start(input.copy(startSnapshot = prepared)).getOrNull()!!
                    val stored = runs().observe(runId).first()!!
                    assertEquals(RunKind.MAINTENANCE, stored.kind)
                    assertEquals(prepared.preparedGoalSnapshot, stored.goalSnapshot)
                    assertEquals(lower.stageNumber, stored.goalSnapshot.stageNumber)
                    assertEquals(ladder.id, stored.goalSnapshot.ladderId)
                    assertEquals(lower.paceRange, stored.start.targetPace)
                    assertEquals(state.currentStageNumber, stored.start.currentStageNumber)
                    assertEquals(lower.stageNumber, stored.start.selectedStageNumber)
                    assertNull(stored.start.preparedGoalSnapshot)

                    val next = calculator.stepAt(ladder, first + 6)!!
                    account.db.stageDao().upsertStage(
                        state
                            .copy(
                                currentStageNumber = next.stageNumber,
                                maintenanceGoal = next.maintenanceGoal,
                                challengeGoal = next.challengeGoal,
                                targetPace = next.paceRange,
                                reachedAt = clock.now().plusSeconds(10),
                            ).toEntity(),
                    )
                    val default = stages().prepareStart(request()).getOrNull()!!
                    assertEquals(next.stageNumber, default.selectedStageNumber)
                    assertEquals(next.maintenanceGoal, default.preparedGoalSnapshot!!.goal)
                    assertEquals(stored, runs().observe(runId).first())
                    assertEquals(
                        ladder,
                        account.db
                            .stageLadderDao()
                            .get(ladder.id.toString())!!
                            .toDomain(),
                    )
                }
            }
        }

    @Test
    fun `명시적 인터벌은 경험과 무관하게 현재 또는 낮은 유지 목표를 실제 run에 고정한다`() =
        runTest {
            val sample = seed()
            clock.advance(Duration.ofDays(7))
            for (experience in listOf(Experience.CURRENT, Experience.NEW)) {
                account.db.userProfileDao().upsert(sample.profile.copy(experience = experience).toEntity(null, null))
                for (stage in listOf(StageSelection.Current, StageSelection.Lower(4))) {
                    val input = request().copy(kind = RunKind.INTERVAL, selection = RunSelection(RunSlotKind.INTERVAL, stage))
                    val supplied = input.startSnapshot!!
                    val number = if (stage is StageSelection.Lower) stage.stageNumber else 5
                    val target = calculator.stepAt(sample.stageLadders.single(), number)!!
                    val prepared = stages().prepareStart(input).getOrNull()!!
                    val expectedGoal =
                        GoalSnapshot(GoalSnapshotKind.STAGE, target.maintenanceGoal, sample.stageState!!.ladderId, number, null, null)
                    val date = RunCalendar.localDateOf(clock.now(), clock.zoneId())
                    assertEquals(
                        supplied.copy(
                            axis = sample.stageState!!.axis,
                            targetDistanceMeters = sample.stageLadders.single().targetDistanceMeters,
                            ladderId = sample.stageState!!.ladderId,
                            currentStageNumber = 5,
                            selectedStageNumber = number,
                            challengeStageNumber = null,
                            challengeGoal = null,
                            targetPace = target.paceRange,
                            zoneId = clock.zoneId(),
                            localDate = date,
                            belongingWeek = week.plusWeeks(1),
                            autoPause = input.autoPause,
                            preparedGoalSnapshot = expectedGoal,
                        ),
                        prepared,
                    )
                    val runId = runs().start(input.copy(startSnapshot = prepared)).getOrNull()!!
                    val stored = runs().observe(runId).first()!!
                    assertEquals(RunKind.INTERVAL, stored.kind)
                    assertEquals(expectedGoal, stored.goalSnapshot)
                    assertEquals(number, stored.start.selectedStageNumber)
                    assertEquals(target.paceRange, stored.start.targetPace)
                    assertNull(stored.start.preparedGoalSnapshot)
                    assertEquals(sample.stageState!!.copy(belongingWeek = week.plusWeeks(1)), stages().observe().first())
                }
            }
            assertNotNull(account.db.weeklyRunGuideDao().get(account.userId.toString(), week.plusWeeks(1)))
            assertNotNull(account.db.stageRuleCursorDao().get(account.userId.toString()))
        }

    @Test
    fun `낮은 인터벌 선택에서 도전으로 바꾸면 현재 다음 단계의 일반 도전 목표를 저장한다`() =
        runTest {
            val sample = seed()
            val interval = RunSelection(RunSlotKind.INTERVAL, StageSelection.Lower(4))
            val input = request(RunKind.CHALLENGE).copy(selection = interval.copy(kind = RunSlotKind.CHALLENGE))
            val prepared = stages().prepareStart(input).getOrNull()!!
            val next = calculator.stepAt(sample.stageLadders.single(), 6)!!
            assertEquals(5, prepared.selectedStageNumber)
            assertEquals(6, prepared.challengeStageNumber)
            assertEquals(next.maintenanceGoal, prepared.challengeGoal)
            assertEquals(next.paceRange, prepared.targetPace)
            val runId = runs().start(input.copy(startSnapshot = prepared)).getOrNull()!!
            val stored = runs().observe(runId).first()!!
            assertEquals(RunKind.CHALLENGE, stored.kind)
            assertEquals(next.maintenanceGoal, stored.goalSnapshot.goal)
            assertEquals(6, stored.goalSnapshot.stageNumber)
            assertEquals(StageSelection.Lower(4), interval.stage)
        }

    @Test
    fun `명시적 인터벌의 범위 밖 단계와 종류 불일치는 주간 평가를 남기지 않는다`() =
        runTest {
            val sample = seed()
            clock.advance(Duration.ofDays(7))
            val interval = request().copy(kind = RunKind.INTERVAL, selection = RunSelection(RunSlotKind.INTERVAL))
            val invalid =
                listOf(
                    interval.copy(selection = RunSelection(RunSlotKind.INTERVAL, StageSelection.Lower(99))),
                    interval.copy(selection = RunSelection(RunSlotKind.CHALLENGE)),
                    request().copy(selection = RunSelection(RunSlotKind.INTERVAL)),
                )
            for (input in invalid) {
                assertEquals(DomainResult.Failure(DomainError.Validation("SELECTION_STALE")), stages().prepareStart(input))
                assertEquals(sample.stageState, stages().observe().first())
                assertNull(account.db.weeklyRunGuideDao().get(account.userId.toString(), week.plusWeeks(1)))
                assertNull(account.db.stageRuleCursorDao().get(account.userId.toString()))
                assertTrue(account.outbox().isEmpty())
            }
        }

    @Test
    fun `인터벌은 스테이지 없이 받은 목표와 낮은 단계 snapshot을 보존하고 날짜만 정규화한다`() =
        runTest {
            val source = request().startSnapshot!!
            val goal = request().goalSnapshot!!.copy(stageNumber = 2)
            val supplied = source.copy(currentStageNumber = 5, selectedStageNumber = 2, preparedGoalSnapshot = goal)
            val input = request().copy(kind = RunKind.INTERVAL, selection = null, startSnapshot = supplied, autoPause = false)
            clock.advance(Duration.ofDays(7))
            val prepared = stages().prepareStart(input).getOrNull()!!
            val date = RunCalendar.localDateOf(clock.now(), clock.zoneId())
            assertEquals(
                supplied.copy(
                    localDate = date,
                    belongingWeek = RunCalendar.belongingWeekOf(date),
                    autoPause = false,
                ),
                prepared,
            )
            assertTrue(account.outbox().isEmpty())
            assertNull(account.db.stageRuleCursorDao().get(account.userId.toString()))
            assertNull(stages().observe().first())
        }

    @Test
    fun `인터벌의 잘못된 snapshot과 누락 snapshot은 정상 검증 오류로 거절한다`() =
        runTest {
            val input = request().copy(kind = RunKind.INTERVAL, selection = null)
            val invalid = input.startSnapshot!!.copy(selectedStageNumber = 0)
            assertEquals(invalid.validate(), stages().prepareStart(input.copy(startSnapshot = invalid)))
            assertEquals(
                DomainResult.Failure(DomainError.Validation("REQUIRED", "startSnapshot")),
                stages().prepareStart(input.copy(startSnapshot = null)),
            )
            assertTrue(account.outbox().isEmpty())
        }

    @Test
    fun `범위 밖 단계 선택 실패는 새 주 guide cursor 상태와 outbox를 롤백한다`() =
        runTest {
            val sample = seed()
            clock.advance(Duration.ofDays(7))
            val input = request().copy(selection = RunSelection(RunSlotKind.MAINTENANCE, StageSelection.Lower(99)))
            assertEquals(DomainResult.Failure(DomainError.Validation("SELECTION_STALE")), stages().prepareStart(input))
            assertEquals(sample.stageState, stages().observe().first())
            assertNull(account.db.weeklyRunGuideDao().get(account.userId.toString(), week.plusWeeks(1)))
            assertNull(account.db.stageRuleCursorDao().get(account.userId.toString()))
            assertTrue(account.outbox().isEmpty())
        }

    @Test
    fun `guide 저장 실패는 주 전환과 outbox를 남기지 않는다`() =
        runTest {
            val sample = seed()
            clock.advance(Duration.ofDays(7))
            account.failOn("weekly_run_guides")
            assertTrue(stages().prepareStart(request()) is DomainResult.Failure)
            assertEquals(sample.stageState, stages().observe().first())
            assertNull(account.db.stageRuleCursorDao().get(account.userId.toString()))
            assertTrue(account.outbox().isEmpty())
        }

    @Test
    fun `홈에서 고른 높은 단계 도전은 그 단계 유지 목표와 페이스를 실제 run에 고정한다`() =
        runTest {
            val sample = seed()
            val ladder = sample.stageLadders.single()
            val eighth = calculator.stepAt(ladder, 8)!!
            val input = request(RunKind.CHALLENGE).copy(selection = RunSelection.challenge(8))
            val prepared = stages().prepareStart(input).getOrNull()!!
            assertEquals(5, prepared.currentStageNumber)
            assertEquals(5, prepared.selectedStageNumber)
            assertEquals(8, prepared.challengeStageNumber)
            assertEquals(eighth.maintenanceGoal, prepared.challengeGoal)
            assertEquals(eighth.paceRange, prepared.targetPace)

            val runId = runs().start(input.copy(startSnapshot = prepared)).getOrNull()!!
            val stored = runs().observe(runId).first()!!
            assertEquals(RunKind.CHALLENGE, stored.kind)
            assertEquals(eighth.maintenanceGoal, stored.goalSnapshot.goal)
            assertEquals(8, stored.goalSnapshot.stageNumber)
            assertEquals(8, stored.start.challengeStageNumber)
            // 스테이지 상태의 도전 목표는 계속 현재 + 1 기준이다.
            assertEquals(sample.stageState!!.challengeGoal, stages().observe().first()!!.challengeGoal)
        }

    @Test
    fun `현재 이하나 사다리 최고 단계를 넘는 도전 대상은 거절하고 주간 저장을 롤백한다`() =
        runTest {
            val sample = seed(withGuide = false)
            val ladder = sample.stageLadders.single()
            val cases =
                listOf(
                    5 to "SELECTION_STALE",
                    1 to "SELECTION_STALE",
                    ladder.maxStageNumber + 1 to "CHALLENGE_UNAVAILABLE",
                )
            for ((target, code) in cases) {
                assertEquals(
                    "target=$target",
                    DomainResult.Failure(DomainError.Validation(code)),
                    stages().prepareStart(request(RunKind.CHALLENGE).copy(selection = RunSelection.challenge(target))),
                )
                assertNull(account.db.weeklyRunGuideDao().get(account.userId.toString(), week))
                assertTrue(account.outbox().isEmpty())
            }
            val top = stages().prepareStart(request(RunKind.CHALLENGE).copy(selection = RunSelection.challenge(ladder.maxStageNumber)))
            assertEquals(ladder.maxStageNumber, top.getOrNull()!!.challengeStageNumber)
        }

    @Test
    fun `최고 단계 도전은 CHALLENGE_UNAVAILABLE이며 주간 저장을 롤백한다`() =
        runTest {
            val sample = seed(withGuide = false)
            val ladder = sample.stageLadders.single()
            val top = calculator.stepAt(ladder, ladder.maxStageNumber)!!
            account.db.stageDao().upsertStage(
                sample.stageState!!
                    .copy(
                        currentStageNumber = top.stageNumber,
                        maintenanceGoal = top.maintenanceGoal,
                        challengeGoal = null,
                        targetPace = top.paceRange,
                    ).toEntity(),
            )
            assertEquals(
                DomainResult.Failure(DomainError.Validation("CHALLENGE_UNAVAILABLE")),
                stages().prepareStart(request(RunKind.CHALLENGE)),
            )
            assertNull(account.db.weeklyRunGuideDao().get(account.userId.toString(), week))
            assertTrue(account.outbox().isEmpty())
            assertTrue(stages().prepareStart(request()) is DomainResult.Success)
        }

    @Test
    fun `현재 단계나 저장 사다리가 없으면 STAGE_NOT_READY이다`() =
        runTest {
            assertEquals(DomainResult.Failure(DomainError.Validation("STAGE_NOT_READY")), stages().prepareStart(request()))
            assertEquals(
                DomainResult.Failure(DomainError.Validation("STAGE_NOT_READY")),
                stages().prepareStart(request().copy(kind = RunKind.INTERVAL, selection = RunSelection(RunSlotKind.INTERVAL))),
            )
            val sample = seed()
            account.db.stageDao().upsertStage(sample.stageState!!.copy(ladderId = RunFixtures.LADDER_ID).toEntity())
            assertEquals(DomainResult.Failure(DomainError.Validation("STAGE_NOT_READY")), stages().prepareStart(request()))
            assertTrue(account.outbox().isEmpty())
        }

    @Test
    fun `종류와 다른 명시적 선택은 SELECTION_STALE이며 생략한 선택은 요청 종류로 해석한다`() =
        runTest {
            seed()
            assertEquals(
                DomainResult.Failure(DomainError.Validation("SELECTION_STALE")),
                stages().prepareStart(
                    request().copy(selection = RunSelection(RunSlotKind.CHALLENGE)),
                ),
            )
            assertTrue(stages().prepareStart(request().copy(selection = null)) is DomainResult.Success)
        }

    @Test
    fun `기본 snapshot 없는 phone 출발은 프로필과 실제 동의를 읽고 run 저장이 최종 ID와 동의를 정한다`() =
        runTest {
            val sample = seed()
            account.db.userProfileDao().upsert(sample.profile.copy(currentWeightKg = 73.0).toEntity(null, null))
            val consent = consents().record(ConsentKind.AI_FEEDBACK, "v1").getOrNull()!!
            val input = request().copy(startSnapshot = null)
            val prepared = stages().prepareStart(input).getOrNull()!!
            assertEquals(73.0, prepared.weightKg, 0.0)
            assertEquals(WeightSource.PROFILE, prepared.weightSource)
            assertEquals(consent.id, prepared.aiConsentId)
            assertEquals(clock.zoneId(), prepared.zoneId)
            consents().withdraw(consent.id)
            val id = runs().start(input.copy(startSnapshot = prepared)).getOrNull()!!
            val stored = runs().observe(id).first()!!
            assertNotEquals(prepared.runId, id)
            assertEquals(id, stored.start.runId)
            assertNull(stored.start.aiConsentId)
            assertEquals(prepared.weightKg, stored.start.weightKg, 0.0)
            assertEquals(prepared.preparedGoalSnapshot, stored.goalSnapshot)
        }

    @Test
    fun `체중 미입력과 바뀐 시간대는 실제 기본값과 출발 날짜를 쓴다`() =
        runTest {
            val sample = seed()
            account.db.userProfileDao().upsert(sample.profile.copy(currentWeightKg = null).toEntity(null, null))
            clock.moveTo(ZoneId.of("America/Los_Angeles"))
            val prepared = stages().prepareStart(request().copy(startSnapshot = null)).getOrNull()!!
            assertEquals(65.0, prepared.weightKg, 0.0)
            assertEquals(WeightSource.DEFAULT, prepared.weightSource)
            assertEquals(LocalDate.of(2026, 10, 18), prepared.localDate)
            assertEquals(week.minusWeeks(1), prepared.belongingWeek)
            assertEquals(clock.zoneId(), prepared.zoneId)
        }

    @Test
    fun `watch 준비는 run을 만들지 않고 현재 snapshot을 반환하며 명시한 시작 시각을 보존한다`() =
        runTest {
            seed()
            val input =
                request(RunKind.CHALLENGE).copy(
                    runId = RunFixtures.runId(88),
                    mode = RunMode.WATCH,
                    phonePosition = null,
                    startedAt = clock.now().minusSeconds(60),
                )
            val prepared = stages().prepareStart(input).getOrNull()!!
            assertNull(account.db.runDao().getAggregate(input.runId.toString()))
            val before = account.outbox()
            assertEquals(prepared, stages().prepareStart(input).getOrNull())
            assertEquals(before, account.outbox())
            val id = runs().start(input.copy(startSnapshot = prepared)).getOrNull()!!
            val stored = runs().observe(id).first()!!
            assertEquals(input.runId, id)
            assertEquals(input.startedAt, stored.startedAt)
            assertEquals(prepared.aiConsentId, stored.start.aiConsentId)
            assertEquals(prepared.preparedGoalSnapshot, stored.goalSnapshot)
        }

    @Test
    fun `측정은 상태와 선택 없이 출발하고 받은 snapshot의 모든 단계 값을 지운다`() =
        runTest {
            val input =
                request().copy(
                    kind = RunKind.ASSESSMENT,
                    selection = null,
                    checkIn = null,
                    goalSnapshot =
                        GoalSnapshot(
                            GoalSnapshotKind.ASSESSMENT,
                            null,
                            null,
                            null,
                            AssessmentConfiguration.COMFORTABLE,
                            5_400_000,
                        ),
                )
            val prepared = stages().prepareStart(input).getOrNull()!!
            assertNull(prepared.ladderId)
            assertNull(prepared.currentStageNumber)
            assertNull(prepared.selectedStageNumber)
            assertNull(prepared.challengeStageNumber)
            assertNull(prepared.challengeGoal)
            assertNull(prepared.targetPace)
            assertNull(prepared.preparedGoalSnapshot)
            assertTrue(account.outbox().isEmpty())
            assertNotNull(runs().start(input.copy(startSnapshot = prepared)).getOrNull())
            assertNull(account.db.stageRuleCursorDao().get(account.userId.toString()))
        }

    @Test
    fun `측정 준비는 남아 있는 스테이지 선택을 무시하고 주간 상태와 교체 예약을 보존한다`() =
        runTest {
            val sample = seed()
            val reserved =
                sample.ladderReservations.single().copy(
                    id = ids.newId(),
                    boundary = ReservationBoundary.NEXT_STAGE_RUN,
                    choice = LadderChoice.DEFAULT,
                    selectedFirstGoal = sample.stageState!!.maintenanceGoal,
                    selectedAt = clock.now(),
                    status = LadderReservationStatus.RESERVED,
                    appliedLadderId = null,
                    startStageNumber = null,
                    appliedAt = null,
                    appliedWeek = null,
                )
            account.db.stageDao().upsertReservations(listOf(reserved.toEntity()))
            val reservations = account.db.stageDao().listReservations(account.userId.toString())
            val guide = account.db.weeklyRunGuideDao().get(account.userId.toString(), week)
            val source = request()
            val supplied =
                source.startSnapshot!!.copy(
                    challengeStageNumber = 4,
                    challengeGoal = Goal(Axis.DISTANCE, distanceMeters = 4_000.0),
                    preparedGoalSnapshot = source.goalSnapshot,
                )
            val input =
                source.copy(
                    kind = RunKind.ASSESSMENT,
                    startSnapshot = supplied,
                    checkIn = null,
                    goalSnapshot =
                        GoalSnapshot(
                            GoalSnapshotKind.ASSESSMENT,
                            null,
                            null,
                            null,
                            AssessmentConfiguration.COMFORTABLE,
                            5_400_000,
                        ),
                )
            clock.advance(Duration.ofDays(7))
            for (kind in RunSlotKind.entries) {
                val selection = RunSelection(kind, StageSelection.Lower(99))
                val prepared = stages().prepareStart(input.copy(selection = selection)).getOrNull()!!
                assertNull(prepared.ladderId)
                assertNull(prepared.currentStageNumber)
                assertNull(prepared.selectedStageNumber)
                assertNull(prepared.challengeStageNumber)
                assertNull(prepared.challengeGoal)
                assertNull(prepared.targetPace)
                assertNull(prepared.preparedGoalSnapshot)
                assertEquals(sample.stageState, stages().observe().first())
                assertEquals(reservations, account.db.stageDao().listReservations(account.userId.toString()))
                assertTrue(
                    account.db
                        .stageDao()
                        .observeHistory(account.userId.toString())
                        .first()
                        .isEmpty(),
                )
                assertEquals(guide, account.db.weeklyRunGuideDao().get(account.userId.toString(), week))
                assertNull(account.db.weeklyRunGuideDao().get(account.userId.toString(), week.plusWeeks(1)))
                assertNull(account.db.stageRuleCursorDao().get(account.userId.toString()))
                assertTrue(account.outbox().isEmpty())
            }
        }

    @Test
    fun `기본 snapshot 없는 첫 측정도 프로필 입력만으로 준비한다`() =
        runTest {
            val profile = SampleRunGenerator.generate(SampleScenario.STAGE_WEEK_3X_FRESH, 32, clock, account.userId).profile
            account.db.userProfileDao().upsert(profile.toEntity(null, null))
            val input =
                request().copy(
                    kind = RunKind.ASSESSMENT,
                    startSnapshot = null,
                    selection = null,
                    checkIn = null,
                    goalSnapshot =
                        GoalSnapshot(
                            GoalSnapshotKind.ASSESSMENT,
                            null,
                            null,
                            null,
                            AssessmentConfiguration.COMFORTABLE,
                            5_400_000,
                        ),
                )
            val prepared = stages().prepareStart(input).getOrNull()!!
            assertEquals(profile.axis, prepared.axis)
            assertEquals(RunCalendar.belongingWeekOf(prepared.localDate), prepared.belongingWeek)
            assertNull(prepared.currentStageNumber)
            assertNotNull(runs().start(input.copy(startSnapshot = prepared)).getOrNull())
            assertNull(account.db.stageRuleCursorDao().get(account.userId.toString()))
        }

    @Test
    fun `체중 줄이기 프로필의 첫 측정 준비는 목표 없는 시간 축으로 시작한다`() =
        runTest {
            val sample = SampleRunGenerator.generate(SampleScenario.STAGE_WEEK_3X_FRESH, 32, clock, account.userId).profile
            val profile =
                sample.copy(
                    axis = Axis.WEIGHT,
                    goal = Goal(Axis.WEIGHT, targetWeightKg = 63.0, periodWeeks = 8),
                    targetDistanceMeters = null,
                    currentWeightKg = 70.0,
                )
            account.db.userProfileDao().upsert(profile.toEntity(null, null))
            val input =
                request().copy(
                    kind = RunKind.ASSESSMENT,
                    startSnapshot = null,
                    selection = null,
                    checkIn = null,
                    goalSnapshot =
                        GoalSnapshot(GoalSnapshotKind.ASSESSMENT, null, null, null, AssessmentConfiguration.COMFORTABLE, 5_400_000),
                )
            val prepared = stages().prepareStart(input).getOrNull()!!
            assertEquals(Axis.DURATION, prepared.axis)
            assertNull(prepared.targetDistanceMeters)
            assertEquals(70.0, prepared.weightKg, 0.0)
            assertNotNull(runs().start(input.copy(startSnapshot = prepared)).getOrNull())
        }

    @Test
    fun `측정 준비는 예약을 보존하고 다음 스테이지 준비에서 교체한다`() =
        runTest {
            val sample = seed()
            val reserved =
                sample.ladderReservations.single().copy(
                    id = ids.newId(),
                    boundary = ReservationBoundary.NEXT_STAGE_RUN,
                    choice = LadderChoice.DEFAULT,
                    selectedFirstGoal = sample.stageState!!.maintenanceGoal,
                    selectedAt = clock.now(),
                    status = LadderReservationStatus.RESERVED,
                    appliedLadderId = null,
                    startStageNumber = null,
                    appliedAt = null,
                    appliedWeek = null,
                )
            account.db.stageDao().upsertReservations(listOf(reserved.toEntity()))
            for (mode in listOf(RunMode.PHONE, RunMode.WATCH)) {
                val prepared = stages().prepareStart(request().copy(mode = mode, kind = RunKind.ASSESSMENT)).getOrNull()!!
                assertNull(prepared.ladderId)
            }
            assertEquals(
                reserved,
                account.db
                    .stageDao()
                    .getReservation(reserved.id.toString())!!
                    .toDomain(),
            )
            for (mode in listOf(RunMode.PHONE, RunMode.WATCH)) {
                val prepared = stages().prepareStart(request().copy(mode = mode)).getOrNull()!!
                assertNotEquals(sample.stageState!!.ladderId, prepared.ladderId)
            }
            assertTrue(stages().prepareStart(request().copy(kind = RunKind.ASSESSMENT, selection = null)) is DomainResult.Success)
            assertEquals(
                LadderReservationStatus.APPLIED,
                account.db
                    .stageDao()
                    .getReservation(reserved.id.toString())!!
                    .toDomain()
                    .status,
            )
            assertEquals(
                1,
                account.db
                    .stageDao()
                    .observeHistory(account.userId.toString())
                    .first()
                    .size,
            )
        }

    @Test
    fun `기록 축 도전의 저장 목표와 페이스는 다음 단계 계산값이다`() =
        runTest {
            val sample = seed()
            account.db.userProfileDao().upsert(
                sample.profile.copy(axis = Axis.RECORD, goal = null, targetDistanceMeters = 5_000.0).toEntity(null, null),
            )
            val ladder =
                calculator.create(
                    source = LadderSource.REASSESSMENT,
                    axis = Axis.RECORD,
                    targetDistanceMeters = 5_000.0,
                    firstGoal = Goal(Axis.RECORD, distanceMeters = 5_000.0, targetTimeMs = 1_920_000),
                    firstPace = sample.stageLadders.single().firstPaceRange,
                    firstStageNumber = 6,
                    basis =
                        LadderBasis(
                            account.userId,
                            ladderReservationId = ids.newId(),
                            basisMeasurementId = sample.stageState!!.assessmentId,
                        ),
                    clock = clock,
                    appliedProfileGoal = AppliedProfileGoal.from(Axis.RECORD, null, 5_000.0),
                )
            account.db.stageLadderDao().insert(ladder.toEntity())
            val current = calculator.stepAt(ladder, 6)!!
            account.db.stageDao().upsertStage(
                sample.stageState!!
                    .copy(
                        axis = Axis.RECORD,
                        ladderId = ladder.id,
                        firstStageNumber = 6,
                        firstStageGoal = current.maintenanceGoal,
                        currentStageNumber = 6,
                        maintenanceGoal = current.maintenanceGoal,
                        challengeGoal = current.challengeGoal,
                        targetPace = current.paceRange,
                    ).toEntity(),
            )
            val input = request(RunKind.CHALLENGE)
            val prepared = stages().prepareStart(input).getOrNull()!!
            val id = runs().start(input.copy(startSnapshot = prepared)).getOrNull()!!
            val stored = runs().observe(id).first()!!
            assertEquals(1_860_000L, stored.goalSnapshot.goal!!.targetTimeMs)
            assertEquals(5_000.0, stored.start.targetDistanceMeters!!, 0.0)
            assertEquals(calculator.stepAt(ladder, 7)!!.paceRange, stored.start.targetPace)
        }
}
