package com.learnrun.feature.records.distance.scene

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.DecayAnimationSpec
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.calculateTargetValue
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.rememberSplineBasedDecay
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.gestures.ScrollScope
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.learnrun.core.designsystem.component.diorama.STAGE_MASCOT_FOOT
import com.learnrun.core.designsystem.component.diorama.StageMascotMotion
import com.learnrun.core.designsystem.theme.LearnRunDistanceScene
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.feature.records.distance.scene.DistanceSceneLayout.Companion.H
import com.learnrun.feature.records.distance.scene.DistanceSceneLayout.Companion.LABEL_WIDTH
import com.learnrun.feature.records.distance.scene.DistanceSceneLayout.Companion.MASCOT
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

// 누적 거리 장면 UI. 가로로 넘기는 그림(바탕·길·대상 아이콘·마스코트·불꽃)과 아래 이름 줄, 그림 아래쪽 '다음 목표' 표시줄.
// 크기는 모두 장면 단위(1단위 = 1dp)로 DistanceSceneLayout과 같은 좌표를 쓴다. 아이콘·그림은 꾸밈이라 접근성 트리에 넣지 않고,
// 같은 동작은 아래 이름 줄(버튼)과 표시줄이 맡는다.

/** 장면 단위 → Dp. 장면 좌표가 1dp 단위라 그대로 옮긴다. */
private val Float.sceneDp: Dp get() = Dp(this)

/** 아래 라벨 상태와 이름. 카드에서 문자열 리소스로 채워 넘긴다. */
internal class SceneTexts(
    val labelOf: (String) -> String,
    val labelKm: (String) -> String,
    val labelNext: (String) -> String,
    val labelMove: (String) -> String,
    val goalText: (GoalInfo?) -> String,
    val goalHome: String,
)

@Composable
internal fun DistanceScene(
    state: DistanceSceneState,
    texts: SceneTexts,
    reduced: Boolean,
    modifier: Modifier = Modifier,
    onShown: () -> Unit = {},
    canEnter: Boolean = true,
) {
    val layout = state.layout
    val palette = LearnRunTheme.distanceScene
    val colors = LearnRunTheme.colors
    val unit = LocalDensity.current.density
    val ink = remember(palette, colors.surface) { SceneInk(palette, colors.surface) }
    val textMeasurer = rememberTextMeasurer()
    val labelRow = labelRowHeight(textMeasurer)
    val decay = rememberSplineBasedDecay<Float>()
    val fling = remember(state, decay) { SceneSnapFling(state, decay) }

    // 등장이 끝날 때의 콜백을 부른다. 탭에 다시 들어온 첫 프레임 콜백은 ViewModel이 이번 방문 것으로 바꾸기 전일 수 있다.
    val shown by rememberUpdatedState(onShown)
    // 남겨 둔 카드로 먼저 그릴 때는 이번 방문 조회가 올 때까지 등장을 미룬다. 거리가 바뀌어 오면 이 장면은 새 장면으로 바뀐다.
    val enterAllowed by rememberUpdatedState(canEnter)
    LaunchedEffect(state) {
        snapshotFlow { state.viewportPx > 0 && state.scroll.maxValue != Int.MAX_VALUE && enterAllowed }.first { it }
        state.enter()
        withFrameNanos { }
        shown()
    }
    LaunchedEffect(state) {
        state.scroll.interactionSource.interactions.collect { interaction ->
            if (interaction is DragInteraction.Start) state.onUserScrollStarted()
        }
    }
    LaunchedEffect(state) {
        snapshotFlow { state.scroll.value to state.scroll.isScrollInProgress }.collectLatest { (_, moving) ->
            if (!moving) {
                delay(SETTLE_MILLIS)
                state.onScrollSettled()
            }
        }
    }

    BoxWithConstraints(modifier.fillMaxWidth().clip(LearnRunTheme.shapes.inset)) {
        val viewport = constraints.maxWidth
        state.attachViewport(viewport)
        Box(Modifier.horizontalScroll(state.scroll, enabled = !state.celebrating, flingBehavior = fling)) {
            Box(Modifier.size(layout.width.sceneDp, (H + labelRow).sceneDp)) {
                Canvas(Modifier.size(layout.width.sceneDp, H.sceneDp)) { drawSceneBackground(layout, ink, unit) }
                Canvas(Modifier.size(layout.width.sceneDp, H.sceneDp)) {
                    val x = state.mascotX
                    drawScenePath(layout, ink, unit, state.total, state.walkedX, state.fresh, x.takeUnless { layout.isFlying(it) })
                }
                layout.slots.forEach { slot ->
                    SceneSlotIcon(
                        slot = slot,
                        layout = layout,
                        slotState = if (state.isFresh(slot.key)) SlotState.LATER else layout.slotState(slot.index, state.total),
                        hop = state.hops[slot.key] ?: 0,
                        glow = state.glows[slot.key] ?: 0,
                        palette = palette,
                        textMeasurer = textMeasurer,
                        reduced = reduced,
                        onTap = { state.focusTarget(slot.key) },
                    )
                }
                SceneMascot(state, reduced)
                state.bursts.forEach { burst -> key(burst.id) { SceneBurst(state, burst, palette) } }
                SceneLabels(state, texts, labelRow, Modifier.offset(y = H.sceneDp))
            }
        }
        // 양 끝 가림: 왼쪽은 밝게, 오른쪽은 우주색으로 살짝 덮어 더 넘길 수 있음을 보인다.
        Box(
            Modifier
                .align(Alignment.TopStart)
                .size(FADE_WIDTH.sceneDp, H.sceneDp)
                .background(Brush.horizontalGradient(listOf(colors.surface.copy(alpha = 0.55f), Color.Transparent))),
        )
        Box(
            Modifier
                .align(Alignment.TopEnd)
                .size(FADE_WIDTH.sceneDp, H.sceneDp)
                .background(Brush.horizontalGradient(listOf(Color.Transparent, palette.spaceSkyDeep.copy(alpha = 0.45f)))),
        )
        GoalPill(
            state = state,
            texts = texts,
            reduced = reduced,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = (labelRow + GOAL_ABOVE_LABELS).sceneDp),
        )
    }
}

