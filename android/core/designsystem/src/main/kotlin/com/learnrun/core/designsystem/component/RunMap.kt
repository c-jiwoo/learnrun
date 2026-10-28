package com.learnrun.core.designsystem.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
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

/** 지금 위치 표시. 점 색이 곧 GPS 상태다: 파랑 정상, 주황 약함(찾는 중 포함), 회색 끊김. 회색은 끊김에만 쓴다. */
enum class RunMapDot {
    /** GPS를 찾는 중. 점 없이 주황 점선 원만 넓게 그리고 태그는 숨긴다. */
    SEARCH,

    /** 달리는 중·GPS 정상. 움직였으면 진행 방향 부채꼴을 함께 그린다. */
    RUN,

    /** 직접 멈춤. 점 옆에 멈춤 표시를 붙인다. */
    PAUSE,

    /** 자동 멈춤. 모양은 [PAUSE]와 같다. */
    AUTO_PAUSE,

    /** GPS 약함. 정확도 원을 넓게 그린다. */
    WEAK,

    /** GPS 끊김. 회색 점과 회색 태그. */
    LOST,

    /** 목표 달성. 금색 원과 금색 태그. */
    GOAL,

    /** 내 위치로 지도를 옮긴 직후. 정확도 원을 넓게 그린다. */
    LOCATE,

    /** 출발 전 내 위치 핀. */
    PIN,

    /** 위치를 모를 때(권한 없음·위치 꺼짐·GPS 안 씀). 표시를 그리지 않는다. */
    NONE,
}

/** 점 위 말풍선 자리. */
enum class RunMapTagPlacement {
    /** 오른쪽 아래 꼭짓점이 점 바로 위를 가리킨다. */
    ABOVE,

    /** 점 왼쪽 위로 비켜 둔다. */
    UPPER_LEFT,
}

/** 가상 동네 지도의 코스 모양. */
enum class RunMapRoute {
    /** 강변 반환 코스(약 2.9km). */
    OUT_AND_BACK,

    /** 새벽교·누리교를 도는 루프(약 2.6km). */
    LOOP,

    /** 인터벌 반환 코스(약 3.1km). 워밍업·빠르게·천천히 구간 색을 쓴다. */
    INTERVAL,
}

/** 경로 구간 색. */
enum class RunMapPace {
    IN_RANGE,
    FAST,
    SLOW,

    /** GPS가 약했던 구간. 점선으로 그린다. */
    WEAK_GPS,
    INTERVAL_FAST,
    INTERVAL_EASY,
    WARMUP,
}

/** [fromMeters]부터 [toMeters] 전까지 경로를 [pace] 색으로 칠한다. */
@Immutable
data class RunMapPaceSpan(
    val fromMeters: Int,
    val toMeters: Int,
    val pace: RunMapPace,
)

object RunMapDefaults {
    /** 달리는 중 화면에서 위쪽 카드가 덮는 높이. 지금 위치를 그 아래 가운데에 둔다. */
    val PadTop: Dp = 100.dp

    /** 달리는 중 화면에서 아래쪽이 가려지는 높이. */
    val PadBottom: Dp = 44.dp

    /** 카드 안 지도(출발 전·카운트다운). 위아래를 같게 둬서 출발 지점을 가운데에 둔다. */
    val CardPadding: Dp = 30.dp

    /** 기본 좌우 여백. [RunMap]의 `fit`이 아니면 축척이 고정이라 가운데 맞춤에만 쓴다. */
    val PadSide: Dp = 34.dp

    /** 지도를 펼친 화면. 위쪽 흐린 띠와 아래 시트를 비켜 달린 길을 가운데에 크게 맞춘다. */
    val ExpandedPadTop: Dp = 86.dp
    val ExpandedPadBottom: Dp = 324.dp
    val ExpandedPadSide: Dp = 40.dp
}

// 아래로 화면 배경색에 녹아드는 띠 높이
private val FadeHeight = 80.dp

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

