package com.learnrun.core.designsystem.component.diorama

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate

// 카드마다 한 명씩 있는 러너. 90×110 틀 안 좌표이고 카드의 (150,372)에 놓인다.
// 관절: 엉덩이 (44,58) · 무릎 (44,80) · 어깨 (50,30) · 팔꿈치 (50,44). 팔다리는 원통처럼 가로 음영을 준 둥근 막대다.
// 굵은 테두리 대신 원통 음영, 어두운 뒤쪽 팔다리, 오른쪽 아래로 비낀 그림자로 배경에서 띄운다.

internal const val RUNNER_LEFT = 150f
internal const val RUNNER_TOP = 372f
internal const val PULLBACK_CYCLE_MS = 24_000f

// 협곡 카드(6번째)가 앞에 서는 시각을 0으로 맞추는 값.
internal const val CANYON_OFFSET_MS = 12_000f

private const val SKY = 8
private const val SPACE = 9

// 한 걸음 0.6초(팔·다리는 반 박자씩 엇갈림), 우주는 3초. 하늘은 2.4초마다 오가며 매달려 흔들린다.
private const val STEP_MS = 600f
private const val SPACE_STEP_MS = 3_000f
private const val SPACE_HOP_MS = 1_500f
private const val DRIFT_HALF_MS = 2_400f
private const val SWAY_HALF_MS = 2_000f

private val Ink = Color(0xFF141A2E)
private val White = Color.White
private val EaseInOut = CubicBezierEasing(0.42f, 0f, 0.58f, 1f)
internal val Bounce = CubicBezierEasing(0f, 0f, 0.58f, 1f)

/** 0 → 1 → 0을 [halfMs]마다 오간다(CSS `alternate`). */
internal fun pingPong(
    t: Float,
    halfMs: Float,
): Float {
    val v = (t % (halfMs * 2)) / halfMs
    return if (v > 1f) 2f - v else v
}

/** 주기 안 위치 [p](0~1)에서 (위치, 값) 키프레임 사이를 [easing]으로 잇는다. */
private fun keyframes(
    p: Float,
    vararg frames: Pair<Float, Float>,
    easing: Easing = EaseInOut,
): Float {
    for (i in 0 until frames.lastIndex) {
        val (p0, v0) = frames[i]
        val (p1, v1) = frames[i + 1]
        if (p <= p1) {
            val u = if (p1 == p0) 1f else ((p - p0) / (p1 - p0)).coerceIn(0f, 1f)
            return v0 + (v1 - v0) * easing.transform(u)
        }
    }
    return frames.last().second
}

private fun phase(
    t: Float,
    period: Float,
    delay: Float = 0f,
): Float = ((t + delay) % period) / period

private fun lerp(
    a: Float,
    b: Float,
    f: Float,
) = a + (b - a) * f

/** 팔다리 각도(도). */
private class Pose(
    val thigh: Float,
    val shin: Float,
    val arm: Float,
    val forearm: Float,
)

private fun runPose(
    t: Float,
    period: Float,
    delay: Float,
): Pose {
    val p = phase(t, period, delay)
    return Pose(
        thigh = keyframes(p, 0f to -38f, 0.5f to 34f, 1f to -38f),
        shin = keyframes(p, 0f to 8f, 0.3f to 18f, 0.55f to 85f, 0.8f to 40f, 1f to 8f),
        arm = keyframes(p, 0f to 48f, 0.5f to -46f, 1f to 48f),
        forearm = keyframes(p, 0f to -58f, 0.5f to -104f, 1f to -58f),
    )
}

// 하늘: 풍선이 허리를 끌어올려 팔다리가 아래로 축 늘어진다.
private fun danglePose(
    t: Float,
    delay: Float,
): Pose {
    val f = EaseInOut.transform(pingPong(t + delay, DRIFT_HALF_MS))
    return Pose(thigh = lerp(14f, 30f, f), shin = lerp(6f, 22f, f), arm = lerp(-150f, -128f, f), forearm = lerp(-6f, -22f, f))
}

