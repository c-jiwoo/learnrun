package com.learnrun.core.domain.assessment

import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.stage.ContinuousSegment
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.model.stage.MeasurementResult
import com.learnrun.core.fixtures.assessment.AssessmentFixtures
import com.learnrun.core.fixtures.assessment.RecommendSample
import com.learnrun.core.fixtures.stage.FakeJourneyRules
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.time.Instant
import java.util.UUID

/**
 * T092: 첫 여정 추천은 004 [com.learnrun.core.domain.stage.JourneyRules.firstJourney] 결과를 그대로 옮기고 이유 한 줄만 붙인다
 * (FR-011~013, research R8, SC-002). VDOT·0.9·내림·올림 수치는 004 JourneyRulesTest가 맡고 여기서는 [FakeJourneyRules]를 쓴다.
 * core:domain 테스트는 core:fixtures를 쓰지 않아 이 테스트는 core:fixtures 테스트에 둔다.
 */
class LadderRecommenderTest {
    private val owner = Id(UUID.fromString("aaaaaaaa-aaaa-4aaa-8aaa-000000000032"))

    private fun measurement(
        sample: RecommendSample,
        perceivedExertion: Int = sample.perceivedExertion,
    ): MeasurementResult =
        AssessmentFixtures
            .measurement(
                sample = sample,
                owner = owner,
                id = Id(UUID.fromString("aaaaaaaa-aaaa-4aaa-8aaa-000000000033")),
                runId = Id(UUID.fromString("aaaaaaaa-aaaa-4aaa-8aaa-000000000034")),
                measuredAt = Instant.parse("2026-10-13T00:00:00Z"),
            ).copy(perceivedExertion = perceivedExertion)

    private fun recommend(
        sample: RecommendSample,
        rules: FakeJourneyRules = FakeJourneyRules(),
    ) = LadderRecommender.recommend(measurement(sample), sample.computation, sample.target, rules)

    @Test
    fun `004 미리보기의 여정 종류·고정값·1단계·페이스·중간 목표를 그대로 옮긴다`() {
        val options =
            listOf(
                Goal(Axis.DURATION, durationMs = 1_800_000, distanceMeters = 4_500.0),
                Goal(Axis.DURATION, durationMs = 1_800_000, distanceMeters = 5_000.0),
            )
        val rules = FakeJourneyRules()
        val preview =
            rules.defaultPreview(AssessmentFixtures.JOURNEY_EXTEND_30MIN.target).copy(
                intermediateOptions = options,
                defaultIntermediate = options.last(),
                firstPaceRange = PaceRange(438.0, 468.0),
            )
        rules.preview = preview

        val result = recommend(AssessmentFixtures.JOURNEY_EXTEND_30MIN, rules)

        assertEquals(JourneyKind.EXTEND, result.kind)
        assertEquals(preview.fixedGoal, result.fixedValue)
        assertEquals(preview.finalTarget, result.finalTarget)
        assertEquals(preview.firstStageGoal, result.firstGoal)
        assertEquals(PaceRange(438.0, 468.0), result.pace)
        assertEquals(options, result.intermediateOptions)
        assertEquals(options.last(), result.defaultIntermediate)
    }

    @Test
    fun `늘리기·줄이기 이유는 측정 거리·시간과 1단계 목표로 만든다`() {
        val extend = recommend(AssessmentFixtures.JOURNEY_EXTEND_30MIN)
        val reduce = recommend(AssessmentFixtures.JOURNEY_REDUCE_10KM)

        // FakeJourneyRules 기본값: 시간 고정은 30분 동안 3km, 거리 고정은 10km 30분.
        assertEquals("3km를 20분에 달렸으니 30분 동안 3km부터 시작해요", extend.reason)
        assertEquals("4km를 26분에 달렸으니 10km 30분부터 시작해요", reduce.reason)
    }

    @Test
    fun `버티기 이유는 쉬지 않고 달린 값으로 만들고 처음 달려요는 가장 긴 연속 달리기를 쓴다`() {
        val rules = FakeJourneyRules()
        val hold =
            rules.defaultPreview(AssessmentFixtures.JOURNEY_HOLD_WALK_RUN.target).copy(
                kind = JourneyKind.HOLD,
                firstStageGoal = Goal(Axis.DURATION, durationMs = 162_000),
            )
        rules.preview = hold

        val walkRun = recommend(AssessmentFixtures.JOURNEY_HOLD_WALK_RUN, rules)
        val slow = recommend(AssessmentFixtures.JOURNEY_HOLD_SLOW, rules)

        assertEquals("3분을 쉬지 않고 달렸으니 2분 42초부터 늘려 가요", walkRun.reason)
        assertEquals("10분을 쉬지 않고 달렸으니 2분 42초부터 늘려 가요", slow.reason)
        assertEquals(ContinuousSegment(180_000, 450.0), rules.firstJourneyCalls[0].longestContinuous)
        assertNull(rules.firstJourneyCalls[1].longestContinuous)
    }

    @Test
    fun `같은 입력이면 같은 추천이다`() {
        AssessmentFixtures.US2.forEach { sample ->
            assertEquals(recommend(sample), recommend(sample), sample.name)
        }
    }

    @Test
    fun `체감 강도 1과 5는 같은 추천이다`() {
        val sample = AssessmentFixtures.JOURNEY_EXTEND_30MIN
        val rules = FakeJourneyRules()

        val easy = LadderRecommender.recommend(measurement(sample, perceivedExertion = 1), sample.computation, sample.target, rules)
        val hard = LadderRecommender.recommend(measurement(sample, perceivedExertion = 5), sample.computation, sample.target, rules)

        assertEquals(easy, hard)
    }

    @Test
    fun `무효 측정으로는 추천하지 않는다`() {
        val sample = AssessmentFixtures.JOURNEY_EXTEND_30MIN

        assertThrows<IllegalArgumentException> {
            LadderRecommender.recommend(
                measurement(sample).copy(valid = false, perceivedExertion = null, invalidReason = "SHORT_DISTANCE"),
                sample.computation,
                sample.target,
                FakeJourneyRules(),
            )
        }
    }
}
