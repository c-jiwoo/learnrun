package com.learnrun.feature.records.distance.scene

import android.graphics.ComposeShader
import android.graphics.PorterDuff
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.LinearGradientShader
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Shader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import com.learnrun.core.designsystem.theme.LearnRunDistanceScene
import com.learnrun.feature.records.distance.scene.DistanceSceneLayout.Companion.BAND
import com.learnrun.feature.records.distance.scene.DistanceSceneLayout.Companion.DX
import com.learnrun.feature.records.distance.scene.DistanceSceneLayout.Companion.H
import com.learnrun.feature.records.distance.scene.DistanceSceneLayout.Companion.LANE

// 누적 거리 장면 바탕과 길. 시안의 sceneSvg를 옮겼고 좌표는 장면 단위(1dp)다. 그리기 전에 unit(1dp의 px)만큼 키운다.
// 색은 LearnRunTheme.distanceScene에서 받는다. 시안의 shade(색, f)는 같은 색 위에 검정을 (1 - f)만큼 덮어 그린다.

/** 흰색(구름·섬 윗선)은 [white], 그 밖은 장면 팔레트를 쓴다. */
internal class SceneInk(
    val palette: LearnRunDistanceScene,
    val white: Color,
)

internal inline fun DrawScope.inSceneUnits(
    unit: Float,
    crossinline block: DrawScope.() -> Unit,
) = withTransform({ scale(unit, unit, Offset.Zero) }) { block() }

/** 하늘·지평선 빛·별·구름·섬·다리. 거리와 상관없이 늘 같은 그림이다. */
internal fun DrawScope.drawSceneBackground(
    layout: DistanceSceneLayout,
    ink: SceneInk,
    unit: Float,
) = inSceneUnits(unit) {
    val p = ink.palette
    val w = layout.width
    val zones = p.islandZones
    val centers = layout.islands.map { ((it.xL + it.xR) / 2 + DX / 2) / w }
    val spaceStart = (layout.groundEnd + 80) / w
    // 하늘: 섬마다 그 지형 하늘색, 마지막 섬 뒤로 우주.
    val sky =
        listOf(0f to zones.first().sky) + layout.islands.mapIndexed { i, s -> centers[i] to zones[s.zone].sky } +
            listOf(spaceStart to p.spaceSkyMid, 1f to p.spaceSkyDeep)
    drawRect(Brush.horizontalGradient(*sky.toTypedArray(), startX = 0f, endX = w), size = Size(w, H))
    // 지평선 빛: 가로로는 지형 지평선 색, 세로로는 아래 60%만 차오른다.
    val last = zones[layout.islands.last().zone].horizon
    val glow =
        listOf(0f to zones.first().horizon) + layout.islands.mapIndexed { i, s -> centers[i] to zones[s.zone].horizon } +
            listOf((layout.groundEnd + 10) / w to last.copy(alpha = 0.4f), spaceStart to last.copy(alpha = 0f))
    drawRect(HorizonGlowBrush(glow, w, ink.white), size = Size(w, H))

    layout.stars.forEach { drawCircle(p.star, it.radius, Offset(it.x, it.y), alpha = it.alpha) }
    CLOUDS.forEach { (x, y, r, a) -> cloud(x, y, r, p.cloud, a) }
    layout.islands.forEachIndexed { k, island -> island(layout, island, k, ink) }
    layout.islands.zipWithNext().forEach { (a, b) -> bridge(layout, a, b, p) }
}

