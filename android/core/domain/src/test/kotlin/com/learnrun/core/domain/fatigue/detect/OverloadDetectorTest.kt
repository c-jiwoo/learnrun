package com.learnrun.core.domain.fatigue.detect

import com.learnrun.core.domain.fatigue.FatigueEngine
import com.learnrun.core.domain.model.run.FatigueSignalKind
import com.learnrun.core.domain.model.run.HeartRateSource
import com.learnrun.core.fixtures.fatigue.FatigueScenario
import com.learnrun.core.fixtures.fatigue.FatigueScenarios
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class OverloadDetectorTest {
    @Test
    fun `최근 창 보관 길이를 넘겨도 과강도 지속 시간은 계속 센다`() {
        val scenario =
            FatigueScenarios.build("LONG_HR_OVERLOAD") {
                birthYear = 1986
                phase(10.0, 360.0, 172.0, 140)
                phase(20.0, 360.0, 172.0, 165)
            }
        assertTrue(overloads(scenario).single().evidence.getValue("overloadMs") >= 19 * 60_000)
    }

    @Test
    fun `상한은 반올림하고 처음 1km 전이어도 심박 판정을 한다`() {
        val scenario =
            FatigueScenarios.build("HR_BEFORE_FIRST_KM") {
                birthYear = 1987
                phase(6.0, 1000.0, 172.0, 180)
            }
        assertEquals(163, OverloadDetector.limitBpm(scenario.context()))
        assertTrue(scenario.run.tracking.distanceMeters < 1000)
        assertEquals(scenario.run.startedAt.plusSeconds(180), overloads(scenario).single().startedAt)
    }

    private fun overloads(scenario: FatigueScenario) =
        FatigueEngine.replay(scenario.run, scenario.context()).signals.filter { it.kind == FatigueSignalKind.OVERLOAD }

    @Test
    fun `생년 1986 상한은 162이며 목표 페이스에서도 2분 뒤 연다`() {
        val scenario = FatigueScenarios.highHeartRate()
        val signal = overloads(scenario).single()
        assertEquals(162.0, signal.evidence.getValue("hrLimitBpm"))
        assertEquals(scenario.run.startedAt.plusSeconds(600), signal.startedAt)
        assertEquals(listOf(FatigueCauses.HR_OVER_LIMIT), signal.causes)
        assertEquals(1.0, signal.evidence.getValue("stopAdvice"))
        assertTrue(signal.evidence.getValue("overloadMs") >= 300_000)
    }

    @Test
    fun `생년 없으면 171이므로 165는 과강도가 아니다`() {
        assertTrue(overloads(FatigueScenarios.noBirthYear()).isEmpty())
    }

    @Test
    fun `재생은 trusted WATCH_LIVE만 쓴다`() {
        val base = FatigueScenarios.highHeartRate()
        for (source in HeartRateSource.entries) {
            val scenario =
                base.copy(
                    run =
                        base.run.copy(
                            tracking =
                                base.run.tracking.copy(
                                    heartRateSamples =
                                        base.run.tracking.heartRateSamples!!
                                            .map { it.copy(source = source) },
                                ),
                        ),
                )
            assertEquals(source == HeartRateSource.WATCH_LIVE, overloads(scenario).isNotEmpty())
        }
        val untrusted =
            base.copy(
                run =
                    base.run.copy(
                        tracking =
                            base.run.tracking.copy(
                                heartRateSamples =
                                    base.run.tracking.heartRateSamples!!
                                        .map { it.copy(trusted = false) },
                            ),
                    ),
            )
        // 신뢰 못 하는 표본은 평균 심박에 넣지 않되, 절반 이상이면 안전 문구의 별도 트리거다.
        val safety = overloads(untrusted).first()
        assertFalse("hrAtDetectBpm" in safety.evidence)
        assertEquals(0.0, safety.evidence.getValue("overloadMs"))
        assertEquals(1.0, safety.evidence.getValue("stopAdvice"))
    }

    @Test
    fun `분당 두 개 샘플은 과강도 지속 시간에 포함하지 않는다`() {
        val base = FatigueScenarios.highHeartRate()
        val sparse =
            base.copy(
                run =
                    base.run.copy(
                        tracking =
                            base.run.tracking.copy(
                                heartRateSamples =
                                    base.run.tracking.heartRateSamples!!
                                        .filterIndexed { index, _ -> index % 30 == 0 },
                            ),
                    ),
            )
        assertTrue(overloads(sparse).isEmpty())
    }

    @Test
    fun `40초 심박 공백을 사이에 둔 창은 이어 붙이지 않는다`() {
        val scenario = FatigueScenarios.hrGap40s()
        val signal = overloads(scenario).single()
        assertTrue(signal.startedAt >= scenario.run.startedAt.plusSeconds(12 * 60))
    }

    @Test
    fun `5초 간격 급변 세 번이면 멈춤 안내를 연다`() {
        val base = FatigueScenarios.highHeartRate()
        val samples =
            base.run.tracking.heartRateSamples!!.map {
                val seconds =
                    java.time.Duration
                        .between(base.run.startedAt, it.at)
                        .seconds
                it.copy(bpm = if ((seconds / 5) % 2 == 0L) 120 else 155)
            }
        val scenario = base.copy(run = base.run.copy(tracking = base.run.tracking.copy(heartRateSamples = samples)))
        val signal = overloads(scenario).first()
        assertEquals(1.0, signal.evidence.getValue("stopAdvice"))
    }
}
