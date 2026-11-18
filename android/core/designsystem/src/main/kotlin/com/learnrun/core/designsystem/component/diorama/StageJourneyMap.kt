package com.learnrun.core.designsystem.component.diorama

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.learnrun.core.designsystem.component.LearnRunStatusPill
import com.learnrun.core.designsystem.component.LearnRunStatusPillTone
import com.learnrun.core.designsystem.component.PreviewScreen
import com.learnrun.core.designsystem.component.keycap
import com.learnrun.core.designsystem.theme.Keycap
import com.learnrun.core.designsystem.theme.LearnRunTheme
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** 전체 여정 지도에서 지형 하나의 상태. */
enum class JourneyZoneStatus {
    PASSED,
    CURRENT,
    LOCKED,
}

/** 지형 이름표 글: 이름, 단계 범위, 상태 알약. */
@Immutable
data class JourneyZoneText(
    val name: String,
    val range: String,
    val status: String,
)

/**
 * 전체 여정 지도. 1단계(도시)를 맨 아래, [stageCount]단계를 맨 위에 두고 단계마다 섬 하나씩 지그재그로 쌓아 하늘길로 잇는다.
 * [stageCount]는 이번 여정의 단계 수(최대 [MAX_STAGE_COUNT])이며 섬은 그 수만큼만 그린다. 30단계면 원본(390 × 5420)과 같다.
 * 폭에 맞춰 원본 비율로 높이를 정하므로 바깥에서 세로 스크롤 안에 넣는다. 지형마다 첫 섬 반대편에 이름표를 달고, [zones]는
 * 섬이 있는 지형 수만큼만 쓴다.
 * [currentStage] 위 다음 단계는 기록 도전, 그 위는 잠김이다([maxReached]면 다음 단계도 잠김). 노드를 누르면 [onNodeClick]에 단계를 넘긴다.
 * [pickText]는 [pickStage] 섬 위에 단다. 홈의 "오늘 추천"과 같은 섬을 가리키도록 홈이 고른 스테이지를 넘긴다. 잠긴 섬에는 달지 않는다.
 * 원본은 홈 4안 `전체 여정` 화면 소스다.
 */
