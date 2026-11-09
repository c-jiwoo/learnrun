package com.learnrun.feature.report

import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.run.JudgementStatus
import com.learnrun.core.domain.model.run.LevelGuidance
import com.learnrun.core.domain.model.run.LevelGuidanceKind
import com.learnrun.core.domain.model.run.Recommendation
import com.learnrun.core.domain.model.run.RecommendationKind
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.report.LevelBasis
import com.learnrun.core.domain.report.LevelBasisKind
import com.learnrun.core.domain.report.ReportDetail
import com.learnrun.core.domain.report.ReportDetailRepository
import com.learnrun.core.domain.report.ReportRuleSet
import com.learnrun.core.domain.report.ReportRules
import com.learnrun.core.domain.report.ResultLevelGuideSource
import com.learnrun.core.domain.stage.ResultLevelBasis
import com.learnrun.core.domain.stage.ResultLevelGuide
import com.learnrun.core.domain.stage.ResultLevelKind
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.InMemoryRunRepository
import com.learnrun.core.fixtures.fake.RunRepositoryReportUpdateWriter
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import com.learnrun.core.fixtures.report.ReportStarts
import com.learnrun.feature.report.ResultFixtures.record
import com.learnrun.feature.report.ResultFixtures.report
import com.learnrun.feature.report.usecase.ReportLevelGuidanceUpdater
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.ZoneId

// T128: 수준 안내와 근거(levelBasis)는 report 추천이 바뀔 때만 한 트랜잭션으로 같이 바꾼다.
class LevelGuidanceUpdaterTest {
    private val clock = FixedClock(Instant.parse("2026-10-20T06:40:00Z"), ZoneId.of("Asia/Seoul"))
    private val runs = InMemoryRunRepository(ReportStarts.LADDER_ID, clock, SeededIdGenerator(1))
    private val details = FakeDetails()
    private var guide: ResultLevelGuide? = guide(7, ResultLevelBasis(distanceMeters = 4700.0))

    // 004 안내를 계산하지 못한 경우(DB 실패, 판정 PENDING 등).
    private var guideFailure: DomainError? = null

    private val updater =
        ReportLevelGuidanceUpdater(
            RunRepositoryReportUpdateWriter(runs),
            details,
            ReportRules.from(ReportRuleSet.Default),
            ResultLevelGuideSource { _, _ -> guideFailure?.let { DomainResult.Failure(it) } ?: DomainResult.Success(guide) },
        )

    private val oldBasis = LevelBasis(LevelBasisKind.TARGET_DISTANCE_TIME, 4500.0)

    private fun guide(
        stage: Int,
        basis: ResultLevelBasis?,
    ) = ResultLevelGuide(ResultLevelKind.CAN_CLEAR_HIGHER, stage, basis)

    private fun challenge(
        perceivedExertion: Int? = null,
        guidance: LevelGuidance? = null,
        recommendation: RecommendationKind = RecommendationKind.CHALLENGE,
    ): RunRecord {
        val base =
            record(
                kind = RunKind.CHALLENGE,
                axis = Axis.RECORD,
                report = report(ratio = 0.97, recommendation = recommendation, perceivedExertion = perceivedExertion),
                judgement = JudgementStatus.PASSED,
            )
        val report = base.report!!
        return base.copy(report = report.copy(recommendation = report.recommendation!!.copy(levelGuidance = guidance)))
    }

    private suspend fun stored(): RunRecord = runs.observe(ResultFixtures.RUN_ID).first()!!

    @Test
    fun `안내가 생기면 report와 근거를 같이 쓴다`() =
        runTest {
            runs.restore(challenge())

            assertEquals(DomainResult.Success(Unit), updater.update(ResultFixtures.RUN_ID))

            assertEquals(
                7,
                stored()
                    .report!!
                    .recommendation!!
                    .levelGuidance!!
                    .stageNumber,
            )
            assertEquals(LevelBasis(LevelBasisKind.TARGET_DISTANCE_TIME, 4700.0), details.row.value!!.levelBasis)
        }

    @Test
    fun `억제로 안내가 사라지면 근거도 비운다`() =
        runTest {
            runs.restore(challenge(perceivedExertion = 5, guidance = LevelGuidance(LevelGuidanceKind.CAN_CLEAR_HIGHER, 7)))
            details.row.value = details.row.value!!.copy(levelBasis = oldBasis)

            updater.update(ResultFixtures.RUN_ID)

            assertNull(stored().report!!.recommendation!!.levelGuidance)
            assertNull(details.row.value!!.levelBasis)
        }

