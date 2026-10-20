package com.learnrun.core.data.prerun.room

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.TypeConverters
import com.learnrun.core.domain.model.run.WeatherHour
import java.time.Instant

/** 마지막으로 정상 수신한 풍속·풍향 응답이다. 실패 응답과 오래된 값은 상위 저장소가 사용하지 않는다. */
@Entity(tableName = "weather_cache")
@TypeConverters(PreRunRoomConverters::class)
data class WeatherCacheEntity(
    @PrimaryKey @ColumnInfo(name = "user_id") val userId: String,
    @ColumnInfo(name = "fetched_at") val fetchedAt: Instant,
    @ColumnInfo(name = "query_latitude") val queryLatitude: Double,
    @ColumnInfo(name = "query_longitude") val queryLongitude: Double,
    @ColumnInfo(name = "issued_at") val issuedAt: Instant,
    val hours: List<WeatherHour>,
)