// ── 대상 아이콘 ──

@Suppress("LongParameterList")
@Composable
private fun SceneSlotIcon(
    slot: SceneSlot,
    layout: DistanceSceneLayout,
    slotState: SlotState,
    hop: Int,
    glow: Int,
    palette: LearnRunDistanceScene,
    textMeasurer: TextMeasurer,
    reduced: Boolean,
    onTap: () -> Unit,
) {
    val sky = slot.skyY != null
    val anchorY = if (sky) SKY_ANCHOR else GROUND_ANCHOR
    val baseY = slot.skyY ?: layout.baseY(slot.x)
    val hopProgress = remember { Animatable(1f) }
    val glowAlpha = remember { Animatable(0f) }
    LaunchedEffect(hop) {
        if (hop == 0 || reduced) return@LaunchedEffect
        hopProgress.snapTo(0f)
        hopProgress.animateTo(1f, tween(HOP_MILLIS, easing = LinearEasing))
    }
    LaunchedEffect(glow) {
        if (glow == 0 || reduced) return@LaunchedEffect
        glowAlpha.animateTo(1f, tween(GLOW_FADE_MILLIS))
        delay(GLOW_HOLD_MILLIS)
        glowAlpha.animateTo(0f, tween(GLOW_FADE_MILLIS))
    }
    val breathe = if (slotState == SlotState.NEXT && !reduced) breatheAlpha() else null
    val iconKey = IconKeys[slot.key] ?: slot.key
    val ghost = slotState == SlotState.LATER
    Box(
        Modifier
            .offset((slot.x - ICON_BOX_W / 2).sceneDp, (baseY - anchorY).sceneDp)
            .size(ICON_BOX_W.sceneDp, ICON_BOX_H.sceneDp),
    ) {
        Canvas(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val h = hopFrame(hopProgress.value)
                    translationY = h.dy * density
                    scaleX = h.sx
                    scaleY = h.sy
                    alpha = breathe?.value ?: 1f
                    transformOrigin = TransformOrigin(0.5f, anchorY / ICON_BOX_H)
                },
        ) {
            val unit = density
            val anchor = Offset(ICON_BOX_W / 2 * unit, anchorY * unit)
            val g = glowAlpha.value
            if (g > 0f) {
                val center = Offset(anchor.x, if (sky) anchor.y else anchor.y - GLOW_LIFT * unit)
                drawCircle(
                    Brush.radialGradient(
                        listOf(palette.glowInner.copy(alpha = 0.85f * g), palette.burstGold.copy(alpha = 0.45f * g), Color.Transparent),
                        center = center,
                        radius = GLOW_RADIUS * unit,
                    ),
                    radius = GLOW_RADIUS * unit,
                    center = center,
                )
            }
            ghostLayer(ghost) {
                withTransform({ translate(anchor.x, anchor.y) }) { drawLandmarkIcon(iconKey, palette, textMeasurer, unit) }
            }
        }
        // 누르는 곳은 아이콘 둘레만. 이웃 칸과 겹치지 않게 칸보다 좁다.
        Box(
            Modifier
                .offset((ICON_BOX_W / 2 - TAP_HALF_WIDTH).sceneDp, (if (sky) SKY_ANCHOR - SKY_TAP_HALF else GROUND_TAP_TOP).sceneDp)
                .size(
                    (TAP_HALF_WIDTH * 2).sceneDp,
                    (if (sky) SKY_TAP_HALF * 2 else GROUND_ANCHOR + GROUND_TAP_BELOW - GROUND_TAP_TOP).sceneDp,
                ).clearAndSetSemantics {}
                .pointerInput(onTap) { detectTapGestures { onTap() } },
        )
    }
}

