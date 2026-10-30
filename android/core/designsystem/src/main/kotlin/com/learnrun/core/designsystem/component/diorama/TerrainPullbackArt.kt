package com.learnrun.core.designsystem.component.diorama

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import kotlin.math.max

// 지형 넘기기 카드 10장의 그림. 좌표는 모두 원본 390×600 캔버스 기준이다.
// 빛은 왼쪽 위에서 온다고 보고, 원래 색 위에 공용 음영(구·옆면·세로·땅)을 덧칠하거나 그늘진 면을 따로 칠해 입체감을 낸다.

internal const val TERRAIN_COUNT = 10
private const val GROUND_Y = 470f

private val Ink = Color(0xFF141A2E)
private val White = Color.White

// ---------- 공용 음영 ----------

/** 구: 왼쪽 위가 밝고 오른쪽 아래로 갈수록 어둡다. */
internal fun ballShade(
    left: Float,
    top: Float,
    width: Float,
    height: Float,
): Brush =
    Brush.radialGradient(
        0f to White.copy(alpha = 0.55f),
        0.42f to White.copy(alpha = 0f),
        0.72f to Ink.copy(alpha = 0.08f),
        1f to Ink.copy(alpha = 0.3f),
        center = Offset(left + 0.34f * width, top + 0.3f * height),
        radius = 0.78f * max(width, height),
    )

/** 세로로 선 물체의 옆면: 왼쪽이 밝고 오른쪽이 어둡다. */
internal fun sideShade(
    left: Float,
    width: Float,
): Brush =
    Brush.horizontalGradient(
        0f to White.copy(alpha = 0.3f),
        0.45f to White.copy(alpha = 0f),
        0.55f to Ink.copy(alpha = 0f),
        1f to Ink.copy(alpha = 0.28f),
        startX = left,
        endX = left + width,
    )

/** 언덕·바다처럼 넓은 면: 위가 밝고 아래가 어둡다. */
private fun vertShade(
    top: Float,
    bottom: Float,
): Brush =
    Brush.verticalGradient(
        0f to White.copy(alpha = 0.28f),
        0.35f to White.copy(alpha = 0f),
        1f to Ink.copy(alpha = 0.18f),
        startY = top,
        endY = bottom,
    )

/** 땅: 윗선에 밝은 띠, 바로 아래 옅은 그늘. */
private val GroundShade =
    Brush.verticalGradient(
        0f to White.copy(alpha = 0.4f),
        0.05f to White.copy(alpha = 0f),
        0.08f to Ink.copy(alpha = 0.1f),
        0.6f to Ink.copy(alpha = 0.04f),
        1f to Ink.copy(alpha = 0f),
        startY = GROUND_Y,
        endY = PULLBACK_H,
    )

// ---------- 그리기 도우미 ----------

internal fun DrawScope.box(
    x: Float,
    y: Float,
    w: Float,
    h: Float,
    color: Color,
) = drawRect(color, Offset(x, y), Size(w, h))

internal fun DrawScope.box(
    x: Float,
    y: Float,
    w: Float,
    h: Float,
    brush: Brush,
    alpha: Float = 1f,
) = drawRect(brush, Offset(x, y), Size(w, h), alpha = alpha)

internal fun DrawScope.roundBox(
    x: Float,
    y: Float,
    w: Float,
    h: Float,
    r: Float,
    color: Color,
) = drawRoundRect(color, Offset(x, y), Size(w, h), CornerRadius(r))

internal fun DrawScope.roundBox(
    x: Float,
    y: Float,
    w: Float,
    h: Float,
    r: Float,
    brush: Brush,
) = drawRoundRect(brush, Offset(x, y), Size(w, h), CornerRadius(r))

/** 둥근 막대에 옆면 음영까지 입힌다. */
internal fun DrawScope.shadedBox(
    x: Float,
    y: Float,
    w: Float,
    h: Float,
    r: Float,
    color: Color,
) {
    roundBox(x, y, w, h, r, color)
    roundBox(x, y, w, h, r, sideShade(x, w))
}

