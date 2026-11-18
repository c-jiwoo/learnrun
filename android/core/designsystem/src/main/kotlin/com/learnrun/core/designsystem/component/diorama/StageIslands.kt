package com.learnrun.core.designsystem.component.diorama

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import com.learnrun.core.designsystem.component.PreviewScreen
import com.learnrun.core.designsystem.component.animatorDurationScale
import com.learnrun.core.designsystem.component.floating
import com.learnrun.core.designsystem.component.keycap
import com.learnrun.core.designsystem.theme.Keycap
import com.learnrun.core.designsystem.theme.LearnRunMotion
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.designsystem.theme.ZonePalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Collections
import java.util.IdentityHashMap
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** 홈 디오라마에서 섬의 자리. 왼쪽 아래, 가운데, 오른쪽 위다. 지금 단계를 보면 지난·지금·다음 단계가 이 순서로 앉는다. */
enum class StageIslandRole {
    PREVIOUS,
    CURRENT,
    NEXT,
}

/** 섬 하나. [flags]는 이번 주 그 단계에서 달린 횟수로, 노드 오른쪽 위에 깃발과 개수를 단다. */
@Immutable
data class StageIslandSpec(
    val stage: Int,
    val state: StageNodeState,
    val flags: Int = 0,
)

/** 추천 알약을 붙일 섬 자리와 글. 가운데 섬은 노드 위에, 오른쪽 위 섬은 노드 왼쪽에 붙인다. */
@Immutable
data class StageIslandPick(
    val role: StageIslandRole,
    val text: String,
)

/**
 * 고른 섬의 화면 위치(dp, 끌어올린 뒤). 둘레만 밝히는 어둠막을 그릴 때 쓴다.
 * [island]는 섬 윗면 가운데, [node]는 노드 가운데, [width]는 섬 윗면 폭이다.
 */
@Immutable
data class StageIslandAnchor(
    val island: DpOffset,
    val node: DpOffset,
    val width: Dp,
)

/** 섬을 놓는 방식. */
enum class StageIslandsLayout {
    /** 아래 안내가 없을 때. 띠 전체에 가운데 섬을 크게, 이웃 섬을 위아래로 벌려 둔다(홈 첫 화면). */
    OPEN,

    /** 아래 안내가 있을 때. 섬·노드·이름표 전체가 띠 안에 들어오도록 함께 줄이고 늘린다. */
    FIT,

    /**
     * 잠긴 단계 안내처럼 아래 절반을 안내가 덮을 때. 누른 섬을 띠 가운데 크게 두고 이웃 섬은 흐리게 둔다.
     * 왼쪽 아래 섬 이름표는 안내에 가려 달지 않는다.
     */
    FOCUS,
}

/**
 * 섬을 끌어 한 단계 위를 가운데 둔 장면으로 옮겨 가는 중일 때의 도착 장면. [center]·[previous]·[next]가 도착 장면의 섬이고,
 * [progress]는 0(지금 장면)~1(도착 장면) 사이 진행률이다. 매 프레임 바뀌므로 그리기·배치 단계에서만 읽는다.
 */
@Immutable
class StageIslandsShift(
    val center: StageIslandSpec,
    val previous: StageIslandSpec?,
    val next: StageIslandSpec?,
    val progress: () -> Float,
)

object StageIslandsDefaults {
    /** 섬 세 개와 노드·이름표가 알아볼 만한 크기로 들어가는 가장 낮은 띠 높이. */
    val MinHeight: Dp = 200.dp
}

/**
 * 홈 디오라마. 화면 전체 크기로 깔고, [bandTop]~[bandBottom] 띠 안에 가운데 섬을 크게, 왼쪽 아래·오른쪽 위 섬을 작게 두어
 * 하늘길로 잇는다. 섬마다 받침대 위에 [StageNode]를 세우고 [label]을 이름표로 단다([labeled]가 false인 자리는 달지 않는다). 이름표 글자색은 [LocalContentColor]로 받는다.
 * [selected]가 있으면 그 섬만 남기고 화면 가로 가운데로 옮겨 노드 윗면이 [selectedTop]에 오게 한다(단계 시트).
 * 다른 섬·하늘길·구름과 이름표·추천 알약은 흐리게 지운다. 섬 전체는 위아래로 천천히 떠 있다.
 * [shift]가 있으면 섬마다 지금 자리에서 도착 장면의 자리로 진행률만큼 옮기고 키운다. 화면 밖으로 나가는 섬과 새로 들어오는 섬은
 * 하늘길 바깥쪽에서 작아지며 흐려진다. 옮기는 동안에는 이름표·깃발·추천 알약을 그리지 않고 노드도 누를 수 없다.
 * [morphKey]가 바뀐 뒤 처음 바뀐 장면(띠·배치가 바뀌고 섬은 그대로)은 [shift]처럼 섬마다 이전 자리에서 새 자리로 `enter` 동안 옮기고 키운다.
 * 홈 아래 안내를 접고 펼 때 섬이 한 번에 튀지 않게 쓴다. 시스템 애니메이션을 끈 기기와 미리보기에서는 바로 바꾼다.
 * [mascot]이 있으면 모든 섬의 노드를 받침대 위 바닥 타일([StageTile])로 바꾸고, 가운데 섬 타일 위에 [StageMascot]을 세운다.
 * 마스코트는 섬을 옮기는 동안에는 빼고, 시트가 열리면 고른 섬과 함께 올라간다.
 * [prefetch]에는 끌어서 곧 볼 수 있는 단계(가운데 앞뒤 두 단계)의 섬을 넘긴다. 이웃 단계로 옮기는 장면을 백그라운드에서
 * 미리 만들어 둬, 끌기 시작하거나 단계를 넘는 순간 메인 스레드에서 섬 path 수백 개를 만들지 않게 한다.
 * 원본은 홈 4안 화면 소스의 `L`(첫 화면)과 `lay`·`extent`(안내 카드가 있는 화면) 배치다.
 */
