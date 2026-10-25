package com.learnrun.core.domain.prerun.model

import com.learnrun.core.domain.model.run.WeatherHour
import java.time.Instant

/** 앱이 마지막으로 받은 바람 예보다. 질의 좌표는 소수 둘째 자리로 줄인 값이고 재요청 판단에만 쓴다(run에는 넣지 않는다). */
data class CachedWind(
    val fetchedAt: Instant,
    val queryLatitude: Double,
    val queryLongitude: Double,
    val hours: List<WeatherHour>,
)
