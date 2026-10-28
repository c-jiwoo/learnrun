package com.learnrun.core.designsystem.component

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import com.learnrun.core.designsystem.R
import com.learnrun.core.designsystem.theme.LearnRunColors
import com.learnrun.core.designsystem.theme.LearnRunTheme
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

// 달리기 지도의 지금 위치 표시·점 위 말풍선·1km 말풍선(017 T026). 가상 동네 지도(RunMap)와
// 카카오맵 위 오버레이·지도 배경 없는 대체 화면이 같은 그림을 쓴다. 좌표는 모두 지도 영역 안의 dp다.

/** 1km 표시 하나. [center]는 지도 영역 안의 dp 좌표다. */
@Immutable
data class RunMapKilometerMark(
    val kilometer: Int,
    val center: Offset,
    val pace: String,
)

/**
 * 지도 위에 1km 표시·지금 위치 표시·말풍선을 올린다. 카카오맵처럼 바탕을 다른 곳에서 그릴 때 쓴다.
 * [me]가 null이면(첫 위치 전) 지금 위치 표시를 그리지 않는다. [headingRadians]는 화면 기준 각도(오른쪽 0, 시계 방향)이고 null이면 부채꼴을 숨긴다.
 * [showKilometerBubbles]를 끄면 1km 표시 원만 그리고 페이스 말풍선은 띄우지 않는다(작은 지도).
 */
@Composable
fun RunMapMarkers(
    dot: RunMapDot,
    me: Offset?,
    headingRadians: Float?,
    tag: String?,
    modifier: Modifier = Modifier,
    tagPlacement: RunMapTagPlacement = RunMapTagPlacement.ABOVE,
    kilometers: List<RunMapKilometerMark> = emptyList(),
    showKilometerBubbles: Boolean = true,
) {
    val colors = LearnRunTheme.colors
    val textMeasurer = rememberTextMeasurer()
    val numberStyle = TextStyle(fontFamily = LearnRunTheme.typography.caption.fontFamily, fontWeight = FontWeight.ExtraBold)
    BoxWithConstraints(modifier) {
        val width = maxWidth.value
        Canvas(Modifier.fillMaxSize()) {
            kilometers.forEach { mark ->
                val center = Offset(mark.center.x * density, mark.center.y * density)
                drawCircle(colors.surface, radius = KM_MARK_RADIUS.dp.toPx(), center = center)
                drawCircle(colors.primaryText, radius = KM_MARK_RADIUS.dp.toPx(), center = center, style = Stroke(KM_MARK_STROKE.dp.toPx()))
                val layout = textMeasurer.measure(mark.kilometer.toString(), numberStyle.copy(fontSize = KM_MARK_TEXT.dp.toSp()))
                drawText(
                    layout,
                    color = colors.primaryText,
                    topLeft = Offset(center.x - layout.size.width / 2f, center.y - layout.size.height / 2f),
                )
            }
            if (me != null) {
                scale(density, pivot = Offset.Zero) { drawMarker(dot, me, headingRadians ?: 0f, moved = headingRadians != null, colors) }
            }
        }
        if (showKilometerBubbles) {
            kilometers.forEachIndexed { index, mark ->
                val previous = kilometers.getOrNull(index - 1)
                KilometerBubble(
                    kilometer = stringResource(R.string.run_map_kilometer, mark.kilometer),
                    pace = mark.pace,
                    center = mark.center,
                    below = previous != null && abs(previous.center.y - mark.center.y) < KM_BUBBLE_NEAR,
                    mapWidth = width,
                )
            }
        }
        if (me != null && !tag.isNullOrEmpty() && dot != RunMapDot.SEARCH && dot != RunMapDot.NONE) {
            MapTag(tag, dot, me, tagPlacement)
        }
    }
}

// 1km 표시 원: 가상 동네 지도(RunMap) 기본 축척의 원 크기와 같다
private const val KM_MARK_RADIUS = 6.6f
private const val KM_MARK_STROKE = 1.6f
private const val KM_MARK_TEXT = 8f