/** 지나온 구간 강조, 길 점선·지나온 길, 비행 자국, 대상마다 점, 지형 소품, '나' 발밑 그림자. */
@Suppress("LongParameterList")
internal fun DrawScope.drawScenePath(
    layout: DistanceSceneLayout,
    ink: SceneInk,
    unit: Float,
    total: Double,
    walkedX: Float,
    fresh: Collection<String>,
    shadowX: Float?,
) = inSceneUnits(unit) {
    val p = ink.palette
    val mx = layout.markerX(total)
    val n = layout.nextSlotIndex(total)
    val path = Path().apply { layout.path.forEachIndexed { i, pt -> if (i == 0) moveTo(pt.x, pt.y) else lineTo(pt.x, pt.y) } }
    // 지난 대상 ~ 다음 대상 구간을 굵게 깐다. 우주에 있으면 두지 않는다.
    if (n != -1 && !layout.isFlying(mx)) {
        val prevX = if (n > 0) layout.slots[n - 1].x else layout.pathStartX
        val right = minOf(layout.slots[n].x, layout.groundEnd)
        clipRect(prevX, 0f, maxOf(prevX, right), H) {
            drawPath(path, p.path, alpha = 0.28f, style = Stroke(10f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
    drawPath(
        path,
        p.pathTrailDash,
        alpha = 0.9f,
        style = Stroke(2.4f, cap = StrokeCap.Round, join = StrokeJoin.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(5f, 6f))),
    )
    clipRect(0f, 0f, maxOf(0f, walkedX), H) {
        drawPath(path, p.path, style = Stroke(3.2f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
    // 우주 비행 자국
    val flight = Path().apply { layout.flightTrail.forEachIndexed { i, pt -> if (i == 0) moveTo(pt.x, pt.y) else lineTo(pt.x, pt.y) } }
    drawPath(
        flight,
        p.pathTrailDash,
        alpha = 0.38f,
        style = Stroke(2f, cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(1.5f, 7f))),
    )
    clipRect(0f, 0f, maxOf(0f, walkedX), H) {
        drawPath(flight, p.flightTrail, alpha = 0.85f, style = Stroke(2.6f, cap = StrokeCap.Round))
    }
    layout.slots.filter { layout.isFlying(it.x) }.forEach { s ->
        val passed = total >= s.meters && s.key !in fresh
        val c = Offset(s.x, layout.trailY(s.x))
        drawCircle(if (passed) p.flightTrail else p.flightPostEmpty, 3.4f, c)
        drawCircle(p.flightTrail, 3.4f, c, style = Stroke(1.4f))
    }
    // 길 위 대상 점. 지난 대상·다음 대상은 크게.
    layout.slots.filter { it.x <= layout.groundEnd - 10 }.forEachIndexed { i, s ->
        val passed = total >= s.meters && s.key !in fresh
        val edge = i == n || i == n - 1
        val r = if (edge) 5f else 3.4f
        val c = Offset(s.x, layout.pathY(s.x))
        drawCircle(if (passed) p.path else ink.white, r, c)
        drawCircle(if (passed) ink.white else p.path, r, c, style = Stroke(if (edge) 2f else 1.4f))
    }
    layout.decoXs.forEach { deco(layout, it, ink) }
    if (shadowX != null) {
        val y = layout.pathY(shadowX) + 1
        drawOval(p.shadow, Offset(shadowX - 13f, y - 3f), Size(26f, 6f), alpha = 0.2f)
    }
}

// 구름 다섯 개: x, y, 반지름, 불투명도
private val CLOUDS =
    listOf(
        Cloud(40f, 34f, 12f, 0.95f),
        Cloud(250f, 52f, 10f, 0.9f),
        Cloud(470f, 30f, 11f, 0.8f),
        Cloud(700f, 60f, 9f, 0.55f),
        Cloud(930f, 44f, 8f, 0.35f),
    )

private data class Cloud(
    val x: Float,
    val y: Float,
    val r: Float,
    val alpha: Float,
)

private fun DrawScope.cloud(
    x: Float,
    y: Float,
    r: Float,
    color: Color,
    alpha: Float,
) {
    drawCircle(color, r, Offset(x, y), alpha = alpha)
    drawCircle(color, r * 0.75f, Offset(x - r, y + r * 0.3f), alpha = alpha)
    drawCircle(color, r * 0.7f, Offset(x + r * 0.9f, y + r * 0.35f), alpha = alpha)
}

/** 가로 지평선 색에 세로 페이드(위 40%는 투명, 아래로 0.95까지)를 곱한 붓. 레이어를 따로 열지 않는다. */
private class HorizonGlowBrush(
    private val stops: List<Pair<Float, Color>>,
    private val width: Float,
    private val fade: Color,
) : ShaderBrush() {
    override fun createShader(size: Size): Shader {
        val horizontal =
            LinearGradientShader(Offset.Zero, Offset(width, 0f), stops.map { it.second }, stops.map { it.first })
        val vertical =
            LinearGradientShader(
                Offset.Zero,
                Offset(0f, H),
                listOf(fade.copy(alpha = 0f), fade.copy(alpha = 0f), fade.copy(alpha = 0.95f)),
                listOf(0f, 0.4f, 1f),
            )
        return ComposeShader(horizontal, vertical, PorterDuff.Mode.DST_IN)
    }
}

private fun polyline(points: List<Offset>): Path =
    Path().apply { points.forEachIndexed { i, o -> if (i == 0) moveTo(o.x, o.y) else lineTo(o.x, o.y) } }

private fun DrawScope.poly(
    color: Color,
    points: List<Offset>,
    alpha: Float = 1f,
) {
    val path =
        Path().apply {
            points.forEachIndexed { i, o -> if (i == 0) moveTo(o.x, o.y) else lineTo(o.x, o.y) }
            close()
        }
    drawPath(path, color, alpha = alpha)
}

/** 같은 면을 검정으로 (1 - [factor])만큼 덮어 시안의 shade(색, factor)와 같은 어두운 면을 만든다. */
private fun DrawScope.shaded(
    color: Color,
    shade: Color,
    factor: Float,
    points: List<Offset>,
) {
    poly(color, points)
    poly(shade, points, alpha = 1f - factor)
}

private fun DrawScope.island(
    layout: DistanceSceneLayout,
    s: SceneIsland,
    k: Int,
    ink: SceneInk,
) {
    val p = ink.palette
    val z = p.islandZones[s.zone]
    val (xL, xR) = s.xL to s.xR
    val (yF, yB) = s.yF to s.yB
    val cx = (xL + xR) / 2 + DX / 2
    val rx = (xR - xL) / 2.2f
    drawOval(p.shadow, Offset(cx - rx, H - 4 - 3.5f), Size(rx * 2, 7f), alpha = 0.07f)
    poly(z.rock, layout.rockOutline(s, k).map { Offset(it.x, it.y) })
    shaded(z.rock, p.iconShade, 0.78f, listOf(Offset(xR, yF + BAND), Offset(xR + DX, yB + BAND), Offset(xR + DX * 0.4f, yF + BAND + 26)))
    poly(z.soil, listOf(Offset(xL, yF), Offset(xR, yF), Offset(xR, yF + BAND), Offset(xL, yF + BAND)))
    shaded(z.soil, p.iconShade, 0.86f, listOf(Offset(xR, yF), Offset(xR + DX, yB), Offset(xR + DX, yB + BAND), Offset(xR, yF + BAND)))
    poly(z.top, listOf(Offset(xL, yF), Offset(xL + DX, yB), Offset(xR + DX, yB), Offset(xR, yF)))
    poly(z.lip, listOf(Offset(xL, yF), Offset(xR, yF), Offset(xR, yF + BAND / 3), Offset(xL, yF + BAND / 3)))
    drawLine(ink.white, Offset(xL + DX, yB + 0.5f), Offset(xR + DX, yB + 0.5f), strokeWidth = 1.2f, alpha = 0.45f)
}

/** 섬 사이 밧줄 다리: 살짝 처진 널빤지 길과 위쪽 밧줄. */
private fun DrawScope.bridge(
    layout: DistanceSceneLayout,
    a: SceneIsland,
    b: SceneIsland,
    p: LearnRunDistanceScene,
) {
    val x1 = a.xR + DX * LANE + 2
    val y1 = layout.laneY(a) + 1
    val x2 = b.xL + DX * LANE - 2
    val y2 = layout.laneY(b) + 1
    val sag = maxOf(y1, y2) + 6

    fun sagging(lift: Float) =
        Path().apply {
            moveTo(x1, y1 - lift)
            quadraticTo((x1 + x2) / 2, sag - lift, x2, y2 - lift)
        }
    drawPath(sagging(7f), p.bridgeRope, style = Stroke(1f))
    drawPath(sagging(0f), p.bridgeRope, style = Stroke(7f, cap = StrokeCap.Round))
    drawPath(sagging(0f), p.bridgePlank, style = Stroke(5f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(3f, 2f))))
    drawLine(p.bridgeRope, Offset(x1, y1 - 7), Offset(x1, y1), strokeWidth = 1.4f)
    drawLine(p.bridgeRope, Offset(x2, y2 - 7), Offset(x2, y2), strokeWidth = 1.4f)
}

// 지형별 소품(나무·소나무·선인장·바위·눈 쌓인 소나무). 섬 순서와 같다.
// 시안의 그늘 초록(#5E9A4E·#4F8F45)은 토큰이 없어 iconGreenDark 위에 검정을 덮고,
// 눈 소나무 잎(#8FB8A0·#5E8A78)은 iconGreenDark 위에 iconSnowLight를 덮어 가깝게 맞춘다.
private fun DrawScope.deco(
    layout: DistanceSceneLayout,
    x: Float,
    ink: SceneInk,
) {
    val island = layout.islandAt(x) ?: return
    val p = ink.palette
    val y = layout.baseY(x) - 4
    val leaf = p.iconGreenDark
    when (island.zone) {
        0 -> {
            drawRect(p.islandZones[3].rock, Offset(x - 1.5f, y - 12), Size(3f, 12f))
            drawCircle(leaf, 7f, Offset(x, y - 17))
            drawArc(p.iconShade, -90f, 180f, true, Offset(x - 7, y - 24), Size(14f, 14f), alpha = LEAF_SHADE)
        }

        1 -> {
            drawRect(p.islandZones[1].rock, Offset(x - 1.5f, y - 8), Size(3f, 8f))
            poly(leaf, listOf(Offset(x, y - 30), Offset(x - 9, y - 7), Offset(x, y - 9)))
            shaded(leaf, p.iconShade, 1f - PINE_SHADE, listOf(Offset(x, y - 30), Offset(x + 9, y - 7), Offset(x, y - 9)))
        }

        2 -> {
            drawRoundRect(leaf, Offset(x - 3, y - 22), Size(6f, 22f), CornerRadius(3f))
            drawRoundRect(p.iconShade, Offset(x, y - 22), Size(3f, 22f), CornerRadius(1.5f), alpha = LEAF_SHADE)
            val arm = Stroke(4f, cap = StrokeCap.Round)
            drawPath(polyline(listOf(Offset(x - 3, y - 12), Offset(x - 8, y - 12), Offset(x - 8, y - 19))), leaf, style = arm)
            val right = polyline(listOf(Offset(x + 3, y - 15), Offset(x + 8, y - 15), Offset(x + 8, y - 21)))
            drawPath(right, leaf, style = arm)
            drawPath(right, p.iconShade, alpha = LEAF_SHADE, style = arm)
        }

        3 -> {
            poly(p.islandZones[3].soil, listOf(Offset(x - 10, y + 1), Offset(x - 7, y - 9), Offset(x, y - 13), Offset(x, y + 3)))
            poly(p.islandZones[3].rock, listOf(Offset(x, y - 13), Offset(x + 8, y - 7), Offset(x + 10, y + 1), Offset(x, y + 3)))
        }

        else -> {
            drawRect(p.iconSnowDark, Offset(x - 1.5f, y - 8), Size(3f, 8f))
            val left = listOf(Offset(x, y - 30), Offset(x - 9, y - 7), Offset(x, y - 9))
            val right = listOf(Offset(x, y - 30), Offset(x + 9, y - 7), Offset(x, y - 9))
            poly(leaf, left)
            poly(p.iconSnowLight, left, alpha = SNOW_TINT)
            poly(leaf, right)
            poly(p.iconSnowLight, right, alpha = SNOW_TINT)
            poly(p.iconShade, right, alpha = PINE_SHADE)
            poly(ink.white, listOf(Offset(x, y - 30), Offset(x - 4, y - 20), Offset(x, y - 22), Offset(x + 4, y - 20)))
        }
    }
}

private const val LEAF_SHADE = 0.18f
private const val PINE_SHADE = 0.3f
private const val SNOW_TINT = 0.35f