    @Test
    fun `추천이 바뀌지 않으면 근거도 건드리지 않는다`() =
        runTest {
            // 측정(NONE) 추천은 다시 계산하지 않는다.
            runs.restore(challenge(recommendation = RecommendationKind.NONE))
            details.row.value = details.row.value!!.copy(levelBasis = oldBasis)
            val before = stored().report

            updater.update(ResultFixtures.RUN_ID)

            assertEquals(before, stored().report)
            assertEquals(oldBasis, details.row.value!!.levelBasis)
            assertEquals(0, details.saves)
        }

    @Test
    fun `안내는 있는데 근거를 만들 수 없으면 저장된 근거를 둔다`() =
        runTest {
            runs.restore(challenge(guidance = LevelGuidance(LevelGuidanceKind.CAN_CLEAR_HIGHER, 6)))
            details.row.value = details.row.value!!.copy(levelBasis = oldBasis)
            guide = guide(7, null)

            updater.update(ResultFixtures.RUN_ID)

            assertEquals(
                7,
                stored()
                    .report!!
                    .recommendation!!
                    .levelGuidance!!
                    .stageNumber,
            )
            assertEquals(oldBasis, details.row.value!!.levelBasis)
        }

    @Test
    fun `안내를 계산하지 못하면 저장된 안내와 근거를 지우지 않는다`() =
        runTest {
            runs.restore(challenge(perceivedExertion = 3, guidance = LevelGuidance(LevelGuidanceKind.CAN_CLEAR_HIGHER, 7)))
            details.row.value = details.row.value!!.copy(levelBasis = oldBasis)
            guideFailure = DomainError.Unavailable()

            assertEquals(DomainResult.Success(Unit), updater.update(ResultFixtures.RUN_ID))

            assertEquals(
                7,
                stored()
                    .report!!
                    .recommendation!!
                    .levelGuidance!!
                    .stageNumber,
            )
            assertEquals(oldBasis, details.row.value!!.levelBasis)
        }

    @Test
    fun `안내를 계산하지 못해도 억제 조건은 반영한다`() =
        runTest {
            runs.restore(challenge(perceivedExertion = 5, guidance = LevelGuidance(LevelGuidanceKind.CAN_CLEAR_HIGHER, 7)))
            details.row.value = details.row.value!!.copy(levelBasis = oldBasis)
            guideFailure = DomainError.Unavailable()

            updater.update(ResultFixtures.RUN_ID)

            assertNull(stored().report!!.recommendation!!.levelGuidance)
            assertNull(details.row.value!!.levelBasis)
        }

    @Test
    fun `판정 뒤 보충은 안내를 계산하지 못하면 아무것도 쓰지 않는다`() =
        runTest {
            runs.restore(challenge())
            guideFailure = DomainError.Unavailable()
            val before = stored().report

            updater.fillMissing(ResultFixtures.RUN_ID)

            assertEquals(before, stored().report)
            assertEquals(0, details.saves)
        }

    @Test
    fun `근거 저장이 실패하면 report도 쓰지 않는다`() =
        runTest {
            runs.restore(challenge())
            details.failure = DomainError.Unavailable()

            val result = updater.update(ResultFixtures.RUN_ID)

            assertInstanceOf(DomainResult.Failure::class.java, result)
            assertNull(stored().report!!.recommendation!!.levelGuidance)
        }

    @Test
    fun `추천을 확정했거나 보조값 행이 없으면 바꾸지 않는다`() =
        runTest {
            runs.restore(challenge())
            details.row.value = details.row.value!!.copy(recommendationClosedAt = clock.now())
            updater.update(ResultFixtures.RUN_ID)
            assertNull(stored().report!!.recommendation!!.levelGuidance)

            details.row.value = null
            updater.update(ResultFixtures.RUN_ID)
            assertNull(stored().report!!.recommendation!!.levelGuidance)
        }

    private class FakeDetails : ReportDetailRepository {
        var failure: DomainError? = null
        var saves = 0
        val row =
            MutableStateFlow<ReportDetail?>(
                ReportDetail(
                    runId = ResultFixtures.RUN_ID,
                    judgementSkippedReason = null,
                    inRangeMs = 1_746_000,
                    judgedMs = 1_800_000,
                    fastOutMs = 0,
                    slowOutMs = 54_000,
                    durationGoalAchieved = null,
                    finalizedAt = ResultFixtures.STARTED_AT,
                    recommendationClosedAt = null,
                ),
            )

        override fun observe(runId: RunId): Flow<ReportDetail?> = row

        override suspend fun get(runId: RunId): DomainResult<ReportDetail?> = DomainResult.Success(row.value)

        override suspend fun save(detail: ReportDetail): DomainResult<Unit> {
            failure?.let { return DomainResult.Failure(it) }
            saves++
            row.value = detail
            return DomainResult.Success(Unit)
        }

        override suspend fun closeRecommendation(
            runId: RunId,
            closedAt: Instant,
        ): DomainResult<Unit> = DomainResult.Success(Unit)
    }
}