/** 지도 화면 설명 뒤에 GPS 상태 문장을 붙인다. 위치를 모르면(NONE) 붙이지 않는다. */
@Composable
internal fun runMapDescription(
    contentDescription: String,
    dot: RunMapDot,
): String {
    val gpsSentence =
        when (dot) {
            RunMapDot.NONE -> null
            RunMapDot.SEARCH -> stringResource(R.string.run_map_gps_search)
            RunMapDot.WEAK -> stringResource(R.string.run_map_gps_weak)
            RunMapDot.LOST -> stringResource(R.string.run_map_gps_lost)
            else -> stringResource(R.string.run_map_gps_good)
        }
    return listOfNotNull(contentDescription.ifEmpty { null }, gpsSentence).joinToString(" ")
}

// 태그: 오른쪽 끝을 점에서 12dp 오른쪽에, 위 끝을 점에서 44dp(핀은 60dp) 위에 둔다. 오른쪽 아래 모서리만 뾰족하다
private const val TAG_RIGHT = 12f
private const val TAG_ABOVE = 44f
private const val TAG_ABOVE_PIN = 60f

// 왼쪽 위 태그: 왼쪽 끝을 점에서 84dp 왼쪽에, 위 끝을 70dp 위에 둔다
private const val TAG_LEFT = 84f
private const val TAG_ABOVE_FAR = 70f
private val TagShape = RoundedCornerShape(CornerSize(50), CornerSize(50), CornerSize(4.dp), CornerSize(50))
private val TagLip = Color(0xFF000000)
private val TagLostBackground = Color(0xFF5E6680)
private val GoalStart = Color(0xFFFFC93D)
private val GoalEnd = Color(0xFFF2A900)
private val GoalText = Color(0xFF3A2A00)
private val GoalLip = Color(0xFFB77F00)
private val GoalRing = Color(0x4DFFC93D)
private val GoalRingLine = Color(0x73F2A900)

private class DotStyle(
    val fill: Color,
    val ring: Color,
    val ringLine: Color,
    val accuracy: Float,
)

private fun dotStyle(
    dot: RunMapDot,
    colors: LearnRunColors,
): DotStyle? {
    val good = colors.gpsGood
    val weak = colors.gpsWeak
    return when (dot) {
        RunMapDot.RUN -> DotStyle(good, good.copy(alpha = 0.16f), good.copy(alpha = 0.25f), 16f)
        RunMapDot.PAUSE, RunMapDot.AUTO_PAUSE -> DotStyle(good, good.copy(alpha = 0.12f), good.copy(alpha = 0.25f), 16f)
        RunMapDot.WEAK -> DotStyle(weak, weak.copy(alpha = 0.16f), weak.copy(alpha = 0.45f), 40f)
        RunMapDot.LOST -> DotStyle(colors.gpsLost, Color.Transparent, Color.Transparent, 0f)
        RunMapDot.GOAL -> DotStyle(good, GoalRing, GoalRingLine, 18f)
        RunMapDot.LOCATE -> DotStyle(good, good.copy(alpha = 0.12f), good.copy(alpha = 0.3f), 46f)
        RunMapDot.SEARCH -> DotStyle(weak, weak.copy(alpha = 0.1f), weak.copy(alpha = 0.7f), 58f)
        RunMapDot.PIN -> DotStyle(good, good.copy(alpha = 0.14f), good.copy(alpha = 0.3f), 14f)
        RunMapDot.NONE -> null
    }
}