@Composable
fun StageJourneyMap(
    currentStage: Int,
    zones: List<JourneyZoneText>,
    startLabel: String,
    modifier: Modifier = Modifier,
    stageCount: Int = MAX_STAGE_COUNT,
    maxReached: Boolean = false,
    pickText: String? = null,
    pickStage: Int = currentStage + 1,
    contentDescription: String? = null,
    onNodeClick: ((Int) -> Unit)? = null,
    nodeModifier: (Int) -> Modifier = { Modifier },
    label: @Composable (stage: Int, state: StageNodeState) -> Unit,
) {
    val count = stageCount.coerceIn(1, MAX_STAGE_COUNT)
    val scene = remember(currentStage, maxReached, count) { journeyScene(currentStage, maxReached, count) }
    val palettes = LearnRunTheme.zones.all
    val zoneCount = zoneCountOf(count)
    BoxWithConstraints(modifier) {
        val scale = maxWidth.value / MAP_WIDTH
        // 맨 위 지형의 하늘에서 시작해 지형마다 가운데 섬 높이에 그 지형 하늘색을 둔다.
        val skyStops =
            remember(palettes, scene) {
                val stops = mutableListOf<Pair<Float, Color>>(0f to palettes[zoneCount - 1].skyTop)
                for (z in zoneCount - 1 downTo 0) {
                    stops += (scene.at[min(z * 3 + 2, count)].y / scene.height).toFloat() to palettes[z].skyMiddle
                }
                stops += 1f to palettes.first().skyHorizon
                stops.toTypedArray()
            }
        Box(
            Modifier
                .width(maxWidth)
                .height((scene.height * scale).dp)
                .semantics { if (contentDescription != null) this.contentDescription = contentDescription },
        ) {
            Canvas(Modifier.fillMaxSize()) {
                drawRect(Brush.verticalGradient(*skyStops, endY = size.height))
                val unit = scale.dp.toPx()
                withTransform({ scale(unit, unit, pivot = Offset.Zero) }) {
                    drawCircle(
                        Brush.radialGradient(
                            0f to SUN_HALO,
                            0.4f to SUN_HALO_EDGE,
                            0.7f to Color.Transparent,
                            center = Offset(SUN_HALO_X, SUN_HALO_Y),
                            radius = SUN_HALO_RADIUS,
                        ),
                        SUN_HALO_RADIUS,
                        Offset(SUN_HALO_X, SUN_HALO_Y),
                    )
                    scene.stars.forEach { star -> drawCircle(Color.White, star.r, Offset(star.x, star.y), alpha = star.alpha) }
                    drawCircle(
                        Brush.radialGradient(
                            0f to SUN[0],
                            0.45f to SUN[1],
                            1f to SUN[2],
                            center = Offset(SUN_X - SUN_RADIUS * 0.2f, SUN_Y - SUN_RADIUS * 0.28f),
                            radius = SUN_RADIUS * 1.4f,
                        ),
                        SUN_RADIUS,
                        Offset(SUN_X, SUN_Y),
                    )
                    drawIslandShapes(scene.shapes)
                }
            }
            Layout(
                modifier = Modifier.fillMaxSize(),
                content = {
                    scene.slots.forEach { slot ->
                        StageNode(
                            stage = slot.stage,
                            state = slot.state,
                            scale = MAP_NODE_SCALE,
                            modifier = Modifier.layoutId(MapPart(slot.stage, MapPartKind.NODE)).then(nodeModifier(slot.stage)),
                            onClick = onNodeClick?.let { click -> { click(slot.stage) } },
                        )
                        MapChip(slot.state, Modifier.layoutId(MapPart(slot.stage, MapPartKind.CHIP))) { label(slot.stage, slot.state) }
                    }
                    zones.take(zoneCount).forEachIndexed { zone, text ->
                        ZoneTag(zone, text, zoneStatus(zone, currentStage), Modifier.layoutId(MapPart(zone, MapPartKind.ZONE)))
                    }
                    val pickSlot = scene.slots.firstOrNull { it.stage == pickStage && it.state != StageNodeState.LOCKED }
                    if (pickText != null && pickSlot != null) {
                        LearnRunStatusPill(pickText, Modifier.layoutId(MapPart(0, MapPartKind.PICK)), tone = LearnRunStatusPillTone.DARK)
                    }
                    LearnRunStatusPill(startLabel, Modifier.layoutId(MapPart(0, MapPartKind.START)), tone = LearnRunStatusPillTone.WHITE)
                },
            ) { measurables, constraints ->
                val loose = Constraints(maxWidth = constraints.maxWidth, maxHeight = constraints.maxHeight)
                val unit = scale * density
                val placeables = measurables.map { (it.layoutId as MapPart) to it.measure(loose) }
                layout(constraints.maxWidth, constraints.maxHeight) {
                    placeables.forEach { (part, placeable) ->
                        val w = placeable.width / unit
                        val h = placeable.height / unit
                        val (x, y) =
                            when (part.kind) {
                                MapPartKind.NODE -> {
                                    val c = scene.slots.first { it.stage == part.index }.nodeCenter
                                    (c.x - w / 2) to (c.y - h / 2)
                                }

                                MapPartKind.CHIP -> {
                                    val f =
                                        scene.slots
                                            .first { it.stage == part.index }
                                            .drawing.padFront
                                    (f.x - w / 2).coerceIn(EDGE, max(EDGE, MAP_WIDTH - EDGE - w)) to (f.y + CHIP_DY)
                                }

                                MapPartKind.ZONE -> {
                                    val first = part.index * 3 + 1
                                    (if (first % 2 == 1) ZONE_TAG_RIGHT else ZONE_TAG_LEFT) to (scene.at[first].y - ZONE_TAG_DY)
                                }

                                MapPartKind.PICK -> {
                                    val slot = scene.slots.first { it.stage == pickStage }
                                    val t = slot.drawing.top
                                    (t.x - PICK_DX) to (t.y - NODE_DIAMETER_OF.getValue(slot.state) * MAP_NODE_SCALE - PICK_DY)
                                }

                                MapPartKind.START -> {
                                    (MAP_WIDTH / 2 - w / 2) to (scene.height - START_DY)
                                }
                            }
                        placeable.place((x * unit).roundToInt(), (y * unit).roundToInt())
                    }
                }
            }
        }
    }
}

private enum class MapPartKind { NODE, CHIP, ZONE, PICK, START }

private data class MapPart(
    val index: Int,
    val kind: MapPartKind,
)

