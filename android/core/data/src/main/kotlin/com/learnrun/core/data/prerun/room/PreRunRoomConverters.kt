package com.learnrun.core.data.prerun.room

import androidx.room.TypeConverter
import com.learnrun.core.domain.model.run.WeatherHour
import com.learnrun.core.domain.prerun.PainArea
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.Instant

/** 005 로컬 표에서만 쓰는 집합·시간별 날씨 JSON 변환기다. */
class PreRunRoomConverters {
    @TypeConverter
    fun painAreasToText(value: Set<PainArea>): String = json.encodeToString(value.map(PainArea::name))

    @TypeConverter
    fun textToPainAreas(value: String): Set<PainArea> =
        json.decodeFromString<List<String>>(value).map(PainArea::valueOf).toSet()

    @TypeConverter
    fun weatherHoursToText(value: List<WeatherHour>): String =
        json.encodeToString(value.map { WeatherHourJson(it.at.toEpochMilli(), it.windSpeedMps, it.windDirectionDegrees) })

    @TypeConverter
    fun textToWeatherHours(value: String): List<WeatherHour> =
        json.decodeFromString<List<WeatherHourJson>>(value).map {
            WeatherHour(Instant.ofEpochMilli(it.at), it.windSpeedMps, it.windDirectionDegrees)
        }

    @Serializable
    private data class WeatherHourJson(
        val at: Long,
        val windSpeedMps: Double,
        val windDirectionDegrees: Double,
    )

    private companion object {
        val json = Json { ignoreUnknownKeys = true }
    }
}