// 지금 위치: 정확도 원, 진행 방향, 점. 좌표는 dp다.
internal fun DrawScope.drawMarker(
    dot: RunMapDot,
    me: Offset,
    heading: Float,
    moved: Boolean,
    colors: LearnRunColors,
) {
    val style = dotStyle(dot, colors) ?: return
    val white = colors.surface
    if (style.accuracy > 0f) {
        drawCircle(style.ring, radius = style.accuracy, center = me)
        val searching = dot == RunMapDot.SEARCH
        drawCircle(
            style.ringLine,
            radius = style.accuracy,
            center = me,
            style =
                Stroke(
                    width = if (searching) 2f else 1.5f,
                    pathEffect = if (searching) PathEffect.dashPathEffect(floatArrayOf(5f, 5f)) else null,
                ),
        )
    }
    if ((dot == RunMapDot.RUN || dot == RunMapDot.WEAK) && moved) {
        val r = 34f
        val spread = 0.42f
        val cone =
            Path().apply {
                moveTo(me.x, me.y)
                lineTo(me.x + r * cos(heading - spread), me.y + r * sin(heading - spread))
                arcTo(Rect(me, r), Math.toDegrees((heading - spread).toDouble()).toFloat(), Math.toDegrees(2.0 * spread).toFloat(), false)
                close()
            }
        drawPath(cone, (if (dot == RunMapDot.WEAK) colors.gpsWeak else colors.gpsGood).copy(alpha = 0.28f))
    }
    if (dot == RunMapDot.PIN) {
        drawOval(MapPinShadow, topLeft = Offset(me.x - 9f, me.y - 3.5f), size = Size(18f, 7f))
        val pin =
            Path().apply {
                moveTo(me.x, me.y)
                cubicTo(me.x - 4f, me.y - 8f, me.x - 12f, me.y - 14f, me.x - 12f, me.y - 24f)
                arcTo(Rect(Offset(me.x, me.y - 24f), 12f), 180f, 180f, false)
                cubicTo(me.x + 12f, me.y - 14f, me.x + 4f, me.y - 8f, me.x, me.y)
                close()
            }
        drawPath(pin, colors.gpsGood)
        drawPath(pin, white, style = Stroke(width = 3f, join = StrokeJoin.Round))
        drawCircle(white, radius = 5.5f, center = Offset(me.x, me.y - 24f))
        return
    }
    if (dot != RunMapDot.SEARCH) {
        drawCircle(style.fill, radius = 8.5f, center = me)
        drawCircle(white, radius = 8.5f, center = me, style = Stroke(width = 3.5f))
    }
    if (dot == RunMapDot.PAUSE || dot == RunMapDot.AUTO_PAUSE) {
        val badge = Offset(me.x + 9f, me.y - 9f)
        drawCircle(white, radius = 7.5f, center = badge)
        drawCircle(colors.gpsGood, radius = 7.5f, center = badge, style = Stroke(width = 2f))
        listOf(7.4f, 10.6f).forEach { dx ->
            drawLine(
                colors.gpsGood,
                Offset(me.x + dx, me.y - 11.5f),
                Offset(me.x + dx, me.y - 6.5f),
                strokeWidth = 2f,
                cap = StrokeCap.Round,
            )
        }
    }
}

// 1km 페이스 말풍선: 왼쪽 끝을 표시에서 30dp 왼쪽에 두고, 표시 위 56dp(가까우면 아래 16dp)에 띄운다
private const val KM_BUBBLE_LEFT = 30f
private const val KM_BUBBLE_ABOVE = 56f
private const val KM_BUBBLE_BELOW = 16f
internal const val KM_BUBBLE_NEAR = 60f
private const val KM_BUBBLE_EDGE = 8f
private const val KM_BUBBLE_MAX_WIDTH = 72f

/** 1km 표시 옆 흰 말풍선. 위에 "1 km", 아래에 그 구간 페이스. */
@Composable
internal fun KilometerBubble(
    kilometer: String,
    pace: String,
    center: Offset,
    below: Boolean,
    mapWidth: Float,
) {
    val colors = LearnRunTheme.colors
    val shape = LearnRunTheme.shapes.checkbox
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier =
            Modifier
                .layout { measurable, constraints ->
                    val placeable = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
                    val x = (center.x - KM_BUBBLE_LEFT).coerceIn(KM_BUBBLE_EDGE, mapWidth - KM_BUBBLE_MAX_WIDTH)
                    val y = if (below) center.y + KM_BUBBLE_BELOW else center.y - KM_BUBBLE_ABOVE
                    layout(placeable.width, placeable.height) { placeable.place(x.dp.roundToPx(), y.dp.roundToPx()) }
                }.keycap(shape, colors.keyLip, LearnRunTheme.elevation.option)
                .clip(shape)
                .background(colors.surface)
                .padding(horizontal = LearnRunTheme.spacing.sm, vertical = LearnRunTheme.spacing.xxs),
    ) {
        Text(text = kilometer, color = colors.textSecondary, style = LearnRunTheme.typography.micro, maxLines = 1)
        Text(text = pace, color = colors.textPrimary, style = LearnRunTheme.typography.numberSmall, maxLines = 1)
    }
}