internal fun DrawScope.oval(
    cx: Float,
    cy: Float,
    rx: Float,
    ry: Float,
    color: Color,
    alpha: Float = 1f,
) = drawOval(color, Offset(cx - rx, cy - ry), Size(rx * 2, ry * 2), alpha = alpha)

internal fun DrawScope.oval(
    cx: Float,
    cy: Float,
    rx: Float,
    ry: Float,
    brush: Brush,
    alpha: Float = 1f,
) = drawOval(brush, Offset(cx - rx, cy - ry), Size(rx * 2, ry * 2), alpha = alpha)

/** 색을 칠하고 구 음영을 덧칠한 타원. */
internal fun DrawScope.ball(
    cx: Float,
    cy: Float,
    rx: Float,
    ry: Float = rx,
    color: Color,
) {
    oval(cx, cy, rx, ry, color)
    oval(cx, cy, rx, ry, ballShade(cx - rx, cy - ry, rx * 2, ry * 2))
}

internal fun DrawScope.poly(
    color: Color,
    vararg xy: Float,
) {
    val path = Path()
    path.moveTo(xy[0], xy[1])
    var i = 2
    while (i < xy.size) {
        path.lineTo(xy[i], xy[i + 1])
        i += 2
    }
    path.close()
    drawPath(path, color)
}

internal fun DrawScope.stroke(
    x1: Float,
    y1: Float,
    x2: Float,
    y2: Float,
    color: Color,
    width: Float,
    alpha: Float = 1f,
) = drawLine(color, Offset(x1, y1), Offset(x2, y2), width, StrokeCap.Round, alpha = alpha)

/** 한 번 굽은 선(SVG `Q`). */
internal fun DrawScope.curve(
    x1: Float,
    y1: Float,
    cx: Float,
    cy: Float,
    x2: Float,
    y2: Float,
    color: Color,
    width: Float,
    alpha: Float = 1f,
) {
    val path = Path()
    path.moveTo(x1, y1)
    path.quadraticTo(cx, cy, x2, y2)
    drawPath(path, color, alpha = alpha, style = Stroke(width, cap = StrokeCap.Round))
}

private fun DrawScope.groundShade() = box(0f, GROUND_Y, PULLBACK_W, PULLBACK_H - GROUND_Y, GroundShade)

private fun DrawScope.ground(color: Color) = box(0f, GROUND_Y, PULLBACK_W, PULLBACK_H - GROUND_Y, color)

// 언덕: (0,top) → Q(c1) → mid → T → (390,end) 아래로 닫는다. T는 앞 조절점을 mid에 대해 뒤집은 점이다.
private fun hill(
    startY: Float,
    c1x: Float,
    c1y: Float,
    midX: Float,
    midY: Float,
    endY: Float,
): Path =
    Path().apply {
        moveTo(0f, startY)
        quadraticTo(c1x, c1y, midX, midY)
        quadraticTo(2 * midX - c1x, 2 * midY - c1y, PULLBACK_W, endY)
        lineTo(PULLBACK_W, 480f)
        lineTo(0f, 480f)
        close()
    }

// 계단 모양 절벽: x·y를 번갈아 받아 H·V로 잇고 아래로 닫는다.
private fun mesa(
    startY: Float,
    vararg hv: Float,
): Path =
    Path().apply {
        moveTo(0f, startY)
        var y = startY
        var i = 0
        while (i < hv.size) {
            lineTo(hv[i], y)
            y = hv[i + 1]
            lineTo(hv[i], y)
            i += 2
        }
        lineTo(PULLBACK_W, y)
        lineTo(PULLBACK_W, 480f)
        lineTo(0f, 480f)
        close()
    }

// ---------- 지형 ----------

