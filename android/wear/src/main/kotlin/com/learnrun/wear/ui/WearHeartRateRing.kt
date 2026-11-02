package com.learnrun.wear.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp

/** PHONE_WATCH 심박 비율만 그린다. 측정·최대 심박 계산·위험 판정은 하지 않는다. */
@Composable
internal fun WearHeartRateRing(progress: Float?) {
    Canvas(Modifier.fillMaxSize().padding(HeartRateRingTokens.inset)) {
        val stroke = HeartRateRingTokens.stroke.toPx()
        val diameter = (size.minDimension - stroke).coerceAtLeast(0f)
        val origin = Offset((size.width - diameter) / 2, (size.height - diameter) / 2)
        val arcSize = Size(diameter, diameter)
        drawArc(HeartRateRingTokens.track, -90f, 360f, false, origin, arcSize, style = Stroke(stroke))
        if (progress != null && progress.isFinite() && progress > 0f) {
            drawArc(
                HeartRateRingTokens.heart,
                -90f,
                progress.coerceIn(0f, 1f) * 360f,
                false,
                origin,
                arcSize,
                style = Stroke(stroke, cap = StrokeCap.Round),
            )
        }
    }
}

/** 제공된 워치 PNG 시안의 잠정 링 토큰. 395 화면 토큰과 같은 값이며 원본 대조 전까지 유지한다. */
private object HeartRateRingTokens {
    val inset = 8.dp
    val stroke = 5.dp
    val track = Color(0xFF343A50)
    val heart = Color(0xFFFF609C)
}

@Preview(device = "id:wearos_small_round", backgroundColor = 0xFF080B16, showBackground = true)
@Composable
private fun HeartRateRingPartialPreview() = WearHeartRateRing(0.75f)

@Preview(device = "id:wearos_small_round", backgroundColor = 0xFF080B16, showBackground = true)
@Composable
private fun HeartRateRingMissingPreview() = WearHeartRateRing(null)

@Preview(device = "id:wearos_small_round", backgroundColor = 0xFF080B16, showBackground = true)
@Composable
private fun HeartRateRingFullPreview() = WearHeartRateRing(1f)
