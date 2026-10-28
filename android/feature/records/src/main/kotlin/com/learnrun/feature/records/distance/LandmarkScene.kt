package com.learnrun.feature.records.distance

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import com.learnrun.core.designsystem.theme.LearnRunTheme

// 누적 거리 카드의 그림. 기울어진 강변 섬 위에 높이 비교 대상 네 개(에펠탑·롯데월드타워·한라산·에베레스트)를 세운다.
// 좌표는 그림 칸 폭·높이에 대한 비율이고 색은 지형 토큰에서 가져온다. 장식이라 접근성 트리에 넣지 않는다.

private data class P(
    val x: Float,
    val y: Float,
)

// 섬 윗면 네 모서리(왼쪽·뒤·오른쪽·앞)와 옆면 두께.
private val TOP_LEFT = P(0.06f, 0.36f)
private val TOP_BACK = P(0.27f, 0.25f)
private val TOP_RIGHT = P(0.97f, 0.64f)
private val TOP_FRONT = P(0.76f, 0.76f)
private const val BAND = 0.045f
private val ROCK_TIP = P(0.82f, 0.99f)

@Composable
internal fun LandmarkScene(modifier: Modifier = Modifier) {
    val zones = LearnRunTheme.zones.all
    val river = zones[1]
    val forest = zones[2]
    val desert = zones[4]
    val canyon = zones[5]
    val snowfield = zones[6]
    val snowPeak = zones[7]
    val colors = LearnRunTheme.colors
    Canvas(
        modifier
            .fillMaxWidth()
            .height(LearnRunTheme.sizes.recordScene)
            .clip(LearnRunTheme.shapes.inset)
            .background(Brush.verticalGradient(listOf(river.skyMiddle, river.skyHorizon))),
    ) {
        // 바닥 그림자
        drawOval(colors.line, Offset(size.width * 0.12f, size.height * 0.88f), Size(size.width * 0.78f, size.height * 0.08f))
        cloud(P(0.12f, 0.16f), colors.surface)
        cloud(P(0.88f, 0.12f), colors.surface)
        // 밑동 바위: 앞쪽 옆면 아래와 오른쪽 옆면 아래로 뾰족하게 내려온다.
        poly(river.islandRock, P(TOP_LEFT.x, TOP_LEFT.y + BAND), P(TOP_FRONT.x, TOP_FRONT.y + BAND), ROCK_TIP)
        poly(
            canyon.islandRock,
            P(TOP_FRONT.x, TOP_FRONT.y + BAND),
            P(TOP_RIGHT.x, TOP_RIGHT.y + BAND),
            ROCK_TIP,
        )
        // 흙 띠(옆면)
        poly(river.islandSoil, TOP_LEFT, TOP_FRONT, P(TOP_FRONT.x, TOP_FRONT.y + BAND), P(TOP_LEFT.x, TOP_LEFT.y + BAND))
        poly(desert.islandRock, TOP_FRONT, TOP_RIGHT, P(TOP_RIGHT.x, TOP_RIGHT.y + BAND), P(TOP_FRONT.x, TOP_FRONT.y + BAND))
        // 잔디 윗면과 앞 모서리 한 줄
        poly(river.islandTop, TOP_LEFT, TOP_BACK, TOP_RIGHT, TOP_FRONT)
        poly(
            river.islandLip,
            TOP_LEFT,
            TOP_FRONT,
            P(TOP_FRONT.x, TOP_FRONT.y + BAND / 3),
            P(TOP_LEFT.x, TOP_LEFT.y + BAND / 3),
        )
        // 높이 비교 대상: 뒤에서 앞 순서로 세운다.
        eiffel(along(0.16f), desert.islandRock, canyon.islandRock)
        tower(along(0.33f), snowfield.islandSoil, snowfield.islandRock, colors.surface)
        tree(along(0.25f), forest.islandLip, canyon.islandRock)
        tree(along(0.45f), forest.islandLip, canyon.islandRock)
        pyramid(along(0.52f), 0.24f, 0.30f, forest.islandTop, forest.islandLip, null)
        tree(along(0.66f), forest.islandLip, canyon.islandRock)
        pyramid(along(0.80f), 0.36f, 0.56f, snowPeak.islandSoil, snowPeak.islandRock, colors.surface)
        flag(along(0.80f), 0.56f, colors.textStrong, colors.danger.start)
    }
}