internal fun DrawScope.drawTerrain(
    index: Int,
    t: Float,
) {
    when (index) {
        0 -> city(t)
        1 -> riverside(t)
        2 -> forest(t)
        3 -> sea(t)
        4 -> desert(t)
        5 -> canyon(t)
        6 -> snowfield(t)
        7 -> snowMountain(t)
        8 -> sky(t)
        else -> space(t)
    }
}

private fun DrawScope.city(t: Float) {
    far(t) {
        val face = Color(0xFFC9D3EB)
        val shade = Color(0xFFB6C1DF)
        box(0f, 290f, 50f, 190f, face)
        box(58f, 240f, 40f, 240f, face)
        box(104f, 310f, 56f, 170f, face)
        box(240f, 260f, 46f, 220f, face)
        box(296f, 300f, 70f, 180f, face)
        box(34f, 290f, 16f, 190f, shade)
        box(86f, 240f, 12f, 240f, shade)
        box(142f, 310f, 18f, 170f, shade)
        box(272f, 260f, 14f, 220f, shade)
        box(344f, 300f, 22f, 180f, shade)
    }
    mid(t) {
        val face = Color(0xFF8E9CC4)
        val shade = Color(0xFF7381AE)
        val lit = Color(0xFFAEBADD)
        box(20f, 360f, 64f, 120f, face)
        box(140f, 320f, 54f, 160f, face)
        box(204f, 380f, 60f, 100f, face)
        box(300f, 350f, 66f, 130f, face)
        box(62f, 360f, 22f, 120f, shade)
        box(176f, 320f, 18f, 160f, shade)
        box(244f, 380f, 20f, 100f, shade)
        box(344f, 350f, 22f, 130f, shade)
        box(20f, 360f, 42f, 3f, lit)
        box(140f, 320f, 36f, 3f, lit)
        box(204f, 380f, 40f, 3f, lit)
        box(300f, 350f, 44f, 3f, lit)
        val window = Color(0xFFFFF6D8).copy(alpha = 0.85f)
        listOf(150f to 334f, 168f to 334f, 150f to 358f, 176f to 382f, 34f to 374f, 314f to 366f, 332f to 390f)
            .forEach { (x, y) -> box(x, y, 8f, 10f, window) }
    }
    near(t) {
        ground(Color(0xFFE4E8EE))
        box(0f, GROUND_Y, PULLBACK_W, 5f, Color(0xFFC9D0EA))
        listOf(10f, 110f, 210f, 310f).forEach { roundBox(it, 520f, 50f, 5f, 2f, White) }
        oval(90f, 473f, 11f, 2.5f, Ink, alpha = 0.14f)
        box(84f, 420f, 4f, 52f, Color(0xFF56607A))
        roundBox(74f, 416f, 20f, 5f, 2f, Color(0xFF56607A))
        box(84f, 420f, 1.5f, 52f, Color(0xFF8A93B0))
        box(74f, 420f, 20f, 1.5f, Color(0xFF3E4660))
    }
    groundShade()
}

