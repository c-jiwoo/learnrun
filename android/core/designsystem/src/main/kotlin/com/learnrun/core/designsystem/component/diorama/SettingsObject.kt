package com.learnrun.core.designsystem.component.diorama

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.learnrun.core.designsystem.R
import com.learnrun.core.designsystem.component.PreviewScreen
import com.learnrun.core.designsystem.theme.LearnRunTheme
import kotlin.math.min

/** 권한 소품 키캡 배지. */
enum class PermBadge {
    GRANTED,

    // 위치 "앱 사용 중에만"
    PARTIAL,
    OFF,
}

/** 설정 화면 머리에 세우는 소품 종류. */
sealed interface SettingsObjectKind {
    /** 알림 켜짐: 울리는 주황 자명종. */
    data object ClockOn : SettingsObjectKind

    /** 알림 꺼짐: 회색 자명종. */
    data object ClockOff : SettingsObjectKind

    /** 알림 권한 없음: 회색 자명종과 꺼짐 표시. */
    data object ClockMuted : SettingsObjectKind

    /** 목표 시간: 60분 바늘판에서 [value]만큼 채운 스톱워치. [value]가 숫자가 아니면 비워 둔다. */
    data class Stopwatch(
        val value: String,
        val unit: String,
    ) : SettingsObjectKind

    /** 워치 연결 안 됨: 화면이 꺼진 워치. */
    data object WatchOff : SettingsObjectKind

    /** 워치 연결됨: 하트가 뜬 워치. */
    data object WatchOn : SettingsObjectKind

    /** 동의: 체크 방패. */
    data object Shield : SettingsObjectKind

    /** 권한: 위치·동작·알림 키캡 세 개. 키캡마다 실제 권한 상태 배지를 붙인다(허용 ✓, 사용 중에만 주황 !, 꺼짐 빨강 !). */
    data class Perm(
        val location: PermBadge = PermBadge.GRANTED,
        val motion: PermBadge = PermBadge.GRANTED,
        val notification: PermBadge = PermBadge.GRANTED,
    ) : SettingsObjectKind

    /** 계정 삭제: 뚜껑이 열린 휴지통. */
    data object Trash : SettingsObjectKind
}

// 원본 AllStObject.dc.html의 160×160 viewBox. 그림 좌표는 모두 이 단위다.
private const val VIEWBOX = 160f
private const val STOPWATCH_MINUTES = 60f
private const val STOPWATCH_RADIUS = 32f

private val floorShadow = Color(0x24243060)
private val warm = listOf(Color(0xFFFFC566), Color(0xFFF08A24))
private val grey = listOf(Color(0xFFE3E7F0), Color(0xFFC2C9D8))
private val purple = listOf(Color(0xFFA88BFF), Color(0xFF6A3CF0))
private val steel = listOf(Color(0xFFEEF1F7), Color(0xFFC9CFDC))
private val cyan = listOf(Color(0xFF5FD0EA), Color(0xFF1E9BD7))
private val green = listOf(Color(0xFF6FD49B), Color(0xFF2F9E5B))
private val coral = listOf(Color(0xFFFFC9B0), Color(0xFFF08A62))
private val warmLip = Color(0xFFB5600E)
private val greyLip = Color(0xFFA3ACC2)
private val warmDot = Color(0xFFF08A24)
private val greyDot = Color(0xFF8A92A6)
private val clockTick = Color(0xFFC3CAD9)
private val clockRing = Color(0xFFF2A93B)
private val muteRed = Color(0xFFD9562A)
private val ink = Color(0xFF141A2E)
private val white = Color.White
private val dialTrack = Color(0xFFEEF1F8)
private val dialFill = Color(0xFF7C4DFF)
private val blueLip = Color(0xFF2F33B8)
private val strapTop = Color(0xFF4B5570)
private val strapBottom = Color(0xFF3E4660)
private val crown = Color(0xFF9AA3B8)
private val caseLip = Color(0xFFA3ACC2)
private val screenOff = Color(0xFF1E2338)
private val heart = Color(0xFFE0457A)
private val screenDash = Color(0xFF5A6480)
private val shieldLip = Color(0xFF4421B0)
private val shieldShade = Color(0x2E241078)
private val trashLip = Color(0xFFC9653F)
private val trashLine = Color(0xBFFFFFFF)
private val okBadge = Color(0xFF1A8F5E)

