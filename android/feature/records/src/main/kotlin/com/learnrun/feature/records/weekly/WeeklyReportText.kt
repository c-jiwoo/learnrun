package com.learnrun.feature.records.weekly

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

// 주간 리포트 표기(spec US2-1 "3회 · 12.4km · 1시간 18분"). 서버 숫자 검사도 km 소수 한 자리·"N시간 M분"으로 허용 숫자를 만든다.

private val DAY = DateTimeFormatter.ofPattern("M월 d일", Locale.KOREA)
private val DAY_OF_WEEK = DateTimeFormatter.ofPattern("M월 d일 (E)", Locale.KOREA)
private val DAY_TIME = DateTimeFormatter.ofPattern("M월 d일 HH:mm", Locale.KOREA)

internal fun weeklyDistanceText(meters: Double): String = String.format(Locale.KOREA, "%.1fkm", meters / 1_000)

internal fun weeklyDurationText(ms: Long): String {
    val minutes = ms / 60_000
    return if (minutes >= 60) "${minutes / 60}시간 ${minutes % 60}분" else "${minutes}분"
}

internal fun weeklyDayText(date: LocalDate): String = DAY.format(date)

internal fun weeklyDayOfWeekText(date: LocalDate): String = DAY_OF_WEEK.format(date)

/** 집계 기준 시각을 기기 시간대로 보인다(FR-013). */
internal fun weeklyDayTimeText(
    instant: Instant,
    zone: ZoneId,
): String = DAY_TIME.format(instant.atZone(zone))

/** 지지난주 대비 거리 차이의 절댓값. */
internal fun weeklyDistanceDiffText(meters: Double): String = weeklyDistanceText(abs(meters))