private fun DrawScope.riverside(t: Float) {
    far(t) {
        val hill = hill(390f, 100f, 330f, 195f, 375f, 390f)
        drawPath(hill, Color(0xFFBFE3AE))
        drawPath(hill, vertShade(330f, 480f))
        oval(82f, 155f, 38f, 11f, Color(0xFFD6E3F0))
        oval(272f, 204f, 32f, 9f, Color(0xFFD6E3F0))
        oval(80f, 150f, 40f, 13f, White, alpha = 0.95f)
        oval(270f, 200f, 34f, 11f, White, alpha = 0.95f)
    }
    mid(t) {
        oval(45f, 470f, 22f, 3f, Ink, alpha = 0.12f)
        oval(232f, 470f, 20f, 3f, Ink, alpha = 0.12f)
        oval(332f, 470f, 14f, 2.5f, Ink, alpha = 0.12f)
        val trunk = Color(0xFF7A5A3A)
        val trunkShade = Color(0xFF5C432A)
        box(38f, 440f, 4f, 30f, trunk)
        box(228f, 440f, 4f, 30f, trunk)
        box(328f, 448f, 4f, 22f, trunk)
        box(40f, 440f, 2f, 30f, trunkShade)
        box(230f, 440f, 2f, 30f, trunkShade)
        box(330f, 448f, 2f, 22f, trunkShade)
        val leaf = Color(0xFF8CC377)
        ball(40f, 430f, 18f, color = leaf)
        ball(62f, 438f, 14f, color = leaf)
        ball(230f, 428f, 20f, color = leaf)
        ball(330f, 440f, 14f, color = leaf)
    }
    near(t) {
        ground(Color(0xFFD3EDC6))
        box(0f, 512f, PULLBACK_W, 46f, Color(0xFF2FA4D9).copy(alpha = 0.85f))
        box(0f, 512f, PULLBACK_W, 5f, Color(0xFF1B7FB3).copy(alpha = 0.6f))
        box(0f, 558f, PULLBACK_W, 3f, Color(0xFFA9D49A))
        curve(20f, 532f, 32f, 524f, 44f, 532f, White, 3f, alpha = 0.8f)
        curve(140f, 540f, 152f, 532f, 164f, 540f, White, 3f, alpha = 0.8f)
        curve(260f, 530f, 272f, 522f, 284f, 530f, White, 3f, alpha = 0.8f)
    }
    groundShade()
}

private fun DrawScope.forest(t: Float) {
    far(t) {
        val face = Color(0xFFA9D899)
        val shade = Color(0xFF93C784)
        listOf(Triple(0f, 40f, 330f), Triple(70f, 115f, 310f), Triple(150f, 190f, 340f), Triple(220f, 265f, 300f), Triple(300f, 345f, 330f))
            .forEach { (left, peak, top) ->
                val right = 2 * peak - left
                poly(face, left, 480f, peak, top, right, 480f)
                poly(shade, peak, top, right, 480f, peak, 480f)
            }
    }
    mid(t) {
        oval(54f, 476f, 44f, 4f, Ink, alpha = 0.12f)
        oval(199f, 476f, 48f, 4f, Ink, alpha = 0.12f)
        oval(334f, 476f, 42f, 4f, Ink, alpha = 0.12f)
        listOf(Triple(10f, 50f, 350f), Triple(150f, 195f, 330f), Triple(290f, 330f, 360f)).forEach { (left, peak, top) ->
            val right = 2 * peak - left
            poly(Color(0xFF2F9E5B), left, 476f, peak, top, right, 476f)
            poly(Color(0xFF1F7A44), peak, top, right, 476f, peak, 476f)
            poly(Color(0xFF4CB874), peak, top, peak - 6f, top + 20f, peak, top + 22f)
        }
    }
    near(t) {
        ground(Color(0xFFC6E4B8))
        listOf(Triple(30f, 6f, 14f), Triple(120f, 5f, 11f), Triple(220f, 6f, 14f), Triple(320f, 5f, 11f)).forEach { (x, half, h) ->
            poly(Color(0xFF74B262), x, GROUND_Y, x + half, GROUND_Y - h, x + half * 2, GROUND_Y)
            poly(Color(0xFF5A9A4B), x + half, GROUND_Y - h, x + half * 2, GROUND_Y, x + half, GROUND_Y)
        }
    }
    groundShade()
}