/**
 * 설정 화면 머리 소품. 섬 없이 화면 주제와 관련된 물건 하나를 키캡처럼 도톰하게 세우고 바닥 그림자를 깐다.
 * 접근성 문구는 소품마다 정해진 문장을 쓴다.
 */
@Composable
fun SettingsObject(
    kind: SettingsObjectKind,
    modifier: Modifier = Modifier,
    size: Dp = 150.dp,
) {
    val label =
        when (kind) {
            SettingsObjectKind.ClockOn -> stringResource(R.string.settings_object_clock_on)
            SettingsObjectKind.ClockOff -> stringResource(R.string.settings_object_clock_off)
            SettingsObjectKind.ClockMuted -> stringResource(R.string.settings_object_clock_muted)
            is SettingsObjectKind.Stopwatch -> stringResource(R.string.settings_object_stopwatch, kind.value, kind.unit)
            SettingsObjectKind.WatchOff -> stringResource(R.string.settings_object_watch_off)
            SettingsObjectKind.WatchOn -> stringResource(R.string.settings_object_watch_on)
            SettingsObjectKind.Shield -> stringResource(R.string.settings_object_shield)
            is SettingsObjectKind.Perm -> stringResource(R.string.settings_object_perm)
            SettingsObjectKind.Trash -> stringResource(R.string.settings_object_trash)
        }
    val permLabels =
        listOf(
            stringResource(R.string.settings_object_perm_location),
            stringResource(R.string.settings_object_perm_motion),
            stringResource(R.string.settings_object_perm_notification),
        )
    val measurer = rememberTextMeasurer()
    val typography = LearnRunTheme.typography
    val colors = LearnRunTheme.colors
    val captionStyle = typography.micro.copy(color = colors.textStrong)
    val unitStyle = typography.micro.copy(color = colors.textSecondary)
    val numberStyle = typography.numberMedium.copy(color = colors.textPrimary)
    val paths = remember { ObjectPaths() }

    Canvas(modifier.size(size), contentDescription = label) {
        val unit = this.size.minDimension / VIEWBOX
        val shadowWidth = if (kind is SettingsObjectKind.Perm) 70f else 46f
        withTransform({ scale(unit, unit, pivot = Offset.Zero) }) {
            drawOval(floorShadow, Offset(80f - shadowWidth, 143f), Size(shadowWidth * 2, 14f))
            when (kind) {
                SettingsObjectKind.ClockOn, SettingsObjectKind.ClockOff, SettingsObjectKind.ClockMuted -> drawClock(kind)
                is SettingsObjectKind.Stopwatch -> drawStopwatch(kind.value)
                SettingsObjectKind.WatchOff, SettingsObjectKind.WatchOn -> drawWatch(kind == SettingsObjectKind.WatchOn, paths)
                SettingsObjectKind.Shield -> drawShield(paths)
                is SettingsObjectKind.Perm -> drawPerm(kind, paths)
                SettingsObjectKind.Trash -> drawTrash()
            }
        }
        // 글자는 화면 글자 크기 기준을 지키도록 확대하지 않고 소품 좌표에만 맞춘다.
        when (kind) {
            is SettingsObjectKind.Stopwatch -> {
                val number = numberStyle.copy(fontSize = (24f * unit).toSp(), lineHeight = (24f * unit).toSp())
                drawCenteredText(measurer, kind.value, number, Offset(80f * unit, 98f * unit))
                drawCenteredText(measurer, kind.unit, unitStyle, Offset(80f * unit, 112f * unit))
            }

            is SettingsObjectKind.Perm -> {
                PERM_X.forEachIndexed { i, x -> drawCenteredText(measurer, permLabels[i], captionStyle, Offset(x * unit, 136f * unit)) }
            }

            else -> {
                Unit
            }
        }
    }
}

