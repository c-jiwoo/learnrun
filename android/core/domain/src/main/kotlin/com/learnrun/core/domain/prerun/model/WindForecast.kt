package com.learnrun.core.domain.prerun.model

import com.learnrun.core.domain.model.run.WeatherHour
import java.time.Instant

/** 시작 화면에 표시하는 바람 예보 상태다. 조회 실패는 달리기 시작을 막지 않는다. */
sealed interface WindForecast {
    data object Loading : WindForecast

    /**
     * [fetchedAt]은 서버에서 받은 시각이다. [stale]은 이번에 새로 받지 못해(인터넷 없음·요청 실패) 보관해 둔 값을 보여 준다는 뜻이다.
     * 1시간 안이라 일부러 다시 묻지 않은 값은 [stale]이 아니다(005 FR-027, 019 FR-024).
     * [offline]은 [stale]인 이유가 인터넷이 없어서인지다. 인터넷은 되는데 서버 오류로 못 받았으면 false다.
     */
    data class Loaded(
        val hours: List<WeatherHour>,
        val strongWind: Boolean,
        val fetchedAt: Instant,
        val stale: Boolean = false,
        val offline: Boolean = false,
    ) : WindForecast

    /** 받지 못했고 보여 줄 보관본도 없다. */
    data object Unavailable : WindForecast

    /** 인터넷이 없어 받지 못했고 보여 줄 보관본도 없다(019 FR-024). */
    data object Offline : WindForecast
}
