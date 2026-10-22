package com.learnrun.core.designsystem.component.diorama

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.learnrun.core.designsystem.component.PreviewScreen
import com.learnrun.core.designsystem.component.keycap
import com.learnrun.core.designsystem.theme.Keycap
import com.learnrun.core.designsystem.theme.LearnRunTheme
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** 홈 디오라마에서 섬의 자리. 지난 단계는 왼쪽 아래, 지금 단계는 가운데, 다음 단계는 오른쪽 위에 둔다. */
enum class StageIslandRole {
    PREVIOUS,
    CURRENT,
    NEXT,
}

object StageIslandsDefaults {
    /** 섬 세 개와 노드·이름표가 알아볼 만한 크기로 들어가는 가장 낮은 높이. */
    val MinHeight: Dp = 200.dp
}

/**
 * 홈 디오라마. 지금 단계 섬을 가운데 크게, 지난 단계와 다음 단계 섬을 양옆에 작게 두고 하늘길로 잇는다.
 * 섬마다 받침대 위에 [StageNode]를 세우고 아래에 [label]을 이름표로 단다. 이름표 글자색은 [LocalContentColor]로 받는다.
 * [recommended] 섬에는 [recommendedLabel] 알약을 붙인다. 섬·노드·이름표는 [modifier] 크기 안에 맞도록 함께 줄이고 늘린다.
 * 원본은 홈 4안 화면 소스의 `lay`·`extent` 배치다.
 */
@Composable
fun StageIslands(
    currentStage: Int,
    modifier: Modifier = Modifier,
    showPrevious: Boolean = currentStage > 1,
    showNext: Boolean = true,
    recommended: StageIslandRole? = null,
    recommendedLabel: String? = null,
    contentDescription: String? = null,
    label: @Composable (role: StageIslandRole, stage: Int) -> Unit,
) {
    val stages =
        remember(currentStage, showPrevious, showNext) {
            buildList {
                if (showPrevious) add(StageIslandRole.PREVIOUS to currentStage - 1)
                add(StageIslandRole.CURRENT to currentStage)
                if (showNext) add(StageIslandRole.NEXT to currentStage + 1)
            }
        }
    val models = remember(stages) { stages.associate { (_, stage) -> stage to islandModel(stage) } }
    val pick = recommended?.takeIf { role -> recommendedLabel != null && stages.any { it.first == role } }
    BoxWithConstraints(modifier.semantics { if (contentDescription != null) this.contentDescription = contentDescription }) {
        val width = maxWidth.value.toDouble()
        val height = (if (constraints.hasBoundedHeight) maxHeight else StageIslandsDefaults.MinHeight).value.toDouble()
        val scene = remember(models, stages, width, height, pick) { layoutIslands(stages, models, width, height, pick, showNext) }
        Canvas(Modifier.fillMaxSize()) {
            val dpScale = density
            withTransform({ scale(dpScale, dpScale, pivot = Offset.Zero) }) { drawIslandShapes(scene.shapes) }
        }
        Layout(
            modifier = Modifier.fillMaxSize(),
            content = {
                scene.slots.forEach { slot ->
                    StageNode(stage = slot.stage, state = slot.state, scale = slot.nodeScale)
                    IslandLabel(slot.state) { label(slot.role, slot.stage) }
                }
                if (pick != null && recommendedLabel != null) PickPill(recommendedLabel)
            },
        ) { measurables, constraints ->
            val loose = Constraints(maxWidth = constraints.maxWidth, maxHeight = constraints.maxHeight)
            val placeables = measurables.map { it.measure(loose) }
            val px = density
            val widthPx = constraints.maxWidth
            layout(constraints.maxWidth, constraints.maxHeight) {
                scene.slots.forEachIndexed { i, slot ->
                    val node = placeables[i * 2]
                    node.place(
                        (slot.nodeCenter.x * px - node.width / 2.0).roundToInt(),
                        (slot.nodeCenter.y * px - node.height / 2.0).roundToInt(),
                    )
                    val chip = placeables[i * 2 + 1]
                    val chipWidth = chip.width / px
                    val anchor = slot.drawing
                    val (x, y) =
                        when (slot.role) {
                            StageIslandRole.PREVIOUS -> (anchor.top.x + PREV_LABEL_DX) to (anchor.top.y - PREV_LABEL_DY)
                            StageIslandRole.CURRENT -> (anchor.padFront.x - chipWidth / 2) to (anchor.padFront.y + CURRENT_LABEL_DY)
                            StageIslandRole.NEXT -> (anchor.padFront.x - chipWidth / 2) to (anchor.padFront.y + NEXT_LABEL_DY)
                        }
                    val clampedX = x.coerceIn(EDGE, max(EDGE, widthPx / px - chipWidth - EDGE))
                    chip.place((clampedX * px).roundToInt(), (y * px).roundToInt())
                }
                if (pick != null && placeables.size > scene.slots.size * 2) {
                    val pill = placeables.last()
                    val pillWidth = pill.width / px
                    val slot = scene.slots.first { it.role == pick }
                    val top = slot.drawing.top
                    val d = NODE_DIAMETER.getValue(slot.state) * slot.nodeScale
                    val (x, y) =
                        if (pick == StageIslandRole.CURRENT) {
                            (top.x - pillWidth / 2).coerceIn(PICK_EDGE, max(PICK_EDGE, widthPx / px - PICK_EDGE - pillWidth)) to
                                (top.y - d - PICK_ABOVE)
                        } else {
                            max(EDGE, top.x - d * PICK_SIDE - pillWidth - PICK_GAP) to (top.y - d * PICK_SIDE - PICK_SIDE_DY)
                        }
                    pill.place((x * px).roundToInt(), (y * px).roundToInt())
                }
            }
        }
    }
}