/** 점 위 말풍선. 오른쪽 아래 꼭짓점이 점을 가리킨다. */
@Composable
internal fun MapTag(
    text: String,
    dot: RunMapDot,
    me: Offset,
    placement: RunMapTagPlacement,
) {
    val colors = LearnRunTheme.colors
    val (background, content, lip) =
        when (dot) {
            RunMapDot.LOST -> Triple(SolidColor(TagLostBackground), colors.onAccent, colors.textStrong)
            RunMapDot.GOAL -> Triple(Brush.verticalGradient(listOf(GoalStart, GoalEnd)), GoalText, GoalLip)
            else -> Triple(SolidColor(colors.inverseSurface), colors.onAccent, TagLip)
        }
    val lipHeight = LearnRunTheme.elevation.tag.lip
    val above = if (dot == RunMapDot.PIN) TAG_ABOVE_PIN else TAG_ABOVE
    Text(
        text = text,
        style = LearnRunTheme.typography.labelSmall,
        color = content,
        maxLines = 1,
        modifier =
            Modifier
                .layout { measurable, constraints ->
                    val placeable = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
                    layout(placeable.width, placeable.height) {
                        when (placement) {
                            RunMapTagPlacement.ABOVE -> {
                                placeable.place((me.x + TAG_RIGHT).dp.roundToPx() - placeable.width, (me.y - above).dp.roundToPx())
                            }

                            RunMapTagPlacement.UPPER_LEFT -> {
                                placeable.place(
                                    (me.x - TAG_LEFT).coerceAtLeast(KM_BUBBLE_EDGE).dp.roundToPx(),
                                    (me.y - TAG_ABOVE_FAR).dp.roundToPx(),
                                )
                            }
                        }
                    }
                }.drawBehind {
                    val outline = TagShape.createOutline(size, layoutDirection, this)
                    translate(top = lipHeight.toPx()) { drawOutline(outline, lip) }
                }.clip(TagShape)
                .background(background)
                .padding(horizontal = LearnRunTheme.spacing.md, vertical = LearnRunTheme.spacing.xs),
    )
}

@Preview(name = "지금 위치 · 달리는 중", widthDp = 360, heightDp = 240)
@Composable
private fun RunMapMarkersRunPreview() {
    PreviewScreen {
        RunMapMarkers(
            dot = RunMapDot.RUN,
            me = Offset(180f, 150f),
            headingRadians = -1.2f,
            tag = "지금 12:06",
            modifier = Modifier.fillMaxWidth().height(LearnRunTheme.sizes.mapPreview),
        )
    }
}

@Preview(name = "지금 위치 · GPS 끊김", widthDp = 360, heightDp = 240)
@Composable
private fun RunMapMarkersLostPreview() {
    PreviewScreen {
        RunMapMarkers(
            dot = RunMapDot.LOST,
            me = Offset(180f, 150f),
            headingRadians = null,
            tag = "12:06에서 멈춤",
            modifier = Modifier.fillMaxWidth().height(LearnRunTheme.sizes.mapPreview),
        )
    }
}

@Preview(name = "1km 말풍선", widthDp = 360, heightDp = 240)
@Composable
private fun RunMapMarkersKilometerPreview() {
    PreviewScreen {
        RunMapMarkers(
            dot = RunMapDot.RUN,
            me = Offset(260f, 170f),
            headingRadians = 0f,
            tag = "지금 16:10",
            tagPlacement = RunMapTagPlacement.UPPER_LEFT,
            kilometers = listOf(RunMapKilometerMark(1, Offset(90f, 160f), "7'49\""), RunMapKilometerMark(2, Offset(200f, 120f), "7'53\"")),
            modifier = Modifier.fillMaxWidth().height(LearnRunTheme.sizes.mapPreview),
        )
    }
}
