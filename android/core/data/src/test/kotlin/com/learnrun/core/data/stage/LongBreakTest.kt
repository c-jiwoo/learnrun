package com.learnrun.core.data.stage

import android.content.Context
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import com.learnrun.core.data.db.RunFixtures
import com.learnrun.core.data.db.mapper.toAggregate
import com.learnrun.core.data.db.mapper.toEntity
import com.learnrun.core.data.onboarding.toEntity
import com.learnrun.core.data.repository.TestAccount
import com.learnrun.core.data.stage.room.toEntity
import com.learnrun.core.data.stage.usecase.ObserveTodayRunPlan
import com.learnrun.core.data.stage.usecase.isLongBreak
import com.learnrun.core.data.stage.usecase.lastCompletedRunEnd
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.run.Judgement
import com.learnrun.core.domain.model.run.JudgementStatus
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.stage.AssessmentConfiguration
import com.learnrun.core.domain.model.stage.MeasurementEndReason
import com.learnrun.core.domain.model.stage.MeasurementResult
import com.learnrun.core.domain.model.stage.MeasurementType
import com.learnrun.core.domain.stage.LadderCalculator
import com.learnrun.core.domain.stage.StageRuleEngineImpl
import com.learnrun.core.domain.stage.model.ChallengeAvailability
import com.learnrun.core.fixtures.SampleRunGenerator
import com.learnrun.core.fixtures.SampleScenario
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Duration
import java.time.Instant
import java.util.UUID