private fun DrawScope.sea(t: Float) {
    box(0f, 330f, PULLBACK_W, 150f, Color(0xFF8CCBEE))
    box(0f, 330f, PULLBACK_W, 150f, vertShade(330f, 480f))
    far(t) {
        poly(White, 290f, 330f, 300f, 290f, 300f, 330f)
        poly(Color(0xFFD9E4F0), 302f, 330f, 302f, 296f, 318f, 330f)
        poly(Color(0xFF3E4660), 284f, 330f, 324f, 330f, 318f, 337f, 290f, 337f)
        box(290f, 335f, 28f, 2f, Color(0xFF262C44))
        oval(92f, 175f, 42f, 11f, Color(0xFFD6E3F0))
        oval(90f, 170f, 44f, 13f, White, alpha = 0.95f)
    }
    mid(t) {
        // 물결: 같은 크기 혹 두 개를 잇는다(SVG `q … t …`).
        fun wave(
            x: Float,
            y: Float,
            humps: Int,
        ) {
            val path = Path()
            path.moveTo(x, y)
            for (k in 0 until humps) {
                val sx = x + 40f * k
                path.quadraticTo(sx + 20f, if (k % 2 == 0) y - 12f else y + 12f, sx + 40f, y)
            }
            drawPath(path, White, alpha = 0.8f, style = Stroke(5f, cap = StrokeCap.Round))
        }
        wave(20f, 380f, 2)
        wave(200f, 400f, 2)
        wave(90f, 440f, 2)
        wave(280f, 450f, 1)
    }
    near(t) {
        ground(Color(0xFFEED7A8))
        val foam =
            Path().apply {
                moveTo(0f, GROUND_Y)
                quadraticTo(49f, 460f, 98f, GROUND_Y)
                quadraticTo(147f, 480f, 196f, GROUND_Y)
                quadraticTo(245f, 460f, 294f, GROUND_Y)
                quadraticTo(343f, 480f, PULLBACK_W, GROUND_Y)
                close()
            }
        drawPath(foam, White, alpha = 0.7f)
        val pebble = Color(0xFFD9B98A)
        ball(60f, 500f, 3f, color = pebble)
        ball(200f, 510f, 2.5f, color = pebble)
        ball(330f, 496f, 3f, color = pebble)
    }
    groundShade()
}

private fun DrawScope.desert(t: Float) {
    oval(300f, 170f, 40f, 40f, Color(0xFFFFF1C9))
    far(t) {
        val dune = hill(400f, 110f, 330f, 195f, 385f, 400f)
        drawPath(dune, Color(0xFFEACB91))
        val lee =
            Path().apply {
                moveTo(110f, 358f)
                quadraticTo(160f, 352f, 195f, 385f)
                quadraticTo(230f, 418f, 290f, 404f)
                quadraticTo(220f, 410f, 180f, 398f)
                quadraticTo(150f, 372f, 110f, 358f)
                close()
            }
        drawPath(lee, Color(0xFFD9B27A), alpha = 0.7f)
        drawPath(dune, vertShade(330f, 480f))
    }
    mid(t) {
        val dune = hill(450f, 140f, 410f, 260f, 448f, 450f)
        drawPath(dune, Color(0xFFE4BA84))
        val lee =
            Path().apply {
                moveTo(140f, 430f)
                quadraticTo(210f, 432f, 260f, 448f)
                quadraticTo(310f, 464f, 340f, 456f)
                quadraticTo(270f, 462f, 230f, 452f)
                quadraticTo(190f, 438f, 140f, 430f)
                close()
            }
        drawPath(lee, Color(0xFFCC9F68), alpha = 0.75f)
        drawPath(dune, vertShade(410f, 480f))
    }
    near(t) {
        ground(Color(0xFFF6E3B9))
        oval(108f, 473f, 16f, 3f, Ink, alpha = 0.14f)
        val cactus = Color(0xFF2F9E5B)
        shadedBox(96f, 420f, 10f, 52f, 5f, cactus)
        shadedBox(84f, 432f, 8f, 20f, 4f, cactus)
        shadedBox(110f, 426f, 8f, 18f, 4f, cactus)
    }
    groundShade()
}

