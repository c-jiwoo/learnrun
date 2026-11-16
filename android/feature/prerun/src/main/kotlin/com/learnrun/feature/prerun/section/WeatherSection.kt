package com.learnrun.feature.prerun.section

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.LearnRunTag
import com.learnrun.core.designsystem.component.LearnRunTagTone
import com.learnrun.core.designsystem.component.RunMap
import com.learnrun.core.designsystem.component.RunMapDefaults
import com.learnrun.core.designsystem.component.RunMapDot
import com.learnrun.core.designsystem.component.RunMapScenery
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.model.run.WeatherHour
import com.learnrun.core.domain.prerun.PreRunPhrases
import com.learnrun.core.domain.prerun.model.GpsStatus
import com.learnrun.core.domain.prerun.model.WindForecast
import com.learnrun.core.domain.tracking.LocationFix
import com.learnrun.feature.prerun.R
import kotlinx.coroutines.delay
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Duration
import java.time.Instant
import com.learnrun.core.designsystem.R as DesignR

object WeatherSectionTags {
    const val LOADING = "weather_loading"
    const val UNAVAILABLE = "weather_unavailable"
    const val OFFLINE = "weather_offline"
    const val STALE = "weather_stale"
    const val NOW = "weather_now"
    const val LOCATION_MAP = "prerun_location_map"
    const val ATTRIBUTION = "weather_attribution"
    const val STRONG_WIND = "weather_strong_wind"
}

/**
 * 출발 전 지도에 실제 위치를 그리는 렌더러(017 US5). app이 카카오맵(못 쓰면 지도 배경 없는 화면)으로 그린다.
 * [location]이 null이면(위치 전·권한 없음·위치 꺼짐·워치만) 위치 표시 없이 그린다.
 */
typealias PreRunMapSlot = @Composable (
    dot: RunMapDot,
    tag: String,
    contentDescription: String,
    location: LocationFix?,
    modifier: Modifier,
) -> Unit

/**
 * 시작 화면 맨 위 지도 카드(시안 218:2·219:2). 오른쪽 위에 날씨 칩, 왼쪽 아래에 GPS 상태 태그를 둔다.
 * [map]이 있으면 GPS로 잡은 지금 위치를 실제 지도에 보이고(017 US5), 없으면(화면 미리보기·테스트) 시안처럼 도심 격자에 출발 지점만 표시한다.
 * GPS 오차 값은 상태에 없어 태그에 넣지 않는다.
 */