/** 단계 이름표. 지금 단계는 주요 색, 다음 단계는 흰 바탕에 보라 테두리, 지난 단계는 반투명 흰 바탕이다. */
@Composable
private fun IslandLabel(
    state: StageNodeState,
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
            text = colors.textSecondary
        }

        else -> {
            face = SolidColor(DONE_LABEL_FACE)
            lip = colors.glassLip
            text = colors.textStrong
        }
    }
    Column(
        modifier =
            Modifier
                .keycap(shape, lip, labelKeycap)
                .clip(shape)
                .background(face)
                .then(if (state == StageNodeState.NEXT) Modifier.border(NEXT_LABEL_BORDER, colors.primary.end, shape) else Modifier)
                .padding(horizontal = LearnRunTheme.spacing.sm, vertical = LearnRunTheme.spacing.xxs),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        CompositionLocalProvider(LocalContentColor provides text) { content() }
    }
}

/** 추천 알약: 검은 바탕 흰 글자. */
@Composable
private fun PickPill(text: String) {
    val shape = LearnRunTheme.shapes.pill
    Text(
        text = text,
        color = LearnRunTheme.colors.onAccent,
        style = LearnRunTheme.typography.micro,
        maxLines = 1,
        modifier =
            Modifier
                .keycap(shape, PICK_LIP, labelKeycap)
                .clip(shape)
                .background(LearnRunTheme.colors.inverseSurface)
                .padding(horizontal = LearnRunTheme.spacing.md, vertical = LearnRunTheme.spacing.xxs),
    )
}

/**
 * 지형 하늘 바탕. 지형 하늘색 세 단계 아래로 화면 바닥색을 잇고, 왼쪽 위에 햇빛(우주는 보랏빛)을 둔다. 우주는 별을 뿌린다.
 * 지형은 [stage]로 고른다.
 */
@Composable
fun ZoneSky(
    stage: Int,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val zones = LearnRunTheme.zones
    val palette = zones.forStage(stage)
    val dark = palette == zones.all.last()
    Box(
        modifier =
            modifier.drawBehind {
                val sky =
                    if (dark) {
                        Brush.verticalGradient(
                            0f to palette.skyTop,
                            0.48f to palette.skyMiddle,
                            0.76f to palette.skyHorizon,
                            1f to SKY_BOTTOM_DARK,
                        )
                    } else {
                        Brush.verticalGradient(
                            0f to palette.skyTop,
                            0.4f to palette.skyMiddle,
                            0.7f to palette.skyHorizon,
                            1f to SKY_BOTTOM_LIGHT,
                        )
                    }
                drawRect(sky)
                val glowCenter = Offset(GLOW_X.dp.toPx(), GLOW_Y.dp.toPx())
                val glowRadius = GLOW_RADIUS.dp.toPx()
                val glow =
                    if (dark) {
                        Brush.radialGradient(
                            0f to SPACE_GLOW,
                            0.34f to SPACE_GLOW.copy(alpha = 0.12f),
                            0.64f to Color.Transparent,
                            center = glowCenter,
                            radius = glowRadius,
                        )
                    } else {
                        Brush.radialGradient(
                            0f to SUN_GLOW,
                            0.3f to SUN_GLOW.copy(alpha = 0.45f),
                            0.62f to Color.Transparent,
                            center = glowCenter,
                            radius = glowRadius,
                        )
                    }
                drawCircle(glow, glowRadius, glowCenter)
                if (dark) {
                    val sx = size.width / DESIGN_WIDTH.dp.toPx()
                    for (i in 0 until STAR_COUNT) {
                        val x = ((i * 97 + 13) % DESIGN_WIDTH).dp.toPx() * sx
                        val y = ((i * 53 + 7) % STAR_FIELD_HEIGHT).dp.toPx()
                        val r = (0.6f + (i % 4) * 0.35f).dp.toPx()
                        drawCircle(Color.White, r, Offset(x, y), alpha = 0.35f + (i % 5) * 0.12f)
                    }
                }
            },
        content = content,
    )
}