/** 아직 못 간 대상은 이름·아이콘을 그대로 두고 흐리게(채도 0.25, 밝기 1.12, 불투명도 0.55) 그린다. */
private inline fun DrawScope.ghostLayer(
    ghost: Boolean,
    crossinline block: DrawScope.() -> Unit,
) {
    if (!ghost) {
        block()
        return
    }
    drawIntoCanvas { canvas ->
        canvas.saveLayer(Rect(Offset.Zero, size), GhostPaint)
        block()
        canvas.restore()
    }
}

private val GhostPaint =
    Paint().apply {
        val matrix = ColorMatrix().apply { setToSaturation(GHOST_SATURATION) }
        matrix *= ColorMatrix().apply { setToScale(GHOST_BRIGHTNESS, GHOST_BRIGHTNESS, GHOST_BRIGHTNESS, 1f) }
        colorFilter = ColorFilter.colorMatrix(matrix)
        alpha = GHOST_ALPHA
    }

/** 다음 대상은 천천히 깜빡인다(불투명도 1 ↔ 0.6, 2.2초). */
@Composable
private fun breatheAlpha() =
    rememberInfiniteTransition(label = "nextBreathe").animateFloat(
        initialValue = 1f,
        targetValue = BREATHE_MIN,
        animationSpec = infiniteRepeatable(tween(BREATHE_HALF_MILLIS, easing = EaseInOut), RepeatMode.Reverse),
        label = "nextBreatheAlpha",
    )

private data class HopFrame(
    val dy: Float,
    val sx: Float,
    val sy: Float,
)

// 통 튀기: 위로 튀었다 내려앉으며 살짝 눌리고 한 번 더 작게 튄다(650ms). 구간마다 같은 easing을 쓴다.
private val HopKeys =
    listOf(
        0f to HopFrame(0f, 1f, 1f),
        0.35f to HopFrame(-14f, 1.06f, 0.97f),
        0.6f to HopFrame(0f, 1.04f, 0.96f),
        0.78f to HopFrame(-4f, 1f, 1f),
        1f to HopFrame(0f, 1f, 1f),
    )

private fun hopFrame(p: Float): HopFrame {
    if (p >= 1f) return HopKeys.last().second
    val i = HopKeys.indexOfLast { it.first <= p }.coerceAtMost(HopKeys.size - 2)
    val (t0, a) = HopKeys[i]
    val (t1, b) = HopKeys[i + 1]
    val e = HopEasing.transform((p - t0) / (t1 - t0))
    return HopFrame(lerp(a.dy, b.dy, e), lerp(a.sx, b.sx, e), lerp(a.sy, b.sy, e))
}

private fun lerp(
    a: Float,
    b: Float,
    t: Float,
) = a + (b - a) * t

// ── '나' 마스코트 ──

/**
 * 홈 스테이지와 같은 달리기 스프라이트(StageMascotMotion.RUN)를 길 위에 세운다. 첫 진입 때는 뒤에서 달려 들어오고,
 * 우주 구간에서는 몸을 14° 앞으로 기울이고 등 뒤 불꽃으로 난다. 다리는 땅(0.5초)보다 느리게(0.76초) 휘젓는다.
 */
