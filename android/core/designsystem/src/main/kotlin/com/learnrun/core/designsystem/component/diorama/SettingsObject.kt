package com.learnrun.core.designsystem.component.diorama

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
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
import kotlin.math.abs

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

    /**
     * 목표 시간: 240분 바늘판에서 [value]만큼 채운 스톱워치. [value]가 숫자가 아니면 채우지 않고,
     * 비어 있으면 숫자 자리에 대시를 그린다. [unit]은 비어 있지 않으면 늘 그린다.
     */
    data class Stopwatch(
        val value: String,
        val unit: String,
    ) : SettingsObjectKind

    /**
     * 목표 거리(거리 고정): 깃대가 아래부터 [value]km ÷ 42.195만큼 차오르는 결승 깃발.
     * 깃발 천에는 [value]를 소수점 첫째 자리까지 반올림해 그리고, 비어 있으면 대시를 그린다.
     */
    data class FinishFlag(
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

// 스톱워치는 고정 시간 최대값(240분)에서 가득 찬다. 깃발이 풀코스(42.195km)에서 가득 차는 것과 같은 기준이다.
private const val STOPWATCH_FULL_MINUTES = 240f
private const val STOPWATCH_RADIUS = 32f

// 결승 깃발은 풀코스 거리에서 깃대가 가득 찬다.
private const val FLAG_FULL_KM = 42.195f

// 결승 깃발 묶음은 88%로 줄이고 오른쪽 아래로 옮겨, 받침대가 바닥 그림자에 살짝 겹치게 세운다.
private const val FLAG_SCALE = 0.88f
private const val FLAG_DX = 4f
private const val FLAG_DY = 18.9f

// 숫자가 이 폭(viewBox 단위)을 넘으면 글자를 줄인다. 깃발은 묶음 안 단위라 축소 전 기준이다.
private const val FLAG_TEXT_MAX = 100f
private const val STOPWATCH_TEXT_MAX = 74f

/** 값이 비었을 때 소품 숫자 자리에 그리는 대시. */
internal const val SETTINGS_OBJECT_EMPTY = "\u2013"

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
private val blue = listOf(Color(0xFF5C76FF), Color(0xFF7C4DFF))
private val blueLip = Color(0xFF2F33B8)
private val poleTrack = Color(0xFFC9C2FF)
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
            is SettingsObjectKind.Stopwatch -> stringResource(R.string.settings_object_stopwatch, stopwatchText(kind.value), kind.unit)
            is SettingsObjectKind.FinishFlag -> stringResource(R.string.settings_object_finish_flag, finishFlagText(kind.value), kind.unit)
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
    val flagNumberStyle = typography.numberMedium.copy(color = colors.onAccent)
    val flagUnitStyle = typography.micro.copy(color = colors.onAccent.copy(alpha = 0.85f))
    val paths = remember { ObjectPaths() }

    // 같은 소품 안에서 값이 바뀌면 채움을 이전 값에서 새 값으로 움직인다.
    // 소품이 바뀌거나(시간 고정 ↔ 거리 고정) 처음 그릴 때는 새 Animatable이 목표값에서 시작해 바로 보인다.
    val targetFill = fillRatioOf(kind)
    val fillKey = kind::class
    val fill = remember(fillKey) { Animatable(targetFill) }
    val fillSpec = LearnRunTheme.motion.enter.tween<Float>()
    LaunchedEffect(fillKey, targetFill) { fill.animateTo(targetFill, fillSpec) }

    Canvas(modifier.size(size), contentDescription = label) {
        val unit = this.size.minDimension / VIEWBOX
        val shadowWidth = if (kind is SettingsObjectKind.Perm) 70f else 46f
        withTransform({ scale(unit, unit, pivot = Offset.Zero) }) {
            if (kind is SettingsObjectKind.FinishFlag) {
                // 깃발은 받침대가 왼쪽에 있어 그림자도 받침대 아래에 작게 깐다. 묶음 축소와 상관없이 원래 크기다.
                drawOval(floorShadow, Offset(17f, 144f), Size(56f, 12f))
            } else {
                drawOval(floorShadow, Offset(80f - shadowWidth, 143f), Size(shadowWidth * 2, 14f))
            }
            when (kind) {
                SettingsObjectKind.ClockOn, SettingsObjectKind.ClockOff, SettingsObjectKind.ClockMuted -> drawClock(kind)
                is SettingsObjectKind.Stopwatch -> drawStopwatch(fill.value)
                is SettingsObjectKind.FinishFlag -> drawFinishFlag(fill.value, paths)
                SettingsObjectKind.WatchOff, SettingsObjectKind.WatchOn -> drawWatch(kind == SettingsObjectKind.WatchOn, paths)
                SettingsObjectKind.Shield -> drawShield(paths)
                is SettingsObjectKind.Perm -> drawPerm(kind, paths)
                SettingsObjectKind.Trash -> drawTrash()
            }
        }
        // 글자는 화면 글자 크기 기준을 지키도록 확대하지 않고 소품 좌표에만 맞춘다.
        when (kind) {
            is SettingsObjectKind.Stopwatch -> {
                val text = stopwatchText(kind.value)
                val number = fitWidth(measurer, text, sized(numberStyle, 24f * unit), STOPWATCH_TEXT_MAX * unit)
                drawCenteredText(measurer, text, number, Offset(80f * unit, 98f * unit))
                drawCenteredText(measurer, kind.unit, unitStyle, Offset(80f * unit, 112f * unit))
            }

            is SettingsObjectKind.FinishFlag -> {
                // 원본 깃발 묶음 안 (99, 51)에 숫자와 단위를 한 줄로 가운데 맞춘다. 단위는 숫자 뒤 3단위 띄운다.
                val k = FLAG_SCALE * unit
                drawNumberWithUnit(
                    measurer = measurer,
                    number = finishFlagText(kind.value),
                    numberStyle = sized(flagNumberStyle, 28f * k),
                    unit = kind.unit,
                    unitStyle = sized(flagUnitStyle, 15f * k),
                    gap = 3f * k,
                    maxWidth = FLAG_TEXT_MAX * k,
                    baseline = Offset((FLAG_DX + 99f * FLAG_SCALE) * unit, (FLAG_DY + 51f * FLAG_SCALE) * unit),
                )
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
    val flagCloth = parse("M 46 10 C 78 0 112 22 152 8 L 152 68 C 112 82 78 60 46 74 Z")
    val flagClothLip = Path().apply { addPath(flagCloth, Offset(0f, 5f)) }
    val pole = Path().apply { addRoundRect(RoundRect(40f, 8f, 48f, 134f, CornerRadius(4f))) }
    val bad = parse("M 0 -4 V 1 M 0 4.5 V 4.6")

    private fun parse(d: String): Path = PathParser().parsePathString(d).toPath()
}

private val PERM_X = listOf(32f, 80f, 128f)

/** 스톱워치 숫자 자리 글자. 비어 있으면 대시. */
internal fun stopwatchText(value: String): String = value.trim().ifEmpty { SETTINGS_OBJECT_EMPTY }

/**
 * 깃발 숫자 자리 글자. 소수점 첫째 자리까지 반올림하고 .0은 뗀다(21.0975 → 21.1, 42.195 → 42.2, 5 → 5).
 * 비어 있으면 대시, 숫자가 아니면 받은 글자 그대로다. 칸에 든 값은 바꾸지 않고 그림에만 쓴다.
 */
internal fun finishFlagText(value: String): String {
    val trimmed = value.trim()
    if (trimmed.isEmpty()) return SETTINGS_OBJECT_EMPTY
    val number = trimmed.toDoubleOrNull()?.takeIf { it.isFinite() } ?: return trimmed
    val tenths = Math.round(number * 10)
    val whole = abs(tenths) / 10
    val decimal = abs(tenths) % 10
    val sign = if (tenths < 0) "-" else ""
    return if (decimal == 0L) "$sign$whole" else "$sign$whole.$decimal"
}

/** [value]를 [full]로 나눈 채움 비율. 숫자가 아니면 0이고 0..1로 자른다. */
internal fun fillRatio(
    value: String,
    full: Float,
): Float {
    val ratio = (value.trim().toFloatOrNull() ?: 0f) / full
    return if (ratio.isFinite()) ratio.coerceIn(0f, 1f) else 0f
}

private fun fillRatioOf(kind: SettingsObjectKind): Float =
    when (kind) {
        is SettingsObjectKind.Stopwatch -> fillRatio(kind.value, STOPWATCH_FULL_MINUTES)
        is SettingsObjectKind.FinishFlag -> fillRatio(kind.value, FLAG_FULL_KM)
        else -> 0f
    }

/** viewBox 좌표로 정한 글자 크기(px)를 화면 글자 크기 설정과 상관없이 그대로 쓴다. */
private fun DrawScope.sized(
    style: TextStyle,
    px: Float,
): TextStyle = style.copy(fontSize = px.toSp(), lineHeight = px.toSp())

private fun TextStyle.scaled(factor: Float): TextStyle = copy(fontSize = fontSize * factor, lineHeight = lineHeight * factor)

/** [text]가 [maxWidth]보다 넓으면 글자 크기를 폭에 맞게 줄인 스타일을 돌려준다. */
private fun fitWidth(
    measurer: TextMeasurer,
    text: String,
    style: TextStyle,
    maxWidth: Float,
): TextStyle {
    val width = measurer.measure(text, style).size.width
    return if (width <= maxWidth) style else style.scaled(maxWidth / width)
}

/** 숫자와 단위를 같은 기준선에 한 줄로 그려 가운데 맞춘다. 둘을 합친 폭이 [maxWidth]를 넘으면 같은 비율로 줄인다. */
private fun DrawScope.drawNumberWithUnit(
    measurer: TextMeasurer,
    number: String,
    numberStyle: TextStyle,
    unit: String,
    unitStyle: TextStyle,
    gap: Float,
    maxWidth: Float,
    baseline: Offset,
) {
    fun measureAll(factor: Float): Pair<TextLayoutResult, TextLayoutResult?> =
        measurer.measure(number, numberStyle.scaled(factor)) to
            unit.takeIf { it.isNotEmpty() }?.let { measurer.measure(it, unitStyle.scaled(factor)) }

    fun widthOf(
        layouts: Pair<TextLayoutResult, TextLayoutResult?>,
        factor: Float,
    ): Float = layouts.first.size.width + (layouts.second?.let { it.size.width + gap * factor } ?: 0f)

    var factor = 1f
    var layouts = measureAll(factor)
    val fullWidth = widthOf(layouts, factor)
    if (fullWidth > maxWidth) {
        factor = maxWidth / fullWidth
        layouts = measureAll(factor)
    }
    val (numberLayout, unitLayout) = layouts
    val left = baseline.x - widthOf(layouts, factor) / 2f
    drawText(numberLayout, topLeft = Offset(left, baseline.y - numberLayout.firstBaseline))
    if (unitLayout != null) {
        val unitLeft = left + numberLayout.size.width + gap * factor
        drawText(unitLayout, topLeft = Offset(unitLeft, baseline.y - unitLayout.firstBaseline))
    }
}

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

private fun DrawScope.drawStopwatch(ratio: Float) {
    roundRect(blueLip, 70f, 20f, 20f, 16f, 5f)
    roundRect(diagonal(blue, 70f, 16f, 20f, 16f), 70f, 16f, 20f, 16f, 5f)
    rotate(42f, Offset(125f, 50f)) { roundRect(blueLip, 117f, 44f, 16f, 12f, 4f) }
    drawCircle(blueLip, 52f, Offset(80f, 98f))
    drawCircle(circleBrush(blue, 80f, 92f, 52f), 52f, Offset(80f, 92f))
    drawCircle(white, 41f, Offset(80f, 92f))
    drawCircle(dialTrack, STOPWATCH_RADIUS, Offset(80f, 92f), style = Stroke(9f))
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

/**
 * 결승 깃발(B4). 깃발 천은 깃대 위에 고정하고, 깃대만 아래부터 [ratio]만큼 보라로 채운다.
 * 묶음 전체를 88%로 줄여 (4, 18.9)만큼 옮겨 그린다. 숫자는 글자 크기 기준 때문에 묶음 밖에서 따로 그린다.
 */
private fun DrawScope.drawFinishFlag(
    ratio: Float,
    paths: ObjectPaths,
) {
    withTransform({
        translate(FLAG_DX, FLAG_DY)
        scale(FLAG_SCALE, FLAG_SCALE, pivot = Offset.Zero)
    }) {
        roundRect(blueLip, 24f, 134f, 44f, 12f, 6f)
        roundRect(diagonal(blue, 24f, 130f, 44f, 10f), 24f, 130f, 44f, 10f, 5f)
        roundRect(poleTrack, 40f, 8f, 8f, 126f, 4f)
        if (ratio > 0f) {
            // 원본은 깃대 모양으로 자른 막대를 아래 기준으로 세로 배율만큼 늘린다. 그라데이션도 찬 높이에 맞춘다.
            val height = 126f * ratio
            clipPath(paths.pole) {
                drawRect(diagonal(blue, 40f, 134f - height, 8f, height), Offset(40f, 134f - height), Size(8f, height))
            }
        }
        drawCircle(blueLip, 7f, Offset(44f, 9f))
        drawCircle(circleBrush(blue, 44f, 6f, 7f), 7f, Offset(44f, 6f))
        drawPath(paths.flagClothLip, blueLip)
        val cloth = paths.flagCloth.getBounds()
        drawPath(paths.flagCloth, diagonal(blue, cloth.left, cloth.top, cloth.width, cloth.height))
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

@Preview(name = "목표 거리 깃발")
@Composable
private fun SettingsObjectFinishFlagPreview() {
    PreviewScreen {
        Row {
            SettingsObject(SettingsObjectKind.FinishFlag(value = "", unit = "km"), size = 110.dp)
            SettingsObject(SettingsObjectKind.FinishFlag(value = "5", unit = "km"), size = 110.dp)
            SettingsObject(SettingsObjectKind.FinishFlag(value = "21.0975", unit = "km"), size = 110.dp)
            SettingsObject(SettingsObjectKind.FinishFlag(value = "42.195", unit = "km"), size = 110.dp)
        }
    }
}

@Preview(name = "목표 시간 스톱워치")
@Composable
private fun SettingsObjectStopwatchPreview() {
    PreviewScreen {
        Row {
            SettingsObject(SettingsObjectKind.Stopwatch(value = "", unit = "분"), size = 110.dp)
            SettingsObject(SettingsObjectKind.Stopwatch(value = "120", unit = "분"), size = 110.dp)
            SettingsObject(SettingsObjectKind.Stopwatch(value = "240", unit = "분"), size = 110.dp)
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