private fun DrawScope.canyon(t: Float) {
    far(t) {
        val cliff = mesa(330f, 90f, 300f, 150f, 350f, 240f, 290f, 300f, 330f)
        drawPath(cliff, Color(0xFFE3AA86))
        box(150f, 300f, 10f, 50f, Color(0xFFCF9170))
        box(300f, 290f, 10f, 40f, Color(0xFFCF9170))
        val lit = Color(0xFFF2C6A6)
        box(0f, 330f, 90f, 3f, lit)
        box(90f, 300f, 60f, 3f, lit)
        box(150f, 350f, 90f, 3f, lit)
        box(240f, 290f, 60f, 3f, lit)
        box(300f, 330f, 90f, 3f, lit)
        stroke(0f, 395f, PULLBACK_W, 395f, Color(0xFFCF9170), 2f, alpha = 0.55f)
        stroke(0f, 435f, PULLBACK_W, 435f, Color(0xFFCF9170), 2f, alpha = 0.55f)
        drawPath(cliff, vertShade(290f, 480f))
    }
    mid(t) {
        val cliff = mesa(420f, 60f, 380f, 130f, 430f, 200f, 400f, 290f, 440f, 340f, 420f)
        drawPath(cliff, Color(0xFFD98860))
        box(130f, 380f, 10f, 50f, Color(0xFFBE6F4A))
        box(290f, 400f, 10f, 40f, Color(0xFFBE6F4A))
        val lit = Color(0xFFEBA47E)
        box(0f, 420f, 60f, 3f, lit)
        box(60f, 380f, 70f, 3f, lit)
        box(130f, 430f, 70f, 3f, lit)
        box(200f, 400f, 90f, 3f, lit)
        box(290f, 440f, 50f, 3f, lit)
        box(340f, 420f, 50f, 3f, lit)
        stroke(0f, 458f, PULLBACK_W, 458f, Color(0xFFBE6F4A), 2f, alpha = 0.6f)
        drawPath(cliff, vertShade(380f, 480f))
    }
    near(t) {
        ground(Color(0xFFB66141))
        ball(70f, 474f, 16f, 8f, Color(0xFF8E4A30))
        ball(260f, 476f, 12f, 6f, Color(0xFF8E4A30))
    }
    groundShade()
    tumbleweed(t)
}

// 협곡 회전초: 협곡 카드가 앞에 선 2.4초 중 한 번만, 땅보다 빠르게 1.44초에 오른쪽에서 왼쪽으로 굴러가며 통통 튄다.
private fun DrawScope.tumbleweed(t: Float) {
    val local = (t + CANYON_OFFSET_MS) % PULLBACK_CYCLE_MS
    val x =
        when {
            local < 240f -> 430f
            local < 1_680f -> 430f - 480f * (local - 240f) / 1_440f
            else -> return
        }
    val hop = Bounce.transform(pingPong(t, 300f))
    val spin = -360f * ((t % 500f) / 500f)
    translate(x, 456f) {
        val squash = 1f - 0.4f * hop
        oval(0f, 15f, 13f * squash, 3f, Ink, alpha = 0.22f - 0.12f * hop)
        translate(0f, -22f * hop) {
            rotate(spin, pivot = Offset.Zero) {
                ball(0f, 0f, 14f, color = Color(0xFFC99A5E))
                val twig = Color(0xFF8E6436)
                curve(-12f, -4f, 0f, -14f, 12f, -2f, twig, 1.4f)
                curve(-10f, 6f, 2f, -6f, 13f, 5f, twig, 1.4f)
                curve(-6f, -12f, 8f, -2f, -2f, 13f, twig, 1.4f)
                curve(5f, -13f, -9f, -1f, 6f, 12f, twig, 1.4f)
                curve(-13f, 1f, -2f, 10f, 9f, -10f, twig, 1.4f)
                val shine = Color(0xFFE2BE86)
                curve(-9f, -8f, -2f, -12f, 4f, -11f, shine, 1f)
                curve(-11f, -2f, -8f, -7f, -4f, -9f, shine, 1f)
            }
        }
    }
}

