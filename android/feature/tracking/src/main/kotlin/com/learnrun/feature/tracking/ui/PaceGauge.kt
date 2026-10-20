package com.learnrun.feature.tracking.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.tracking.PaceState
import com.learnrun.feature.tracking.R

object PaceGaugeTags {
    const val GAUGE = "pace_gauge"
    const val STATE = "pace_gauge_state"
}

/**
 * 느림·목표 범위·빠름 게이지(FR-017, T065). 왼쪽이 느림, 오른쪽이 빠름이고 표시 범위는 목표 범위 양쪽으로 범위 폭만큼 더 둔다.
 * 느림·빠름은 색만 쓰지 않고 라벨로도 구분한다(DESIGN.md 페이스 게이지). 목표 페이스가 없으면 그리지 않는다.
 */
@Composable
fun PaceGauge(
    target: PaceRange?,
    currentPaceSecPerKm: Double?,
    state: PaceState?,
    modifier: Modifier = Modifier,
) {
    if (target == null) return
    val width = (target.slowSecPerKm - target.fastSecPerKm).coerceAtLeast(1.0)
    val slowest = target.slowSecPerKm + width
    val fastest = target.fastSecPerKm - width

    // 느릴수록 왼쪽(0), 빠를수록 오른쪽(1).
    fun fraction(pace: Double) = ((slowest - pace) / (slowest - fastest)).coerceIn(0.0, 1.0).toFloat()
    val okStart = fraction(target.slowSecPerKm)
    val okEnd = fraction(target.fastSecPerKm)
    Column(
        modifier = modifier.fillMaxWidth().testTag(PaceGaugeTags.GAUGE),
        verticalArrangement = Arrangement.spacedBy(TrackingTokens.itemGap),
    ) {
        Canvas(modifier = Modifier.fillMaxWidth().height(TrackingTokens.gaugeHeight)) {
            val radius = CornerRadius(size.height / 2, size.height / 2)
            drawRoundRect(color = TrackingTokens.slow, size = Size(size.width * okStart, size.height), cornerRadius = radius)
            drawRoundRect(
                color = TrackingTokens.fast,
                topLeft = Offset(size.width * okEnd, 0f),
                size = Size(size.width * (1 - okEnd), size.height),
                cornerRadius = radius,
            )
            drawRect(
                brush = Brush.horizontalGradient(listOf(TrackingTokens.primaryStart, TrackingTokens.primaryEnd)),
                topLeft = Offset(size.width * okStart, 0f),
                size = Size(size.width * (okEnd - okStart), size.height),
            )
            currentPaceSecPerKm?.let { pace ->
                val x = size.width * fraction(pace)
                drawCircle(color = TrackingTokens.textPrimary, radius = size.height, center = Offset(x, size.height / 2))
            }
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(text = stringResource(R.string.pace_slow), color = TrackingTokens.slowText, fontSize = TrackingTokens.captionSize)
            state?.let {
                val (label, color) =
                    when (it) {
                        PaceState.SLOW -> stringResource(R.string.pace_slow) to TrackingTokens.slowText
                        PaceState.IN_RANGE -> stringResource(R.string.pace_in_range) to TrackingTokens.primaryText
                        PaceState.FAST -> stringResource(R.string.pace_fast) to TrackingTokens.fastText
                    }
                Text(
                    text = label,
                    color = color,
                    fontSize = TrackingTokens.labelSize,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.testTag(PaceGaugeTags.STATE),
                )
            }
            Text(text = stringResource(R.string.pace_fast), color = TrackingTokens.fastText, fontSize = TrackingTokens.captionSize)
        }
    }
}