private fun zoneStatus(
    zone: Int,
    currentStage: Int,
): JourneyZoneStatus {
    val first = zone * 3 + 1
    return when {
        (zone + 1) * 3 < currentStage -> JourneyZoneStatus.PASSED
        first <= currentStage -> JourneyZoneStatus.CURRENT
        else -> JourneyZoneStatus.LOCKED
    }
}

/** 단계 이름표. 홈 이름표보다 한 단계 작다. */
@Composable
private fun MapChip(
    state: StageNodeState,
    modifier: Modifier,
    content: @Composable () -> Unit,
) {
    val colors = LearnRunTheme.colors
    val shape = LearnRunTheme.shapes.segmentOption
    // 잠긴 단계 면은 반투명이라 우주 하늘 위에서도 4.5:1을 넘도록 글자를 textStrong으로 쓴다(S15P31E104-673).
    val (face, lip, text) =
        when (state) {
            StageNodeState.CURRENT -> Triple(colors.primary.brush(), colors.primaryLip, colors.onAccent)
            StageNodeState.NEXT -> Triple(SolidColor(colors.surface), CHIP_NEXT_LIP, colors.accentText)
            StageNodeState.LOCKED -> Triple(SolidColor(CHIP_LOCKED_FACE), colors.glassLip, colors.textStrong)
            else -> Triple(SolidColor(CHIP_DONE_FACE), colors.glassLip, colors.textStrong)
        }
    Column(
        modifier =
            modifier
                .keycap(shape, lip, chipKeycap)
                .clip(shape)
                .background(face)
                .then(if (state == StageNodeState.NEXT) Modifier.border(CHIP_NEXT_BORDER, colors.primary.end, shape) else Modifier)
                .padding(horizontal = LearnRunTheme.spacing.md, vertical = LearnRunTheme.spacing.xxs),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        CompositionLocalProvider(LocalContentColor provides text) { content() }
    }
}

/** 지형 이름표: 엠블럼, 이름, 단계 범위, 상태 알약. */
@Composable
private fun ZoneTag(
    zone: Int,
    text: JourneyZoneText,
    status: JourneyZoneStatus,
    modifier: Modifier,
) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    val shape = LearnRunTheme.shapes.choice
    Column(
        modifier =
            modifier
                .width(ZONE_TAG_WIDTH.dp)
                .keycap(shape, colors.cardLip, LearnRunTheme.elevation.card)
                .clip(shape)
                .background(colors.surface)
                .padding(horizontal = spacing.md, vertical = spacing.sm),
        verticalArrangement = Arrangement.spacedBy(spacing.sm),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(spacing.sm), verticalAlignment = Alignment.CenterVertically) {
            ZoneEmblem(
                zone = zone,
                size = ZONE_EMBLEM.dp,
                lip = status == JourneyZoneStatus.CURRENT,
                dim = status == JourneyZoneStatus.LOCKED,
            )
            Column(Modifier.fillMaxWidth()) {
                Text(text.name, color = colors.textPrimary, style = LearnRunTheme.typography.headline, maxLines = 1)
                Text(text.range, color = colors.textSecondary, style = LearnRunTheme.typography.micro, maxLines = 1)
            }
        }
        LearnRunStatusPill(
            text = text.status,
            tone =
                when (status) {
                    JourneyZoneStatus.PASSED -> LearnRunStatusPillTone.BLUE
                    JourneyZoneStatus.CURRENT -> LearnRunStatusPillTone.PRIMARY
                    JourneyZoneStatus.LOCKED -> LearnRunStatusPillTone.GRAY
                },
        )
    }
}

// ---- 장면 ----

private class JourneyStar(
    val x: Float,
    val y: Float,
    val r: Float,
    val alpha: Float,
)

private class JourneySlot(
    val stage: Int,
    val state: StageNodeState,
    val drawing: IslandDrawing,
    val nodeCenter: GenPt,
)

private class JourneyScene(
    val height: Double,
    val at: List<GenPt>,
    val stars: List<JourneyStar>,
    val shapes: List<IslandShape>,
    val slots: List<JourneySlot>,
)

private fun journeyState(
    stage: Int,
    current: Int,
    maxReached: Boolean,
) = when {
    stage < current -> StageNodeState.DONE
    stage == current -> StageNodeState.CURRENT
    stage == current + 1 && !maxReached -> StageNodeState.NEXT
    else -> StageNodeState.LOCKED
}