/** 몸통·팔다리 색. 뒤쪽 팔다리는 어둡게 눌러 앞쪽과 겹쳐도 깊이가 보인다. */
private class Skin(
    val light: Color,
    val mid: Color,
    val dark: Color,
) {
    fun back() = Skin(light.dim(), mid.dim(), dark.dim())

    private fun Color.dim() = Color(red * 0.62f, green * 0.62f, blue * 0.62f, alpha)

    // 원통: 왼쪽이 밝고 오른쪽으로 어두워진다. 막대 가운데 x를 기준으로 그 막대 좌표계에서 칠하므로 팔다리가 돌면 음영도 함께 돈다.
    fun cylinder(
        centerX: Float,
        halfWidth: Float,
    ) = Brush.horizontalGradient(0f to light, 0.38f to mid, 1f to dark, startX = centerX - halfWidth, endX = centerX + halfWidth)

    fun torso() = Brush.linearGradient(0f to light, 0.38f to mid, 1f to dark, start = Offset(40f, 44f), end = Offset(55f, 47.7f))

    fun head() =
        Brush.radialGradient(
            0f to light.copy(alpha = 1f),
            0.45f to mid,
            1f to dark,
            center = Offset(52.9f, 10.6f),
            radius = 17.6f,
        )
}

private val Pictogram = Skin(Color(0xFF6E7BB0), Color(0xFF3A4372), Ink)
private val Spacesuit = Skin(White, Color(0xFFE8ECF6), Color(0xFF97A1C0))

internal fun DrawScope.drawRunner(
    zone: Int,
    t: Float,
) {
    val skin = if (zone == SPACE) Spacesuit else Pictogram
    // 오른쪽 아래로 비낀 그림자를 먼저 옅게 깔고 그 위에 몸을 그린다.
    when (zone) {
        SKY -> {
            drawDrifter(t)
        }

        SPACE -> {
            drawLowGravity(t, skin)
        }

        else -> {
            val lift = -4f * EaseInOut.transform(pingPong(t, STEP_MS / 2))
            footShadow(1f - 0.2f * EaseInOut.transform(pingPong(t, STEP_MS / 2)), 0.22f)
            translate(0f, lift) {
                translate(2f, 3f) { body(zone, skin, runPose(t, STEP_MS, STEP_MS / 2), runPose(t, STEP_MS, 0f), silhouette = true) }
                body(zone, skin, runPose(t, STEP_MS, STEP_MS / 2), runPose(t, STEP_MS, 0f))
            }
        }
    }
}

private fun DrawScope.footShadow(
    scaleX: Float,
    alpha: Float,
) {
    scale(scaleX, 1f, pivot = Offset(45f, 104f)) { oval(45f, 104f, 20f, 4f, Ink, alpha = alpha) }
}

// 우주(0.5g): 1.5초 중 46~54%에 30만큼 떠 머물고, 오르내림은 일정한 속도로 느릿하다.
private fun DrawScope.drawLowGravity(
    t: Float,
    skin: Skin,
) {
    val p = phase(t, SPACE_HOP_MS)
    val up = keyframes(p, 0f to 0f, 0.46f to 1f, 0.54f to 1f, 0.94f to 0f, 1f to 0f, easing = { it })
    footShadow(1f - 0.55f * up, 0.22f - 0.12f * up)
    translate(0f, -30f * up) {
        val back = runPose(t, SPACE_STEP_MS, SPACE_STEP_MS / 2)
        val front = runPose(t, SPACE_STEP_MS, 0f)
        translate(2f, 3f) { body(SPACE, skin, back, front, silhouette = true) }
        body(SPACE, skin, back, front)
    }
}