@Composable
fun PreRunMapCard(
    weather: WindForecast,
    gps: GpsStatus,
    modifier: Modifier = Modifier,
    location: LocationFix? = null,
    map: PreRunMapSlot? = null,
    onStrongWind: () -> Unit = {},
) {
    val spacing = LearnRunTheme.spacing
    val dot =
        when (gps) {
            GpsStatus.READY -> RunMapDot.PIN
            GpsStatus.SEARCHING, GpsStatus.SLOW -> RunMapDot.SEARCH
            else -> RunMapDot.NONE
        }
    val description = stringResource(R.string.start_map_description)
    val tag = stringResource(R.string.start_map_tag_me)
    LearnRunCard(modifier.fillMaxWidth(), contentPadding = PaddingValues()) {
        Box(Modifier.fillMaxWidth().height(LearnRunTheme.sizes.mapPreview)) {
            if (map != null) {
                map(
                    dot,
                    tag,
                    description,
                    location.takeIf { dot != RunMapDot.NONE },
                    Modifier.fillMaxSize().testTag(WeatherSectionTags.LOCATION_MAP),
                )
            } else {
                RunMap(
                    meters = 0,
                    dot = dot,
                    contentDescription = description,
                    tag = tag,
                    fade = false,
                    padTop = RunMapDefaults.CardPadding,
                    padBottom = RunMapDefaults.CardPadding,
                    scenery = RunMapScenery.CITY_GRID,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            WeatherSection(
                weather,
                Modifier.align(Alignment.TopEnd).padding(start = spacing.xl, top = spacing.md, end = spacing.md),
                onStrongWind = onStrongWind,
            )
            GpsTag(gps, Modifier.align(Alignment.BottomStart).padding(spacing.md))
            if (weather is WindForecast.Loaded && weather.hours.isNotEmpty()) {
                Text(
                    stringResource(R.string.start_weather_attribution),
                    Modifier.align(Alignment.BottomEnd).padding(spacing.md).testTag(WeatherSectionTags.ATTRIBUTION),
                    style = LearnRunTheme.typography.micro,
                    color = LearnRunTheme.colors.textSecondary,
                )
            }
        }
    }
}

/**
 * 지도 위 날씨 칩. 지금 정시의 풍향·풍속만 보여 준다(FR-023). 이후 시간 줄은 2026-11-06에 뺐다.
 * 못 받으면 "날씨를 못 가져왔어요"만 보여 주고 시작은 막지 않는다(FR-026). 출처는 지도 오른쪽 아래에 작게 둔다(research 3절).
 * 새로 받지 못한 보관본이면 바람 아래에 "N분 전 기준"을 붙이고 인터넷이 없어서였으면 "· 오프라인"도 붙인다.
 * 인터넷이 없고 보관본도 없으면 연결되면 보여 준다고 알린다(019 FR-024).
 * [now]는 보관본이 몇 분 전 값인지 셀 때만 쓴다. 넘기지 않으면 보관본을 보이는 동안 1분마다 [clock]으로 다시 잰다(미리보기는 고정값을 넘긴다).
 * 바람이 강하면(FR-024) 칩을 경고색으로 그리고, 누르면 [onStrongWind]로 바람 안내 창을 연다. 창이 저절로 뜨지는 않는다(2026-11-16).
 */
@Composable
fun WeatherSection(
    forecast: WindForecast,
    modifier: Modifier = Modifier,
    now: Instant? = null,
    clock: () -> Instant = Instant::now,
    onStrongWind: () -> Unit = {},
) {
    val colors = LearnRunTheme.colors
    val typography = LearnRunTheme.typography
    val spacing = LearnRunTheme.spacing
    val shape = LearnRunTheme.shapes.segmentOption
    val strong = forecast is WindForecast.Loaded && forecast.strongWind && forecast.hours.isNotEmpty()
    val strongDescription = stringResource(R.string.start_wind_strong_description)
    Row(
        modifier =
            modifier
                .clip(shape)
                .background(if (strong) colors.warningBackground else colors.surface)
                .then(
                    if (strong) {
                        Modifier
                            .clickable(onClick = onStrongWind)
                            .semantics { contentDescription = strongDescription }
                            .testTag(WeatherSectionTags.STRONG_WIND)
                    } else {
                        Modifier
                    },
                ).padding(start = spacing.sm, end = spacing.md)
                .padding(vertical = spacing.sm),
        horizontalArrangement = Arrangement.spacedBy(spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val current = (forecast as? WindForecast.Loaded)?.hours?.firstOrNull()
        when {
            forecast == WindForecast.Loading -> {
                Text(
                    stringResource(R.string.start_wind_loading),
                    Modifier.testTag(WeatherSectionTags.LOADING),
                    style = typography.caption,
                    color = colors.textSecondary,
                )
            }

            forecast == WindForecast.Offline -> {
                Text(
                    PreRunPhrases.text(PreRunPhrases.WEATHER_OFFLINE),
                    Modifier.testTag(WeatherSectionTags.OFFLINE),
                    style = typography.caption,
                    color = colors.textSecondary,
                )
            }

            forecast !is WindForecast.Loaded || current == null -> {
                Text(
                    PreRunPhrases.text(PreRunPhrases.WEATHER_UNAVAILABLE),
                    Modifier.testTag(WeatherSectionTags.UNAVAILABLE),
                    style = typography.caption,
                    color = colors.textSecondary,
                )
            }

            else -> {
                Box(Modifier.clip(shape).background(if (strong) colors.warningLip else colors.surfaceTint).padding(spacing.xs)) {
                    // 풍향은 바람이 불어오는 방향이라 화살표는 반대쪽(불어 가는 쪽)을 가리킨다.
                    Icon(
                        painter = painterResource(DesignR.drawable.ic_lucide_arrow_up),
                        contentDescription = null,
                        tint = if (strong) colors.warningText else colors.primaryText,
                        modifier = Modifier.size(LearnRunTheme.sizes.icon).rotate(((current.windDirectionDegrees + 180) % 360).toFloat()),
                    )
                }
                Column {
                    Text(
                        stringResource(R.string.start_wind_now, directionName(current.windDirectionDegrees), speed(current)),
                        Modifier.testTag(WeatherSectionTags.NOW),
                        style = typography.label,
                        color = if (strong) colors.warningText else colors.textPrimary,
                    )
                    if (forecast.stale) {
                        val minutes = minutesAgo(forecast.fetchedAt, now ?: tickingNow(clock))
                        val basis =
                            if (minutes < 1) {
                                stringResource(R.string.start_weather_basis_just_now)
                            } else {
                                stringResource(R.string.start_weather_basis_minutes, minutes)
                            }
                        Text(
                            if (forecast.offline) stringResource(R.string.start_weather_basis_offline, basis) else basis,
                            Modifier.testTag(WeatherSectionTags.STALE),
                            style = typography.micro,
                            color = colors.textSecondary,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun GpsTag(
    gps: GpsStatus,
    modifier: Modifier = Modifier,
) {
    when (gps) {
        GpsStatus.READY -> {
            LearnRunTag(stringResource(R.string.start_gps_ready_tag), modifier, LearnRunTagTone.SUCCESS, showDot = true)
        }

        GpsStatus.SEARCHING -> {
            LearnRunTag(stringResource(R.string.start_gps_searching_tag), modifier, LearnRunTagTone.WARNING, showDot = true)
        }

        GpsStatus.SLOW -> {
            LearnRunTag(stringResource(R.string.start_gps_slow_tag), modifier, LearnRunTagTone.WARNING, showDot = true)
        }

        GpsStatus.NOT_USED -> {
            LearnRunTag(stringResource(R.string.start_gps_watch), modifier)
        }

        // 아래 카드("위치 권한이 꺼져 있어요" + 켜기)가 원인과 해결을 함께 보여 줘 지도 태그는 두지 않는다(2026-11-16).
        GpsStatus.PERMISSION_REQUIRED, GpsStatus.LOCATION_OFF -> {}
    }
}

private val DIRECTIONS = listOf("북풍", "북동풍", "동풍", "남동풍", "남풍", "남서풍", "서풍", "북서풍")

// 8방위 이름을 쓴다. 각 방위는 중심에서 ±22.5도다.
internal fun directionName(degrees: Double): String = DIRECTIONS[(((degrees % 360) + 360 + 22.5) / 45).toInt() % DIRECTIONS.size]

// 보관본 표시가 떠 있는 동안만 1분마다 지금 시각을 다시 읽는다. 화면을 벗어나면 함께 멈춘다.
@Composable
private fun tickingNow(clock: () -> Instant): Instant {
    val now by produceState(clock()) {
        while (true) {
            delay(STALE_TICK_MS)
            value = clock()
        }
    }
    return now
}

private const val STALE_TICK_MS = 60_000L

// 시계가 받은 시각보다 앞서 있어도 음수로 보이지 않게 0으로 둔다.
internal fun minutesAgo(
    fetchedAt: Instant,
    now: Instant,
): Long = Duration.between(fetchedAt, now).toMinutes().coerceAtLeast(0)

private fun speed(hour: WeatherHour): String = BigDecimal.valueOf(hour.windSpeedMps).setScale(1, RoundingMode.HALF_UP).toPlainString()

@Preview(name = "지도 · GPS 찾는 중 · 날씨 불러오는 중", widthDp = 390)
@Composable
private fun PreRunMapCardSearchingPreview() {
    LearnRunTheme(darkTheme = false) { PreRunMapCard(WindForecast.Loading, GpsStatus.SEARCHING) }
}

@Preview(name = "지도 · GPS 잡힘 · 날씨 못 가져옴", widthDp = 390)
@Composable
private fun PreRunMapCardReadyPreview() {
    LearnRunTheme(darkTheme = false) { PreRunMapCard(WindForecast.Unavailable, GpsStatus.READY) }
}

@Preview(name = "날씨 · 인터넷 없음 · 보관본 없음", widthDp = 390)
@Composable
private fun WeatherOfflinePreview() {
    LearnRunTheme(darkTheme = false) { WeatherSection(WindForecast.Offline) }
}

@Preview(name = "날씨 · 바람 강함(경고색, 누르면 안내)", widthDp = 390)
@Composable
private fun WeatherStrongWindPreview() {
    val now = Instant.parse("2026-10-23T05:00:00Z")
    val strong =
        WindForecast.Loaded(
            hours = listOf(WeatherHour(now, 6.4, 270.0)),
            strongWind = true,
            fetchedAt = now,
            stale = false,
            offline = false,
        )
    LearnRunTheme(darkTheme = false) { WeatherSection(strong, now = now) }
}

@Preview(name = "날씨 · 인터넷 없음 · 12분 전 보관본", widthDp = 390)
@Composable
private fun WeatherStalePreview() {
    val now = Instant.parse("2026-10-23T05:12:00Z")
    val stale =
        WindForecast.Loaded(
            hours = listOf(WeatherHour(Instant.parse("2026-10-23T05:00:00Z"), 3.2, 270.0)),
            strongWind = false,
            fetchedAt = now.minus(Duration.ofMinutes(12)),
            stale = true,
            offline = true,
        )
    LearnRunTheme(darkTheme = false) { WeatherSection(stale, now = now) }
}