@Composable
private fun SceneMascot(
    state: DistanceSceneState,
    reduced: Boolean,
) {
    val layout = state.layout
    val flying by remember(state) { derivedStateOf { layout.isFlying(state.mascotX) } }
    val motion = StageMascotMotion.RUN
    val sheet = ImageBitmap.imageResource(motion.sheet)
    val palette = LearnRunTheme.distanceScene
    val loops = !reduced
    val frame =
        if (loops) {
            rememberInfiniteTransition(label = "distanceMascot").animateFloat(
                initialValue = 0f,
                targetValue = motion.frames.toFloat(),
                animationSpec =
                    infiniteRepeatable(tween(if (flying) FLY_CYCLE_MILLIS else RUN_CYCLE_MILLIS, easing = LinearEasing)),
                label = "distanceMascotFrame",
            )
        } else {
            null
        }
    val effects =
        if (loops && flying) {
            rememberInfiniteTransition(label = "distanceFlight")
        } else {
            null
        }
    val bob = effects?.animateFloat(0f, 1f, infiniteRepeatable(tween(BOB_HALF_MILLIS, easing = EaseInOut), RepeatMode.Reverse), "bob")
    val flame = effects?.animateFloat(0f, 1f, infiniteRepeatable(tween(FLAME_MILLIS, easing = EaseInOut), RepeatMode.Reverse), "flame")
    val spark = effects?.animateFloat(0f, 1f, infiniteRepeatable(tween(SPARK_MILLIS, easing = LinearEasing)), "spark")
    Box(
        Modifier
            .offset {
                val x = state.mascotX
                IntOffset(
                    ((x - MASCOT / 2) * density).roundToInt(),
                    ((layout.mascotY(x) - MASCOT * STAGE_MASCOT_FOOT) * density).roundToInt(),
                )
            }.size(MASCOT.sceneDp)
            .graphicsLayer { translationY = -(bob?.value ?: 0f) * FLY_BOB * density },
    ) {
        if (flying) {
            Canvas(Modifier.fillMaxSize()) {
                drawFlame(palette, flame?.value ?: 0.5f, density)
                drawSparks(palette, spark?.value, density)
            }
        }
        Canvas(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    rotationZ = if (flying) FLY_TILT else 0f
                    transformOrigin = TransformOrigin(0.5f, 0.7f)
                },
        ) {
            val side = sheet.width / motion.columns
            val f = (frame?.value ?: 0f).toInt().coerceIn(0, motion.frames - 1)
            drawImage(
                image = sheet,
                srcOffset = IntOffset((f % motion.columns) * side, (f / motion.columns) * side),
                srcSize = IntSize(side, side),
                dstSize = IntSize(size.width.toInt(), size.height.toInt()),
                filterQuality = FilterQuality.Medium,
            )
        }
    }
}

/** 등 뒤(왼쪽 아래) 불꽃. 오른쪽 끝을 축으로 14° 기울이고 길이가 0.82~1.18배로 일렁인다. */
private fun DrawScope.drawFlame(
    p: LearnRunDistanceScene,
    k: Float,
    unit: Float,
) {
    val pivot = Offset(FLAME_PIVOT_X * unit, FLAME_PIVOT_Y * unit)
    withTransform({
        rotate(FLY_TILT, pivot)
        scale(lerp(0.82f, 1.18f, k), lerp(0.92f, 1.05f, k), pivot)
    }) {
        val w = FLAME_W * unit
        val h = FLAME_H * unit
        val center = Offset(pivot.x - w * 0.05f, pivot.y)
        drawOval(
            Brush.radialGradient(
                0f to p.flameCore,
                0.18f to p.flameCore,
                0.34f to p.flameMid,
                0.62f to p.flameOuter,
                0.76f to p.flameOuter.copy(alpha = 0f),
                center = center,
                radius = w,
            ),
            topLeft = Offset(pivot.x - w, pivot.y - h / 2),
            size = Size(w, h),
        )
    }
}