// 하늘: 풍선에 매달려 떠간다. 허리 위(몸통·머리·팔)는 허리를 축으로 약 140° 돌아 "^" 모양이 된다.
private fun DrawScope.drawDrifter(t: Float) {
    val f = EaseInOut.transform(pingPong(t, DRIFT_HALF_MS))
    footShadow(0.4f, 0.08f)
    translate(0f, lerp(-40f, -52f, f)) {
        rotate(lerp(-5f, 4f, f), pivot = Offset(45f, 56f)) {
            val back = danglePose(t, DRIFT_HALF_MS / 2)
            val front = danglePose(t, 0f)
            val hang = lerp(134f, 146f, f)
            balloons(t)
            leg(Pictogram.back(), back)
            rotate(hang, pivot = Offset(44f, 58f)) {
                arm(Pictogram.back(), back)
                torsoAndHead(Pictogram)
                stroke(38f, 56f, 51f, 56f, Color(0xFFFF8A3D), 3.5f)
                stroke(38.5f, 54.9f, 50.5f, 54.9f, Color(0xFFFFC09A), 1f)
                arm(Pictogram, front)
            }
            leg(Pictogram, front)
        }
    }
}

private fun DrawScope.body(
    zone: Int,
    skin: Skin,
    backPose: Pose,
    frontPose: Pose,
    silhouette: Boolean = false,
) {
    if (silhouette) {
        // 그림자 실루엣: 같은 자세를 옅은 먹색 한 겹으로.
        val shadow = Skin(Ink.copy(alpha = 0.14f), Ink.copy(alpha = 0.14f), Ink.copy(alpha = 0.14f))
        arm(shadow, backPose)
        leg(shadow, backPose)
        stroke(51f, 30f, 44f, 58f, Ink, 13f, alpha = 0.14f)
        oval(56f, 15f, 11f, 11f, Ink, alpha = 0.14f)
        leg(shadow, frontPose)
        arm(shadow, frontPose)
        return
    }
    outfitBack(zone)
    arm(skin.back(), backPose, zone == SPACE)
    leg(skin.back(), backPose, zone == SPACE)
    torsoAndHead(skin)
    outfitFront(zone)
    leg(skin, frontPose, zone == SPACE)
    arm(skin, frontPose, zone == SPACE)
}

private fun DrawScope.torsoAndHead(skin: Skin) {
    drawLine(skin.torso(), Offset(51f, 30f), Offset(44f, 58f), 13f, StrokeCap.Round)
    drawCircle(skin.head(), 11f, Offset(56f, 15f))
}

private fun DrawScope.leg(
    skin: Skin,
    pose: Pose,
    boots: Boolean = false,
) {
    rotate(pose.thigh, pivot = Offset(44f, 58f)) {
        drawLine(skin.cylinder(44f, 5.5f), Offset(44f, 58f), Offset(44f, 80f), 10f, StrokeCap.Round)
        rotate(pose.shin, pivot = Offset(44f, 80f)) {
            drawLine(skin.cylinder(44f, 5.5f), Offset(44f, 80f), Offset(44f, 101f), 9f, StrokeCap.Round)
            if (boots) {
                stroke(44f, 95f, 45.5f, 101f, Color(0xFF6E7898), 10.5f)
                stroke(40f, 94f, 48f, 94f, Color(0xFFC9D0E6), 2f)
            }
        }
    }
}

private fun DrawScope.arm(
    skin: Skin,
    pose: Pose,
    gloves: Boolean = false,
) {
    rotate(pose.arm, pivot = Offset(50f, 30f)) {
        drawLine(skin.cylinder(50f, 4.5f), Offset(50f, 30f), Offset(50f, 44f), 8f, StrokeCap.Round)
        rotate(pose.forearm, pivot = Offset(50f, 44f)) {
            drawLine(skin.cylinder(50f, 4.5f), Offset(50f, 44f), Offset(50f, 57f), 7f, StrokeCap.Round)
            if (gloves) ball(50f, 57f, 4.3f, color = Color(0xFF8A93B0))
        }
    }
}

// 머리 위를 덮는 반구 모자. 중심 (cx,cy)·반지름 r의 원에서 [from]도부터 [sweep]도만큼.
private fun dome(
    cx: Float,
    cy: Float,
    r: Float,
    from: Float = 180f,
    sweep: Float = 180f,
) = Path().apply {
    arcTo(Rect(cx - r, cy - r, cx + r, cy + r), from, sweep, true)
    close()
}