/** 소품의 SVG 경로. 한 번만 읽어 둔다. */
private class ObjectPaths {
    val heart =
        parse(
            "M 80 94 C 66 84 62 78 62 72 C 62 66 67 62 72 62 C 76 62 79 64 80 67 " +
                "C 81 64 84 62 88 62 C 93 62 98 66 98 72 C 98 78 94 84 80 94 Z",
        )
    val shieldLip = parse("M 80 32 L 120 44 L 116 90 Q 108 120 80 136 Q 52 120 44 90 L 40 44 Z")
    val shield = parse("M 80 24 L 120 36 L 116 82 Q 108 112 80 128 Q 52 112 44 82 L 40 36 Z")
    val shieldHalf = parse("M 80 24 L 120 36 L 116 82 Q 108 112 80 128 Z")
    val location =
        parse(
            "M 12 22 C 12 22 4 14.5 4 9.5 A 8 8 0 0 1 20 9.5 C 20 14.5 12 22 12 22 Z M 12 12 A 2.5 2.5 0 1 0 12 7 A 2.5 2.5 0 1 0 12 12 Z",
        )
    val motion = parse("M 2 12 H 6 L 9 4 L 15 20 L 18 12 H 22")
    val bell = parse("M 6 16 V 10 A 6 6 0 0 1 18 10 V 16 L 20 18 H 4 Z M 10 21 H 14")
    val ok = parse("M -4 0 L -1 3 L 4 -3")
    val bad = parse("M 0 -4 V 1 M 0 4.5 V 4.6")

    private fun parse(d: String): Path = PathParser().parsePathString(d).toPath()
}

private val PERM_X = listOf(32f, 80f, 128f)

private fun DrawScope.drawCenteredText(
    measurer: TextMeasurer,
    text: String,
    style: TextStyle,
    baseline: Offset,
) {
    if (text.isEmpty()) return
    val layout: TextLayoutResult = measurer.measure(text, style)
    drawText(layout, topLeft = Offset(baseline.x - layout.size.width / 2f, baseline.y - layout.firstBaseline))
}

private fun diagonal(
    colors: List<Color>,
    left: Float,
    top: Float,
    width: Float,
    height: Float,
) = Brush.linearGradient(colors, Offset(left, top), Offset(left + width, top + height))

private fun circleBrush(
    colors: List<Color>,
    cx: Float,
    cy: Float,
    r: Float,
) = diagonal(colors, cx - r, cy - r, r * 2, r * 2)

private fun round(width: Float) = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round)

private fun DrawScope.line(
    color: Color,
    width: Float,
    vararg points: Float,
) {
    for (i in points.indices step 4) {
        drawLine(color, Offset(points[i], points[i + 1]), Offset(points[i + 2], points[i + 3]), width, cap = StrokeCap.Round)
    }
}

private fun DrawScope.roundRect(
    brush: Brush,
    x: Float,
    y: Float,
    w: Float,
    h: Float,
    r: Float,
) = drawRoundRect(brush, Offset(x, y), Size(w, h), CornerRadius(r))

private fun DrawScope.roundRect(
    color: Color,
    x: Float,
    y: Float,
    w: Float,
    h: Float,
    r: Float,
) = drawRoundRect(color, Offset(x, y), Size(w, h), CornerRadius(r))

