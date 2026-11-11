package com.learnrun.core.data.assessment

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.learnrun.core.data.db.RunFixtures
import com.learnrun.core.data.engagement.room.XpAwardEntity
import com.learnrun.core.data.repository.ProfileRepositoryImpl
import com.learnrun.core.data.repository.StageRepositoryImpl
import com.learnrun.core.data.repository.TestAccount
import com.learnrun.core.data.stage.ClockTicker
import com.learnrun.core.data.stage.LegacyStageFixture
import com.learnrun.core.data.stage.seedJourneySample
import com.learnrun.core.data.stage.usecase.ObserveTodayRunPlan
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.domain.engagement.XpAwardSource
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.stage.DefaultJourneyRules
import com.learnrun.core.domain.stage.ProfileStageTarget
import com.learnrun.core.domain.stage.StageRuleEngineImpl
import com.learnrun.core.domain.stage.model.AppliedProfileGoal
import com.learnrun.core.domain.stage.model.LadderSource
import com.learnrun.core.domain.stage.model.StageReadiness
import com.learnrun.core.fixtures.SampleRunGenerator
import com.learnrun.core.fixtures.SampleScenario
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.LocalDate

/**
 * T131: 1.6.0 배포 전 `StageState`가 있던 계정(stage-1.x 사다리)은 다음 조회에서 마지막으로 적용한 유효 측정으로
 * 004 `JourneyRules.firstJourney`와 같은 첫 여정을 받는다(003 FR-023, 004 FR-043). 003이 보는 측정 이력·대기 상태와
 * 러닝 기록·XP는 그대로다. 여정 생성 자체(source·journeyIndex·이전 사다리)는 004 LegacyResetTest가 본다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LegacyStageRebuildTest {
    private lateinit var account: TestAccount
    private val clock = FixedClock(Instant.parse("2026-10-19T00:00:00Z"), RunFixtures.SEOUL)
    private val ids = SeededIdGenerator(131)
    private val outbox = OutboxWriter(ids)
    private val engine = StageRuleEngineImpl()

    @Before
    fun setUp() {
        account = TestAccount.open()
    }

    @After
    fun tearDown() = account.close()

    @Test
    fun `기존 계정은 마지막 적용 측정으로 첫 측정과 같은 첫 여정을 받고 기록·XP·측정 이력은 그대로다`() =
        runTest {
            val owner = account.userId.toString()
            val sample =
                LegacyStageFixture.legacySample(
                    SampleRunGenerator.generate(SampleScenario.STAGE_WEEK_3X_FRESH, 131, clock, account.userId),
                    clock,
                )
            account.seedJourneySample(sample)
            val run = sample.runs.first()
            account.db.xpAwardDao().upsert(
                XpAwardEntity(
                    id = "xp-legacy",
                    userId = owner,
                    runId = run.id.toString(),
                    runKind = RunKind.MAINTENANCE,
                    lines = "[]",
                    amount = 30,
                    belongingWeek = LocalDate.parse("2026-10-12"),
                    ruleVersion = "test",
                    earnedAt = Instant.parse("2026-10-13T00:00:00Z"),
                    source = XpAwardSource.CONFIRMED,
                    revision = null,
                    updatedAt = null,
                ),
            )
            val assessments =
                AssessmentRepositoryImpl(
                    account.databases,
                    outbox,
                    ids,
                    StageRepositoryImpl(account.databases, outbox, clock, engine, ids),
                    DefaultJourneyRules(),
                    profiles = ProfileRepositoryImpl(account.databases, outbox, clock, ids),
                )
            val historyBefore = assessments.observeHistory().first()
            val xpBefore =
                account.db
                    .xpAwardDao()
                    .observeTotal(owner)
                    .first()
            val runsBefore = sample.runs.map { account.db.runDao().getAggregate(it.id.toString()) }

            val plan = reader().invoke().first()

            // 마지막 적용 측정으로 첫 측정과 같은 규칙(× 0.9·버티기 조건)의 첫 여정이다.
            val measurement = sample.measurements.single { it.id == sample.stageState!!.assessmentId }
            val target =
                AppliedProfileGoal
                    .forJourney(
                        ProfileStageTarget.of(sample.profile)!!,
                    ).let { ProfileStageTarget(it.axis, it.goal, null) }
            val preview = DefaultJourneyRules().firstJourney(measurement, target)
            val ladder =
                account.db
                    .stageLadderDao()
                    .get(plan.ladderId.toString())!!
                    .toDomain()
            assertEquals(StageReadiness.READY, plan.readiness)
            assertEquals(1, plan.currentStageNumber)
            assertEquals(LadderSource.LEGACY_RESET, ladder.source)
            assertEquals(preview.kind, ladder.kind)
            assertEquals(preview.firstStageGoal, ladder.firstStageGoal)
            // 003 측정 이력·대기 상태와 러닝 기록·XP는 그대로다. 새 측정을 요구하지 않는다.
            assertEquals(historyBefore, assessments.observeHistory().first())
            assertNull(assessments.observePending().first())
            assertEquals(
                xpBefore,
                account.db
                    .xpAwardDao()
                    .observeTotal(owner)
                    .first(),
            )
            assertEquals(runsBefore, sample.runs.map { account.db.runDao().getAggregate(it.id.toString()) })
        }

    private fun reader() =
        ObserveTodayRunPlan(
            account.databases,
            clock,
            engine,
            outbox,
            ClockTicker(ApplicationProvider.getApplicationContext<Context>(), clock) { awaitCancellation() },
        )
}