/**
 * 달리기 지도. 디자인 확인용 가상 강변 동네(누리강·새벽교) 위에 오늘 코스를 [meters]까지 구간 페이스 색으로 그리고
 * 끝에 지금 위치([dot])를 둔다. 남은 길은 그리지 않는다. 0m면 출발 지점을 가운데에 둔다.
 *
 * 크기는 [modifier]로 정한다(너비·높이 모두 정해져 있어야 한다). [contentDescription] 뒤에 GPS 상태 문장을 붙여 읽어 준다.
 *
 * @param tag 점 위 말풍선 문구. [RunMapDot.SEARCH]에서는 숨긴다.
 * @param paceSpans 비우면 코스 기본 구간 색을 쓴다.
 * @param fade 아래쪽을 화면 배경색으로 흐리게 덮는다. 카드 안에서는 끈다.
 * @param padTop 지도 위쪽에서 가려지는 높이. 지금까지 달린 경로를 이 아래 영역 가운데에 맞춘다.
 * @param fit 달린 길이 위아래·좌우 여백 안에 꽉 차게 확대한다(지도를 펼친 화면). 끄면 달리기 화면 기본 축척이다.
 * @param kilometerPaces 1km 표시마다 옆에 띄울 그 1km 구간 페이스 글. 비우면 말풍선을 그리지 않는다.
 * @param tagPlacement 말풍선 자리. 펼친 지도처럼 1km 말풍선이 점 위를 차지하면 왼쪽 위로 비킨다.
 * @param showHeading 진행 방향 부채꼴을 그린다.
 * @param scenery 바탕 그림. [RunMapScenery.CITY_GRID]는 경로·1km 표시 없이 격자와 지금 위치만 그린다.
 */
