package com.learnrun.core.domain.prerun

import com.learnrun.core.domain.prerun.model.WindForecast
import kotlinx.coroutines.flow.Flow

/** 시작 화면의 바람 예보(FR-023, FR-026~FR-028). 조회 실패는 예외 대신 [WindForecast.Unavailable]로 내고 시작을 막지 않는다. */
interface WeatherRepository {
    /**
     * [WindForecast.Loading]으로 시작한다. 1시간 안에 받은 값이 있으면 바로 내고, 첫 fix(정확도 무관)로 묻는다.
     * 이후에는 GPS가 잡힌 fix(정확도 20m 이내)가 질의 위치에서 10km 넘게 벗어나거나 1시간이 지났을 때만 다시 묻는다.
     */
    fun forecasts(): Flow<WindForecast>
}