private fun DrawScope.drawClock(kind: SettingsObjectKind) {
    val on = kind == SettingsObjectKind.ClockOn
    val body = if (on) warm else grey
    val lip = if (on) warmLip else greyLip
    line(lip, 8f, 58f, 126f, 48f, 142f, 102f, 126f, 112f, 142f)
    for (x in listOf(52f, 108f)) {
        drawCircle(lip, 17f, Offset(x, 48f))
        drawCircle(circleBrush(body, x, 44f, 17f), 17f, Offset(x, 44f))
    }
    roundRect(lip, 75f, 30f, 10f, 14f, 3f)
    drawCircle(lip, 50f, Offset(80f, 96f))
    drawCircle(circleBrush(body, 80f, 90f, 50f), 50f, Offset(80f, 90f))
    drawCircle(white, 39f, Offset(80f, 90f))
    line(clockTick, 3f, 80f, 56f, 80f, 62f, 114f, 90f, 108f, 90f, 80f, 124f, 80f, 118f, 46f, 90f, 52f, 90f)
    line(ink, 5f, 80f, 90f, 68f, 110f, 80f, 90f, 80f, 62f)
    drawCircle(if (on) warmDot else greyDot, 5f, Offset(80f, 90f))
    if (on) line(clockRing, 4f, 26f, 54f, 16f, 50f, 28f, 38f, 20f, 30f, 134f, 54f, 144f, 50f, 132f, 38f, 140f, 30f)
    if (kind == SettingsObjectKind.ClockMuted) {
        drawCircle(white, 17f, Offset(122f, 126f))
        drawCircle(muteRed, 17f, Offset(122f, 126f), style = Stroke(3.5f))
        line(muteRed, 3.5f, 114f, 118f, 130f, 134f)
    }
}

private fun DrawScope.drawStopwatch(value: String) {
    val blue = listOf(Color(0xFF5C76FF), Color(0xFF7C4DFF))
    roundRect(blueLip, 70f, 20f, 20f, 16f, 5f)
    roundRect(diagonal(blue, 70f, 16f, 20f, 16f), 70f, 16f, 20f, 16f, 5f)
    rotate(42f, Offset(125f, 50f)) { roundRect(blueLip, 117f, 44f, 16f, 12f, 4f) }
    drawCircle(blueLip, 52f, Offset(80f, 98f))
    drawCircle(circleBrush(blue, 80f, 92f, 52f), 52f, Offset(80f, 92f))
    drawCircle(white, 41f, Offset(80f, 92f))
    drawCircle(dialTrack, STOPWATCH_RADIUS, Offset(80f, 92f), style = Stroke(9f))
    val ratio = min(1f, (value.toFloatOrNull() ?: 0f).coerceAtLeast(0f) / STOPWATCH_MINUTES)
    if (ratio > 0f) {
        val r = STOPWATCH_RADIUS
        // 원본은 dasharray로 12시부터 시계 방향으로 채운다. 같은 길이의 호로 그린다.
        drawArc(
            dialFill,
            startAngle = -90f,
            sweepAngle = ratio * 360f,
            useCenter = false,
            topLeft = Offset(80f - r, 92f - r),
            size = Size(r * 2, r * 2),
            style = Stroke(9f, cap = StrokeCap.Round),
        )
    }
}

private fun DrawScope.drawWatch(
    on: Boolean,
    paths: ObjectPaths,
) {
    roundRect(strapTop, 58f, 10f, 44f, 40f, 10f)
    roundRect(strapBottom, 58f, 114f, 44f, 34f, 10f)
    roundRect(crown, 128f, 74f, 10f, 18f, 4f)
    drawCircle(caseLip, 44f, Offset(80f, 86f))
    drawCircle(circleBrush(steel, 80f, 80f, 44f), 44f, Offset(80f, 80f))
    drawCircle(screenOff, 35f, Offset(80f, 80f))
    if (on) {
        drawPath(paths.heart, heart)
    } else {
        drawCircle(
            screenDash,
            22f,
            Offset(80f, 80f),
            style = Stroke(3f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(4f, 6f))),
        )
    }
}

private fun DrawScope.drawShield(paths: ObjectPaths) {
    drawPath(paths.shieldLip, shieldLip)
    drawPath(paths.shield, diagonal(purple, 40f, 24f, 80f, 104f))
    drawPath(paths.shieldHalf, shieldShade)
    val check =
        Path().apply {
            moveTo(62f, 76f)
            lineTo(76f, 90f)
            lineTo(100f, 62f)
        }
    drawPath(check, white, style = round(9f))
}

