package com.learnrun.core.designsystem.component.diorama

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.learnrun.core.designsystem.component.PreviewScreen
import com.learnrun.core.designsystem.component.animatorDurationScale
import com.learnrun.core.designsystem.component.contentLoopMillis
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.designsystem.theme.ZonePalette

// 지형 넘기기 시안(로그인 화면 · 지형 넘기기)을 옮겼다. 원본 캔버스는 390×600이고 땅 윗면이 y=470이다.
internal const val PULLBACK_W = 390f
internal const val PULLBACK_H = 600f

// 카드 10장이 2.4초씩 앞에 선다. 안쪽 움직임 주기는 모두 24초를 나누어떨어지게 맞춰 한 바퀴 돌 때 끊기지 않는다.
private const val CARD_MS = 2_400f
private const val CYCLE_MS = 24_000f
private const val EXIT_START_MS = 2_064f
private const val FAR_MS = 24_000f
private const val MID_MS = 8_000f
private const val NEAR_MS = 3_000f

// 미리보기와 정지 화면은 도시 카드 한가운데에서 멈춘다.
private const val STILL_MS = 1_200f

private val ExitEasing = CubicBezierEasing(0.55f, 0f, 0.85f, 0.4f)
private val Ink = Color(0xFF141A2E)

/**
 * 로그인 첫 화면 배경. 도시부터 우주까지 지형 카드 10장이 2.4초씩 앞에 섰다가 종이 연극처럼 왼쪽 아래 모서리를 축으로
 * -30° 돌며 왼쪽으로 빠지고, 바로 뒤에 깔린 다음 카드가 드러난다.
 * 카드마다 먼(24초)·중간(8초)·가까운(3초) 겹이 왼쪽으로 흐르는 패럴랙스가 있고, 가운데에 그 지형 복장을 입은 러너가 달린다.
 * 하늘 러너는 허리에 풍선을 달고 "^" 모양으로 매달려 떠가고, 우주 러너는 우주복을 입고 0.5g로 높이 오래 뜬다. 협곡에는 회전초가 한 번 지나간다.
 * 원본 390×600을 너비에 맞춰 키우고 땅이 [modifier] 아래 끝에 붙게 그린다. 위가 잘리면 하늘만 잘린다.
 * 미리보기에서는 도시 카드에서 멈춘다. [contentDescription]이 null이면 장식으로 보고 접근성 트리에서 뺀다.
 */
@Composable
fun TerrainPullback(
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
) {
    val zones = LearnRunTheme.zones.all
    val clock = pullbackClock()
    val semantics =
        if (contentDescription == null) {
            Modifier.clearAndSetSemantics { }
        } else {
            Modifier.clearAndSetSemantics { this.contentDescription = contentDescription }
        }
    Canvas(modifier.clipToBounds().then(semantics)) {
        val t = clock.value
        val s = size.width / PULLBACK_W
        drawRect(zones[0].skyHorizon)
        withTransform({
            translate(0f, size.height - PULLBACK_H * s)
            scale(s, s, Offset.Zero)
        }) {
            drawCards(t, zones)
        }
    }
}

@Composable
private fun pullbackClock(): State<Float> {
    if (LocalInspectionMode.current) return remember { mutableFloatStateOf(STILL_MS) }
    // 내용 루프라 시스템 애니메이션 배율을 상쇄해 실제 시간으로 돈다. 애니메이션 끄기면 미리보기처럼 도시 카드에서 멈춘다.
    val cycle = contentLoopMillis(CYCLE_MS.toInt(), animatorDurationScale()) ?: return remember { mutableFloatStateOf(STILL_MS) }
    return rememberInfiniteTransition(label = "terrainPullback").animateFloat(
        initialValue = 0f,
        targetValue = CYCLE_MS,
        animationSpec = infiniteRepeatable(tween(cycle, easing = LinearEasing), RepeatMode.Restart),
        label = "terrainPullbackClock",
    )
}

private fun DrawScope.drawCards(
    t: Float,
    zones: List<ZonePalette>,
) {
    val front = ((t / CARD_MS).toInt()) % TERRAIN_COUNT
    val local = t - front * CARD_MS
    // 앞 카드가 빠지기 시작하면 바로 뒤 카드를 먼저 깔아 둔다.
    if (local >= EXIT_START_MS) drawCard((front + 1) % TERRAIN_COUNT, t, zones)
    val exit =
        if (local <
            EXIT_START_MS
        ) {
            0f
        } else {
            ExitEasing.transform(((local - EXIT_START_MS) / (CARD_MS - EXIT_START_MS)).coerceIn(0f, 1f))
        }
    withTransform({
        rotate(-30f * exit, Offset(0f, PULLBACK_H))
        translate(-1.12f * PULLBACK_W * exit, 0f)
    }) {
        // 넘어가는 카드 오른쪽 가장자리에 드리우는 그림자.
        if (exit > 0f) {
            drawRect(
                Brush.horizontalGradient(listOf(Ink.copy(alpha = 0.28f), Color.Transparent), startX = PULLBACK_W, endX = PULLBACK_W + 36f),
                topLeft = Offset(PULLBACK_W, 0f),
                size = Size(36f, PULLBACK_H),
            )
        }
        drawCard(front, t, zones)
    }
}

private fun DrawScope.drawCard(
    index: Int,
    t: Float,
    zones: List<ZonePalette>,
) {
    clipRect(0f, 0f, PULLBACK_W, PULLBACK_H) {
        val zone = zones[index.coerceAtMost(zones.lastIndex)]
        drawRect(
            Brush.verticalGradient(0f to zone.skyTop, 0.6f to zone.skyMiddle, 1f to zone.skyHorizon, startY = 0f, endY = PULLBACK_H),
        )
        drawTerrain(index, t)
        translate(RUNNER_LEFT, RUNNER_TOP) { drawRunner(index, t) }
    }
}

// 겹 하나를 [periodMs]마다 한 칸(390) 왼쪽으로 흘린다. 같은 그림을 옆에 한 벌 더 그려 이음매가 없다.
internal inline fun DrawScope.parallax(
    t: Float,
    periodMs: Float,
    block: DrawScope.() -> Unit,
) {
    val dx = -((t % periodMs) / periodMs) * PULLBACK_W
    translate(dx, 0f) {
        block()
        // 두 벌이 맞닿는 곳에 안티에일리어싱 틈이 보이지 않게 반 칸 겹친다.
        translate(PULLBACK_W - 0.5f, 0f) { block() }
    }
}

internal inline fun DrawScope.far(
    t: Float,
    block: DrawScope.() -> Unit,
) = parallax(t, FAR_MS, block)

internal inline fun DrawScope.mid(
    t: Float,
    block: DrawScope.() -> Unit,
) = parallax(t, MID_MS, block)

internal inline fun DrawScope.near(
    t: Float,
    block: DrawScope.() -> Unit,
) = parallax(t, NEAR_MS, block)

@Preview(name = "지형 넘기기 · 도시", widthDp = 390, heightDp = 600)
@Composable
private fun TerrainPullbackPreview() {
    PreviewScreen { TerrainPullback(Modifier.fillMaxWidth().height(600.dp)) }
}