private fun DrawScope.shadedDome(
    path: Path,
    color: Color,
    left: Float,
    top: Float,
    w: Float,
    h: Float,
) {
    drawPath(path, color)
    drawPath(path, ballShade(left, top, w, h))
}

// 지형별 복장 중 몸 뒤에 오는 것(배낭·풍선).
private fun DrawScope.outfitBack(zone: Int) {
    when (zone) {
        // 숲: 배낭
        2 -> {
            shadedBox(34f, 31f, 13f, 22f, 4f, Color(0xFF2F9E5B))
            roundBox(36f, 44f, 9f, 6f, 2f, Color(0xFF74B262))
        }

        SPACE -> {
            rotate(14f, pivot = Offset(47.5f, 44f)) {
                shadedBox(30f, 29f, 12f, 24f, 3f, Color(0xFFE4E8F4))
                roundBox(33f, 33f, 6f, 2f, 1f, Color(0xFF8A93B0))
                roundBox(33f, 37f, 6f, 2f, 1f, Color(0xFF8A93B0))
                oval(36f, 46f, 1.8f, 1.8f, Color(0xFF8A63FF))
            }
        }
    }
}

// 지형별 복장 중 몸 앞에 오는 것(모자·고글·스카프·헬멧).
private fun DrawScope.outfitFront(zone: Int) {
    when (zone) {
        // 도시: 야구 모자
        0 -> {
            shadedDome(dome(56f, 13f, 11f, 190f, 160f), Color(0xFF3D5AFE), 45f, 2f, 22f, 11f)
            roundBox(63f, 10f, 12f, 4f, 2f, Color(0xFF2F33B8))
        }

        // 강변: 헤어밴드
        1 -> {
            stroke(45.5f, 12f, 66.5f, 9f, Color(0xFF2FA4D9), 4f)
            stroke(46f, 10.8f, 66f, 8f, Color(0xFF8AD3F2), 1.2f)
            stroke(45f, 12f, 38f, 16f, Color(0xFF1E86B8), 2.5f)
            stroke(45f, 12f, 38f, 10f, Color(0xFF1E86B8), 2.5f)
        }

        // 바다: 물안경
        3 -> {
            roundBox(56f, 11f, 13f, 5f, 2.5f, Color(0xFF1E9BD7))
            roundBox(58f, 12f, 4f, 1.6f, 0.8f, Color(0xFFBDE7FF))
            stroke(56f, 13f, 47f, 12f, Color(0xFF0F5E87), 1.5f)
        }

        // 사막: 챙 넓은 모자
        4 -> {
            oval(56f, 7f, 18f, 3.5f, Color(0xFFE09A2B))
            oval(56f, 7f, 18f, 3.5f, sideShade(38f, 36f))
            val crown =
                Path().apply {
                    moveTo(48f, 7f)
                    quadraticTo(56f, -6f, 64f, 7f)
                    close()
                }
            drawPath(crown, Color(0xFFF6C567))
            drawPath(crown, sideShade(48f, 16f))
            stroke(48.5f, 5f, 63.5f, 5f, Color(0xFFA9701A), 2f)
        }

        // 협곡: 반다나
        5 -> {
            poly(Color(0xFFD0643C), 47f, 26f, 57f, 25f, 52f, 34f)
            poly(Color(0xFFA84A28), 52f, 25.5f, 57f, 25f, 52f, 34f)
            poly(Color(0xFFB85432), 47f, 26f, 38f, 24f, 41f, 29f)
        }

        // 설원: 방울 털모자와 목도리
        6 -> {
            shadedDome(dome(56f, 13f, 11f), Color(0xFF6FA3D8), 45f, 2f, 22f, 11f)
            ball(56f, 1f, 3.5f, color = White)
            stroke(45f, 13f, 67f, 13f, Color(0xFFE8EEF8), 3f)
            stroke(46f, 27f, 58f, 26f, Color(0xFFE8693C), 5f)
            stroke(47f, 27f, 39f, 33f, Color(0xFFE8693C), 5f)
            stroke(46.5f, 25.5f, 57f, 24.7f, Color(0xFFFFA27A), 1.4f)
        }

        // 설산: 헬멧과 헤드램프
        7 -> {
            shadedDome(dome(56f, 12f, 11f), Color(0xFF5A7FD6), 45f, 1f, 22f, 11f)
            stroke(45f, 14f, 67f, 14f, Ink, 3f)
            roundBox(57f, 11f, 13f, 7f, 3.5f, Color(0xFFFFC65C))
            roundBox(59f, 12.4f, 5f, 2f, 1f, Color(0xFFFFF1C9))
        }

        // 우주: 헬멧·바이저·가슴 패널
        SPACE -> {
            stroke(46f, 4f, 42f, -4f, Color(0xFFC9D2FF), 2f)
            oval(41.5f, -5f, 2.2f, 2.2f, Color(0xFF8A63FF))
            stroke(47f, 28f, 62f, 26f, Color(0xFFC9D0E6), 5f)
            ball(56f, 16f, 15f, color = Color(0xFFF4F6FC))
            val visor =
                Path().apply {
                    addRoundRect(
                        RoundRect(
                            left = 53f,
                            top = 9f,
                            right = 68f,
                            bottom = 24f,
                            topLeftCornerRadius = CornerRadius.Zero,
                            topRightCornerRadius = CornerRadius(6f),
                            bottomRightCornerRadius = CornerRadius(6f),
                            bottomLeftCornerRadius = CornerRadius(4f),
                        ),
                    )
                }
            drawPath(visor, Color(0xFF2B2F6A))
            drawPath(visor, ballShade(53f, 9f, 15f, 15f))
            val glint =
                Path().apply {
                    moveTo(58f, 11.5f)
                    quadraticTo(64f, 11.5f, 66f, 16f)
                }
            drawPath(glint, Color(0xFFC9B8FF), alpha = 0.85f, style = Stroke(1.6f, cap = StrokeCap.Round))
            rotate(14f, pivot = Offset(47.5f, 44f)) {
                roundBox(47f, 34f, 7f, 6f, 1.2f, Color(0xFFC9D0E6))
                oval(49f, 36.2f, 0.9f, 0.9f, Color(0xFFFF8A3D))
                oval(52f, 36.2f, 0.9f, 0.9f, Color(0xFF4CC38A))
                box(48.2f, 38f, 4.6f, 0.9f, Color(0xFF8A93B0))
            }
        }
    }
}