private fun DrawScope.drawPerm(
    kind: SettingsObjectKind.Perm,
    paths: ObjectPaths,
) {
    val keys =
        listOf(
            Triple(cyan, Color(0xFF13719F), paths.location),
            Triple(green, Color(0xFF1D6E3D), paths.motion),
            Triple(warm, warmLip, paths.bell),
        )
    val badges = listOf(kind.location, kind.motion, kind.notification)
    keys.forEachIndexed { i, (fill, lip, icon) ->
        val x = PERM_X[i]
        val granted = badges[i] == PermBadge.GRANTED
        drawCircle(lip, 25f, Offset(x, 96f))
        drawCircle(circleBrush(fill, x, 90f, 25f), 25f, Offset(x, 90f))
        translate(x - 12f, 78f) { drawPath(icon, white, style = round(2.4f)) }
        val badge = Offset(x + 18f, 70f)
        val badgeColor =
            when (badges[i]) {
                PermBadge.GRANTED -> okBadge
                PermBadge.PARTIAL -> warmDot
                PermBadge.OFF -> muteRed
            }
        drawCircle(badgeColor, 10f, badge)
        drawCircle(white, 10f, badge, style = Stroke(2.5f))
        translate(badge.x, badge.y) { drawPath(if (granted) paths.ok else paths.bad, white, style = round(2.4f)) }
    }
}

private fun DrawScope.drawTrash() {
    val body =
        Path().apply {
            moveTo(50f, 52f)
            lineTo(110f, 52f)
            lineTo(104f, 134f)
            lineTo(56f, 134f)
            close()
        }
    val bodyLip = Path().apply { addPath(body, Offset(0f, 6f)) }
    drawPath(bodyLip, trashLip)
    drawPath(body, diagonal(coral, 50f, 52f, 60f, 82f))
    line(trashLine, 4f, 68f, 66f, 70f, 122f, 80f, 66f, 80f, 122f, 92f, 66f, 90f, 122f)
    rotate(-14f, Offset(46f, 44f)) {
        roundRect(trashLip, 40f, 38f, 80f, 14f, 6f)
        roundRect(diagonal(coral, 40f, 34f, 80f, 14f), 40f, 34f, 80f, 14f, 6f)
        drawRoundRect(trashLip, Offset(68f, 24f), Size(24f, 12f), CornerRadius(4f), style = Stroke(5f))
    }
}

@Preview(name = "알림 3종")
@Composable
private fun SettingsObjectClockPreview() {
    PreviewScreen {
        Row {
            SettingsObject(SettingsObjectKind.ClockOn, size = 110.dp)
            SettingsObject(SettingsObjectKind.ClockOff, size = 110.dp)
            SettingsObject(SettingsObjectKind.ClockMuted, size = 110.dp)
        }
    }
}

@Preview(name = "목표 · 워치")
@Composable
private fun SettingsObjectGoalWatchPreview() {
    PreviewScreen {
        Row {
            SettingsObject(SettingsObjectKind.Stopwatch(value = "40", unit = "분"), size = 110.dp)
            SettingsObject(SettingsObjectKind.WatchOff, size = 110.dp)
            SettingsObject(SettingsObjectKind.WatchOn, size = 110.dp)
        }
    }
}

@Preview(name = "동의 · 권한 · 삭제")
@Composable
private fun SettingsObjectOtherPreview() {
    PreviewScreen {
        Row {
            SettingsObject(SettingsObjectKind.Shield, size = 110.dp)
            SettingsObject(SettingsObjectKind.Perm(notification = PermBadge.OFF), size = 110.dp)
            SettingsObject(SettingsObjectKind.Perm(location = PermBadge.PARTIAL, motion = PermBadge.OFF), size = 110.dp)
            SettingsObject(SettingsObjectKind.Trash, size = 110.dp)
        }
    }
}