// ---- 배치 ----

internal class IslandSlot(
    val role: StageIslandRole,
    val stage: Int,
    val state: StageNodeState,
    val drawing: IslandDrawing,
    val nodeCenter: GenPt,
    val nodeScale: Float,
)

internal class IslandScene(
    val shapes: List<IslandShape>,
    val slots: List<IslandSlot>,
)

private class GenBase(
    val x: Double,
    val y: Double,
    val a: Double,
    val detail: IslandDetail,
    val nodeScale: Double,
)

// 섬 자리 기준값(390 폭 화면 좌표): 가운데 x, y, 크기 a, 자세히, 노드 배율. 원본 `BASE`·`NB`.
private val BASE =
    mapOf(
        StageIslandRole.PREVIOUS to GenBase(46.0, 506.0, 8.5, IslandDetail.MAP, 0.42),
        StageIslandRole.CURRENT to GenBase(190.0, 384.0, 19.0, IslandDetail.FULL, 0.7),
        StageIslandRole.NEXT to GenBase(336.0, 302.0, 9.0, IslandDetail.MAP, 0.5),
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

// 이름표·추천 알약 위치(원본 chips·tag 계산의 px)
private const val PREV_LABEL_DX = 16.0
private const val PREV_LABEL_DY = 22.0
private const val CURRENT_LABEL_DY = 8.0
private const val NEXT_LABEL_DY = 4.0
private const val LABEL_ROOM = 36.0
private const val EDGE = 4.0
private const val PICK_EDGE = 8.0
private const val PICK_ABOVE = 40.0
private const val PICK_ROOM = 46.0
private const val PICK_SIDE = 0.36
private const val PICK_GAP = 6.0
private const val PICK_SIDE_DY = 11.0

private val CLOUD = listOf(Color.White, Color(0xFFE6EEF9))
private val GLOW_LIGHT = Color.White
private val GLOW_DARK = Color(0xFF7C4DFF)
private val PLANET = listOf(Color(0xFF9C7BFF), Color(0xFFC6B3FF), Color(0xFFE4DAFF))
private const val SPACE_ZONE = 9
private const val SUMMIT_ZONE = 7

private fun stateOf(role: StageIslandRole) =
    when (role) {
        StageIslandRole.PREVIOUS -> StageNodeState.DONE
        StageIslandRole.CURRENT -> StageNodeState.CURRENT
        StageIslandRole.NEXT -> StageNodeState.NEXT
    }

private class GenPlaced(
    val role: StageIslandRole,
    val stage: Int,
    val at: GenPt,
    val a: Double,
    val base: GenBase,
)

private fun layoutIslands(
    stages: List<Pair<StageIslandRole, Int>>,
    models: Map<Int, IslandModel>,
    width: Double,
    height: Double,
    pick: StageIslandRole?,
    showNext: Boolean,
): IslandScene {
    val current = stages.first { it.first == StageIslandRole.CURRENT }.second

    fun lay(
        k: Double,
        m: (GenPt) -> GenPt,
    ): List<IslandSlot> {
        val placed =
            stages.map { (role, stage) ->
                val base = BASE.getValue(role)
                GenPlaced(role, stage, m(GenPt(base.x, base.y)), base.a * k, base)
            }
        return placed.map { q ->
            val model = models.getValue(q.stage)
            val proj = islandProjection(model, q.at.x, q.at.y, q.a)
            val prev = placed.firstOrNull { it.stage == q.stage - 1 }
            val next = placed.firstOrNull { it.stage == q.stage + 1 }
            val state = stateOf(q.role)
            val outAngle =
                when {
                    next != null -> groundAngle(next.at.x - q.at.x, next.at.y - q.at.y)
                    q.role == StageIslandRole.CURRENT && !showNext -> null
                    else -> groundAngle(1.0, -0.55)
                }
            val drawing =
                drawIsland(
                    model,
                    proj,
                    q.a,
                    IslandStyle(
                        pad = state,
                        detail = q.base.detail,
                        inAngle = prev?.let { groundAngle(it.at.x - q.at.x, it.at.y - q.at.y) } ?: groundAngle(-1.0, 0.55),
                        outAngle = outAngle,
                        inWalked = q.stage <= current && q.stage > 1,
                        outWalked = q.stage < current,
                    ),
                )
            val scale = (q.base.nodeScale * k * 100).roundToInt() / 100.0
            val d = NODE_DIAMETER.getValue(state) * scale
            IslandSlot(q.role, q.stage, state, drawing, GenPt(drawing.top.x, drawing.top.y - d / 2 + NODE_SINK), scale.toFloat())
        }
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

    val first = lay(1.0) { it }
    val e = extent(first)
    val k = minOf(MAX_SCALE, height / (e[1] - e[0]), (width - SIDE_MARGIN) / (e[3] - e[2]))
    val oy = (height - (e[1] - e[0]) * k) / 2
    val mx = (e[2] + e[3]) / 2
    val m = { p: GenPt -> GenPt(width / 2 + (p.x - mx) * k, oy + (p.y - e[0]) * k) }
    // 장식(구름·돌조각·행성)은 아래 카드 뒤로 숨지 않게 띠 아래쪽에서 멈춘다
    val md = { p: GenPt -> m(p).let { GenPt(it.x, min(it.y, height - DECOR_BOTTOM_MARGIN)) } }
    val slots = lay(k, m)
    val zone = models.getValue(current).zone
    val dark = zone == SPACE_ZONE
    val last = !showNext
    val shapes = mutableListOf<IslandShape>()
    if (!dark) {
        shapes += puffShapes(md(GenPt(74.0, 262.0)), 1.1 * k, CLOUD)
        shapes += puffShapes(md(GenPt(116.0, 258.0)), 0.75 * k, CLOUD)
        shapes += puffShapes(md(GenPt(360.0, 540.0)), 1.0 * k, CLOUD)
        if (zone == SUMMIT_ZONE) {
            shapes += puffShapes(md(GenPt(30.0, 420.0)), 1.3 * k, CLOUD)
            shapes += puffShapes(md(GenPt(290.0, 236.0)), 0.9 * k, CLOUD)
        }
    }
    if (last && dark) {
        // 맨 끝: 다음 섬 자리는 비워 두고 오른쪽 아래에 작은 고리 행성만
        val pl = md(GenPt(350.0, 520.0))
        shapes += ellipseShape(pl, 13 * k, 13 * k, PLANET[0])
        shapes += ellipseShape(GenPt(pl.x - 4 * k, pl.y - 4 * k), 5 * k, 4 * k, PLANET[1])
        shapes += ellipseStrokeShape(GenPt(pl.x, pl.y + 2 * k), 24 * k, 6 * k, PLANET[2], 2.0)
    }
    // 지금 섬 아래 은은한 빛
    shapes += ellipseShape(m(GenPt(190.0, 470.0)), 150 * k, 42 * k, if (dark) GLOW_DARK else GLOW_LIGHT, if (dark) 0.16f else 0.35f)
    // 먼 섬부터: 다음 → 지금 → 지난
    listOf(StageIslandRole.NEXT, StageIslandRole.CURRENT, StageIslandRole.PREVIOUS).forEach { role ->
        slots.firstOrNull { it.role == role }?.let { shapes += it.drawing.shapes }
    }
    // 하늘길
    val pd = slots.firstOrNull { it.role == StageIslandRole.PREVIOUS }?.drawing
    val cd = slots.first { it.role == StageIslandRole.CURRENT }.drawing
    val nd = slots.firstOrNull { it.role == StageIslandRole.NEXT }?.drawing
    if (pd != null) {
        shapes += skyPathShape(GenPt(-OFFSCREEN, md(GenPt(0.0, 562.0)).y), requireNotNull(pd.entry), 0.95f)
        shapes += skyPathShape(requireNotNull(pd.exit), requireNotNull(cd.entry), 0.95f)
    } else {
        // 1단계: 화면 밖 출발점에서 처음 섬으로 들어오는 길
        shapes += skyPathShape(GenPt(-OFFSCREEN, md(GenPt(0.0, 540.0)).y), requireNotNull(cd.entry), 0.8f)
    }
    if (nd != null) {
        cd.exit?.let { shapes += skyPathShape(it, requireNotNull(nd.entry), 0.55f) }
        nd.exit?.let { shapes += skyPathShape(it, GenPt(width + OFFSCREEN, m(GenPt(0.0, 236.0)).y), 0.4f) }
    }
    // 떠다니는 돌조각(지형 바위색)
    val pal = ISLAND_PALETTES[zone]
    val rock = listOf(pal.rock[0], pal.rock[1], pal.under[1])
    val c1 = md(if (last) GenPt(300.0, 556.0) else GenPt(330.0, 512.0))
    val c2 = md(GenPt(112.0, 556.0))
    shapes += cubeShapes(c1.x, c1.y, 4 * k, rock)
    shapes += cubeShapes(c2.x, c2.y, 3.2 * k, rock)
    return IslandScene(shapes, slots)
}

private val labelKeycap = Keycap(lip = 3.dp, pressedLip = 3.dp, shadowColor = Color.Transparent, shadowBlur = 0.dp, shadowOffsetY = 0.dp)
private val NEXT_LABEL_BORDER = 2.dp
private val NEXT_LABEL_LIP = Color(0xFFB9A3F7)
private val DONE_LABEL_FACE = Color(0xEBFFFFFF)
private val LOCKED_LABEL_FACE = Color(0xC7FFFFFF)
private val PICK_LIP = Color.Black

private val SKY_BOTTOM_LIGHT = Color(0xFFF7FAFD)
private val SKY_BOTTOM_DARK = Color(0xFF2A2F6E)
private val SUN_GLOW = Color(0xFFFFF6D8)
private val SPACE_GLOW = Color(0x597C4DFF)
private const val GLOW_X = 70f
private const val GLOW_Y = 60f
private const val GLOW_RADIUS = 140f
private const val DESIGN_WIDTH = 390
private const val STAR_FIELD_HEIGHT = 760
private const val STAR_COUNT = 90

// ---- 미리보기 ----

@Composable
private fun PreviewLabel(
    role: StageIslandRole,
    stage: Int,
) {
    Text(
        text = if (role == StageIslandRole.CURRENT) "현재 ${stage}단계" else "${stage}단계",
        style = LearnRunTheme.typography.labelSmall,
    )
    Text(text = "${10 + 2 * stage}분", style = LearnRunTheme.typography.micro)
}

@Preview(name = "강변 5단계 · 다음 추천", widthDp = 390, heightDp = 420)
@Composable
private fun StageIslandsRiverPreview() {
    PreviewScreen {
        ZoneSky(stage = 5) {
            StageIslands(
                currentStage = 5,
                modifier = Modifier.fillMaxWidth().height(380.dp),
                recommended = StageIslandRole.NEXT,
                recommendedLabel = "다음 추천",
                label = { role, stage -> PreviewLabel(role, stage) },
            )
        }
    }
}

@Preview(name = "도시 1단계 · 지난 섬 없음", widthDp = 390, heightDp = 420)
@Composable
private fun StageIslandsFirstPreview() {
    PreviewScreen {
        ZoneSky(stage = 1) {
            StageIslands(
                currentStage = 1,
                modifier = Modifier.fillMaxWidth().height(380.dp),
                recommended = StageIslandRole.CURRENT,
                recommendedLabel = "다음 추천",
                label = { role, stage -> PreviewLabel(role, stage) },
            )
        }
    }
}

@Preview(name = "우주 30단계 · 최고 단계", widthDp = 390, heightDp = 420)
@Composable
private fun StageIslandsLastPreview() {
    PreviewScreen {
        ZoneSky(stage = 30) {
            StageIslands(
                currentStage = 30,
                modifier = Modifier.fillMaxWidth().height(380.dp),
                showNext = false,
                label = { role, stage -> PreviewLabel(role, stage) },
            )
        }
    }
}

@Preview(name = "설산 23단계 · 낮은 높이", widthDp = 360, heightDp = 260)
@Composable
private fun StageIslandsShortPreview() {
    PreviewScreen {
        ZoneSky(stage = 23) {
            StageIslands(
                currentStage = 23,
                modifier = Modifier.fillMaxWidth().height(StageIslandsDefaults.MinHeight),
                label = { role, stage -> PreviewLabel(role, stage) },
            )
        }
    }
}
