package com.learnrun.core.domain.assessment

import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.stage.MeasurementResult
import com.learnrun.core.fixtures.assessment.AssessmentFixtures
import com.learnrun.core.fixtures.assessment.FakeLadderRules
import com.learnrun.core.fixtures.assessment.RecommendSample
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertAll
import org.junit.jupiter.api.assertThrows
import java.time.Instant
import java.util.UUID

/**
 * T032: 1단계 추천 golden 테스트(FR-012~014, research R8, SC-002). 증가분·범위는 [FakeLadderRules](004 초안 값)를 쓴다.
 * core:domain 테스트는 core:fixtures를 쓰지 않아 이 테스트는 core:fixtures 테스트에 둔다.
 */
class LadderRecommenderTest {
    private val rules = FakeLadderRules()
    private val owner = Id(UUID.fromString("aaaaaaaa-aaaa-4aaa-8aaa-000000000032"))

    private fun measurement(sample: RecommendSample): MeasurementResult =
        AssessmentFixtures.measurement(
            sample = sample,
            owner = owner,
            id = Id(UUID.fromString("aaaaaaaa-aaaa-4aaa-8aaa-000000000033")),
            runId = Id(UUID.fromString("aaaaaaaa-aaaa-4aaa-8aaa-000000000034")),
            measuredAt = Instant.parse("2026-10-13T00:00:00Z"),
        )

    private fun recommend(sample: RecommendSample) =
        LadderRecommender.recommend(measurement(sample), sample.axis, sample.goal, sample.targetDistanceMeters, rules)

    @Test
    fun `US2 표본의 1단계 목표·이유·페이스 범위가 기대값과 같다`() {
        assertAll(AssessmentFixtures.US2.map { sample -> { assertEquals(sample.expected, recommend(sample), sample.name) } })
    }

    @Test
    fun `같은 입력이면 항상 같은 추천이다`() {
        AssessmentFixtures.US2.forEach { assertEquals(recommend(it), recommend(it), it.name) }
    }

    @Test
    fun `체중 목표는 측정할 수 있어도 달리기 사다리를 추천하지 않는다`() {
        val sample = AssessmentFixtures.RECOMMEND_DISTANCE_300M_EX5
        assertThrows<IllegalArgumentException> {
            LadderRecommender.recommend(
                measurement(sample),
                Axis.WEIGHT,
                Goal(Axis.WEIGHT, targetWeightKg = 63.0),
                null,
                rules,
            )
        }
    }

    @Test
    fun `체감 강도 4와 5만 한 칸 쉽게 잡는다`() {
        val base = AssessmentFixtures.RECOMMEND_DURATION_20MIN_EX3
        val byExertion = (1..5).associateWith { recommend(base.copy(perceivedExertion = it)) }

        (1..3).forEach { assertFalse(byExertion.getValue(it).easedByExertion, "체감 $it") }
        (4..5).forEach { assertTrue(byExertion.getValue(it).easedByExertion, "체감 $it") }
        assertEquals(Goal(Axis.DURATION, durationMs = 14 * MIN), byExertion.getValue(5).firstGoal)
    }

    @Test
    fun `조금 쉽게는 체감 강도까지 반영한 추천에서 한 칸 더 쉽게 잡는다`() {
        val eased = recommend(AssessmentFixtures.RECOMMEND_DURATION_20MIN_EX4)

        assertEquals(Goal(Axis.DURATION, durationMs = 14 * MIN), eased.firstGoal)
        assertEquals(Goal(Axis.DURATION, durationMs = 12 * MIN), eased.easierGoal)
        assertEquals(eased.easierGoal, LadderRecommender.easier(eased.firstGoal, Axis.DURATION, null, rules))
    }

    @Test
    fun `시간은 분 단위로 내리고 범위 안으로 맞춘다`() {
        val base = AssessmentFixtures.RECOMMEND_DURATION_20MIN_EX3
        // 20분 30초 × 0.8 = 16분 24초 → 16분
        assertEquals(Goal(Axis.DURATION, durationMs = 16 * MIN), recommend(base.copy(sustainedMs = 20 * MIN + 30_000)).firstGoal)
        // 50초 × 0.8 = 40초 → 최저 1분
        assertEquals(Goal(Axis.DURATION, durationMs = MIN), recommend(base.copy(sustainedMs = 50_000)).firstGoal)
        // 160분 × 0.8 = 128분 → 최고 120분
        assertEquals(Goal(Axis.DURATION, durationMs = 120 * MIN), recommend(base.copy(sustainedMs = 160 * MIN)).firstGoal)
    }

    @Test
    fun `거리는 10m 단위로 내리고 기록은 초 단위로 올린다`() {
        val distance = AssessmentFixtures.RECOMMEND_DISTANCE_300M_EX5.copy(distanceMeters = 2_457.0, perceivedExertion = 3)
        assertEquals(Goal(Axis.DISTANCE, distanceMeters = 1_960.0), recommend(distance).firstGoal)

        // 6:01/km × 5km = 30:05 → × 1.05 = 31:35.25 → 31:36
        val record = AssessmentFixtures.RECOMMEND_RECORD_3KM_EX2.copy(paceSecPerKm = 361.0, estimatedTargetTimeMs = 1_805_000)
        assertEquals(31 * MIN + 36_000, recommend(record).firstGoal.targetTimeMs)
    }

    @Test
    fun `기록 줄이기 목표 기록은 쉽게 잡을수록 늘어난다`() {
        val sample = AssessmentFixtures.RECOMMEND_RECORD_3KM_EX2
        val eased = recommend(sample.copy(perceivedExertion = 4))

        assertEquals(32 * MIN + 30_000, eased.firstGoal.targetTimeMs)
        assertEquals(33 * MIN + 30_000, eased.easierGoal.targetTimeMs)
        assertEquals(5_000.0, eased.firstGoal.distanceMeters)
    }

    @Test
    fun `목표 페이스 범위는 편한 페이스 ±15초다`() {
        assertEquals(PaceRange(405.0, 435.0), recommend(AssessmentFixtures.RECOMMEND_DURATION_20MIN_EX3).pace)
    }

    @Test
    fun `이유 문구는 코치 규칙의 해요체를 지킨다`() {
        AssessmentFixtures.US2.forEach { sample ->
            val reason = recommend(sample).reason
            reason.split(". ").forEach { assertTrue(it.endsWith("요"), "${sample.name}: $it") }
        }
    }

    private companion object {
        const val MIN = 60_000L
    }
}