@Composable
fun RunMap(
    meters: Int,
    dot: RunMapDot,
    contentDescription: String,
    modifier: Modifier = Modifier,
    tag: String? = null,
    route: RunMapRoute = RunMapRoute.OUT_AND_BACK,
    paceSpans: List<RunMapPaceSpan> = emptyList(),
    fade: Boolean = true,
    padTop: Dp = RunMapDefaults.PadTop,
    padBottom: Dp = RunMapDefaults.PadBottom,
    fit: Boolean = false,
    padSide: Dp = RunMapDefaults.PadSide,
    kilometerPaces: List<String> = emptyList(),
    tagPlacement: RunMapTagPlacement = RunMapTagPlacement.ABOVE,
    showHeading: Boolean = true,
    scenery: RunMapScenery = RunMapScenery.RIVERSIDE,
) {
    val colors = LearnRunTheme.colors
    val palette =
        remember(colors) {
            RunMapPalette(
                paceInRange = colors.paceInRange.line,
                paceFast = colors.paceFast.line,
                paceSlow = colors.paceSlow.line,
                weak = colors.gpsWeak,
                intervalFast = colors.intervalFast,
                intervalEasy = colors.intervalEasy,
                warmup = colors.intervalWarmup,
                start = colors.success,
                kilometer = colors.primaryText,
            )
        }
    val names =
        RunMapNames(
            river = stringResource(R.string.run_map_river),
            riversideRoad = stringResource(R.string.run_map_riverside_road),
            park = stringResource(R.string.run_map_park),
            townNorth = stringResource(R.string.run_map_town_north),
            townSouth = stringResource(R.string.run_map_town_south),
            streetNorth = stringResource(R.string.run_map_street_north),
            bridgeWest = stringResource(R.string.run_map_bridge_west),
            bridgeEast = stringResource(R.string.run_map_bridge_east),
        )
    val gpsSentence =
        when (dot) {
            RunMapDot.NONE -> null
            RunMapDot.SEARCH -> stringResource(R.string.run_map_gps_search)
            RunMapDot.WEAK -> stringResource(R.string.run_map_gps_weak)
            RunMapDot.LOST -> stringResource(R.string.run_map_gps_lost)
            else -> stringResource(R.string.run_map_gps_good)
        }
    val description = listOfNotNull(contentDescription.ifEmpty { null }, gpsSentence).joinToString(" ")
    val labelFont = LearnRunTheme.typography.caption.fontFamily
    val textMeasurer = rememberTextMeasurer()

    BoxWithConstraints(modifier.clipToBounds().background(RunMapLand)) {
        val width = maxWidth.value
        val height = maxHeight.value
        val scene =
            remember(width, height, meters, route, paceSpans, padTop, padBottom, palette, names, fit, padSide, scenery) {
                when (scenery) {
                    RunMapScenery.CITY_GRID -> {
                        buildCityGridScene(width, height, padTop.value, padBottom.value)
                    }

                    RunMapScenery.RIVERSIDE -> {
                        buildRunMapScene(
                            width,
                            height,
                            meters,
                            route,
                            paceSpans,
                            padTop.value,
                            padBottom.value,
                            palette,
                            names,
                            fit,
                            padSide.value,
                        )
                    }
                }
            }
        Spacer(
            Modifier
                .matchParentSize()
                .semantics {
                    this.contentDescription = description
                    role = Role.Image
                }.drawWithCache {
                    val measured =
                        scene.labels.map { label ->
                            val style =
                                TextStyle(
                                    fontFamily = labelFont,
                                    fontWeight = label.weight,
                                    fontSize = label.fontSize.dp.toSp(),
                                    letterSpacing = if (label.letterSpacing > 0f) label.letterSpacing.dp.toSp() else TextUnit.Unspecified,
                                )
                            label to textMeasurer.measure(label.text, style, softWrap = false, maxLines = 1)
                        }
                    onDrawBehind {
                        scale(density, pivot = Offset.Zero) { scene.shapes.forEach { drawMapShape(it) } }
                        measured.forEach { (label, layout) -> drawMapLabel(label, layout) }
                        scale(
                            density,
                            pivot = Offset.Zero,
                        ) { drawMarker(dot, scene.me, scene.heading, moved = showHeading && meters > 5, colors) }
                    }
                },
        )
        scene.kilometers.zip(kilometerPaces).forEachIndexed { index, (center, pace) ->
            val previous = scene.kilometers.getOrNull(index - 1)
            KilometerBubble(
                kilometer = stringResource(R.string.run_map_kilometer, index + 1),
                pace = pace,
                center = center,
                // 반환 코스라 앞 표시와 가까우면 아래로 내린다
                below = previous != null && abs(previous.y - center.y) < KM_BUBBLE_NEAR,
                mapWidth = width,
            )
        }
        if (!tag.isNullOrEmpty() && dot != RunMapDot.SEARCH && dot != RunMapDot.NONE) {
            MapTag(tag, dot, scene.me, tagPlacement)
        }
        if (fade) {
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(FadeHeight)
                    .background(Brush.verticalGradient(listOf(colors.screen.copy(alpha = 0f), colors.screen))),
            )
        }
    }
}

private fun DrawScope.drawMapShape(shape: MapShape) {
    shape.fill?.let { drawPath(shape.path, it, alpha = shape.alpha) }
    if (shape.stroke != null && shape.strokeWidth > 0f) {
        drawPath(
            shape.path,
            shape.stroke,
            alpha = shape.alpha,
            style =
                Stroke(
                    width = shape.strokeWidth,
                    cap = shape.cap,
                    join = StrokeJoin.Round,
                    pathEffect = shape.dash?.let { PathEffect.dashPathEffect(it) },
                ),
        )
    }
}