/** 섬이 하나라도 있는 지형 수. */
private fun zoneCountOf(stageCount: Int): Int = (stageCount + 2) / 3

private fun journeyScene(
    current: Int,
    maxReached: Boolean,
    count: Int,
): JourneyScene {
    // 맨 위 섬은 늘 MAP_TOP에 두고 아래로 단계 간격만큼 내려가므로, 높이는 단계 수에 따라 줄어든다.
    val mapHeight = MAP_TOP + (count - 1) * STEP + MAP_BOTTOM
    // 섬 자리: 홀수 단계는 왼쪽, 짝수 단계는 오른쪽. 단계 시드로 조금씩 흔든다. 원본 `pos`
    val at =
        List(count + 1) { n ->
            if (n == 0) {
                GenPt(0.0, 0.0)
            } else {
                val j = GenRng(seedOf(n + POS_SEED))
                val x = (if (n % 2 == 1) LEFT_X else RIGHT_X) + j.rg(-X_JITTER, X_JITTER)
                val y = MAP_TOP + (count - n) * STEP + j.rg(-Y_JITTER, Y_JITTER)
                GenPt(x, y)
            }
        }
    // 별은 우주 지형까지 이어진 여정에서만 뿌린다.
    val sr = GenRng(seedOf(STAR_SEED))
    val stars =
        List(if (zoneCountOf(count) == ZONE_COUNT) STAR_TOTAL else 0) {
            val x = sr.next() * MAP_WIDTH
            val y = STAR_TOP + sr.next() * (at[count - 3].y + STAR_BELOW)
            val r = 0.6 + sr.next() * 1.3
            val o = 0.35 + sr.next() * 0.6
            JourneyStar(x.toFloat(), y.toFloat(), r.toFloat(), o.toFloat())
        }
    val shapes = mutableListOf<IslandShape>()
    val drawings = arrayOfNulls<IslandDrawing>(count + 1)
    val slots = mutableListOf<JourneySlot>()
    for (n in count downTo 1) {
        val q = at[n]
        val model = islandModel(n)
        val state = journeyState(n, current, maxReached)
        val prev = if (n > 1) at[n - 1] else null
        val next = if (n < count) at[n + 1] else null
        val drawing =
            drawIsland(
                model,
                islandProjection(model, q.x, q.y, ISLAND_UNIT),
                ISLAND_UNIT,
                IslandStyle(
                    pad = state,
                    detail = IslandDetail.MAP,
                    inAngle = prev?.let { groundAngle(it.x - q.x, it.y - q.y) } ?: groundAngle(0.3, 1.0),
                    outAngle = next?.let { groundAngle(it.x - q.x, it.y - q.y) },
                    inWalked = n <= current,
                    outWalked = n < current,
                    fade = if (state == StageNodeState.LOCKED) LOCKED_FADE else 1f,
                ),
            )
        drawings[n] = drawing
        if (state == StageNodeState.CURRENT) shapes += ellipseShape(GenPt(q.x, q.y + GLOW_DY), GLOW_RX, GLOW_RY, Color.White, GLOW_ALPHA)
        shapes += drawing.shapes
        val d = NODE_DIAMETER_OF.getValue(state) * MAP_NODE_SCALE
        slots += JourneySlot(n, state, drawing, GenPt(drawing.top.x, drawing.top.y - d / 2 + 3))
    }
    // 하늘길: 아래 섬의 나가는 곳 → 위 섬의 들어오는 곳. 지나온 길은 진하게
    shapes += skyPathShape(GenPt(MAP_WIDTH / 2 + 1, mapHeight - START_PATH_DY), requireNotNull(drawings[1]?.entry), WALKED)
    for (n in 1 until count) {
        val from = drawings[n]?.exit ?: continue
        val to = drawings[n + 1]?.entry ?: continue
        shapes += skyPathShape(from, to, if (n + 1 <= current) WALKED else AHEAD)
    }
    return JourneyScene(mapHeight, at, stars, shapes, slots)
}

/** 한 여정의 최대 단계 수(004 FR-010). */
const val MAX_STAGE_COUNT = 30
private const val ZONE_COUNT = 10
private const val MAP_WIDTH = 390.0

