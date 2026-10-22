package com.learnrun.core.domain.report.calorie

import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.StartWeight
import com.learnrun.core.domain.model.run.WeightSource
import com.learnrun.core.domain.port.CalorieEstimator
import com.learnrun.core.fixtures.SampleRunGenerator
import com.learnrun.core.fixtures.SampleScenario
import com.learnrun.core.fixtures.fake.FixedClock
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

// T021: MET 칼로리(research 8절, FR-010).
class MetCalorieEstimatorTest {
    private val now = Instant.parse("2026-10-21T23:00:00Z")
    private val clock = FixedClock(now, ZoneId.of("Asia/Seoul"))
    private val estimator = MetCalorieEstimator(clock)
    private val runId = Id(UUID(0, 21))
    private val profileWeight = StartWeight(runId, 70.0, WeightSource.PROFILE)

    /** km/h → 초/km */
    private fun pace(kmh: Double) = 3_600.0 / kmh

    @Test
    fun `001 CalorieEstimator 구현체이고 버전은 met-1_0_0이다`() {
        val port: CalorieEstimator = estimator
        assertEquals("met-1.0.0", MetCalorieEstimator.MET_VERSION)
        assertTrue(port.estimate(profileWeight, 60_000, 360.0, MetCalorieEstimator.MET_VERSION) != null)
    }

    @Test
    fun `NO_WEIGHT 5km 30분은 MET 9_991, 65kg, 324_7kcal, 기본 체중 출처다`() {
        val bundle =
            SampleRunGenerator.generate(
                scenario = SampleScenario.NO_WEIGHT,
                seed = 42,
                clock = clock,
                owner = Id(UUID.fromString("6f1c2a3b-4d5e-4f60-8a7b-9c0d1e2f3a4b")),
            )
        val run = bundle.runs.single { it.kind == RunKind.MAINTENANCE }
        val movingMs = 30 * 60_000L
        val pace = movingMs / 5_000.0

        val estimate = estimator.estimate(run.start.startWeight, movingMs, pace, "met-1.0.0")!!

        assertEquals(9.991, estimator.metFor(10.0), 0.001)
        assertEquals(run.id, estimate.runId)
        assertEquals(65.0, estimate.weightKg)
        assertEquals(WeightSource.DEFAULT, estimate.weightSource)
        assertEquals(324.7, estimate.caloriesKcal, 0.1)
        assertEquals(movingMs, estimate.movingMs)
        assertEquals(360.0, estimate.paceSecPerKm)
        assertEquals("met-1.0.0", estimate.metVersion)
        assertEquals(now, estimate.calculatedAt)
    }

    @Test
    fun `2011 표 값 사이를 선형 보간하고 양 끝은 고정한다`() {
        // 표 값 그대로
        assertEquals(8.3, estimator.metFor(8.0), 1e-9)
        assertEquals(9.8, estimator.metFor(9.7), 1e-9)
        assertEquals(11.0, estimator.metFor(11.3), 1e-9)
        assertEquals(14.5, estimator.metFor(16.1), 1e-9)
        assertEquals(3.5, estimator.metFor(4.8), 1e-9)
        // 사이: 12.1km/h 11.5와 12.9km/h 11.8의 가운데
        assertEquals(11.65, estimator.metFor(12.5), 1e-9)
        // 걷기 4.0km/h 3.0과 4.8km/h 3.5의 가운데
        assertEquals(3.25, estimator.metFor(4.4), 1e-9)
        // 양 끝 고정
        assertEquals(2.8, estimator.metFor(1.0), 1e-9)
        assertEquals(23.0, estimator.metFor(30.0), 1e-9)
    }

    @Test
    fun `6_4km_h 미만은 걷기 표, 이상은 달리기 표다`() {
        // 걷기 5.6km/h 4.3 → 6.4km/h 5.0
        assertEquals(4.3 + 0.7 * (6.39 - 5.6) / 0.8, estimator.metFor(6.39), 1e-9)
        assertEquals(6.0, estimator.metFor(6.4), 1e-9)
        assertEquals(6.0 + 2.3 * (7.2 - 6.4) / 1.6, estimator.metFor(7.2), 1e-9)
    }

    @Test
    fun `kcal은 MET × 시작 당시 체중 × 이동 시간(h)이다`() {
        val estimate = estimator.estimate(profileWeight, 45 * 60_000L, pace(8.0), "met-1.0.0")!!

        assertEquals(8.3 * 70.0 * 0.75, estimate.caloriesKcal, 1e-9)
        assertEquals(70.0, estimate.weightKg)
        assertEquals(WeightSource.PROFILE, estimate.weightSource)
    }

    @Test
    fun `이동 시간이 0이면 null이다`() {
        assertNull(estimator.estimate(profileWeight, 0, 360.0, "met-1.0.0"))
    }

    @Test
    fun `페이스가 없거나 모르는 MET 버전이면 null이다`() {
        assertNull(estimator.estimate(profileWeight, 60_000, null, "met-1.0.0"))
        assertNull(estimator.estimate(profileWeight, 60_000, 0.0, "met-1.0.0"))
        assertNull(estimator.estimate(profileWeight, 60_000, 360.0, "met-9.9.9"))
    }

    @Test
    fun `체중이 없으면 기본 체중과 DEFAULT 출처를 쓴다`() {
        val custom = MetCalorieEstimator(clock, MetCalorieRules(defaultWeightKg = 60.0))

        val estimate = custom.estimate(StartWeight(runId, 0.0, WeightSource.PROFILE), 3_600_000, pace(8.0), "met-1.0.0")!!

        assertEquals(60.0, estimate.weightKg)
        assertEquals(WeightSource.DEFAULT, estimate.weightSource)
        assertEquals(8.3 * 60.0, estimate.caloriesKcal, 1e-9)
    }
}