private fun DrawScope.snowfield(t: Float) {
    far(t) {
        val drift = hill(410f, 130f, 360f, 195f, 395f, 410f)
        drawPath(drift, Color(0xFFDCE8F5))
        drawPath(drift, vertShade(360f, 480f))
        listOf(Triple(40f, 120f, 3f), Triple(120f, 200f, 2.5f), Triple(210f, 140f, 3f), Triple(300f, 230f, 2.5f), Triple(350f, 110f, 3f))
            .forEach { (x, y, r) -> oval(x, y, r, r, White) }
    }
    mid(t) {
        oval(84f, 470f, 26f, 3f, Ink, alpha = 0.1f)
        oval(278f, 470f, 30f, 3f, Ink, alpha = 0.1f)
        listOf(Triple(60f, 80f, 410f), Triple(250f, 274f, 400f)).forEach { (left, peak, top) ->
            val right = 2 * peak - left
            val capH = if (peak == 80f) 22f else 28f
            val capHalf = if (peak == 80f) 8f else 10f
            poly(Color(0xFF6FA3D8), left, 470f, peak, top, right, 470f)
            poly(Color(0xFF4F84BC), peak, top, right, 470f, peak, 470f)
            poly(White, peak, top, peak + capHalf, top + capH, peak - capHalf, top + capH)
            poly(Color(0xFFD4E0EE), peak, top, peak + capHalf, top + capH, peak, top + capH)
        }
    }
    near(t) {
        ground(Color(0xFFF1F6FC))
        oval(90f, 476f, 30f, 5f, Color(0xFFC4D6EB))
        oval(300f, 478f, 24f, 4f, Color(0xFFC4D6EB))
        oval(84f, 474.5f, 20f, 2.4f, White)
        oval(295f, 476.8f, 16f, 2f, White)
    }
    groundShade()
}

private fun DrawScope.snowMountain(t: Float) {
    far(t) {
        poly(Color(0xFF8E9CB6), -20f, 480f, 100f, 220f, 220f, 480f)
        poly(Color(0xFF74829E), 100f, 220f, 220f, 480f, 100f, 480f)
        poly(White, 100f, 220f, 136f, 300f, 118f, 292f, 100f, 312f, 82f, 294f, 66f, 302f)
        poly(Color(0xFFD3DEEE), 100f, 220f, 136f, 300f, 118f, 292f, 100f, 312f)
        poly(Color(0xFFA3B2CC), 170f, 480f, 290f, 240f, 410f, 480f)
        poly(Color(0xFF8796B2), 290f, 240f, 410f, 480f, 290f, 480f)
        poly(White, 290f, 240f, 326f, 312f, 308f, 304f, 290f, 322f, 272f, 306f, 254f, 314f)
        poly(Color(0xFFD3DEEE), 290f, 240f, 326f, 312f, 308f, 304f, 290f, 322f)
    }
    mid(t) {
        poly(Color(0xFFB5C8E2), 40f, 480f, 120f, 360f, 200f, 480f)
        poly(Color(0xFF9AAFCD), 120f, 360f, 200f, 480f, 120f, 480f)
        poly(Color(0xFFC4D6EB), 240f, 480f, 310f, 380f, 380f, 480f)
        poly(Color(0xFFA9BFDB), 310f, 380f, 380f, 480f, 310f, 480f)
    }
    near(t) {
        ground(Color(0xFFE4ECF7))
        poly(Color(0xFFB5C8E2), 60f, 472f, 70f, 460f, 80f, 472f)
        poly(Color(0xFFB5C8E2), 250f, 472f, 262f, 458f, 274f, 472f)
        poly(Color(0xFF93A8C7), 70f, 460f, 80f, 472f, 70f, 472f)
        poly(Color(0xFF93A8C7), 262f, 458f, 274f, 472f, 262f, 472f)
    }
    groundShade()
}

