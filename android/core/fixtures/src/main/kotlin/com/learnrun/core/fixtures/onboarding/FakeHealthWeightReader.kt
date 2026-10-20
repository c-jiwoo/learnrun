package com.learnrun.core.fixtures.onboarding

import com.learnrun.core.domain.onboarding.port.HealthWeightReader
import com.learnrun.core.domain.onboarding.port.WeightReading

/** 013 구현 전까지 쓰는 Health Connect 체중. [reading]이 null이면 연결·권한이 없는 상태다. */
class FakeHealthWeightReader(
    var reading: WeightReading? = null,
) : HealthWeightReader {
    var calls: Int = 0
        private set

    override suspend fun latest(): WeightReading? {
        calls++
        return reading
    }
}