// 회색 글자에 흰 테두리를 먼저 둘러 길 위에서도 읽히게 한다.
private fun DrawScope.drawMapLabel(
    label: MapLabel,
    layout: TextLayoutResult,
) {
    val anchor = Offset(label.x * density, label.y * density)
    val topLeft = Offset(anchor.x - layout.size.width / 2f, anchor.y - layout.firstBaseline)
    rotate(label.rotation, pivot = anchor) {
        if (label.halo != null && label.haloWidth > 0f) {
            drawText(
                layout,
                color = label.halo,
                topLeft = topLeft,
                drawStyle = Stroke(width = label.haloWidth * density, join = StrokeJoin.Round),
            )
        }
        // 테두리를 그린 뒤 같은 글자 배치의 그리기 방식이 Stroke로 남아 있을 수 있어 채움을 직접 정한다.
        drawText(layout, color = label.fill, topLeft = topLeft, drawStyle = Fill)
    }
}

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
private fun DrawScope.drawMarker(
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
private const val KM_BUBBLE_NEAR = 60f
private const val KM_BUBBLE_EDGE = 8f
private const val KM_BUBBLE_MAX_WIDTH = 72f

/** 1km 표시 옆 흰 말풍선. 위에 "1 km", 아래에 그 구간 페이스. */
@Composable
private fun KilometerBubble(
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
private fun MapTag(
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

private val previewModifier: Modifier
    @Composable get() = Modifier.fillMaxWidth().height(LearnRunTheme.sizes.mapPreview)

@Preview(name = "찾는 중", widthDp = 390)
@Composable
private fun RunMapSearchPreview() {
    PreviewScreen {
        RunMap(
            meters = 0,
            dot = RunMapDot.SEARCH,
            contentDescription = "지도. GPS로 지금 위치를 찾는 중이에요",
            tag = "지금 위치",
            fade = false,
            padTop = RunMapDefaults.CardPadding,
            padBottom = RunMapDefaults.CardPadding,
            modifier = previewModifier,
        )
    }
}

@Preview(name = "도심 격자 · 출발 전", widthDp = 390)
@Composable
private fun RunMapCityGridPreview() {
    PreviewScreen {
        RunMap(
            meters = 0,
            dot = RunMapDot.PIN,
            contentDescription = "지도. 출발 지점",
            fade = false,
            padTop = RunMapDefaults.CardPadding,
            padBottom = RunMapDefaults.CardPadding,
            scenery = RunMapScenery.CITY_GRID,
            modifier = previewModifier,
        )
    }
}

@Preview(name = "출발", widthDp = 390)
@Composable
private fun RunMapStartPreview() {
    PreviewScreen {
        RunMap(
            meters = 0,
            dot = RunMapDot.RUN,
            contentDescription = "지도. 강변 산책로 출발 지점에 서 있어요",
            tag = "출발",
            fade = false,
            padTop = RunMapDefaults.CardPadding,
            padBottom = RunMapDefaults.CardPadding,
            modifier = previewModifier,
        )
    }
}

@Preview(name = "달리는 중", widthDp = 390)
@Composable
private fun RunMapRunningPreview() {
    PreviewScreen {
        RunMap(meters = 1540, dot = RunMapDot.RUN, contentDescription = "지도. 반환 코스 1.5km", tag = "지금 12:06", modifier = previewModifier)
    }
}

@Preview(name = "자동 멈춤", widthDp = 390)
@Composable
private fun RunMapAutoPausedPreview() {
    PreviewScreen {
        RunMap(
            meters = 810,
            dot = RunMapDot.AUTO_PAUSE,
            contentDescription = "지도. 반환 코스 0.8km",
            tag = "자동으로 멈췄어요",
            modifier = previewModifier,
        )
    }
}

@Preview(name = "GPS 약함", widthDp = 390)
@Composable
private fun RunMapGpsWeakPreview() {
    PreviewScreen {
        RunMap(
            meters = 1900,
            dot = RunMapDot.WEAK,
            contentDescription = "지도. 반환 코스 1.9km",
            tag = "지금 16:10",
            paceSpans =
                listOf(
                    RunMapPaceSpan(0, 200, RunMapPace.FAST),
                    RunMapPaceSpan(1750, 1900, RunMapPace.WEAK_GPS),
                ),
            modifier = previewModifier,
        )
    }
}

@Preview(name = "GPS 끊김", widthDp = 390)
@Composable
private fun RunMapGpsLostPreview() {
    PreviewScreen {
        RunMap(meters = 2060, dot = RunMapDot.LOST, contentDescription = "지도. 반환 코스 2.1km", tag = "16:10에서 멈춤", modifier = previewModifier)
    }
}