private fun DrawScope.sky(t: Float) {
    far(t) {
        oval(82f, 186f, 56f, 14f, Color(0xFFC9DEF4), alpha = 0.6f)
        oval(282f, 246f, 66f, 16f, Color(0xFFC9DEF4), alpha = 0.6f)
        oval(80f, 180f, 60f, 17f, White, alpha = 0.6f)
        oval(280f, 240f, 70f, 19f, White, alpha = 0.6f)
    }
    mid(t) {
        oval(64f, 358f, 68f, 20f, Color(0xFFB9D3EE))
        oval(294f, 398f, 78f, 22f, Color(0xFFB9D3EE))
        oval(60f, 350f, 70f, 22f, White)
        oval(100f, 338f, 44f, 24f, White)
        oval(290f, 390f, 80f, 24f, White)
        oval(100f, 338f, 44f, 24f, ballShade(56f, 314f, 88f, 48f), alpha = 0.7f)
    }
    near(t) {
        val shade = Color(0xFFD2E4F7)
        box(0f, 490f, PULLBACK_W, 110f, shade)
        listOf(Triple(44f, 490f, 20f), Triple(144f, 486f, 22f), Triple(254f, 490f, 20f), Triple(354f, 486f, 22f))
            .forEach { (x, y, ry) -> oval(x, y, if (ry == 20f) 56f else 60f, ry, shade) }
        box(0f, 482f, PULLBACK_W, 118f, White)
        listOf(Triple(40f, 482f, 20f), Triple(140f, 478f, 22f), Triple(250f, 482f, 20f), Triple(350f, 478f, 22f))
            .forEach { (x, y, ry) -> oval(x, y, if (ry == 20f) 56f else 60f, ry, White) }
    }
    box(0f, 500f, PULLBACK_W, 100f, vertShade(500f, 600f), alpha = 0.7f)
}

private fun DrawScope.space(t: Float) {
    far(t) {
        listOf(
            Triple(40f, 80f, 1.6f),
            Triple(110f, 150f, 1.2f),
            Triple(200f, 60f, 1.8f),
            Triple(330f, 120f, 1.4f),
            Triple(260f, 210f, 1.2f),
            Triple(60f, 260f, 1.6f),
            Triple(150f, 330f, 1.2f),
            Triple(350f, 300f, 1.6f),
            Triple(220f, 410f, 1.4f),
        ).forEach { (x, y, r) -> oval(x, y, r, r, White) }
    }
    mid(t) {
        // 고리는 행성 뒤로 도는 윗반과 앞으로 지나가는 아랫반을 나눠 그린다.
        val ring = Rect(194f, 312f, 386f, 348f)
        drawArc(Color(0xFF6A4CC8), 180f, 180f, false, ring.topLeft, ring.size, alpha = 0.8f, style = Stroke(5f))
        ball(290f, 330f, 56f, color = Color(0xFF4A50A8))
        curve(262f, 300f, 282f, 294f, 302f, 302f, Color(0xFF3A3F8F), 5f, alpha = 0.6f)
        curve(256f, 342f, 286f, 348f, 320f, 340f, Color(0xFF3A3F8F), 5f, alpha = 0.6f)
        drawArc(Color(0xFF9C7DFF), 0f, 180f, false, ring.topLeft, ring.size, alpha = 0.9f, style = Stroke(5f))
    }
    near(t) {
        ground(Color(0xFF22266A))
        oval(70f, 478f, 20f, 5f, Color(0xFF1A1E55))
        oval(250f, 482f, 14f, 4f, Color(0xFF1A1E55))
        oval(340f, 476f, 10f, 3f, Color(0xFF1A1E55))
        oval(72f, 481f, 16f, 2.4f, Color(0xFF3A3F8F))
        oval(251.5f, 484.5f, 11f, 1.8f, Color(0xFF3A3F8F))
        oval(341f, 478f, 8f, 1.4f, Color(0xFF3A3F8F))
    }
    groundShade()
}