/** 불티 두 개가 뒤로 흩어지며 사라진다(0.7초, 둘째는 반 박자 늦게). */
private fun DrawScope.drawSparks(
    p: LearnRunDistanceScene,
    t: Float?,
    unit: Float,
) {
    if (t == null) return
    SparkStarts.forEachIndexed { i, start ->
        val k = (t + i * 0.5f) % 1f
        val c = Offset((start.x - SPARK_DRIFT_X * k) * unit, (start.y + SPARK_DRIFT_Y * k) * unit)
        drawCircle(p.spark, SPARK_RADIUS * unit, c, alpha = 1f - k)
    }
}

private val SparkStarts = listOf(Offset(-6.5f, 31.5f), Offset(-2.5f, 35.5f))

// ── 처음 지난 대상 불꽃 ──

@Composable
private fun SceneBurst(
    state: DistanceSceneState,
    burst: SceneBurst,
    palette: LearnRunDistanceScene,
) {
    val layout = state.layout
    val slot = layout.slotOf(burst.key) ?: return
    val cy = slot.skyY ?: (layout.baseY(slot.x) - GLOW_LIFT)
    val progress = remember { Animatable(0f) }
    LaunchedEffect(burst.id) {
        progress.animateTo(1f, tween(BURST_MILLIS, easing = LinearEasing))
        state.burstDone(burst)
    }
    val colors = listOf(palette.burstGold, palette.burstBlue, palette.burstRed, palette.burstGreen)
    Canvas(
        Modifier
            .offset((slot.x - BURST_BOX / 2).sceneDp, (cy - BURST_BOX / 2).sceneDp)
            .size(BURST_BOX.sceneDp),
    ) {
        val unit = density
        val center = Offset(size.width / 2, size.height / 2)
        val ms = progress.value * BURST_MILLIS
        repeat(BURST_RAYS) { i ->
            val small = i % 2 == 1
            val p = (ms / if (small) BURST_MILLIS else BURST_SHORT_MILLIS).coerceIn(0f, 1f)
            val e = BurstEasing.transform(p)
            val angle = i * (2 * PI / BURST_RAYS)
            val d = BURST_REACH * e * unit
            val alpha = if (p < 0.7f) 1f else 1f - (p - 0.7f) / 0.3f
            val r = (if (small) 3f else 4f) * (0.3f + 0.7f * e) * unit
            drawCircle(colors[i % colors.size], r, center + Offset((sin(angle) * d).toFloat(), (-cos(angle) * d).toFloat()), alpha = alpha)
        }
        val ring = (ms / RING_MILLIS).coerceIn(0f, 1f)
        val re = RingEasing.transform(ring)
        val scale = 0.3f + 1.4f * re
        drawCircle(
            palette.burstGold,
            (RING_RADIUS - RING_STROKE / 2) * scale * unit,
            center,
            alpha = 1f - re,
            style = Stroke(RING_STROKE * scale * unit),
        )
    }
}

/** 카드를 받기 전 장면 자리. 장면과 같은 높이를 미리 잡아 두어 장면이 들어올 때 아래 카드가 밀리지 않게 한다. */
@Composable
internal fun DistanceScenePlaceholder(modifier: Modifier = Modifier) {
    val labelRow = labelRowHeight(rememberTextMeasurer())
    Box(modifier.fillMaxWidth().height((H + labelRow).sceneDp))
}

// ── 아래 이름 줄 ──

// 이름·거리 두 줄을 지금 글꼴 크기로 재서 이름 줄 높이를 정한다. 시스템 글꼴을 키우면 줄이 같이 높아진다.
@Composable
private fun labelRowHeight(textMeasurer: TextMeasurer): Float {
    val typography = LearnRunTheme.typography
    val density = LocalDensity.current
    return remember(textMeasurer, typography, density) {
        val px =
            textMeasurer.measure(LABEL_SAMPLE, typography.labelSmall, maxLines = 1).size.height +
                textMeasurer.measure(LABEL_SAMPLE, typography.caption, maxLines = 1).size.height
        labelRowHeight(px / density.density, LABEL_TOP)
    }
}