// 원본 지도(30단계, 높이 5420)의 맨 위·맨 아래 여백
private const val MAP_TOP = 300.0
private const val MAP_BOTTOM = 190.0
private const val STEP = 170.0
private const val ISLAND_UNIT = 10.5
private const val LEFT_X = 122.0
private const val RIGHT_X = 268.0
private const val X_JITTER = 14.0
private const val Y_JITTER = 10.0
private const val POS_SEED = 500
private const val STAR_SEED = 777
private const val STAR_TOTAL = 60
private const val STAR_TOP = 110.0
private const val STAR_BELOW = 40.0
private const val MAP_NODE_SCALE = 0.5f
private val NODE_DIAMETER_OF =
    mapOf(
        StageNodeState.DONE to 64.0,
        StageNodeState.FLAG to 64.0,
        StageNodeState.CURRENT to 84.0,
        StageNodeState.NEXT to 76.0,
        StageNodeState.LOCKED to 64.0,
    )
private const val LOCKED_FADE = 0.74f
private const val GLOW_DY = 40.0
private const val GLOW_RX = 96.0
private const val GLOW_RY = 30.0
private const val GLOW_ALPHA = 0.45f
private const val WALKED = 0.95f
private const val AHEAD = 0.5f
private const val START_PATH_DY = 30.0
private const val START_DY = 44.0
private const val CHIP_DY = 6.0
private const val EDGE = 4.0
private const val ZONE_TAG_LEFT = 16.0
private const val ZONE_TAG_RIGHT = 224.0
private const val ZONE_TAG_DY = 34.0
private const val ZONE_TAG_WIDTH = 150
private const val ZONE_EMBLEM = 30
private const val PICK_DX = 31.0
private const val PICK_DY = 30.0

// 우주 꼭대기의 해와 둘레 빛
private const val SUN_X = 70f
private const val SUN_Y = 170f
private const val SUN_RADIUS = 26f
private const val SUN_HALO_X = 70f
private const val SUN_HALO_Y = 170f
private const val SUN_HALO_RADIUS = 100f
private val SUN = listOf(Color(0xFFFFF8DC), Color(0xFFFFD25A), Color(0xFFFF9A3D))
private val SUN_HALO = Color(0x8CFFD66E)
private val SUN_HALO_EDGE = Color(0x2EFFAA50)

private val chipKeycap = Keycap(lip = 3.dp, pressedLip = 3.dp, shadowColor = Color.Transparent, shadowBlur = 0.dp, shadowOffsetY = 0.dp)
private val CHIP_NEXT_BORDER = 2.dp
private val CHIP_NEXT_LIP = Color(0xFFB9A3F7)
private val CHIP_DONE_FACE = Color(0xEBFFFFFF)
private val CHIP_LOCKED_FACE = Color(0xC7FFFFFF)

@Preview(name = "전체 여정 · 5단계", widthDp = 390, heightDp = 1400)
@Composable
private fun StageJourneyMapPreview() {
    PreviewScreen {
        val names = listOf("도시", "강변", "숲", "바다", "사막", "협곡", "설원", "설산", "하늘", "우주")
        StageJourneyMap(
            currentStage = 5,
            zones = names.mapIndexed { z, name -> JourneyZoneText(name, "스테이지 ${z * 3 + 1}~${z * 3 + 3}", "잠김") },
            startLabel = "출발",
            pickText = "오늘 추천",
            modifier = Modifier.fillMaxWidth(),
            label = { stage, _ -> Text("스테이지 $stage", style = LearnRunTheme.typography.micro) },
        )
    }
}

@Preview(name = "전체 여정 · 17단계 여정의 3단계", widthDp = 390, heightDp = 1400)
@Composable
private fun StageJourneyMapShortPreview() {
    PreviewScreen {
        val names = listOf("도시", "강변", "숲", "바다", "사막", "협곡")
        StageJourneyMap(
            currentStage = 3,
            stageCount = 17,
            zones = names.mapIndexed { z, name -> JourneyZoneText(name, "스테이지 ${z * 3 + 1}~${minOf(z * 3 + 3, 17)}", "잠김") },
            startLabel = "출발",
            pickText = "오늘 추천",
            modifier = Modifier.fillMaxWidth(),
            label = { stage, _ -> Text("스테이지 $stage", style = LearnRunTheme.typography.micro) },
        )
    }
}
