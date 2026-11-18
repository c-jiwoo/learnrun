package com.learnrun.core.domain.prerun

import com.learnrun.core.domain.model.run.WeatherHour
import com.learnrun.core.domain.prerun.model.CachedWind
import com.learnrun.core.domain.prerun.model.WindForecast
import com.learnrun.core.domain.weather.WindRules
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant

class WeatherFreshnessPolicyTest {
    private val now = Instant.parse("2026-10-23T05:10:00Z")

    // 서울시청. 위도 0.09도 ≈ 10km라 9km·11km 지점을 위도로만 옮긴다.
    private val queryLat = 37.57
    private val queryLon = 126.98

    private fun hour(
        at: String,
        speed: Double,
    ) = WeatherHour(Instant.parse(at), speed, 270.0)

    private val hours =
        listOf(
            hour("2026-10-23T05:00:00Z", 3.2),
            hour("2026-10-23T06:00:00Z", 5.0),
            hour("2026-10-23T07:00:00Z", 4.1),
        )

    private fun cache(fetchedAgo: Duration) = CachedWind(now.minus(fetchedAgo), queryLat, queryLon, hours)

    @Test
    fun `받은 지 59분이면 다시 쓰고 61분이면 다시 묻는다`() {
        assertTrue(WeatherFreshnessPolicy.canReuse(cache(Duration.ofMinutes(59)), now, queryLat, queryLon))
        assertFalse(WeatherFreshnessPolicy.canReuse(cache(Duration.ofMinutes(61)), now, queryLat, queryLon))
    }

    @Test
    fun `질의 위치에서 9km면 다시 쓰고 11km면 다시 묻는다`() {
        val fresh = cache(Duration.ofMinutes(10))
        assertTrue(WeatherFreshnessPolicy.canReuse(fresh, now, queryLat + 9.0 / 111.2, queryLon))
        assertFalse(WeatherFreshnessPolicy.canReuse(fresh, now, queryLat + 11.0 / 111.2, queryLon))
    }

    @Test
    fun `다시 받지 못했을 때 1시간·10km 안 값만 보관본으로 보여 주고 아니면 Unavailable이다`() {
        val kept = WeatherFreshnessPolicy.onRefreshFailed(cache(Duration.ofMinutes(30)), now, queryLat, queryLon)
        assertEquals(hours, (kept as WindForecast.Loaded).hours)
        // 새로 받지 못한 보관본이라 받은 시각과 함께 stale로 낸다(019 FR-024).
        assertTrue(kept.stale)
        // 인터넷은 되는데 서버에서 못 받은 경우라 오프라인 표시는 붙이지 않는다.
        assertFalse(kept.offline)
        assertEquals(now.minus(Duration.ofMinutes(30)), kept.fetchedAt)

        val stale = WeatherFreshnessPolicy.onRefreshFailed(cache(Duration.ofMinutes(61)), now, queryLat, queryLon)
        assertEquals(WindForecast.Unavailable, stale)
        // 1시간 안이어도 11km 떨어진 곳의 예보는 쓰지 않는다.
        val far = WeatherFreshnessPolicy.onRefreshFailed(cache(Duration.ofMinutes(30)), now, queryLat + 11.0 / 111.2, queryLon)
        assertEquals(WindForecast.Unavailable, far)
        assertEquals(WindForecast.Unavailable, WeatherFreshnessPolicy.onRefreshFailed(null, now, queryLat, queryLon))
    }

    @Test
    fun `인터넷이 없어 받지 못했고 쓸 보관본도 없으면 Offline이다`() {
        assertEquals(WindForecast.Offline, WeatherFreshnessPolicy.onRefreshFailed(null, now, queryLat, queryLon, offline = true))
        assertEquals(
            WindForecast.Offline,
            WeatherFreshnessPolicy.onRefreshFailed(cache(Duration.ofMinutes(61)), now, queryLat, queryLon, offline = true),
        )
        val kept = WeatherFreshnessPolicy.onRefreshFailed(cache(Duration.ofMinutes(30)), now, queryLat, queryLon, offline = true)
        assertTrue((kept as WindForecast.Loaded).stale)
        assertTrue(kept.offline)
    }

    @Test
    fun `위치를 알기 전에는 1시간 안에 받은 값만 먼저 보여 준다`() {
        val shown = WeatherFreshnessPolicy.cached(cache(Duration.ofMinutes(59)), now)
        assertEquals(hours, shown?.hours)
        assertEquals(now.minus(Duration.ofMinutes(59)), shown?.fetchedAt)
        assertFalse(shown!!.stale)
        assertFalse(shown.offline)
        val offline = WeatherFreshnessPolicy.cached(cache(Duration.ofMinutes(59)), now, offline = true)!!
        assertTrue(offline.stale)
        assertTrue(offline.offline)
        assertEquals(null, WeatherFreshnessPolicy.cached(cache(Duration.ofMinutes(61)), now))
        assertEquals(null, WeatherFreshnessPolicy.cached(null, now))
    }

    @Test
    fun `지난 정시는 빼고 지금 정시부터 3개만 보여 준다`() {
        val later = now.plus(Duration.ofMinutes(55)) // 06:05Z
        val shown = WeatherFreshnessPolicy.forecast(hours + hour("2026-10-23T08:00:00Z", 1.0), later, later)

        assertEquals(
            listOf("2026-10-23T06:00:00Z", "2026-10-23T07:00:00Z", "2026-10-23T08:00:00Z").map(Instant::parse),
            (shown as WindForecast.Loaded).hours.map { it.at },
        )
    }

    @Test
    fun `풍속 3_2·5_0·4_1 중 하나라도 5m·s 이상이면 강풍이다`() {
        assertTrue(WindRules.isStrong(hours))
        assertTrue((WeatherFreshnessPolicy.forecast(hours, now, now) as WindForecast.Loaded).strongWind)
        assertFalse(WindRules.isStrong(listOf(hour("2026-10-23T05:00:00Z", 4.9))))
        assertFalse(WindRules.isStrong(emptyList()))
    }

    @Test
    fun `질의 좌표는 소수 둘째 자리로 줄인다`() {
        assertEquals(37.57, WeatherFreshnessPolicy.roundCoordinate(37.56789))
        assertEquals(-122.42, WeatherFreshnessPolicy.roundCoordinate(-122.4194))
    }
}
