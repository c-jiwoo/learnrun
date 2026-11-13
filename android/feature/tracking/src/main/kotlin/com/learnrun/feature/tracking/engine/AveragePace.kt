package com.learnrun.feature.tracking.engine

/**
 * 평균 페이스를 보여 줄 최소 거리(m). 출발 직후나 실내에서 GPS 흔들림으로 몇십 cm만 쌓이면
 * 움직인 시간/거리가 수천 분/km가 되므로(019 U9, 2026-11-13 실기기) 그 전에는 값을 비워 둔다.
 */
internal const val AVERAGE_PACE_MIN_METERS = 10.0

/** 평균 페이스(초/km). 거리가 [AVERAGE_PACE_MIN_METERS] 미만이거나 움직인 시간이 없으면 null. */
internal fun averagePaceOf(
    distanceMeters: Double,
    movingMs: Long,
): Double? = if (distanceMeters >= AVERAGE_PACE_MIN_METERS && movingMs > 0) movingMs / distanceMeters else null