/** T154: 긴 휴식의 "마지막 러닝"(FR-040, research §10). 완료한 러닝과 유효 측정 중 가장 늦은 `tracking.endedAt`이다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LongBreakTest {
    private lateinit var account: TestAccount
    private val now = Instant.parse("2026-10-19T00:00:00Z")
    private val owner get() = account.userId.toString()

    @Before
    fun setUp() {
        account = TestAccount.open()
    }

    @After
    fun tearDown() = account.close()

    @Test
    fun `완료한 기록 도전과 기록 유지 중 가장 늦게 끝난 러닝이 기준이고 중단한 러닝은 뺀다`() =
        runTest {
            val maintenance = now.minus(Duration.ofDays(20))
            val challenge = now.minus(Duration.ofDays(18))
            run(1, RunKind.MAINTENANCE, maintenance, completed = true)
            run(2, RunKind.CHALLENGE, challenge, completed = true)
            run(3, RunKind.MAINTENANCE, now.minus(Duration.ofDays(2)), completed = false)
            run(4, RunKind.CHALLENGE, now.minus(Duration.ofDays(1)), completed = false)

            assertEquals(challenge, account.db.lastCompletedRunEnd(owner))
            assertTrue(isLongBreak(account.db.lastCompletedRunEnd(owner), now))
        }

    @Test
    fun `완료 값이 없는 기록과 진행 중인 기록은 마지막 러닝이 아니다`() =
        runTest {
            val completed = now.minus(Duration.ofDays(30))
            run(1, RunKind.MAINTENANCE, completed, completed = true)
            run(2, RunKind.MAINTENANCE, now.minus(Duration.ofDays(3)), completed = null)
            run(3, RunKind.CHALLENGE, now.minus(Duration.ofDays(1)), completed = null, ended = false)

            assertEquals(completed, account.db.lastCompletedRunEnd(owner))
        }

    @Test
    fun `유효 측정과 재측정은 포함하고 무효 측정과 결과가 없는 측정은 뺀다`() =
        runTest {
            val maintenance = now.minus(Duration.ofDays(25))
            val reassessment = now.minus(Duration.ofDays(16))
            run(1, RunKind.MAINTENANCE, maintenance, completed = true)
            assessment(2, now.minus(Duration.ofDays(20)), valid = true, type = MeasurementType.FIRST)
            assessment(3, reassessment, valid = true, type = MeasurementType.REASSESSMENT)
            assessment(4, now.minus(Duration.ofDays(5)), valid = false, type = MeasurementType.REASSESSMENT)
            run(5, RunKind.ASSESSMENT, now.minus(Duration.ofDays(4)), completed = null)

            assertEquals(reassessment, account.db.lastCompletedRunEnd(owner))
        }

    @Test
    fun `완료한 러닝이 측정 하나뿐이면 그 측정이 기준이다`() =
        runTest {
            val measured = now.minus(Duration.ofDays(15))
            assessment(1, measured, valid = true, type = MeasurementType.FIRST)

            assertEquals(measured, account.db.lastCompletedRunEnd(owner))
            assertTrue(isLongBreak(measured, now))
        }

    @Test
    fun `완료한 러닝이 없으면 긴 휴식으로 보지 않는다`() =
        runTest {
            run(1, RunKind.MAINTENANCE, now.minus(Duration.ofDays(40)), completed = false)

            assertNull(account.db.lastCompletedRunEnd(owner))
            assertFalse(isLongBreak(null, now))
        }

    @Test
    fun `다른 사용자의 러닝은 기준에 넣지 않는다`() =
        runTest {
            val mine = now.minus(Duration.ofDays(20))
            run(1, RunKind.MAINTENANCE, mine, completed = true)
            run(2, RunKind.MAINTENANCE, now.minus(Duration.ofDays(1)), completed = true, userId = Id(UUID(0, 777)))

            assertEquals(mine, account.db.lastCompletedRunEnd(owner))
        }

    @Test
    fun `14일 정각은 긴 휴식이 아니고 넘으면 긴 휴식이다`() {
        val last = now.minus(Duration.ofDays(14))

        assertFalse(isLongBreak(last, now))
        assertFalse(isLongBreak(last.plusMillis(1), now))
        assertTrue(isLongBreak(last.minusMillis(1), now))
    }

    @Test
    fun `다음 목표 대기 화면은 중단한 러닝과 무효 측정 뒤에도 마지막 완료 러닝으로 긴 휴식을 판단한다`() =
        runTest {
            // STAGE_NEXT_GOAL_LONG_BREAK: 마지막 완료 러닝이 20일 전이고 그 뒤 중단한 러닝 하나는 기준에서 뺀다.
            val start = now.minus(Duration.ofDays(60))
            val clock = FixedClock(start, RunFixtures.SEOUL)
            val sample = SampleRunGenerator.generate(SampleScenario.STAGE_WEEK_3X_FRESH, 29, clock, account.userId).asJourneyAccount()
            account.db.withTransaction {
                account.db.userProfileDao().upsert(sample.profile.toEntity(null, null))
                account.db.stageDao().upsertMeasurements(sample.measurements.map { it.toEntity() })
                account.db.stageDao().upsertReservations(sample.ladderReservations.map { it.toEntity() })
                sample.runs.forEach { account.db.runDao().upsertAggregate(it.toAggregate()) }
                sample.stageLadders.forEach { account.db.stageLadderDao().insert(it.toEntity()) }
                account.db.journeyDao().upsertJourneys(sample.journeys.map { it.toEntity() })
                sample.weeklyRunGuides.forEach { account.db.weeklyRunGuideDao().merge(it.toEntity()) }
                val ladder = sample.stageLadders.single()
                val top = LadderCalculator().stepAt(ladder, ladder.maxStageNumber)!!
                account.db.stageDao().upsertStage(
                    sample.stageState!!
                        .copy(
                            currentStageNumber = top.stageNumber,
                            maintenanceGoal = top.maintenanceGoal,
                            challengeGoal = null,
                            targetPace = top.paceRange,
                        ).toEntity(),
                )
            }
            run(41, RunKind.CHALLENGE, now.minus(Duration.ofDays(20)), completed = true)
            run(42, RunKind.MAINTENANCE, now.minus(Duration.ofDays(2)), completed = false)
            assessment(43, now.minus(Duration.ofDays(1)), valid = false, type = MeasurementType.REASSESSMENT)
            clock.advance(Duration.between(start, now))
            val reader =
                ObserveTodayRunPlan(
                    account.databases,
                    clock,
                    StageRuleEngineImpl(),
                    OutboxWriter(SeededIdGenerator(29)),
                    ClockTicker(ApplicationProvider.getApplicationContext<Context>(), clock) { awaitCancellation() },
                )

            assertEquals(ChallengeAvailability.AwaitingNextGoal(longBreak = true), reader().first().challenge)

            assessment(44, now.minus(Duration.ofHours(1)), valid = true, type = MeasurementType.REASSESSMENT)
            assertEquals(ChallengeAvailability.AwaitingNextGoal(longBreak = false), reader().first().challenge)
        }

    private suspend fun run(
        index: Int,
        kind: RunKind,
        endedAt: Instant,
        completed: Boolean?,
        ended: Boolean = true,
        userId: Id = account.userId,
    ) {
        val id = RunFixtures.runId(index)
        val base =
            if (kind == RunKind.ASSESSMENT) {
                RunFixtures.freshAssessmentRun(id, endedAt.minus(Duration.ofMinutes(30)))
            } else {
                RunFixtures.fullRun(id).copy(kind = kind, startedAt = endedAt.minus(Duration.ofMinutes(30)))
            }
        val run =
            base.copy(
                userId = userId,
                tracking = base.tracking.copy(endedAt = endedAt.takeIf { ended }, completed = completed),
                judgement =
                    if (ended) {
                        Judgement(JudgementStatus.NOT_APPLICABLE, endedAt, false, completed == true)
                    } else {
                        Judgement.initial()
                    },
            )
        account.db.runDao().upsertRun(run.toAggregate().run)
    }

    private suspend fun assessment(
        index: Int,
        endedAt: Instant,
        valid: Boolean,
        type: MeasurementType,
    ) {
        run(index, RunKind.ASSESSMENT, endedAt, completed = null)
        account.db.stageDao().upsertMeasurements(
            listOf(
                MeasurementResult(
                    id = Id(UUID(1, index.toLong())),
                    userId = account.userId,
                    runId = RunFixtures.runId(index),
                    type = type,
                    configuration = AssessmentConfiguration.COMFORTABLE,
                    sustainedMs = 1_500_000,
                    distanceMeters = 3_000.0,
                    comfortablePaceSecPerKm = 400.0,
                    endReason = MeasurementEndReason.USER,
                    perceivedExertion = 3,
                    valid = valid,
                    invalidReason = if (valid) null else "TOO_SHORT",
                    measuredAt = endedAt,
                    axis = Axis.DURATION,
                    goal = null,
                    estimatedTargetTimeMs = null,
                ).toEntity(),
            ),
        )
    }
}
