package com.learnrun.feature.prerun.section

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import com.learnrun.core.designsystem.format.LocalTimeFormatter
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.model.run.WeatherHour
import com.learnrun.core.domain.prerun.PreRunPhrases
import com.learnrun.core.domain.prerun.model.WindForecast
import java.math.BigDecimal
import java.math.RoundingMode

object WeatherSectionTags {
    const val LOADING = "weather_loading"
    const val UNAVAILABLE = "weather_unavailable"
    const val NOW = "weather_now"
    const val HOURS = "weather_hours"
    const val ATTRIBUTION = "weather_attribution"
}

/**
 * 지도 위 날씨 칩(시안 218:2). 지금 정시의 풍향·풍속을 크게, 이후 시간은 한 줄로 보여 준다(FR-023).
 * 못 받으면 "날씨를 못 가져왔어요"만 보여 주고 시작은 막지 않는다(FR-026). 출처는 칩 아래에 작게 둔다(research 3절).
 */
@Composable
fun WeatherSection(
    forecast: WindForecast,
    modifier: Modifier = Modifier,
) {
    val colors = LearnRunTheme.colors
    val typography = LearnRunTheme.typography
    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .background(colors.surface, LearnRunTheme.shapes.card)
                .padding(LearnRunTheme.spacing.md),
        verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.xs),
    ) {
        val now = (forecast as? WindForecast.Loaded)?.hours?.firstOrNull()
        when {
            forecast == WindForecast.Loading -> {
                Text(
                    "날씨를 불러오고 있어요",
                    Modifier.testTag(WeatherSectionTags.LOADING),
                    style = typography.bodySmall,
                    color = colors.textSecondary,
                )
            }

            forecast !is WindForecast.Loaded || now == null -> {
                Text(
                    PreRunPhrases.text(PreRunPhrases.WEATHER_UNAVAILABLE),
                    Modifier.testTag(WeatherSectionTags.UNAVAILABLE),
                    style = typography.bodySmall,
                    color = colors.textSecondary,
                )
            }

            else -> {
                Row(
                    Modifier.testTag(WeatherSectionTags.NOW),
                    horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // 풍향은 바람이 불어오는 방향이라 화살표는 반대쪽(불어 가는 쪽)을 가리킨다.
                    Text(
                        "↑",
                        Modifier.rotate(((now.windDirectionDegrees + 180) % 360).toFloat()).clearAndSetSemantics {},
                        style = typography.title,
                        color = colors.primaryText,
                    )
                    Text(
                        "${directionName(now.windDirectionDegrees)} ${speed(now)} m/s",
                        style = typography.title,
                        color = colors.textPrimary,
                    )
                }
                val formatter = LocalTimeFormatter.current
                forecast.hours.drop(1).takeIf { it.isNotEmpty() }?.let { later ->
                    Text(
                        later.joinToString(" · ") { "${formatter.time(it.at)} ${directionName(it.windDirectionDegrees)} ${speed(it)}" },
                        Modifier.testTag(WeatherSectionTags.HOURS),
                        style = typography.caption,
                        color = colors.textSecondary,
                    )
                }
                Text(
                    "출처: 기상청",
                    Modifier.testTag(WeatherSectionTags.ATTRIBUTION),
                    style = typography.caption,
                    color = colors.textSecondary,
                )
            }
        }
    }
}

private val DIRECTIONS = listOf("북풍", "북동풍", "동풍", "남동풍", "남풍", "남서풍", "서풍", "북서풍")

// 8방위 이름을 쓴다. 각 방위는 중심에서 ±22.5도다.
internal fun directionName(degrees: Double): String = DIRECTIONS[(((degrees % 360) + 360 + 22.5) / 45).toInt() % DIRECTIONS.size]

private fun speed(hour: WeatherHour): String = BigDecimal.valueOf(hour.windSpeedMps).setScale(1, RoundingMode.HALF_UP).toPlainString()