@Composable
private fun SceneLabels(
    state: DistanceSceneState,
    texts: SceneTexts,
    rowHeight: Float,
    modifier: Modifier,
) {
    val layout = state.layout
    val colors = LearnRunTheme.colors
    val typography = LearnRunTheme.typography
    Box(
        modifier
            .size(layout.width.sceneDp, rowHeight.sceneDp)
            .background(colors.surface),
    ) {
        layout.slots.forEach { slot ->
            val st = if (state.isFresh(slot.key)) SlotState.LATER else layout.slotState(slot.index, state.total)
            val lit = state.litKey == slot.key && st != SlotState.LATER
            val name = texts.labelOf(slot.key)
            Column(
                Modifier
                    // 이름 너비를 재서 양 끝 이름이 장면 칸 밖으로 잘리지 않게 안쪽으로 민다. 스크롤 값은 배치 단계에서만 읽는다.
                    .layout { measurable, constraints ->
                        val placeable = measurable.measure(constraints.copy(minWidth = 0, maxWidth = Constraints.Infinity))
                        val left =
                            labelLeft(
                                center = slot.x * density,
                                width = placeable.width.toFloat(),
                                scroll = state.scroll.value.toFloat(),
                                viewport = state.viewportPx.toFloat(),
                            )
                        layout(placeable.width, placeable.height) { placeable.place(left.roundToInt(), LABEL_TOP.dp.roundToPx()) }
                    }.widthIn(min = LABEL_WIDTH.sceneDp)
                    .clip(LearnRunTheme.shapes.badge)
                    .background(if (lit) colors.surfaceTint else Color.Transparent)
                    .clickable(role = Role.Button, onClickLabel = texts.labelMove(name)) { state.focusTarget(slot.key) },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    if (st == SlotState.NEXT) texts.labelNext(name) else name,
                    style = typography.labelSmall,
                    color =
                        when {
                            lit || st == SlotState.NEXT -> colors.primaryText
                            st == SlotState.LATER -> colors.textDisabled
                            else -> colors.textPrimary
                        },
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Visible,
                )
                Text(texts.labelKm(kmLabelText(slot.meters)), style = typography.caption, color = colors.textSecondary, maxLines = 1)
            }
        }
    }
}

// ── 다음 목표 표시줄 ──

/**
 * 장면 아래쪽(바위 쪽)에 고정한 표시줄. 내 위치에서는 '다음 목표까지 N km'와 지난 대상~다음 대상 구간 막대,
 * 눌러 본 대상은 'N km 남았어요'·'N km 더 달렸어요'(초록 가득 찬 막대)다. 누르면 내 위치로 돌아간다.
 * 바뀔 때 살짝 눌렸다 튀고 막대에 빛이 지나가며, 진입 때는 아래에서 떠오르며 막대가 차오른다.
 */