// 윗면 가운데 줄(왼쪽 가장자리 가운데 → 오른쪽 가장자리 가운데) 위의 점.
private fun along(t: Float): P {
    val a = P((TOP_LEFT.x + TOP_BACK.x) / 2, (TOP_LEFT.y + TOP_BACK.y) / 2)
    val b = P((TOP_RIGHT.x + TOP_FRONT.x) / 2, (TOP_RIGHT.y + TOP_FRONT.y) / 2)
    return P(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t)
}

private fun DrawScope.at(p: P) = Offset(p.x * size.width, p.y * size.height)

private fun DrawScope.poly(
    color: Color,
    vararg points: P,
) {
    val path =
        Path().apply {
            points.forEachIndexed { i, p ->
                val o = at(p)
                if (i == 0) moveTo(o.x, o.y) else lineTo(o.x, o.y)
            }
            close()
        }
    drawPath(path, color)
}

// 사각뿔: 앞왼쪽 면은 밝게, 앞오른쪽 면은 어둡게. [cap]이 있으면 꼭대기를 그 색(눈)으로 덮는다.
private fun DrawScope.pyramid(
    base: P,
    width: Float,
    height: Float,
    light: Color,
    dark: Color,
    cap: Color?,
) {
    val half = width / 2
    val apex = P(base.x, base.y - height)
    val left = P(base.x - half, base.y - width * 0.1f)
    val front = P(base.x, base.y + width * 0.12f)
    val right = P(base.x + half, base.y - width * 0.1f)
    poly(light, left, front, apex)
    poly(dark, front, right, apex)
    if (cap != null) {
        val k = 0.3f

        fun mix(
            a: P,
            b: P,
        ) = P(a.x + (b.x - a.x) * k, a.y + (b.y - a.y) * k)
        poly(cap, mix(apex, left), mix(apex, front), apex)
        poly(cap.copy(alpha = 0.8f), mix(apex, front), mix(apex, right), apex)
    }
}

// 높은 빌딩: 좁은 상자 두 면과 뾰족한 꼭대기.
private fun DrawScope.tower(
    base: P,
    light: Color,
    dark: Color,
    top: Color,
) {
    val w = 0.035f
    val h = 0.34f
    poly(light, P(base.x - w, base.y - h), P(base.x, base.y - h + 0.02f), P(base.x, base.y + 0.02f), P(base.x - w, base.y))
    poly(dark, P(base.x, base.y - h + 0.02f), P(base.x + w, base.y - h), P(base.x + w, base.y), P(base.x, base.y + 0.02f))
    poly(top, P(base.x - w, base.y - h), P(base.x, base.y - h - 0.06f), P(base.x + w, base.y - h), P(base.x, base.y - h + 0.02f))
}

// 에펠탑: 갈색 삼각 탑에 가로대 두 줄.
private fun DrawScope.eiffel(
    base: P,
    light: Color,
    dark: Color,
) {
    val w = 0.055f
    val h = 0.26f
    poly(light, P(base.x - w, base.y), P(base.x, base.y - h), P(base.x, base.y + 0.02f))
    poly(dark, P(base.x, base.y + 0.02f), P(base.x, base.y - h), P(base.x + w, base.y))
    listOf(0.35f, 0.65f).forEach { k ->
        val y = base.y - h * k
        val half = w * (1 - k) + 0.012f
        poly(dark, P(base.x - half, y), P(base.x + half, y), P(base.x + half, y + 0.012f), P(base.x - half, y + 0.012f))
    }
}

private fun DrawScope.tree(
    base: P,
    leaf: Color,
    trunk: Color,
) {
    val trunkWidth = size.width * 0.008f
    drawRect(trunk, Offset(at(base).x - trunkWidth / 2, at(base).y - size.height * 0.05f), Size(trunkWidth, size.height * 0.05f))
    drawCircle(leaf, size.width * 0.022f, at(P(base.x, base.y - 0.07f)))
}

private fun DrawScope.flag(
    base: P,
    height: Float,
    pole: Color,
    cloth: Color,
) {
    val top = P(base.x, base.y - height - 0.1f)
    drawLine(pole, at(P(base.x, base.y - height)), at(top), strokeWidth = size.width * 0.005f)
    poly(cloth, top, P(top.x + 0.05f, top.y + 0.025f), P(top.x, top.y + 0.05f))
}

private fun DrawScope.cloud(
    center: P,
    color: Color,
) {
    val c = at(center)
    val r = size.width * 0.04f
    drawCircle(color, r, c)
    drawCircle(color, r * 0.75f, Offset(c.x - r, c.y + r * 0.3f))
    drawCircle(color, r * 0.7f, Offset(c.x + r * 0.9f, c.y + r * 0.35f))
}
