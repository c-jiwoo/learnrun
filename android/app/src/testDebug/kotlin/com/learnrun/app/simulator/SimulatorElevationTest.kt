package com.learnrun.app.simulator

import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.run.ElevationProfile
import com.learnrun.core.domain.report.elevation.ElevationRepository
import com.learnrun.core.domain.report.elevation.ElevationSample
import com.learnrun.core.fixtures.report.FakeElevationRepository
import com.learnrun.core.simulator.inputs.SwitchableTrackingInputs
import com.learnrun.core.simulator.inputs.SwitchingElevationRepository
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant

/**
 * T125: 시뮬레이터가 가상 입력을 설치한 동안은 서버 DEM을 조회하지 않는다(FR-038).
 * 결과 없음이면 009가 공급한 GPS·기압 고도(시나리오 코스 고도)로 경사 보정 페이스를 계산한다. 평소에는 실제 저장소를 그대로 부른다.
 */
class SimulatorElevationTest {
    private val samples = listOf(ElevationSample(0.0, 37.5, 127.0), ElevationSample(10.0, 37.5, 127.0001))

    // 실제 저장소 대신 부른 횟수를 세고 오르막 고도를 돌려준다.
    private class Counting : ElevationRepository {
        private val fake =
            FakeElevationRepository(
                behavior = FakeElevationRepository.Behavior.Slope(baseMeters = 30.0, grade = 0.05),
                fetchedAt = Instant.parse("2026-11-02T00:00:00Z"),
            )
        var calls = 0

        override suspend fun lookup(samples: List<ElevationSample>): DomainResult<ElevationProfile> {
            calls++
            return fake.lookup(samples)
        }
    }

    private val real = Counting()
    private val elevation = SwitchingElevationRepository(real)

    @AfterEach
    fun tearDown() = SwitchableTrackingInputs.clear()

    @Test
    fun `가상 입력을 설치한 동안은 DEM을 조회하지 않고 결과 없음이다`() =
        runBlocking {
            SwitchableTrackingInputs.install(emptySimulatedInputs())

            val result = elevation.lookup(samples)

            assertTrue((result as DomainResult.Failure).error is DomainError.Unavailable)
            assertEquals(0, real.calls)
        }

    @Test
    fun `설치 전과 해제 뒤에는 실제 저장소 결과를 그대로 돌려준다`() =
        runBlocking {
            val before = elevation.lookup(samples)
            SwitchableTrackingInputs.install(emptySimulatedInputs())
            SwitchableTrackingInputs.clear()
            val after = elevation.lookup(samples)

            assertEquals(real.lookup(samples), before)
            assertEquals(real.lookup(samples), after)
            assertEquals(4, real.calls)
        }
}
