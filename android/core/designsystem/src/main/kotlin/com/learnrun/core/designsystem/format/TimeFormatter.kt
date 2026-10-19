package com.learnrun.core.designsystem.format

import androidx.compose.runtime.staticCompositionLocalOf
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAccessor
import java.util.Locale
import kotlin.math.roundToLong

// FR-022: 저장은 UTC Instant, 표시는 사용자 시간대. 시간대는 표시할 때마다 다시 읽어 기기 설정 변경을 바로 반영한다.
// 저장된 localDate·belongingWeek는 시작 당시 달력 소속이라 localDate()로 변환 없이 보여 준다.
class TimeFormatter(
    private val zone: () -> ZoneId = ZoneId::systemDefault,
) {
    fun date(instant: Instant): String = DATE.format(instant.zoned())

    fun dayOfWeek(instant: Instant): String = DAY_OF_WEEK.format(instant.zoned())

    fun dateWithDayOfWeek(instant: Instant): String = dateWithDayOfWeek(instant.zoned())

    fun time(instant: Instant): String = TIME.format(instant.zoned())

    fun dateTime(instant: Instant): String {
        val zoned = instant.zoned()
        return "${dateWithDayOfWeek(zoned)} ${TIME.format(zoned)}"
    }

    fun localDate(date: LocalDate): String = dateWithDayOfWeek(date)

    fun elapsed(durationMs: Long): String {
        require(durationMs >= 0) { "경과 시간은 0 이상이어야 한다: $durationMs" }
        val totalSeconds = durationMs / 1_000
        val hours = totalSeconds / 3_600
        val minutes = totalSeconds % 3_600 / 60
        val seconds = totalSeconds % 60
        return if (hours > 0) {
            "%d:%02d:%02d".format(Locale.ROOT, hours, minutes, seconds)
        } else {
            "%d:%02d".format(Locale.ROOT, minutes, seconds)
        }
    }

    // 평균 페이스가 없는 기록(data-model Pace?)은 대시로 보여 준다.
    fun pace(secPerKm: Double?): String {
        if (secPerKm == null || !secPerKm.isFinite() || secPerKm <= 0) return NO_PACE
        val totalSeconds = secPerKm.roundToLong()
        return "%d'%02d\"".format(Locale.ROOT, totalSeconds / 60, totalSeconds % 60)
    }

    private fun Instant.zoned() = atZone(zone())

    private fun dateWithDayOfWeek(temporal: TemporalAccessor): String = "${DATE.format(temporal)} (${DAY_OF_WEEK.format(temporal)})"

    private companion object {
        const val NO_PACE = "-'--\""
        val DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy년 M월 d일", Locale.KOREAN)
        val DAY_OF_WEEK: DateTimeFormatter = DateTimeFormatter.ofPattern("E", Locale.KOREAN)
        val TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("a h:mm", Locale.KOREAN)
    }
}

val LocalTimeFormatter = staticCompositionLocalOf { TimeFormatter() }
