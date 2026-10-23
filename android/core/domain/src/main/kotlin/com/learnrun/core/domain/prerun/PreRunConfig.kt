package com.learnrun.core.domain.prerun

/**
 * 005 달리기 전 준비의 초안 임계값(research 10절).
 * 운영 데이터로 검증하기 전까지는 임시값이며, 바꿀 때는 spec과 관련 테스트를 함께 갱신한다.
 */
object PreRunConfig {
    const val GPS_READY_ACCURACY_M = 20.0
    const val GPS_FIX_MAX_AGE_MS = 5_000L
    const val GPS_READY_GRACE_MS = 10_000L
    const val GPS_SLOW_AFTER_MS = 60_000L

    const val DRAFT_RETENTION_MS = 30L * 60_000

    const val WEATHER_CACHE_VALID_MS = 60L * 60_000
    const val WEATHER_FORECAST_HOURS = 3
    const val WEATHER_REFRESH_DISTANCE_M = 10_000.0
    const val WEATHER_REQUEST_TIMEOUT_MS = 5_000L

    // 요청이 실패하면 이 시간이 지난 뒤 다음 fix로 다시 묻는다. 위치 요청 오류는 이 시간 뒤 다시 구독한다.
    const val WEATHER_RETRY_AFTER_FAILURE_MS = 60_000L
    const val WEATHER_LOCATION_RETRY_MS = 5_000L
}
