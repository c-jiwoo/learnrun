package com.learnrun.core.domain.prerun.model

import com.learnrun.core.domain.model.run.WeatherHour

/** 시작 화면에 표시하는 바람 예보 상태다. 조회 실패는 달리기 시작을 막지 않는다. */
sealed interface WindForecast {
    data object Loading : WindForecast

    data class Loaded(
        val hours: List<WeatherHour>,
        val strongWind: Boolean,
    ) : WindForecast

    data object Unavailable : WindForecast
}