// 하늘 러너의 풍선 세 개. 허리(45,56)에 묶여 2초마다 좌우로 흔들린다.
private fun DrawScope.balloons(t: Float) {
    val sway = lerp(-5f, 5f, EaseInOut.transform(pingPong(t, SWAY_HALF_MS)))
    rotate(sway, pivot = Offset(45f, 56f)) {
        fun string(
            c1x: Float,
            c1y: Float,
            c2x: Float,
            c2y: Float,
            x: Float,
            y: Float,
        ) {
            val path = Path()
            path.moveTo(45f, 56f)
            path.cubicTo(c1x, c1y, c2x, c2y, x, y)
            drawPath(path, White, alpha = 0.9f, style = Stroke(2f))
        }
        string(40f, 30f, 30f, 10f, 26f, -30f)
        string(46f, 30f, 50f, 0f, 52f, -44f)
        string(52f, 30f, 64f, 8f, 74f, -26f)

        fun balloon(
            cx: Float,
            cy: Float,
            rx: Float,
            ry: Float,
            color: Color,
            knot: Color,
        ) {
            ball(cx, cy, rx, ry, color)
            poly(knot, cx - 2f, cy + ry, cx, cy + ry + 3f, cx + 2f, cy + ry)
            oval(cx - 4f, cy - 5f, 2.6f, 3.6f, White, alpha = 0.6f)
        }
        balloon(26f, -42f, 11f, 13f, Color(0xFFFF8A3D), Color(0xFFD96E28))
        balloon(52f, -57f, 12f, 14f, Color(0xFF3D5AFE), Color(0xFF2F33B8))
        balloon(74f, -38f, 11f, 13f, Color(0xFF4CC38A), Color(0xFF2F9E5B))
    }
}
