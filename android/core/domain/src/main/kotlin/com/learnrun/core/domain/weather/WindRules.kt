package com.learnrun.core.domain.weather

import com.learnrun.core.domain.model.run.WeatherHour

/** 강풍 기준(005 FR-024, research 10절). 006 맞바람 안내(`TrackingRuleConfig.headwindMps`)도 같은 값을 쓴다. */
object WindRules {
    const val STRONG_WIND_MPS = 5.0

    fun isStrong(hours: List<WeatherHour>): Boolean = hours.any { it.windSpeedMps >= STRONG_WIND_MPS }
}