@Composable
fun StageIslands(
    center: StageIslandSpec,
    modifier: Modifier = Modifier,
    previous: StageIslandSpec? = null,
    next: StageIslandSpec? = null,
    currentStage: Int = center.stage,
    layout: StageIslandsLayout = StageIslandsLayout.OPEN,
    bandTop: Dp = 0.dp,
    bandBottom: Dp = Dp.Unspecified,
    pick: StageIslandPick? = null,
    mascot: StageMascotMotion? = null,
    selected: StageIslandRole? = null,
    selectedTop: Dp = Dp.Unspecified,
    ring: StageIslandRole? = null,
    shift: StageIslandsShift? = null,
    morphKey: Any? = null,
    prefetch: List<StageIslandSpec> = emptyList(),
    contentDescription: String? = null,
    onNodeClick: ((StageIslandRole) -> Unit)? = null,
    nodeModifier: (StageIslandRole) -> Modifier = { Modifier },
    onAnchor: ((StageIslandAnchor) -> Unit)? = null,
    labeled: (StageIslandRole) -> Boolean = { true },
    label: @Composable (role: StageIslandRole) -> Unit,
) {
    val islands =
        remember(center, previous, next) {
            buildList {
                previous?.let { add(StageIslandRole.PREVIOUS to it) }
                add(StageIslandRole.CURRENT to center)
                next?.let { add(StageIslandRole.NEXT to it) }
            }
        }
    // 섬 모양은 단계 번호로만 정해지므로 끌어서 단계를 넘을 때마다 다시 만들지 않고 만들어 둔 것을 쓴다(S15P31E104-680).
    val modelCache = remember { IslandModelCache() }
    val models = remember(islands) { islands.associate { (_, spec) -> spec.stage to modelCache.get(spec.stage) } }
    val pickRole = pick?.role?.takeIf { role -> islands.any { it.first == role } }
    val motion = LearnRunTheme.motion
    val animated = !LocalInspectionMode.current && animatorDurationScale() > 0f
    // 마스코트 시트는 섬을 끄는 동안 마스코트가 빠졌다 다시 들어와도 다시 디코딩하지 않게 장면 분기 밖에서 들고 있는다(S15P31E104-680).
    val mascotSheets = rememberStageMascotSheets()
    val hasMascot = mascot != null
    LaunchedEffect(hasMascot) { if (hasMascot) mascotSheets.preload() }
    BoxWithConstraints(modifier.semantics { if (contentDescription != null) this.contentDescription = contentDescription }) {
        val width = maxWidth.value.toDouble()
        val height = (if (constraints.hasBoundedHeight) maxHeight else StageIslandsDefaults.MinHeight).value.toDouble()
        val top = bandTop.value.toDouble()
        val bottom = if (bandBottom == Dp.Unspecified) height else bandBottom.value.toDouble()
        // 끌어서 앞뒤로 오가면 같은 장면을 다시 쓰므로 최근 장면을 기억해 둔다. 섬 상태·깃발·화면 크기·배치가 모두 키다.
        val cache = remember { SceneCache() }
        val bandBottom = max(top + StageIslandsDefaults.MinHeight.value, bottom)
        val scene =
            remember(models, islands, width, top, bottom, layout, pickRole, currentStage) {
                cache.get(SceneKey(islands, width, top, bandBottom, layout, pickRole, currentStage)) {
                    layoutIslands(islands, models, width, top, bandBottom, layout, pickRole, currentStage)
                }
            }
        // 끌어서 앞뒤 단계로 옮길 때 쓰는 장면(가운데 앞뒤 한 단계를 가운데 둔 장면, 추천 알약 없음)을 백그라운드에서 미리 만든다.
        // 섬 장면 하나에 path 수백 개라 메인 스레드에서 만들면 끌기 시작·단계를 넘는 프레임이 크게 밀린다(S15P31E104-680).
        // 장면 분기 앞에 둬 끄는 중에도 이어서 만든다.
        val known =
            remember(islands, prefetch) {
                (prefetch + islands.map { it.second }).associateBy { it.stage }
            }
        if (!LocalInspectionMode.current) {
            LaunchedEffect(known, center.stage, width, top, bandBottom, layout, currentStage) {
                for (stage in center.stage - 1..center.stage + 1) {
                    val mid = known[stage] ?: continue
                    val around =
                        buildList {
                            known[stage - 1]?.let { add(StageIslandRole.PREVIOUS to it) }
                            add(StageIslandRole.CURRENT to mid)
                            known[stage + 1]?.let { add(StageIslandRole.NEXT to it) }
                        }
                    val key = SceneKey(around, width, top, bandBottom, layout, null, currentStage)
                    if (cache.contains(key)) continue
                    val aroundModels = around.associate { (_, spec) -> spec.stage to modelCache.get(spec.stage) }
                    val built =
                        withContext(Dispatchers.Default) {
                            layoutIslands(around, aroundModels, width, top, bandBottom, layout, null, currentStage)
                        }
                    cache.put(key, built)
                }
            }
        }
        // morphKey가 바뀐 뒤 처음 바뀐 장면은 이전 장면에서 옮겨 간다. 장면이 또 바뀌면(끌기 등) 옮기기를 멈추고 새 장면을 그린다.
        val tracker = remember { SceneMorphTracker(morphKey) }
        var morph by remember { mutableStateOf<SceneMorph?>(null) }
        val morphFrom = tracker.next(morphKey, scene)
        if (morphFrom != null && animated) morph = SceneMorph(morphFrom, scene)
        val activeMorph = morph?.takeIf { it.to === scene }
        LaunchedEffect(activeMorph) {
            if (activeMorph != null) {
                activeMorph.progress.animateTo(1f, motion.enter.tween())
                morph = null
            }
        }
        // 이름표 등이 떠오르는 진행. 옮기는 장면으로 갈아끼워져도 남도록 분기 앞에서 기억해 두고,
        // 섬을 실제로 옮겼거나 가운데 단계가 바뀌었을 때만 다시 재생한다.
        val reveal = remember { Animatable(0f) }
        val revealed = remember { RevealedScene() }
        if (shift != null) {
            SideEffect { revealed.stage = null }
            val target =
                remember(shift.center, shift.previous, shift.next, width, top, bottom, layout, currentStage) {
                    val arrival =
                        buildList {
                            shift.previous?.let { add(StageIslandRole.PREVIOUS to it) }
                            add(StageIslandRole.CURRENT to shift.center)
                            shift.next?.let { add(StageIslandRole.NEXT to it) }
                        }
                    cache.get(SceneKey(arrival, width, top, bandBottom, layout, null, currentStage)) {
                        layoutIslands(
                            arrival,
                            arrival.associate { (_, spec) -> spec.stage to (models[spec.stage] ?: modelCache.get(spec.stage)) },
                            width,
                            top,
                            bandBottom,
                            layout,
                            null,
                            currentStage,
                        )
                    }
                }
            ShiftedIslands(scene, target, shift.progress, tiled = mascot != null)
            return@BoxWithConstraints
        }
        if (activeMorph != null) {
            // 옮기는 동안은 이름표를 빼고, 다 옮기면 정지 화면처럼 다시 떠오른다.
            SideEffect { revealed.stage = null }
            ShiftedIslands(activeMorph.from, activeMorph.to, { activeMorph.progress.value }, tiled = mascot != null)
            return@BoxWithConstraints
        }
        // 시트가 닫혀 제자리로 돌아가는 동안에도 고른 섬을 따로 그리도록 마지막으로 고른 섬을 남긴다.
        var focused by remember { mutableStateOf<StageIslandRole?>(null) }
        if (selected != null) focused = selected
        val progress by animateFloatAsState(
            targetValue = if (selected != null) 1f else 0f,
            animationSpec = if (selected != null) motion.enter.tween() else motion.exit.tween(),
            label = "islandFocus",
            finishedListener = { if (it == 0f) focused = null },
        )
        val focusSlot = focused?.let { role -> scene.slots.firstOrNull { it.role == role } }
        val move =
            if (focusSlot != null && selectedTop != Dp.Unspecified) {
                val room = if (focusSlot.state == StageNodeState.CURRENT) RING_ROOM else LIP_ROOM
                val nodeTop = focusSlot.nodeCenter.y - NODE_DIAMETER.getValue(focusSlot.state) * focusSlot.nodeScale / 2 - room
                val bounds = focusSlot.drawing.bounds()
                GenPt(width / 2 - (bounds.left + bounds.right) / 2, selectedTop.value - min(nodeTop, bounds.top.toDouble()))
            } else {
                GenPt(0.0, 0.0)
            }
        if (onAnchor != null) {
            val anchorRole = selected ?: ring ?: StageIslandRole.CURRENT
            val slot = scene.slots.firstOrNull { it.role == anchorRole }
            val model = slot?.let { models[it.stage] }
            if (slot != null && model != null) {
                val shift = if (slot === focusSlot && selected != null) move else GenPt(0.0, 0.0)
                val anchor =
                    StageIslandAnchor(
                        island = DpOffset((slot.drawing.center.x + shift.x).dp, (slot.drawing.center.y + shift.y).dp),
                        node = DpOffset((slot.nodeCenter.x + shift.x).dp, (slot.nodeCenter.y + shift.y).dp),
                        width = (model.w * slot.unit).dp,
                    )
                SideEffect { onAnchor(anchor) }
            }
        }
        val showLabels = focused == null
        // 이름표·깃발·추천 알약은 정지 화면에 들어올 때(끌기를 멈추거나 시트를 닫을 때) 지금 섬부터 차례로 떠오른다.
        val revealMillis = motion.enter.durationMillis + REVEAL_ORDER_MAX * motion.staggerMillis
        LaunchedEffect(showLabels, center.stage) {
            if (!showLabels) {
                revealed.stage = null
                reveal.snapTo(0f)
            } else if (revealed.stage != center.stage) {
                revealed.stage = center.stage
                reveal.snapTo(0f)
                reveal.animateTo(1f, tween(revealMillis, easing = LinearEasing))
            }
        }
        val labelOffset = with(LocalDensity.current) { motion.labelEnterOffset.toPx() }
        // 고른 섬은 따로 그리고, 나머지(다른 섬·하늘길·구름·빛)는 한 장으로 흐린다.
        val rest =
            remember(scene, focusSlot) {
                focusSlot?.drawing?.shapes?.let { own ->
                    val skip = Collections.newSetFromMap(IdentityHashMap<IslandShape, Boolean>()).apply { addAll(own) }
                    scene.shapes.filterNot { it in skip }
                } ?: scene.shapes
            }
        Box(Modifier.fillMaxSize().floating()) {
            // 섬 그림(수백 개 path)은 자기 layer에 한 번만 기록한다. 옮김·흐림은 layer 속성으로만 반영해
            // 노드 링 같은 이웃의 다시 그리기나 옮기는 애니메이션이 섬 path를 다시 기록하지 않게 한다.
            Canvas(Modifier.fillMaxSize().graphicsLayer { alpha = 1f - progress }) {
                val px = density
                withTransform({ scale(px, px, pivot = Offset.Zero) }) { drawIslandShapes(rest) }
            }
            if (focusSlot != null) {
                Canvas(
                    Modifier.fillMaxSize().graphicsLayer {
                        translationX = (move.x * progress).dp.toPx()
                        translationY = (move.y * progress).dp.toPx()
                    },
                ) {
                    val px = density
                    withTransform({ scale(px, px, pivot = Offset.Zero) }) { drawIslandShapes(focusSlot.drawing.shapes) }
                }
            }
            val mascotSlot = scene.slots.firstOrNull { it.role == StageIslandRole.CURRENT }
            val tiled = mascot != null
            Layout(
                modifier = Modifier.fillMaxSize(),
                content = {
                    scene.slots.forEach { slot ->
                        if (tiled) {
                            StageTile(
                                stage = slot.stage,
                                state = slot.state,
                                width = tileWidth(slot).dp,
                                modifier = Modifier.layoutId(SlotPart(slot.role, Part.NODE)).then(nodeModifier(slot.role)),
                                onClick = onNodeClick?.let { click -> { click(slot.role) } },
                            )
                        } else {
                            StageNode(
                                stage = slot.stage,
                                state = slot.state,
                                scale = slot.nodeScale,
                                modifier = Modifier.layoutId(SlotPart(slot.role, Part.NODE)).then(nodeModifier(slot.role)),
                                onClick = onNodeClick?.let { click -> { click(slot.role) } },
                            )
                        }
                        if (showLabels && labeled(slot.role) &&
                            !(layout == StageIslandsLayout.FOCUS && slot.role == StageIslandRole.PREVIOUS)
                        ) {
                            IslandLabel(slot.state, Modifier.layoutId(SlotPart(slot.role, Part.LABEL))) { label(slot.role) }
                        }
                        if (slot.flags > 0) {
                            FlagMark(
                                slot.flags,
                                drawFlag = slot.state != StageNodeState.FLAG,
                                Modifier.layoutId(SlotPart(slot.role, Part.FLAG)),
                            )
                        }
                        if (ring == slot.role) {
                            FocusRing(slot, Modifier.layoutId(SlotPart(slot.role, Part.RING)))
                        }
                    }
                    // 마스코트는 타일 위에 서므로 노드들 다음에 그린다.
                    // 마스코트는 시트가 열려도 섬과 함께 남는다.
                    if (mascot != null && mascotSlot != null) {
                        StageMascot(
                            mascot,
                            mascotSheets.sheet(mascot),
                            Modifier.layoutId(MASCOT_ID).size((mascotSlot.unit * MASCOT_UNITS).dp),
                        )
                    }
                    if (pick != null && pickRole != null && showLabels) PickPill(pick.text, Modifier.layoutId(PICK_ID))
                },
            ) { measurables, constraints ->
                val loose = Constraints(maxWidth = constraints.maxWidth, maxHeight = constraints.maxHeight)
                val px = density.toDouble()
                val widthDp = constraints.maxWidth / px
                val placeables = measurables.map { it.layoutId to it.measure(loose) }
                layout(constraints.maxWidth, constraints.maxHeight) {
                    placeables.forEach { (id, placeable) ->
                        val w = placeable.width / px
                        val h = placeable.height / px
                        if (id == PICK_ID) {
                            val slot = scene.slots.first { it.role == pickRole }
                            val t = slot.drawing.top
                            val d = NODE_DIAMETER.getValue(slot.state) * slot.nodeScale
                            val (x, y) =
                                if (pickRole == StageIslandRole.CURRENT) {
                                    // 마스코트가 서 있으면 머리 위에 단다.
                                    val above =
                                        if (tiled && slot === mascotSlot) {
                                            mascotTop(slot) - h - PICK_GAP
                                        } else {
                                            t.y - d - PICK_ABOVE
                                        }
                                    (t.x - w / 2).coerceIn(PICK_EDGE, max(PICK_EDGE, widthDp - PICK_EDGE - w)) to above
                                } else {
                                    // 타일이면 타일 왼쪽 모서리 옆에 단다.
                                    val side = if (tiled) tileWidth(slot) / 2 else d * PICK_SIDE
                                    val dy = if (tiled) h / 2 else d * PICK_SIDE + PICK_SIDE_DY
                                    max(EDGE, t.x - side - w - PICK_GAP) to (t.y - dy)
                                }
                            val p = revealOf(reveal.value, slot.role, revealMillis, motion)
                            placeable.placeWithLayer(
                                (x * px).roundToInt(),
                                (y * px).roundToInt(),
                            ) { popIn(p, labelOffset, motion.labelEnterScale, drawsOutside = true) }
                            return@forEach
                        }
                        if (id == MASCOT_ID) {
                            val slot = requireNotNull(mascotSlot)
                            // 시트가 열리면 고른 섬과 함께 올라가고, 다른 섬을 골랐으면 그 섬들처럼 흐려진다.
                            val own = slot === focusSlot
                            if (!own && progress >= 1f) return@forEach
                            val sx = if (own) move.x * progress else 0.0
                            val sy = if (own) move.y * progress else 0.0
                            val fade = if (own) 1f else 1f - progress
                            // 발을 타일 윗면 가운데에 맞춘다.
                            val footX = slot.drawing.top.x
                            val footY = mascotFoot(slot)
                            val p = if (showLabels) revealOf(reveal.value, slot.role, revealMillis, motion) else 1f
                            placeable.placeWithLayer(
                                ((footX - w / 2 + sx) * px).roundToInt(),
                                ((footY - h * STAGE_MASCOT_FOOT + sy) * px).roundToInt(),
                            ) {
                                popIn(p, labelOffset, motion.labelEnterScale)
                                alpha *= fade
                            }
                            return@forEach
                        }
                        val part = id as SlotPart
                        val slot = scene.slots.first { it.role == part.role }
                        val c = slot.nodeCenter
                        val own = slot === focusSlot
                        // 다 흐려진 다른 섬의 노드는 빼서 시트 뒤에서 눌리지 않게 한다.
                        if (!own && progress >= 1f) return@forEach
                        val sx = if (own) move.x * progress else 0.0
                        val sy = if (own) move.y * progress else 0.0
                        val fade = if (own) 1f else 1f - progress
                        val put = { x: Double, y: Double ->
                            placeable.placeWithLayer(((x + sx) * px).roundToInt(), ((y + sy) * px).roundToInt()) { alpha = fade }
                        }
                        when (part.part) {
                            Part.NODE -> {
                                if (tiled) {
                                    // 타일 윗면 가운데를 받침대 윗면 가운데에 맞춘다.
                                    put(slot.drawing.top.x - w / 2, slot.drawing.top.y - w / 4)
                                } else {
                                    put(c.x - w / 2, c.y - h / 2)
                                }
                            }

                            Part.LABEL -> {
                                val (x, labelY) = labelPosition(slot, w, layout)
                                // 타일이 받침대보다 넓어 앞 모서리가 더 내려오므로 이름표도 그만큼 내린다.
                                val y =
                                    if (tiled && slot.role != StageIslandRole.PREVIOUS) {
                                        max(labelY, tileFront(slot) + CURRENT_LABEL_DY)
                                    } else {
                                        labelY
                                    }
                                val p = revealOf(reveal.value, slot.role, revealMillis, motion)
                                placeable.placeWithLayer(
                                    (x.coerceIn(EDGE, max(EDGE, widthDp - w - EDGE)) * px).roundToInt(),
                                    (y * px).roundToInt(),
                                ) { popIn(p, labelOffset, motion.labelEnterScale, drawsOutside = true) }
                            }

                            Part.FLAG -> {
                                val r = NODE_DIAMETER.getValue(slot.state) / 2
                                // 타일이면 타일 오른쪽 모서리 위에 꽂는다.
                                val x =
                                    if (tiled) {
                                        slot.drawing.top.x + tileWidth(slot) / 2 - FLAG_BOX_WIDTH
                                    } else {
                                        c.x +
                                            (r + FLAG_RIGHT) * slot.nodeScale -
                                            FLAG_BOX_WIDTH
                                    }
                                val y = if (tiled) slot.drawing.top.y - FLAG_BOX_HEIGHT else c.y - (r + FLAG_TOP) * slot.nodeScale
                                // 시트가 열려 이름표를 숨기는 동안에는 깃발을 그대로 둔다.
                                val p = if (showLabels) revealOf(reveal.value, slot.role, revealMillis, motion) else 1f
                                placeable.placeWithLayer(((x + sx) * px).roundToInt(), ((y + sy) * px).roundToInt()) {
                                    popIn(p, labelOffset, motion.labelEnterScale, drawsOutside = true)
                                    alpha *= fade
                                }
                            }

                            Part.RING -> {
                                put(c.x - w / 2, c.y - h / 2)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 장면을 가르는 값 전부. 하나라도 다르면 다른 장면이다. */
private data class SceneKey(
    val islands: List<Pair<StageIslandRole, StageIslandSpec>>,
    val width: Double,
    val top: Double,
    val bottom: Double,
    val layout: StageIslandsLayout,
    val pick: StageIslandRole?,
    val currentStage: Int,
)

/** 최근에 만든 장면 몇 개. 오래 안 쓴 것부터 버려 메모리를 묶어 둔다. 메인 스레드에서만 읽고 쓴다(미리 만든 장면도 메인 스레드에서 넣는다). */
private class SceneCache {
    private val scenes =
        object : LinkedHashMap<SceneKey, IslandScene>(SCENE_CACHE_SIZE + 1, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<SceneKey, IslandScene>) = size > SCENE_CACHE_SIZE
        }

    fun get(
        key: SceneKey,
        build: () -> IslandScene,
    ): IslandScene = scenes.getOrPut(key, build)

    fun contains(key: SceneKey) = key in scenes

    /** 백그라운드에서 미리 만든 장면을 넣는다. 그사이 그리면서 만든 장면이 있으면 그것을 둔다. */
    fun put(
        key: SceneKey,
        scene: IslandScene,
    ) {
        scenes.putIfAbsent(key, scene)
    }
}

/** 만든 섬 모양. 단계 번호만으로 정해지는 값이라 단계마다 한 번만 만든다. 최근 몇 개만 남긴다. 메인 스레드에서만 쓴다. */
private class IslandModelCache {
    private val models =
        object : LinkedHashMap<Int, IslandModel>(MODEL_CACHE_SIZE + 1, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, IslandModel>) = size > MODEL_CACHE_SIZE
        }

    fun get(stage: Int): IslandModel = models.getOrPut(stage) { islandModel(stage) }
}

// 앞뒤 몇 단계를 오가는 동안 쓰는 섬 모양 수
private const val MODEL_CACHE_SIZE = 12

// 앞뒤 몇 단계를 오가는 동안 쓰는 장면 수(가운데 단계 하나당 정지·옮기는 중 장면이 하나씩, 앞뒤로 미리 만든 장면까지)
private const val SCENE_CACHE_SIZE = 16

// 떠오르는 순서: 지금 섬, 오른쪽 위 섬, 왼쪽 아래 섬. 가장 늦은 순서 번호.
private const val REVEAL_ORDER_MAX = 2

/** 이전 장면에서 [to]로 옮겨 가는 중. [progress]는 0(이전 장면)~1(새 장면)이다. */
private class SceneMorph(
    val from: IslandScene,
    val to: IslandScene,
) {
    val progress = Animatable(0f)
}

/**
 * 마지막으로 그린 장면과 morphKey. 키가 바뀐 뒤 처음 장면이 바뀌면 그 이전 장면을 돌려준다.
 * 섬 구성(단계)이 달라졌으면 옮길 수 없으니 돌려주지 않는다. 처음 그리는 장면도 옮기지 않는다.
 */
internal class SceneMorphTracker(
    private var key: Any?,
) {
    private var scene: IslandScene? = null
    private var pending = false

    fun next(
        key: Any?,
        scene: IslandScene,
    ): IslandScene? {
        if (key != this.key) {
            this.key = key
            pending = this.scene != null
        }
        val last = this.scene
        this.scene = scene
        if (last == null || last === scene) return null
        val from = last.takeIf { pending && it.slots.map(IslandSlot::stage) == scene.slots.map(IslandSlot::stage) }
        pending = false
        return from
    }
}

/** 이름표를 마지막으로 띄운 가운데 단계. 같은 장면에 머무는 동안에는 다시 띄우지 않는다. */
private class RevealedScene {
    var stage: Int? = null
}

private fun revealOrder(role: StageIslandRole) =
    when (role) {
        StageIslandRole.CURRENT -> 0
        StageIslandRole.NEXT -> 1
        StageIslandRole.PREVIOUS -> 2
    }

/** 전체 진행률 [t](0~1, 선형)에서 [role] 자리 요소의 진행률. 순서만큼 늦게 시작해 진입 이징으로 [LearnRunMotion.enter] 동안 나타난다. */
private fun revealOf(
    t: Float,
    role: StageIslandRole,
    totalMillis: Int,
    motion: LearnRunMotion,
): Float {
    val elapsed = t * totalMillis - revealOrder(role) * motion.staggerMillis
    return motion.enter.easing.transform((elapsed / motion.enter.durationMillis).coerceIn(0f, 1f))
}

/**
 * 진행률 [p]만큼 아래에서 [offset]px 올라오며 [scale]배에서 원래 크기로 커지고 선명해진다.
 * [drawsOutside]는 이름표·추천 알약의 키캡 lip, 깃발 배지 lip처럼 칸 밖으로 그리는 요소에 켠다. 기본 합성은 투명한 동안
 * 칸 크기 오프스크린 버퍼에 그려 칸 밖 lip이 잘렸다가, 다 떠올라 버퍼를 안 쓰는 순간 lip이 튀어나왔다(S15P31E104-667).
 * `Modifier.enterUp`처럼 버퍼 없이 그리는 동작마다 투명도를 곱한다. 마스코트처럼 겹친 그림이 비쳐 보이면 안 되는 요소는 끈다.
 */
internal fun GraphicsLayerScope.popIn(
    p: Float,
    offset: Float,
    scale: Float,
    drawsOutside: Boolean = false,
) {
    alpha = p
    translationY = (1f - p) * offset
    val k = scale + (1f - scale) * p
    scaleX = k
    scaleY = k
    compositingStrategy = if (drawsOutside) CompositingStrategy.ModulateAlpha else CompositingStrategy.Auto
}

/** 옮기는 중 한 단계 섬의 자리: 그림 기준점, 크기, 노드 배율, 투명도. */
private class IslandPose(
    val anchor: GenPt,
    val unit: Double,
    val nodeScale: Double,
    val alpha: Float,
)

/** 두 장면 사이에서 한 단계 섬이 움직이는 길. [versions]는 그릴 그림(지금 장면 것, 도착 장면 것 순서)이다. */
private class ShiftTrack(
    val stage: Int,
    val versions: List<IslandSlot>,
    val from: IslandPose,
    val to: IslandPose,
) {
    val base = versions.first()

    fun at(t: Float) =
        IslandPose(
            lerpPt(from.anchor, to.anchor, t.toDouble()),
            from.unit + (to.unit - from.unit) * t,
            from.nodeScale + (to.nodeScale - from.nodeScale) * t,
            from.alpha + (to.alpha - from.alpha) * t,
        )
}

private fun IslandSlot.pose() = IslandPose(anchor, unit, nodeScale.toDouble(), 1f)

/** 장면 가장자리 섬([edge])보다 하늘길 바깥쪽으로 더 나가 작아지고 사라지는 자리. */
private fun vanishPose(
    edge: IslandSlot?,
    center: IslandSlot,
    fallback: IslandSlot,
): IslandPose {
    if (edge == null) return IslandPose(fallback.anchor, fallback.unit, fallback.nodeScale.toDouble(), 0f)
    val dx = (edge.anchor.x - center.anchor.x) * VANISH_SHIFT
    val dy = (edge.anchor.y - center.anchor.y) * VANISH_SHIFT
    val away = GenPt(edge.anchor.x + dx, edge.anchor.y + dy)
    return IslandPose(away, edge.unit * VANISH_SCALE, edge.nodeScale * VANISH_SCALE, 0f)
}

private fun shiftTracks(
    from: IslandScene,
    to: IslandScene,
): List<ShiftTrack> {
    val fromCenter = from.slots.first { it.role == StageIslandRole.CURRENT }
    val toCenter = to.slots.first { it.role == StageIslandRole.CURRENT }
    val stages = (from.slots + to.slots).map { it.stage }.distinct().sortedDescending()
    return stages.map { stage ->
        val a = from.slots.firstOrNull { it.stage == stage }
        val b = to.slots.firstOrNull { it.stage == stage }
        val exists = requireNotNull(a ?: b)
        ShiftTrack(
            stage,
            listOfNotNull(a, b),
            a?.pose() ?: vanishPose(from.slots.firstOrNull { it.role == StageIslandRole.NEXT }, fromCenter, exists),
            b?.pose() ?: vanishPose(to.slots.firstOrNull { it.role == StageIslandRole.PREVIOUS }, toCenter, exists),
        )
    }
}

/** 장면에서 섬 그림을 뺀 나머지(구름·빛·하늘길·돌조각·행성). */
private fun sceneDecor(scene: IslandScene): List<IslandShape> {
    val own = Collections.newSetFromMap(IdentityHashMap<IslandShape, Boolean>())
    scene.slots.forEach { own.addAll(it.drawing.shapes) }
    return scene.shapes.filterNot { it in own }
}

/**
 * [from] 장면에서 [to] 장면으로 [progress]만큼 옮겨 간 모습. 섬 그림은 섬마다 자기 layer에 한 번만 기록하고,
 * 옮기기·키우기·흐리기는 layer 속성으로만 바꿔 끄는 동안 path를 다시 기록하지 않는다.
 * 두 장면에 다 있는 섬은 지금 장면 그림 위에 도착 장면 그림(자세히 그린 정도가 다를 수 있다)을 진행률만큼 겹쳐 바꾼다.
 */
@Composable
private fun ShiftedIslands(
    from: IslandScene,
    to: IslandScene,
    progress: () -> Float,
    tiled: Boolean,
) {
    val tracks = remember(from, to) { shiftTracks(from, to) }
    val fromDecor = remember(from) { sceneDecor(from) }
    val toDecor = remember(to) { sceneDecor(to) }
    Box(Modifier.fillMaxSize().floating()) {
        Canvas(Modifier.fillMaxSize().graphicsLayer { alpha = 1f - progress().coerceIn(0f, 1f) }) {
            val px = density
            withTransform({ scale(px, px, pivot = Offset.Zero) }) { drawIslandShapes(fromDecor) }
        }
        Canvas(Modifier.fillMaxSize().graphicsLayer { alpha = progress().coerceIn(0f, 1f) }) {
            val px = density
            withTransform({ scale(px, px, pivot = Offset.Zero) }) { drawIslandShapes(toDecor) }
        }
        tracks.forEach { track ->
            track.versions.forEachIndexed { index, slot ->
                key(track.stage, index) {
                    Canvas(
                        Modifier.fillMaxSize().graphicsLayer {
                            val t = progress().coerceIn(0f, 1f)
                            val pose = track.at(t)
                            val k = (pose.unit / slot.unit).toFloat()
                            transformOrigin = TransformOrigin(0f, 0f)
                            scaleX = k
                            scaleY = k
                            translationX = (pose.anchor.x - k * slot.anchor.x).toFloat().dp.toPx()
                            translationY = (pose.anchor.y - k * slot.anchor.y).toFloat().dp.toPx()
                            // 두 번째 그림(도착 장면 것)은 진행률만큼 덮어 바꾼다.
                            alpha = pose.alpha * if (index == 0) 1f else t * t * (3 - 2 * t)
                        },
                    ) {
                        val px = density
                        withTransform({ scale(px, px, pivot = Offset.Zero) }) { drawIslandShapes(slot.drawing.shapes) }
                    }
                }
            }
        }
        Layout(
            modifier = Modifier.fillMaxSize(),
            content = {
                tracks.forEach { track ->
                    // 정지 화면에서 바닥 타일이던 노드는 옮기는 동안에도 타일로 둔다.
                    if (tiled) {
                        StageTile(track.stage, track.base.state, tileWidth(track.base).dp, Modifier.layoutId(track.stage))
                    } else {
                        StageNode(
                            stage = track.stage,
                            state = track.base.state,
                            scale = track.base.nodeScale,
                            modifier = Modifier.layoutId(track.stage),
                        )
                    }
                }
            },
        ) { measurables, constraints ->
            val loose = Constraints(maxWidth = constraints.maxWidth, maxHeight = constraints.maxHeight)
            val px = density.toDouble()
            val placeables = measurables.map { it.layoutId as Int to it.measure(loose) }
            val t = progress().coerceIn(0f, 1f)
            layout(constraints.maxWidth, constraints.maxHeight) {
                placeables.forEach { (stage, placeable) ->
                    val track = tracks.first { it.stage == stage }
                    val base = track.base
                    val pose = track.at(t)
                    val k = pose.unit / base.unit
                    // 노드는 섬 윗면 위에 서므로 윗면 점을 섬과 같이 옮기고, 노드 크기는 두 자리의 노드 배율 사이로 바꾼다.
                    val topX = pose.anchor.x + k * (base.drawing.top.x - base.anchor.x)
                    val topY = pose.anchor.y + k * (base.drawing.top.y - base.anchor.y)
                    if (tiled) {
                        // 타일은 섬과 같은 배율로 커지고 작아진다.
                        placeable.placeWithLayer(
                            ((topX * px) - placeable.width / 2.0).roundToInt(),
                            ((topY * px) - placeable.width / 4.0).roundToInt(),
                        ) {
                            transformOrigin = TransformOrigin(0.5f, 0.25f * placeable.width / placeable.height)
                            scaleX = k.toFloat()
                            scaleY = k.toFloat()
                            alpha = pose.alpha
                        }
                        return@forEach
                    }
                    val diameter = NODE_DIAMETER.getValue(base.state) * pose.nodeScale
                    val cy = topY - diameter / 2 + NODE_SINK
                    val ratio = (pose.nodeScale / base.nodeScale).toFloat()
                    placeable.placeWithLayer(
                        ((topX * px) - placeable.width / 2.0).roundToInt(),
                        ((cy * px) - placeable.height / 2.0).roundToInt(),
                    ) {
                        scaleX = ratio
                        scaleY = ratio
                        alpha = pose.alpha
                    }
                }
            }
        }
    }
}

// 화면 밖으로 나가거나 들어오는 섬: 가장자리 섬에서 하늘길 바깥쪽으로 이만큼(가운데까지 거리의 배수) 더 가며 이만큼 작아진다.
private const val VANISH_SHIFT = 0.7
private const val VANISH_SCALE = 0.6

private enum class Part { NODE, LABEL, FLAG, RING }

private data class SlotPart(
    val role: StageIslandRole,
    val part: Part,
)

private const val PICK_ID = "pick"
private const val MASCOT_ID = "mascot"

// 마스코트 프레임 한 변(섬 단위 길이 배수), 발을 타일 가운데에서 뒤로 물리는 거리(섬 단위, 0이면 가운데), 프레임 위 빈 칸 비율
private const val MASCOT_UNITS = 5.4
private const val MASCOT_BACK = 0.0
private const val MASCOT_HEAD_ROOM = 0.12

/** 가운데 섬 바닥 타일의 그림 폭(dp). 아이소 투영이라 한 변의 두 배다. */
private fun tileWidth(slot: IslandSlot) = slot.unit * STAGE_TILE_SIDE * 2

/** 타일 앞 모서리(옆면 아래 끝) 높이. */
private fun tileFront(slot: IslandSlot) = slot.drawing.top.y + stageTileHeight(tileWidth(slot).dp).value - tileWidth(slot) / 4

private fun mascotFoot(slot: IslandSlot) = slot.drawing.top.y - slot.unit * MASCOT_BACK

/** 마스코트 머리 위(프레임 위 빈 칸을 뺀 높이). */
private fun mascotTop(slot: IslandSlot): Double {
    val size = slot.unit * MASCOT_UNITS
    return mascotFoot(slot) - size * STAGE_MASCOT_FOOT + size * MASCOT_HEAD_ROOM
}

private fun labelPosition(
    slot: IslandSlot,
    width: Double,
    layout: StageIslandsLayout,
): Pair<Double, Double> {
    val anchor = slot.drawing
    val open = layout == StageIslandsLayout.OPEN
    return when (slot.role) {
        StageIslandRole.PREVIOUS -> {
            (anchor.top.x + if (open) OPEN_PREV_LABEL_DX else PREV_LABEL_DX) to
                (anchor.top.y - if (open) OPEN_PREV_LABEL_DY else PREV_LABEL_DY)
        }

        StageIslandRole.CURRENT -> {
            (anchor.padFront.x - width / 2) to (anchor.padFront.y + if (open) OPEN_CURRENT_LABEL_DY else CURRENT_LABEL_DY)
        }

        StageIslandRole.NEXT -> {
            (anchor.padFront.x - width / 2) to (anchor.padFront.y + NEXT_LABEL_DY)
        }
    }
}

/** 단계 이름표. 지금 단계는 주요 색, 다음 단계는 흰 바탕에 보라 테두리, 지난·잠긴 단계는 반투명 흰 바탕이다. */
@Composable
private fun IslandLabel(
    state: StageNodeState,
    modifier: Modifier,
    content: @Composable () -> Unit,
) {
    val colors = LearnRunTheme.colors
    val shape = LearnRunTheme.shapes.segmentOption
    val face: Brush
    val lip: Color
    val text: Color
    when (state) {
        StageNodeState.CURRENT -> {
            face = colors.primary.brush()
            lip = colors.primaryLip
            text = colors.onAccent
        }

        StageNodeState.NEXT -> {
            face = SolidColor(colors.surface)
            lip = NEXT_LABEL_LIP
            text = colors.accentText
        }

        StageNodeState.LOCKED -> {
            face = SolidColor(LOCKED_LABEL_FACE)
            lip = colors.glassLip
            // 반투명 면이라 우주 하늘 위에서는 textSecondary가 3.8:1로 흐려진다. 모든 지형에서 4.5:1을 넘도록 textStrong을 쓴다(S15P31E104-673).
            text = colors.textStrong
        }

        else -> {
            face = SolidColor(DONE_LABEL_FACE)
            lip = colors.glassLip
            text = colors.textStrong
        }
    }
    Column(
        modifier =
            modifier
                .keycap(shape, lip, labelKeycap)
                .clip(shape)
                .background(face)
                .padding(horizontal = LearnRunTheme.spacing.md, vertical = LearnRunTheme.spacing.xxs),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        CompositionLocalProvider(LocalContentColor provides text) { content() }
    }
}

/** 추천 알약: 검은 바탕 흰 글자. */
@Composable
private fun PickPill(
    text: String,
    modifier: Modifier,
) {
    val shape = LearnRunTheme.shapes.pill
    Text(
        text = text,
        color = LearnRunTheme.colors.onAccent,
        style = LearnRunTheme.typography.micro,
        maxLines = 1,
        modifier =
            modifier
                .keycap(shape, PICK_LIP, labelKeycap)
                .clip(shape)
                .background(LearnRunTheme.colors.inverseSurface)
                .padding(horizontal = LearnRunTheme.spacing.md, vertical = LearnRunTheme.spacing.xxs),
    )
}

/** 이번 주 깃발과 횟수. 지금 단계 노드에는 깃발을 직접 꽂고, 깃발 노드(지난 단계)에는 횟수만 붙인다. 원본 `flagMarks`. */
@Composable
private fun FlagMark(
    count: Int,
    drawFlag: Boolean,
    modifier: Modifier,
) {
    Box(
        modifier.size(FLAG_BOX_WIDTH.dp, FLAG_BOX_HEIGHT.dp).drawBehind {
            if (drawFlag) drawMarkFlag()
        },
    ) {
        Box(
            Modifier
                .offset(BADGE_LEFT.dp, BADGE_TOP.dp)
                .size(BADGE_SIZE.dp)
                .drawBehind {
                    drawCircle(BADGE_LIP, size.minDimension / 2, center + Offset(0f, BADGE_LIP_DEPTH.dp.toPx()))
                    drawCircle(Color.White, size.minDimension / 2)
                },
            contentAlignment = Alignment.Center,
        ) {
            Text(count.toString(), color = FLAG_DARK, style = LearnRunTheme.typography.micro, maxLines = 1)
        }
    }
}

/** 원본 30×34 깃발을 21×24로 그린다. */
private fun DrawScope.drawMarkFlag() {
    val unit = size.width / FLAG_VIEW_WIDTH
    drawLine(FLAG_POLE, Offset(4f * unit, 32f * unit), Offset(4f * unit, 4f * unit), 2.4f * unit, cap = StrokeCap.Round)
    drawPath(flagTriangle(5f, 4f, 27f, 10f, 5f, 16f, unit), FLAG_LIGHT)
    drawPath(flagTriangle(5f, 10f, 27f, 10f, 5f, 16f, unit), FLAG_DARK)
}

private fun flagTriangle(
    ax: Float,
    ay: Float,
    bx: Float,
    by: Float,
    cx: Float,
    cy: Float,
    unit: Float,
) = Path().apply {
    moveTo(ax * unit, ay * unit)
    lineTo(bx * unit, by * unit)
    lineTo(cx * unit, cy * unit)
    close()
}

/** 누른 섬(잠긴 단계 안내)의 노드 둘레 흰 고리. */
@Composable
private fun FocusRing(
    slot: IslandSlot,
    modifier: Modifier,
) {
    val diameter = NODE_DIAMETER.getValue(slot.state) * slot.nodeScale + FOCUS_RING_ROOM
    Box(
        modifier.size(diameter.dp).drawBehind {
            val stroke = FOCUS_RING_WIDTH.dp.toPx()
            val halo = FOCUS_HALO_WIDTH.dp.toPx()
            drawCircle(FOCUS_HALO, size.minDimension / 2 + halo / 2, style = Stroke(halo))
            drawCircle(Color.White, size.minDimension / 2 - stroke / 2, style = Stroke(stroke))
        },
    )
}

/**
 * 지형 하늘 바탕. 지형 하늘색 세 단계 아래로 화면 바닥색을 잇고, 왼쪽 위에 햇빛(우주는 보랏빛)을 둔다. 우주는 별을 뿌린다.
 * 지형은 [stage]로 고른다. [bleedBottom]이면 바닥색을 아래로 더 칠해 하단 메뉴 뒤까지 하늘이 이어지게 한다.
 * [blendStage]가 있으면 그 단계의 하늘을 [blend](0~1, 그리기 단계에서만 읽는다)만큼 위에 겹친다. 섬을 끌어 지형 경계를 넘을 때 쓴다.
 */
@Composable
fun ZoneSky(
    stage: Int,
    modifier: Modifier = Modifier,
    bleedBottom: Boolean = false,
    blendStage: Int? = null,
    blend: () -> Float = { 0f },
    content: @Composable BoxScope.() -> Unit,
) {
    val zones = LearnRunTheme.zones
    val palette = zones.forStage(stage)
    val other = blendStage?.let(zones::forStage)?.takeIf { it != palette }
    Box(
        modifier =
            modifier.drawBehind {
                drawZoneSky(palette, palette == zones.all.last(), bleedBottom, 1f)
                if (other != null) {
                    val b = blend().coerceIn(0f, 1f)
                    if (b > 0f) drawZoneSky(other, other == zones.all.last(), bleedBottom, b)
                }
            },
        content = content,
    )
}

private fun DrawScope.drawZoneSky(
    palette: ZonePalette,
    dark: Boolean,
    bleedBottom: Boolean,
    alpha: Float,
) {
    // 하단 메뉴 뒤까지 하늘이 이어지면 그라데이션을 메뉴 뒤 절반까지 늘린다(시안 바닥 하늘색에 맞춘 길이).
    val bleed = if (bleedBottom) SKY_BLEED.dp.toPx() else 0f
    val skyEnd = size.height + bleed / 2
    val sky =
        if (dark) {
            Brush.verticalGradient(
                0f to palette.skyTop,
                0.48f to palette.skyMiddle,
                0.76f to palette.skyHorizon,
                1f to SKY_BOTTOM_DARK,
                endY = skyEnd,
            )
        } else {
            Brush.verticalGradient(
                0f to palette.skyTop,
                0.4f to palette.skyMiddle,
                0.7f to palette.skyHorizon,
                1f to SKY_BOTTOM_LIGHT,
                endY = skyEnd,
            )
        }
    drawRect(sky, size = Size(size.width, size.height + bleed), alpha = alpha)
    val glowCenter = Offset(GLOW_X.dp.toPx(), GLOW_Y.dp.toPx())
    val glowRadius = GLOW_RADIUS.dp.toPx()
    val glow =
        if (dark) {
            Brush.radialGradient(
                0f to SPACE_GLOW,
                0.3f to SPACE_GLOW.copy(alpha = 0.12f),
                0.56f to Color.Transparent,
                center = glowCenter,
                radius = glowRadius,
            )
        } else {
            // 시안 캡처에서 잰 햇빛 퍼짐: 가운데에서 멀어질수록 천천히 옅어진다.
            Brush.radialGradient(
                0f to SUN_GLOW.copy(alpha = 0.95f),
                0.2f to SUN_GLOW.copy(alpha = 0.72f),
                0.4f to SUN_GLOW.copy(alpha = 0.42f),
                0.56f to SUN_GLOW.copy(alpha = 0.27f),
                0.85f to Color.Transparent,
                center = glowCenter,
                radius = glowRadius,
            )
        }
    drawCircle(glow, glowRadius, glowCenter, alpha = alpha)
    if (dark) {
        val sx = size.width / DESIGN_WIDTH.dp.toPx()
        for (i in 0 until STAR_COUNT) {
            val x = ((i * 97 + 13) % DESIGN_WIDTH).dp.toPx() * sx
            val y = ((i * 53 + 7) % STAR_FIELD_HEIGHT).dp.toPx()
            val r = (0.6f + (i % 4) * 0.35f).dp.toPx()
            drawCircle(Color.White, r, Offset(x, y), alpha = (0.35f + (i % 5) * 0.12f) * alpha)
        }
    }
}

// ---- 배치 ----

internal class IslandSlot(
    val role: StageIslandRole,
    val stage: Int,
    val state: StageNodeState,
    val flags: Int,
    val drawing: IslandDrawing,
    val nodeCenter: GenPt,
    val nodeScale: Float,
    val unit: Double,
    // 섬 그림의 기준점. 그림은 이 점을 중심으로 [unit]에 비례해 커지므로 다른 자리로 옮길 때 이 점과 [unit]으로 변환한다.
    val anchor: GenPt,
)

/** 같은 섬을 ([dx], [dy])만큼 옮긴 사본. */
internal fun IslandSlot.moved(
    dx: Double,
    dy: Double,
) = IslandSlot(
    role,
    stage,
    state,
    flags,
    drawing.moved(dx, dy),
    GenPt(nodeCenter.x + dx, nodeCenter.y + dy),
    nodeScale,
    unit,
    GenPt(anchor.x + dx, anchor.y + dy),
)

internal class IslandScene(
    val shapes: List<IslandShape>,
    val slots: List<IslandSlot>,
)

private class Spot(
    val x: Double,
    val y: Double,
    val a: Double,
    val detail: IslandDetail,
    val nodeScale: Double,
)

// 첫 화면 섬 자리(390 폭 화면 좌표): 가운데 x, y, 크기 a, 자세히, 노드 배율. 원본 홈 4안 첫 화면 `L`·`NB`.
private val OPEN_SPOTS =
    mapOf(
        StageIslandRole.PREVIOUS to Spot(70.0, 652.0, 9.5, IslandDetail.MAP, 0.48),
        StageIslandRole.CURRENT to Spot(190.0, 486.0, 21.0, IslandDetail.FULL, 0.82),
        StageIslandRole.NEXT to Spot(316.0, 300.0, 10.0, IslandDetail.MAP, 0.56),
    )

// 원본 첫 화면에서 섬 띠가 시작하는 y(배너 아래)와 띠 높이(하단 메뉴 위까지)
private const val OPEN_TOP = 182.0
private const val OPEN_HEIGHT = 572.0

// 띠가 원본 높이와 거의 같으면(줄일 비율이 이 값 이상) 섬을 줄이지 않는다. 하단 메뉴 높이 차이 몇 dp로 섬이 작아지지 않게 한다.
private const val OPEN_FULL_SCALE = 0.985

// 잠긴 단계 안내 화면 섬 자리. 원본 홈 4안 잠긴 지형 안내 `L`·`NB`. 띠는 배너 아래(182)부터 안내 위(458)까지다.
private val FOCUS_SPOTS =
    mapOf(
        StageIslandRole.PREVIOUS to Spot(54.0, 438.0, 8.0, IslandDetail.MAP, 0.4),
        StageIslandRole.CURRENT to Spot(194.0, 332.0, 17.0, IslandDetail.FULL, 0.7),
        StageIslandRole.NEXT to Spot(326.0, 248.0, 9.0, IslandDetail.MAP, 0.45),
    )
private const val FOCUS_HEIGHT = 276.0

// 시안 캡처에서 잠긴 지형 안내의 섬은 원본 자리보다 조금(3) 아래에 있다.
private const val FOCUS_DROP = 3.0
private const val DESIGN_CENTER = 195.0

// 안내 카드가 있는 화면의 섬 자리 기준값. 원본 `BASE`·`NB`.
private val FIT_SPOTS =
    mapOf(
        StageIslandRole.PREVIOUS to Spot(46.0, 506.0, 8.5, IslandDetail.MAP, 0.42),
        StageIslandRole.CURRENT to Spot(190.0, 384.0, 19.0, IslandDetail.FULL, 0.7),
        StageIslandRole.NEXT to Spot(336.0, 302.0, 9.0, IslandDetail.MAP, 0.5),
    )

// StageNode 원 지름(상태별). 받침대 윗면에 원 바닥이 살짝 박히도록 놓는다.
private val NODE_DIAMETER =
    mapOf(
        StageNodeState.DONE to 64.0,
        StageNodeState.FLAG to 64.0,
        StageNodeState.CURRENT to 84.0,
        StageNodeState.NEXT to 76.0,
        StageNodeState.LOCKED to 64.0,
    )
private const val NODE_SINK = 3.0
private const val NODE_TOP_MARGIN = 10.0
private const val MAX_SCALE = 1.15
private const val SIDE_MARGIN = 20.0
private const val DECOR_BOTTOM_MARGIN = 10.0
private const val OFFSCREEN = 14.0

// 단계 시트가 열릴 때 고른 섬을 헤더 아래로 옮기며 노드 위에 남기는 여백: 지금 단계 노드의 고리, 나머지 노드의 테두리
private const val RING_ROOM = 14.0
private const val LIP_ROOM = 1.0

// 이름표·추천 알약 위치(원본 chips·tag 계산의 px)
private const val PREV_LABEL_DX = 16.0
private const val PREV_LABEL_DY = 22.0
private const val OPEN_PREV_LABEL_DX = 20.0
private const val OPEN_PREV_LABEL_DY = 24.0
private const val CURRENT_LABEL_DY = 8.0
private const val OPEN_CURRENT_LABEL_DY = 10.0
private const val NEXT_LABEL_DY = 4.0
private const val LABEL_ROOM = 36.0
private const val EDGE = 4.0
private const val PICK_EDGE = 8.0
private const val PICK_ABOVE = 40.0
private const val PICK_ROOM = 46.0
private const val PICK_SIDE = 0.36
private const val PICK_GAP = 6.0
private const val PICK_SIDE_DY = 11.0

// 깃발 표시(원본 flagMarks): 노드 오른쪽 위 22×24 상자, 오른쪽 아래에 16 크기 개수 배지
private const val FLAG_RIGHT = 14.0
private const val FLAG_TOP = 22.0
private const val FLAG_BOX_WIDTH = 21.0
private const val FLAG_BOX_HEIGHT = 24.0
private const val FLAG_VIEW_WIDTH = 30f
private const val BADGE_LEFT = 15
private const val BADGE_TOP = 12
private const val BADGE_SIZE = 16
private const val BADGE_LIP_DEPTH = 2f
private val FLAG_POLE = Color(0xFF4B5570)
private val FLAG_LIGHT = Color(0xFFFF6B4A)
private val FLAG_DARK = Color(0xFFD9482A)
private val BADGE_LIP = Color(0xFFF2C3B6)

// 잠긴 섬을 눌렀을 때 노드 둘레 고리
private const val FOCUS_RING_ROOM = 22.0
private const val FOCUS_RING_WIDTH = 3f
private const val FOCUS_HALO_WIDTH = 6f
private val FOCUS_HALO = Color(0x47FFFFFF)

// 잠긴 섬 흐리기(원본 FADE): 누른 섬은 조금, 그 너머 섬은 더
private const val LOCKED_FOCUS_FADE = 0.9f
private const val LOCKED_FADE = 0.74f

private val CLOUD = listOf(Color.White, Color(0xFFE6EEF9))
private val GLOW_LIGHT = Color.White
private val GLOW_DARK = Color(0xFF7C4DFF)
private val PLANET = listOf(Color(0xFF9C7BFF), Color(0xFFC6B3FF), Color(0xFFE4DAFF))
private const val SPACE_ZONE = 9
private const val SUMMIT_ZONE = 7

private class Placed(
    val role: StageIslandRole,
    val spec: StageIslandSpec,
    val at: GenPt,
    val a: Double,
    val spot: Spot,
)

private fun drawState(spec: StageIslandSpec): StageNodeState =
    if (spec.state == StageNodeState.DONE && spec.flags > 0) StageNodeState.FLAG else spec.state

private fun layoutIslands(
    islands: List<Pair<StageIslandRole, StageIslandSpec>>,
    models: Map<Int, IslandModel>,
    width: Double,
    bandTop: Double,
    bandBottom: Double,
    layout: StageIslandsLayout,
    pick: StageIslandRole?,
    currentStage: Int,
): IslandScene {
    val spots =
        when (layout) {
            StageIslandsLayout.OPEN -> OPEN_SPOTS
            StageIslandsLayout.FIT -> FIT_SPOTS
            StageIslandsLayout.FOCUS -> FOCUS_SPOTS
        }
    val center = islands.first { it.first == StageIslandRole.CURRENT }.second
    val hasNext = islands.any { it.first == StageIslandRole.NEXT }

    fun layAt(
        k: Double,
        m: (GenPt) -> GenPt,
        centerShift: GenPt,
    ): List<IslandSlot> {
        val placed =
            islands.map { (role, spec) ->
                val spot = spots.getValue(role)
                val at = m(GenPt(spot.x, spot.y))
                val shifted = if (role == StageIslandRole.CURRENT) GenPt(at.x + centerShift.x, at.y + centerShift.y) else at
                Placed(role, spec, shifted, spot.a * k, spot)
            }
        return placed.map { q ->
            val model = models.getValue(q.spec.stage)
            val proj = islandProjection(model, q.at.x, q.at.y, q.a)
            val prev = placed.firstOrNull { it.spec.stage == q.spec.stage - 1 }
            val next = placed.firstOrNull { it.spec.stage == q.spec.stage + 1 }
            val state = drawState(q.spec)
            val outAngle =
                when {
                    next != null -> groundAngle(next.at.x - q.at.x, next.at.y - q.at.y)
                    q.role == StageIslandRole.CURRENT && !hasNext -> null
                    else -> groundAngle(1.0, -0.55)
                }
            val fade =
                when {
                    q.spec.state != StageNodeState.LOCKED -> 1f
                    q.role == StageIslandRole.CURRENT -> LOCKED_FOCUS_FADE
                    else -> LOCKED_FADE
                }
            val drawing =
                drawIsland(
                    model,
                    proj,
                    q.a,
                    IslandStyle(
                        pad = state,
                        detail = q.spot.detail,
                        inAngle = prev?.let { groundAngle(it.at.x - q.at.x, it.at.y - q.at.y) } ?: groundAngle(-1.0, 0.55),
                        outAngle = outAngle,
                        inWalked = q.spec.stage <= currentStage && q.spec.stage > 1,
                        outWalked = q.spec.stage < currentStage,
                        fade = fade,
                    ),
                )
            val scale = (q.spot.nodeScale * k * 100).roundToInt() / 100.0
            val d = NODE_DIAMETER.getValue(state) * scale
            IslandSlot(
                q.role,
                q.spec.stage,
                state,
                q.spec.flags,
                drawing,
                GenPt(drawing.top.x, drawing.top.y - d / 2 + NODE_SINK),
                scale.toFloat(),
                q.a,
                q.at,
            )
        }
    }

    // 섬 그림 범위의 가운데. 지금 섬은 크고 바위가 아래로 길어 기준점보다 눈에 보이는 중심이 아래에 있다.
    fun visualCenter(slot: IslandSlot): GenPt {
        val bounds =
            slot.drawing.shapes
                .filter { it.measured }
                .map { it.path.getBounds() }
        return GenPt(
            (bounds.minOf { it.left } + bounds.maxOf { it.right }) / 2.0,
            (bounds.minOf { it.top } + bounds.maxOf { it.bottom }) / 2.0,
        )
    }

    // 지난·다음 섬이 다 있으면 지금 섬의 눈에 보이는 중심을 두 섬 중심의 한가운데로 옮겨, 양쪽 섬까지 거리가 같아 보이게 한다.
    // 지금 섬은 다시 생성하지 않고 그린 그림을 그대로 옮긴다(섬 위 길 방향은 옮기기 전 이웃 위치 기준이라 거의 같다).
    fun lay(
        k: Double,
        m: (GenPt) -> GenPt,
    ): List<IslandSlot> {
        val first = layAt(k, m, GenPt(0.0, 0.0))
        val prev = first.firstOrNull { it.role == StageIslandRole.PREVIOUS } ?: return first
        val next = first.firstOrNull { it.role == StageIslandRole.NEXT } ?: return first
        val c = visualCenter(first.first { it.role == StageIslandRole.CURRENT })
        val p = visualCenter(prev)
        val n = visualCenter(next)
        val dx = (p.x + n.x) / 2 - c.x
        val dy = (p.y + n.y) / 2 - c.y
        return first.map { if (it.role == StageIslandRole.CURRENT) it.moved(dx, dy) else it }
    }

    // 그린 결과의 범위: 섬 모양, 노드 꼭대기, 추천 알약, 지금 단계 이름표 아래
    fun extent(slots: List<IslandSlot>): DoubleArray {
        var x0 = 1e9
        var x1 = -1e9
        var y0 = 1e9
        var y1 = -1e9
        slots.forEach { slot ->
            slot.drawing.shapes.filter { it.measured }.forEach { shape ->
                val b = shape.path.getBounds()
                x0 = min(x0, b.left.toDouble())
                x1 = max(x1, b.right.toDouble())
                y0 = min(y0, b.top.toDouble())
                y1 = max(y1, b.bottom.toDouble())
            }
            y0 = min(y0, slot.nodeCenter.y - NODE_DIAMETER.getValue(slot.state) * slot.nodeScale / 2 - NODE_TOP_MARGIN)
        }
        val cur = slots.first { it.role == StageIslandRole.CURRENT }
        if (pick == StageIslandRole.CURRENT) y0 = min(y0, cur.drawing.top.y - NODE_DIAMETER.getValue(cur.state) * cur.nodeScale - PICK_ROOM)
        y1 = max(y1, cur.drawing.padFront.y + CURRENT_LABEL_DY + LABEL_ROOM)
        return doubleArrayOf(y0, y1, x0, x1)
    }

    val k: Double
    var openSlots: List<IslandSlot>? = null
    val m: (GenPt) -> GenPt
    if (layout == StageIslandsLayout.OPEN) {
        // 띠가 낮아져도(오프라인 배너 등) 섬을 덜 줄인다. 넘치는 아래쪽은 하단 메뉴 뒤로 들어간다.
        val fit = sqrt(((bandBottom - bandTop) / OPEN_HEIGHT).coerceAtLeast(0.0))
        k = minOf(width / (DESIGN_CENTER * 2), if (fit >= OPEN_FULL_SCALE) 1.0 else fit)
        // 시안(202:2)은 띠가 낮아져도 섬 사이 가로 간격은 그대로 두고 세로 간격과 섬 크기만 줄인다.
        val kx = minOf(width / (DESIGN_CENTER * 2), 1.0)
        val design = { p: GenPt -> GenPt(width / 2 + (p.x - DESIGN_CENTER) * kx, bandTop + (p.y - OPEN_TOP) * k) }
        // 시안 자리는 섬이 띠 아래쪽에 몰려 있어, 아래 안내가 없으면 섬이 화면 아래로 쏠려 보인다.
        // 섬 무리 전체(노드·추천 알약·지금 단계 이름표 포함)를 띠 세로 가운데에 두되, 가장 위 노드·추천 알약이 띠 위로 넘지 않게 한다.
        val designed = lay(k, design)
        val e = extent(designed)
        val dy = max((bandTop + bandBottom) / 2 - (e[0] + e[1]) / 2, bandTop - e[0])
        m = { p -> design(p).let { GenPt(it.x, it.y + dy) } }
        // 섬은 다시 생성하지 않고 세로로만 옮긴다.
        openSlots = designed.map { it.moved(0.0, dy) }
    } else if (layout == StageIslandsLayout.FOCUS) {
        k = minOf(width / (DESIGN_CENTER * 2), (bandBottom - bandTop) / FOCUS_HEIGHT)
        m = { p -> GenPt(width / 2 + (p.x - DESIGN_CENTER) * k, bandTop + (p.y - OPEN_TOP + FOCUS_DROP) * k) }
    } else {
        val e = extent(lay(1.0) { it })
        val band = bandBottom - bandTop
        k = minOf(MAX_SCALE, band / (e[1] - e[0]), (width - SIDE_MARGIN) / (e[3] - e[2]))
        val oy = bandTop + (band - (e[1] - e[0]) * k) / 2
        val mx = (e[2] + e[3]) / 2
        m = { p -> GenPt(width / 2 + (p.x - mx) * k, oy + (p.y - e[0]) * k) }
    }
    // 장식(구름·돌조각·행성)은 아래 안내 뒤로 숨지 않게 띠 아래쪽에서 멈춘다
    val md = { p: GenPt -> m(p).let { GenPt(it.x, min(it.y, bandBottom - DECOR_BOTTOM_MARGIN)) } }
    val slots = openSlots ?: lay(k, m)
    val zone = models.getValue(center.stage).zone
    val dark = zone == SPACE_ZONE
    val shapes = mutableListOf<IslandShape>()
    val open = layout == StageIslandsLayout.OPEN
    val focus = layout == StageIslandsLayout.FOCUS
    if (!dark) {
        if (focus) {
            shapes += puffShapes(m(GenPt(64.0, 236.0)), 1.0 * k, CLOUD)
            shapes += puffShapes(m(GenPt(104.0, 232.0)), 0.7 * k, CLOUD)
        } else if (open) {
            // 구름은 띠를 따라 내려가지 않고 하늘 자리에 그대로 둔다(오프라인 배너가 있어도 시안 구름 자리는 같다).
            val kc = minOf(width / (DESIGN_CENTER * 2), 1.0)
            val sky = { p: GenPt -> GenPt(width / 2 + (p.x - DESIGN_CENTER) * kc, OPEN_TOP + (p.y - OPEN_TOP) * kc) }
            shapes += puffShapes(sky(GenPt(70.0, 300.0)), 1.15 * k, CLOUD)
            shapes += puffShapes(sky(GenPt(114.0, 296.0)), 0.8 * k, CLOUD)
            shapes += puffShapes(sky(GenPt(352.0, 652.0)), 1.05 * k, CLOUD)
            shapes += puffShapes(sky(GenPt(238.0, 222.0)), 0.6 * k, CLOUD)
        } else {
            shapes += puffShapes(md(GenPt(74.0, 262.0)), 1.1 * k, CLOUD)
            shapes += puffShapes(md(GenPt(116.0, 258.0)), 0.75 * k, CLOUD)
            shapes += puffShapes(md(GenPt(360.0, 540.0)), 1.0 * k, CLOUD)
            if (zone == SUMMIT_ZONE) {
                shapes += puffShapes(md(GenPt(30.0, 420.0)), 1.3 * k, CLOUD)
                shapes += puffShapes(md(GenPt(290.0, 236.0)), 0.9 * k, CLOUD)
            }
        }
    }
    if (!hasNext && dark) {
        // 맨 끝: 다음 섬 자리는 비워 두고 오른쪽 아래에 작은 고리 행성만
        val pl = md(GenPt(350.0, 520.0))
        shapes += ellipseShape(pl, 13 * k, 13 * k, PLANET[0])
        shapes += ellipseShape(GenPt(pl.x - 4 * k, pl.y - 4 * k), 5 * k, 4 * k, PLANET[1])
        shapes += ellipseStrokeShape(GenPt(pl.x, pl.y + 2 * k), 24 * k, 6 * k, PLANET[2], 2.0)
    }
    // 지금 섬 아래 은은한 빛
    val glow =
        when (layout) {
            StageIslandsLayout.OPEN -> Triple(GenPt(192.0, 580.0), 172.0, 48.0)
            StageIslandsLayout.FIT -> Triple(GenPt(190.0, 470.0), 150.0, 42.0)
            StageIslandsLayout.FOCUS -> Triple(GenPt(194.0, 420.0), 146.0, 38.0)
        }
    shapes += ellipseShape(m(glow.first), glow.second * k, glow.third * k, if (dark) GLOW_DARK else GLOW_LIGHT, if (dark) 0.16f else 0.35f)
    // 먼 섬부터: 오른쪽 위 → 가운데 → 왼쪽 아래
    listOf(StageIslandRole.NEXT, StageIslandRole.CURRENT, StageIslandRole.PREVIOUS).forEach { role ->
        slots.firstOrNull { it.role == role }?.let { shapes += it.drawing.shapes }
    }

    // 하늘길. 지나온 길(도착 단계가 지금 단계 이하)은 진하게
    fun walked(stage: Int) = if (stage <= currentStage) 0.95f else 0.55f
    val ps = slots.firstOrNull { it.role == StageIslandRole.PREVIOUS }
    val cs = slots.first { it.role == StageIslandRole.CURRENT }
    val ns = slots.firstOrNull { it.role == StageIslandRole.NEXT }
    val startY =
        when (layout) {
            StageIslandsLayout.OPEN -> m(GenPt(0.0, 734.0)).y
            StageIslandsLayout.FOCUS -> m(GenPt(0.0, 520.0)).y
            StageIslandsLayout.FIT -> md(GenPt(0.0, if (ps != null) 562.0 else 540.0)).y
        }
    if (ps != null) {
        shapes += skyPathShape(GenPt(-OFFSCREEN, startY), requireNotNull(ps.drawing.entry), walked(ps.stage))
        shapes += skyPathShape(requireNotNull(ps.drawing.exit), requireNotNull(cs.drawing.entry), walked(cs.stage))
    } else {
        // 1단계: 화면 밖 출발점에서 처음 섬으로 들어오는 길
        shapes += skyPathShape(GenPt(-OFFSCREEN, startY), requireNotNull(cs.drawing.entry), 0.8f)
    }
    if (ns != null) {
        cs.drawing.exit?.let { shapes += skyPathShape(it, requireNotNull(ns.drawing.entry), walked(ns.stage)) }
        val endY =
            m(
                GenPt(
                    0.0,
                    if (open) {
                        222.0
                    } else if (focus) {
                        200.0
                    } else {
                        236.0
                    },
                ),
            ).y
        ns.drawing.exit?.let { shapes += skyPathShape(it, GenPt(width + OFFSCREEN, endY), 0.4f) }
    }
    // 떠다니는 돌조각(지형 바위색)
    val pal = ISLAND_PALETTES[zone]
    val rock = listOf(pal.rock[0], pal.rock[1], pal.under[1])
    if (focus) {
        val c1 = m(GenPt(322.0, 392.0))
        shapes += cubeShapes(c1.x, c1.y, 3.6 * k, rock)
    } else if (open) {
        val c1 = m(GenPt(340.0, 586.0))
        val c2 = m(GenPt(160.0, 690.0))
        val c3 = m(GenPt(54.0, 420.0))
        shapes += cubeShapes(c1.x, c1.y, 4.4 * k, rock)
        shapes += cubeShapes(c2.x, c2.y, 3.4 * k, rock)
        shapes += cubeShapes(c3.x, c3.y, 2.8 * k, rock)
    } else {
        val c1 = md(if (!hasNext) GenPt(300.0, 556.0) else GenPt(330.0, 512.0))
        val c2 = md(GenPt(112.0, 556.0))
        shapes += cubeShapes(c1.x, c1.y, 4 * k, rock)
        shapes += cubeShapes(c2.x, c2.y, 3.2 * k, rock)
    }
    return IslandScene(shapes, slots)
}

private val labelKeycap = Keycap(lip = 3.dp, pressedLip = 3.dp, shadowColor = Color.Transparent, shadowBlur = 0.dp, shadowOffsetY = 0.dp)
private val NEXT_LABEL_LIP = Color(0xFFB9A3F7)
private val DONE_LABEL_FACE = Color(0xEBFFFFFF)
internal val LOCKED_LABEL_FACE = Color(0xC7FFFFFF)
private val PICK_LIP = Color.Black

private val SKY_BOTTOM_LIGHT = Color(0xFFF7FAFD)
private val SKY_BOTTOM_DARK = Color(0xFF2A2F6E)
private val SUN_GLOW = Color(0xFFFFF6D8)
private val SPACE_GLOW = Color(0x597C4DFF)
private const val GLOW_X = 70f
private const val GLOW_Y = 60f
private const val GLOW_RADIUS = 160f
private const val DESIGN_WIDTH = 390
private const val STAR_FIELD_HEIGHT = 760
private const val STAR_COUNT = 90

// 하단 메뉴(아일랜드와 아래 여백) 뒤까지 하늘을 이어 칠하는 길이
private const val SKY_BLEED = 160f

// ---- 미리보기 ----

@Composable
private fun PreviewLabel(
    role: StageIslandRole,
    stage: Int,
) {
    Text(
        text = if (role == StageIslandRole.CURRENT) "현재 스테이지 $stage" else "스테이지 $stage",
        style = LearnRunTheme.typography.labelSmall,
    )
    Text(text = "${10 + 2 * stage}분", style = LearnRunTheme.typography.micro)
}

private fun previewSpecs(stage: Int) =
    Triple(
        StageIslandSpec(stage - 1, StageNodeState.DONE).takeIf { stage > 1 },
        StageIslandSpec(stage, StageNodeState.CURRENT),
        StageIslandSpec(stage + 1, StageNodeState.NEXT).takeIf { stage < 30 },
    )

@Preview(name = "강변 5단계 · 첫 화면", widthDp = 390, heightDp = 760)
@Composable
private fun StageIslandsOpenPreview() {
    PreviewScreen {
        val (prev, cur, next) = previewSpecs(5)
        ZoneSky(stage = 5, modifier = Modifier.size(390.dp, 740.dp)) {
            StageIslands(
                center = cur,
                previous = prev,
                next = next,
                bandTop = 182.dp,
                pick = StageIslandPick(StageIslandRole.NEXT, "오늘 추천"),
                modifier = Modifier.fillMaxSize(),
                label = { role ->
                    PreviewLabel(
                        role,
                        if (role ==
                            StageIslandRole.CURRENT
                        ) {
                            5
                        } else if (role == StageIslandRole.NEXT) {
                            6
                        } else {
                            4
                        },
                    )
                },
            )
        }
    }
}

@Preview(name = "도시 1단계 · 안내 카드 위", widthDp = 390, heightDp = 560)
@Composable
private fun StageIslandsFitPreview() {
    PreviewScreen {
        val (prev, cur, next) = previewSpecs(1)
        ZoneSky(stage = 1, modifier = Modifier.size(390.dp, 540.dp)) {
            StageIslands(
                center = cur,
                previous = prev,
                next = next,
                layout = StageIslandsLayout.FIT,
                bandTop = 182.dp,
                pick = StageIslandPick(StageIslandRole.CURRENT, "여기서 출발해요"),
                modifier = Modifier.fillMaxSize(),
                label = { role -> PreviewLabel(role, if (role == StageIslandRole.CURRENT) 1 else 2) },
            )
        }
    }
}

@Preview(name = "우주 30단계 · 깃발", widthDp = 390, heightDp = 560)
@Composable
private fun StageIslandsLastPreview() {
    PreviewScreen {
        ZoneSky(stage = 30, modifier = Modifier.size(390.dp, 540.dp)) {
            StageIslands(
                center = StageIslandSpec(30, StageNodeState.CURRENT, flags = 1),
                previous = StageIslandSpec(29, StageNodeState.DONE),
                layout = StageIslandsLayout.FIT,
                bandTop = 182.dp,
                modifier = Modifier.fillMaxSize(),
                label = { role -> PreviewLabel(role, if (role == StageIslandRole.CURRENT) 30 else 29) },
            )
        }
    }
}

@Preview(name = "숲 7단계 잠김 · 고리", widthDp = 390, heightDp = 520)
@Composable
private fun StageIslandsLockedPreview() {
    PreviewScreen {
        ZoneSky(stage = 7, modifier = Modifier.size(390.dp, 500.dp)) {
            StageIslands(
                center = StageIslandSpec(7, StageNodeState.LOCKED),
                previous = StageIslandSpec(6, StageNodeState.NEXT),
                next = StageIslandSpec(8, StageNodeState.LOCKED),
                currentStage = 5,
                layout = StageIslandsLayout.FIT,
                bandTop = 182.dp,
                ring = StageIslandRole.CURRENT,
                modifier = Modifier.fillMaxSize(),
                label = { role ->
                    PreviewLabel(
                        role,
                        if (role ==
                            StageIslandRole.CURRENT
                        ) {
                            7
                        } else if (role == StageIslandRole.NEXT) {
                            8
                        } else {
                            6
                        },
                    )
                },
            )
        }
    }
}

@Preview(name = "우주 28단계 · 1단계에서 끌어 본 잠긴 섬 이름표", widthDp = 390, heightDp = 560)
@Composable
private fun StageIslandsSpaceLockedPreview() {
    PreviewScreen {
        ZoneSky(stage = 28, modifier = Modifier.size(390.dp, 540.dp)) {
            StageIslands(
                center = StageIslandSpec(28, StageNodeState.LOCKED),
                previous = StageIslandSpec(27, StageNodeState.LOCKED),
                next = StageIslandSpec(29, StageNodeState.LOCKED),
                currentStage = 1,
                layout = StageIslandsLayout.FIT,
                bandTop = 182.dp,
                modifier = Modifier.fillMaxSize(),
                label = { role ->
                    val stage =
                        when (role) {
                            StageIslandRole.PREVIOUS -> 27
                            StageIslandRole.CURRENT -> 28
                            StageIslandRole.NEXT -> 29
                        }
                    PreviewLabel(role, stage)
                },
            )
        }
    }
}