@Composable
private fun GoalPill(
    state: DistanceSceneState,
    texts: SceneTexts,
    reduced: Boolean,
    modifier: Modifier,
) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    val palette = LearnRunTheme.distanceScene
    val goal = state.goal
    val enter = remember { Animatable(1f) }
    val pop = remember { Animatable(1f) }
    val shine = remember { Animatable(1f) }
    val bar = remember { Animatable(goal?.progress ?: 0f) }
    val handledEnters = remember { mutableIntStateOf(0) }
    LaunchedEffect(state.goalEnters) {
        if (state.goalEnters == 0 || reduced) return@LaunchedEffect
        enter.snapTo(0f)
        enter.animateTo(1f, tween(GOAL_ENTER_MILLIS, GOAL_ENTER_DELAY_MILLIS, GoalEasing))
    }
    LaunchedEffect(state.goalPops, state.goalEnters) {
        if (reduced || (state.goalPops == 0 && state.goalEnters == 0)) return@LaunchedEffect
        shine.snapTo(0f)
        shine.animateTo(1f, tween(SHINE_MILLIS, SHINE_DELAY_MILLIS, EaseOut))
    }
    LaunchedEffect(state.goalPops) {
        if (state.goalPops == 0 || reduced) return@LaunchedEffect
        pop.snapTo(0f)
        pop.animateTo(1f, tween(POP_MILLIS, easing = LinearEasing))
    }
    LaunchedEffect(goal?.progress, state.goalEnters) {
        val target = goal?.progress ?: 0f
        when {
            reduced -> {
                bar.snapTo(target)
            }

            state.goalEnters != handledEnters.intValue -> {
                handledEnters.intValue = state.goalEnters
                bar.snapTo(0f)
                bar.animateTo(target, tween(BAR_FILL_MILLIS, BAR_FILL_DELAY_MILLIS, GoalEasing))
            }

            else -> {
                bar.animateTo(target, tween(BAR_SLIDE_MILLIS, easing = GoalEasing))
            }
        }
    }
    val shape = LearnRunTheme.shapes.badge
    Column(
        modifier
            .graphicsLayer {
                val e = enter.value
                val (dy, s) = popFrame(pop.value)
                alpha = if (state.goalVisible) e else 0f
                translationY = (dy + (1 - e) * GOAL_ENTER_RISE) * density
                val enterScale = lerp(GOAL_ENTER_SCALE, 1f, e)
                scaleX = s * enterScale
                scaleY = s * enterScale
            }.drawBehind {
                drawRoundRect(
                    colors.cardLip,
                    topLeft = Offset(0f, GOAL_LIP * density),
                    size = size,
                    cornerRadius = CornerRadius(GOAL_CORNER * density),
                )
            }.clip(shape)
            .background(colors.surface.copy(alpha = 0.88f))
            .clickable(enabled = state.goalVisible, role = Role.Button, onClickLabel = texts.goalHome) { state.goHome() }
            .widthIn(min = GOAL_MIN_WIDTH.sceneDp)
            .width(IntrinsicSize.Max)
            .padding(horizontal = spacing.md, vertical = spacing.xs),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(texts.goalText(goal), style = LearnRunTheme.typography.labelSmall, color = colors.textPrimary, maxLines = 1)
        if (goal != null) {
            val done = goal.kind == GoalKind.OVER
            Box(
                Modifier
                    .padding(top = spacing.xxs)
                    .fillMaxWidth()
                    .height(GOAL_BAR.sceneDp)
                    .clip(LearnRunTheme.shapes.pill)
                    .background(colors.cardLip),
            ) {
                Box(
                    Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(bar.value.coerceIn(0f, 1f))
                        .clip(LearnRunTheme.shapes.pill)
                        .background(
                            Brush.horizontalGradient(
                                if (done) {
                                    listOf(
                                        palette.goalBarDoneStart,
                                        palette.goalBarDoneEnd,
                                    )
                                } else {
                                    listOf(palette.goalBarStart, palette.goalBarEnd)
                                },
                            ),
                        ).drawWithContent {
                            drawContent()
                            val k = shine.value
                            if (k < 1f) {
                                val w = size.width * SHINE_WIDTH
                                val x = (-1f + SHINE_TRAVEL * k) * w
                                drawRect(
                                    Brush.horizontalGradient(
                                        listOf(Color.Transparent, colors.surface.copy(alpha = 0.85f), Color.Transparent),
                                        startX = x,
                                        endX = x + w,
                                    ),
                                    topLeft = Offset(x, 0f),
                                    size = Size(w, size.height),
                                )
                            }
                        },
                )
            }
        }
    }
}

// 표시줄 누르기: 살짝 눌렸다(2, 0.97배) 튀어 오르고(-3, 1.04배) 돌아온다.
private fun popFrame(p: Float): Pair<Float, Float> {
    val keys = listOf(0f to (0f to 1f), 0.25f to (2f to 0.97f), 0.6f to (-3f to 1.04f), 1f to (0f to 1f))
    if (p >= 1f) return 0f to 1f
    val i = keys.indexOfLast { it.first <= p }.coerceAtMost(keys.size - 2)
    val (t0, a) = keys[i]
    val (t1, b) = keys[i + 1]
    val e = PopEasing.transform((p - t0) / (t1 - t0))
    return lerp(a.first, b.first, e) to lerp(a.second, b.second, e)
}

// ── 스냅 ──

/** 손을 떼면 대상 칸이나 '나' 위치 중 가장 가까운 곳에 멈춘다(시안 scroll-snap mandatory). */
private class SceneSnapFling(
    private val state: DistanceSceneState,
    private val decay: DecayAnimationSpec<Float>,
) : FlingBehavior {
    override suspend fun ScrollScope.performFling(initialVelocity: Float): Float {
        val current = state.scroll.value.toFloat()
        val projected = current + decay.calculateTargetValue(0f, initialVelocity)
        val target =
            state
                .snapTargetsPx()
                .minByOrNull { abs(it - projected) }
                ?.coerceIn(0f, state.scroll.maxValue.toFloat()) ?: return initialVelocity
        var last = current
        animate(current, target, initialVelocity, SnapSpring) { value, _ ->
            scrollBy(value - last)
            last = value
        }
        return 0f
    }
}

private val SnapSpring: AnimationSpec<Float> = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow)

/** 시안의 아이콘 이름 키. 카탈로그 키와 다른 것만 옮긴다. */
private val IconKeys =
    mapOf(
        "MARIANA_TRENCH" to "MARIANA",
        "PANAMA_CANAL" to "PANAMA",
        "CAMINO_DE_SANTIAGO" to "CAMINO",
        "SAHARA_CROSSING" to "SAHARA",
        "KOREA_COASTLINE" to "KOREA_DULLE",
    )

private val EaseInOut = CubicBezierEasing(0.42f, 0f, 0.58f, 1f)
private val EaseOut = CubicBezierEasing(0f, 0f, 0.58f, 1f)
private val HopEasing = CubicBezierEasing(0.3f, 0.8f, 0.4f, 1f)
private val PopEasing = CubicBezierEasing(0.3f, 0.7f, 0.4f, 1f)
private val GoalEasing = CubicBezierEasing(0.2f, 0.8f, 0.3f, 1f)
private val BurstEasing = CubicBezierEasing(0.2f, 0.7f, 0.3f, 1f)
private val RingEasing = EaseOut

private const val SETTLE_MILLIS = 140L
private const val FADE_WIDTH = 22f

// 아이콘 칸: 바닥 아이콘은 (85, 150)이 바닥 가운데, 하늘 아이콘은 (85, 90)이 가운데다.
private const val ICON_BOX_W = 170f
private const val ICON_BOX_H = 180f
private const val GROUND_ANCHOR = 150f
private const val SKY_ANCHOR = 90f
private const val TAP_HALF_WIDTH = 48f
private const val GROUND_TAP_TOP = 20f
private const val GROUND_TAP_BELOW = 10f
private const val SKY_TAP_HALF = 45f
private const val GLOW_LIFT = 46f
private const val GLOW_RADIUS = 62f
private const val HOP_MILLIS = 650
private const val GLOW_FADE_MILLIS = 600
private const val GLOW_HOLD_MILLIS = 1_000L
private const val BREATHE_MIN = 0.6f
private const val BREATHE_HALF_MILLIS = 1_100
private const val GHOST_SATURATION = 0.25f
private const val GHOST_BRIGHTNESS = 1.12f
private const val GHOST_ALPHA = 0.55f

private const val RUN_CYCLE_MILLIS = 500
private const val FLY_CYCLE_MILLIS = 760
private const val FLY_TILT = 14f
private const val FLY_BOB = 5f
private const val BOB_HALF_MILLIS = 1_200
private const val FLAME_MILLIS = 140
private const val SPARK_MILLIS = 700
private const val FLAME_PIVOT_X = 13f
private const val FLAME_PIVOT_Y = 30f
private const val FLAME_W = 22f
private const val FLAME_H = 12f
private const val SPARK_RADIUS = 1.5f
private const val SPARK_DRIFT_X = 16f
private const val SPARK_DRIFT_Y = 6f

private const val BURST_BOX = 150f
private const val BURST_RAYS = 10
private const val BURST_MILLIS = 1_000
private const val BURST_SHORT_MILLIS = 900
private const val BURST_REACH = 62f
private const val RING_MILLIS = 800f
private const val RING_RADIUS = 32f
private const val RING_STROKE = 3f

private const val LABEL_TOP = 2f

// 이름 줄 높이를 잴 때 쓰는 글자. 한글·숫자 높이가 같이 들어가게 한다.
private const val LABEL_SAMPLE = "에펠탑 0.33km"
private const val GOAL_ABOVE_LABELS = 10f
private const val GOAL_MIN_WIDTH = 170f
private const val GOAL_BAR = 4f
private const val GOAL_LIP = 3f
private const val GOAL_CORNER = 10f
private const val GOAL_ENTER_RISE = 14f
private const val GOAL_ENTER_SCALE = 0.96f
private const val GOAL_ENTER_MILLIS = 420
private const val GOAL_ENTER_DELAY_MILLIS = 250
private const val POP_MILLIS = 420
private const val SHINE_MILLIS = 700
private const val SHINE_DELAY_MILLIS = 120
private const val SHINE_WIDTH = 0.4f
private const val SHINE_TRAVEL = 3.6f
private const val BAR_FILL_MILLIS = 1_000
private const val BAR_FILL_DELAY_MILLIS = 200
private const val BAR_SLIDE_MILLIS = 520
