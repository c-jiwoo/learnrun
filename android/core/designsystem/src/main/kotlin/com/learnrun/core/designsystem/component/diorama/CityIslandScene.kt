package com.learnrun.core.designsystem.component.diorama

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.learnrun.core.designsystem.component.PreviewScreen
import com.learnrun.core.designsystem.component.keycap
import com.learnrun.core.designsystem.theme.LearnRunTheme
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.sin

/** 첫 실행 도시 섬 장면 종류. */
enum class CityIslandSceneKind {
    /** 첫 측정을 마친 도시 섬. 광장에 1단계 깃발 노드를 꽂고 반짝임을 뿌린다(AllDObMeasureResult). */
    MEASURED,

    /** 출발 단계 추천. 큰 도시 섬 광장에 현재 단계 노드를 두고 오른쪽 위로 다음 지형인 강변 섬을 흐리게 띄운다(AllDObRecommend). */
    START,

    /** 조금 쉽게 시작 확인. START와 같고 다음 섬을 더 흐리게 해 구름(안개) 뒤에 가린다(AllDObRecommendEasy). */
    START_FOGGED,
}

/**
 * 첫 실행에서 쓰는 떠 있는 도시 섬 장면. 원본 캔버스의 아이소메트릭 그리기(섬·건물·나무·구름)를 그대로 옮겼다.
 * 장면을 [modifier] 크기 안에 비율을 지켜 맞추고 가로 가운데·아래쪽에 붙인다. 높이를 정하지 않으면 너비에 맞춘 높이를 쓴다.
 * [contentDescription]이 null이면 장식으로 보고 접근성 트리에서 뺀다.
 * [fullSky]면 위쪽 빈 하늘을 자르지 않고 원본 캔버스 크기(MEASURED 390×300, START 390×474)를 그대로 그린다. 제목·키를 장면 위에 겹칠 때 쓴다.
 * [nodeLabel]이 있으면 노드 오른쪽 위에 어두운 말풍선으로 띄운다(예: 여기서 시작해요).
 */
@Composable
fun CityIslandScene(
    kind: CityIslandSceneKind,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
    fullSky: Boolean = false,
    nodeLabel: String? = null,
) {
    val scene = remember(kind) { buildScene(kind) }
    val viewport = if (fullSky) scene.canvas else scene.viewport
    BoxWithConstraints(
        modifier =
            modifier.clearAndSetSemantics {
                if (contentDescription != null) this.contentDescription = contentDescription
            },
    ) {
        // 장면 1단위 = 원본 1px = fit dp
        val fit =
            if (constraints.hasBoundedHeight) {
                min(maxWidth.value / viewport.width, maxHeight.value / viewport.height)
            } else {
                maxWidth.value / viewport.width
            }
        val boxHeight = if (constraints.hasBoundedHeight) maxHeight.value else viewport.height * fit
        val left = (maxWidth.value - viewport.width * fit) / 2 - viewport.left * fit
        val top = boxHeight - viewport.height * fit - viewport.top * fit
        Spacer(Modifier.fillMaxWidth().height(boxHeight.dp))
        Canvas(Modifier.matchParentSize().clipToBounds()) {
            val unit = fit.dp.toPx()
            val dx = left.dp.toPx()
            val dy = top.dp.toPx()
            withTransform({
                translate(dx, dy)
                scale(unit, unit, Offset.Zero)
            }) {
                clipRect(viewport.left, viewport.top, viewport.right, viewport.bottom) {
                    scene.shapes.forEach { shape ->
                        if (shape.fill.isSpecifiedColor()) drawPath(shape.path, shape.fill, alpha = shape.alpha)
                        if (shape.stroke.isSpecifiedColor()) {
                            drawPath(
                                shape.path,
                                shape.stroke,
                                alpha = shape.alpha,
                                style =
                                    Stroke(
                                        width = shape.strokeWidth,
                                        cap = StrokeCap.Round,
                                        join = StrokeJoin.Round,
                                        pathEffect = shape.dash?.let { PathEffect.dashPathEffect(it) },
                                    ),
                            )
                        }
                    }
                }
            }
        }
        // 원본은 NODE_BOX 상자 가운데에 노드를 두고 상자 왼쪽 위를 광장 중심에서 (-48, -82)에 놓는다.
        val nodeBox = NODE_BOX * fit
        Box(
            modifier =
                Modifier
                    .offset(
                        x = (left + scene.node.x * fit - nodeBox / 2).dp,
                        y = (top + scene.node.y * fit - nodeBox / 2).dp,
                    ).size(nodeBox.dp),
            contentAlignment = Alignment.Center,
        ) {
            StageNode(stage = FIRST_STAGE, state = scene.nodeState, scale = NODE_SCALE * fit)
        }
        if (nodeLabel != null) {
            NodeLabel(
                text = nodeLabel,
                modifier =
                    Modifier.offset(
                        x = (left + (scene.node.x + NODE_LABEL_DX) * fit).dp,
                        y = (top + (scene.node.y + NODE_LABEL_DY) * fit).dp,
                    ),
            )
        }
    }
}

/** 노드 옆 어두운 말풍선. 왼쪽 아래 모서리만 뾰족하게 해서 노드를 가리킨다. */
@Composable
private fun NodeLabel(
    text: String,
    modifier: Modifier,
) {
    val corner = CornerSize(percent = 50)
    val shape = RoundedCornerShape(corner, corner, corner, CornerSize(LearnRunTheme.spacing.xxs))
    Text(
        text = text,
        style = LearnRunTheme.typography.labelSmall,
        color = LearnRunTheme.colors.onAccent,
        maxLines = 1,
        modifier =
            modifier
                .keycap(shape, NodeLabelLip, LearnRunTheme.elevation.tag)
                .clip(shape)
                .background(LearnRunTheme.colors.inverseSurface)
                .padding(horizontal = LearnRunTheme.spacing.md, vertical = LearnRunTheme.spacing.xs),
    )
}

// 말풍선 왼쪽 위는 노드 중심에서 (30, -54)다(원본 tx = 광장 x + 30, ty = 광장 y - 88).
private const val NODE_LABEL_DX = 30f
private const val NODE_LABEL_DY = -54f
private val NodeLabelLip = Color.Black

private fun Color.isSpecifiedColor() = this != Color.Unspecified

// 원본 Node dc-import: box 96, scale 0.82, 1단계
private const val NODE_BOX = 96f
private const val NODE_SCALE = 0.82f
private const val FIRST_STAGE = 1

// 노드 중심은 광장 타원 중심보다 34 위다(상자 top = 광장 y - 82, 상자 높이 96).
private const val NODE_LIFT = 34f

private class SceneShape(
    val path: Path,
    val fill: Color = Color.Unspecified,
    val stroke: Color = Color.Unspecified,
    val strokeWidth: Float = 0f,
    val dash: FloatArray? = null,
    val alpha: Float = 1f,
)

private class Scene(
    val shapes: List<SceneShape>,
    val viewport: Rect,
    val canvas: Rect,
    val node: Offset,
    val nodeState: StageNodeState,
)

// 섬 색: 윗면 두 톤, 옆면(왼쪽 밝게·오른쪽 어둡게) 띠 세 겹, 밑동 바위, 넝쿨. 원본 PAL의 도시·강변 두 개만 옮겼다.
private class IslandPalette(
    val top: Color,
    val alt: Color,
    val lip: Pair<Color, Color>,
    val soil: Pair<Color, Color>,
    val rock: Pair<Color, Color>,
    val under: Pair<Color, Color>,
    val vine: Color,
)

private val cityPalette =
    IslandPalette(
        top = Color(0xFFCFE6C1),
        alt = Color(0xFFD8EBCC),
        lip = Color(0xFF93C27F) to Color(0xFF7BAE69),
        soil = Color(0xFFDDB892) to Color(0xFFC29A72),
        rock = Color(0xFFAE9E91) to Color(0xFF918276),
        under = Color(0xFF9A8A7D) to Color(0xFF7A6B60),
        vine = Color(0xFF7BAE69),
    )

private val riverPalette =
    IslandPalette(
        top = Color(0xFFBFE3AE),
        alt = Color(0xFFC9E8BA),
        lip = Color(0xFF8CC377) to Color(0xFF76AE62),
        soil = Color(0xFFD9B48F) to Color(0xFFBE966F),
        rock = Color(0xFFA8988C) to Color(0xFF8C7D72),
        under = Color(0xFF968578) to Color(0xFF77685E),
        vine = Color(0xFF6FA95C),
    )

private val white = Color.White
private val cloudShade = Color(0xFFE6EEF9)
private val padRing = Color(0xFF7C4DFF)
private val trunk = Color(0xFF8A6A4E)
private val treeShadow = Color(0x2E1E321E)
private val road = Color(0xFFDCE1EA)
private val water = Color(0xFF8CCBEE)
private val lavender = listOf(Color(0xFFE9ECFF), Color(0xFFC7CEF5), Color(0xFFA8B1E4))
private val whiteBlock = listOf(Color(0xFFFFFFFF), Color(0xFFE3E7F0), Color(0xFFC9CFDC))
private val blue = listOf(Color(0xFFDDEBFF), Color(0xFFB5CDF2), Color(0xFF94B0DE))
private val cityTree = listOf(Color(0xFF86C973), Color(0xFF6AAE5C), Color(0xFFB3E39E))
private val riverTree = listOf(Color(0xFF7CC46A), Color(0xFF5FA954), Color(0xFFA6DD8F))
private val rock = listOf(Color(0xFFB9AA9C), Color(0xFFA08F81), Color(0xFF85766A))
private val sparkleViolet = Color(0xFFC9B6FF)
private val sparkleGold = Color(0xFFFFE7A3)
private val windowFront = Color.White.copy(alpha = 0.8f)
private val windowSide = Color.White.copy(alpha = 0.5f)
private val islandEdge = Color.White.copy(alpha = 0.75f)
private val crack = Color.Black.copy(alpha = 0.12f)

// 아이소메트릭 좌표(x, y, 높이 z) → 장면 좌표
private fun interface Projection {
    fun at(
        x: Float,
        y: Float,
        z: Float,
    ): Offset
}

private fun project(
    ox: Float,
    oy: Float,
    a: Float,
) = Projection { x, y, z -> Offset(ox + (x - y) * a, oy + (x + y) * a * 0.5f - z * a * 0.9f) }

private fun Projection.at(
    x: Double,
    y: Double,
    z: Double = 0.0,
) = at(x.toFloat(), y.toFloat(), z.toFloat())

private fun poly(points: List<Offset>) =
    Path().apply {
        moveTo(points[0].x, points[0].y)
        for (i in 1 until points.size) lineTo(points[i].x, points[i].y)
        close()
    }

private fun polyline(points: List<Offset>) =
    Path().apply {
        moveTo(points[0].x, points[0].y)
        for (i in 1 until points.size) lineTo(points[i].x, points[i].y)
    }

private fun ellipse(
    center: Offset,
    rx: Float,
    ry: Float,
) = Path().apply { addOval(Rect(center.x - rx, center.y - ry, center.x + rx, center.y + ry)) }

private fun lerp(
    p: Offset,
    q: Offset,
    t: Float,
) = Offset(p.x + (q.x - p.x) * t, p.y + (q.y - p.y) * t)

private fun fill(
    path: Path,
    color: Color,
    alpha: Float = 1f,
) = SceneShape(path, fill = color, alpha = alpha)

private fun stroke(
    path: Path,
    color: Color,
    width: Float,
    dash: FloatArray? = null,
    alpha: Float = 1f,
) = SceneShape(path, stroke = color, strokeWidth = width, dash = dash, alpha = alpha)

private fun List<SceneShape>.faded(opacity: Float) =
    map { SceneShape(it.path, it.fill, it.stroke, it.strokeWidth, it.dash, it.alpha * opacity) }

// 떠 있는 섬: 밑동 바위 → 옆면 지층 → 윗면 바둑판 → 앞쪽 모서리 하이라이트
@Suppress("LongParameterList")
private fun island(
    p: Projection,
    size: Int,
    thickness: Float,
    depth: Float,
    palette: IslandPalette,
    vine: Boolean = true,
): List<SceneShape> {
    val out = mutableListOf<SceneShape>()
    val w = size.toFloat()
    val t = thickness
    if (depth > 0) {
        val l = p.at(0f, w, -t)
        val f = p.at(w, w, -t)
        val r = p.at(w, 0f, -t)
        val tip = Offset(f.x, f.y + depth)

        fun jag(
            from: Offset,
            to: Offset,
            dir: Float,
        ) = (1 until 6).map { i ->
            val u = i / 6f
            val b = lerp(from, to, u)
            val bow = sin(PI * u).toFloat() * depth * 0.3f
            val j = (if (i % 2 == 1) 1 else -1) * depth * 0.07f
            Offset(b.x + dir * bow * 0.55f, b.y + bow * 0.5f + j)
        }
        out += fill(poly(listOf(l, f, tip) + jag(l, tip, -1f).reversed()), palette.under.first)
        out += fill(poly(listOf(f, r) + jag(r, tip, 1f) + tip), palette.under.second)
        out +=
            stroke(
                polyline(listOf(lerp(f, tip, 0.25f), Offset(tip.x - depth * 0.12f, tip.y - depth * 0.35f), lerp(f, tip, 0.8f))),
                crack,
                1.5f,
            )
    }
    val bands = floatArrayOf(0f, min(0.22f, t * 0.3f), t * 0.58f, t)

    fun band(
        k: Int,
        u: Float,
        phase: Float,
    ) = if (k == 0 || k == bands.lastIndex) {
        -bands[k]
    } else {
        -(bands[k] + sin(u * 9 + phase + k * 2) * min(0.07f, t * 0.08f))
    }

    fun face(
        edge: (Float, Float) -> Offset,
        colors: List<Color>,
        phase: Float,
    ) {
        for (k in 0 until 3) {
            val top = (0..10).map { edge(it / 10f, band(k, it / 10f, phase)) }
            val bottom = (0..10).map { edge(it / 10f, band(k + 1, it / 10f, phase)) }
            out += fill(poly(top + bottom.reversed()), colors[k])
        }
    }
    face({ u, z -> p.at(u * w, w, z) }, listOf(palette.lip.first, palette.soil.first, palette.rock.first), 0f)
    face({ u, z -> p.at(w, w - u * w, z) }, listOf(palette.lip.second, palette.soil.second, palette.rock.second), 1.3f)
    if (vine) {
        listOf(0.18f, 0.42f, 0.7f).forEachIndexed { i, u ->
            val b = p.at(u * w, w, -t)
            val path =
                Path().apply {
                    moveTo(b.x, b.y - 2)
                    quadraticTo(b.x + 3, b.y - 2 + 6 + i * 3, b.x - 1, b.y - 2 + 12 + i * 5)
                }
            out += stroke(path, palette.vine, 2f)
        }
    }
    for (i in 0 until size) {
        for (j in 0 until size) {
            val x = i.toFloat()
            val y = j.toFloat()
            val tile = poly(listOf(p.at(x, y, 0f), p.at(x + 1, y, 0f), p.at(x + 1, y + 1, 0f), p.at(x, y + 1, 0f)))
            out += fill(tile, if ((i + j) % 2 == 1) palette.alt else palette.top)
        }
    }
    out += stroke(polyline(listOf(p.at(0f, w, 0f), p.at(w, w, 0f), p.at(w, 0f, 0f))), islandEdge, 1.6f)
    return out
}

// 상자(건물·받침대): 앞왼쪽 면, 앞오른쪽 면, 윗면
@Suppress("LongParameterList")
private fun box(
    p: Projection,
    x: Double,
    y: Double,
    w: Double,
    d: Double,
    h: Double,
    colors: List<Color>,
    z0: Double = 0.0,
) = listOf(
    fill(poly(listOf(p.at(x, y + d, z0 + h), p.at(x + w, y + d, z0 + h), p.at(x + w, y + d, z0), p.at(x, y + d, z0))), colors[1]),
    fill(poly(listOf(p.at(x + w, y, z0 + h), p.at(x + w, y + d, z0 + h), p.at(x + w, y + d, z0), p.at(x + w, y, z0))), colors[2]),
    fill(poly(listOf(p.at(x, y, z0 + h), p.at(x + w, y, z0 + h), p.at(x + w, y + d, z0 + h), p.at(x, y + d, z0 + h))), colors[0]),
)

@Suppress("LongParameterList")
private fun building(
    p: Projection,
    x: Double,
    y: Double,
    w: Double,
    d: Double,
    h: Double,
    colors: List<Color>,
): List<SceneShape> {
    val out = box(p, x, y, w, d, h, colors).toMutableList()
    var z = 0.35
    while (z < h - 0.3) {
        out +=
            fill(
                poly(
                    listOf(
                        p.at(x + w * 0.2, y + d, z + 0.2),
                        p.at(x + w * 0.8, y + d, z + 0.2),
                        p.at(x + w * 0.8, y + d, z),
                        p.at(x + w * 0.2, y + d, z),
                    ),
                ),
                windowFront,
            )
        out +=
            fill(
                poly(
                    listOf(
                        p.at(x + w, y + d * 0.2, z + 0.2),
                        p.at(x + w, y + d * 0.8, z + 0.2),
                        p.at(x + w, y + d * 0.8, z),
                        p.at(
                            x + w,
                            y + d * 0.2,
                            z,
                        ),
                    ),
                ),
                windowSide,
            )
        z += 0.5
    }
    return out
}

// 둥근 나무: 그림자 → 줄기 → 수관(밝은 면·그늘·하이라이트)
@Suppress("LongParameterList")
private fun tree(
    p: Projection,
    a: Float,
    x: Double,
    y: Double,
    s: Float,
    colors: List<Color>,
): List<SceneShape> {
    val b = p.at(x, y)
    val t = p.at(x, y, 0.5 * s)
    return listOf(
        fill(ellipse(b, a * 0.34f * s, a * 0.16f * s), treeShadow),
        fill(
            poly(
                listOf(
                    Offset(b.x - a * 0.06f, b.y),
                    Offset(b.x + a * 0.06f, b.y),
                    Offset(t.x + a * 0.06f, t.y),
                    Offset(t.x - a * 0.06f, t.y),
                ),
            ),
            trunk,
        ),
        fill(ellipse(Offset(t.x, t.y - a * 0.22f * s), a * 0.36f * s, a * 0.34f * s), colors[0]),
        fill(ellipse(Offset(t.x + a * 0.11f * s, t.y - a * 0.14f * s), a * 0.22f * s, a * 0.2f * s), colors[1]),
        fill(ellipse(Offset(t.x - a * 0.11f * s, t.y - a * 0.36f * s), a * 0.12f * s, a * 0.11f * s), colors[2]),
    )
}

private fun puff(
    cx: Float,
    cy: Float,
    s: Float,
    shade: Color = cloudShade,
): List<SceneShape> =
    listOf(
        fill(ellipse(Offset(cx - 9 * s, cy), 9 * s, 7 * s), shade),
        fill(ellipse(Offset(cx + 9 * s, cy), 10 * s, 7 * s), shade),
        fill(ellipse(Offset(cx, cy - 6 * s), 12 * s, 10 * s), white),
        fill(ellipse(Offset(cx - 10 * s, cy - 1 * s), 8 * s, 6 * s), white),
    )

// 반짝임(네 갈래 별)
private fun sparkle(
    cx: Float,
    cy: Float,
    r: Float,
    color: Color,
): SceneShape {
    val path =
        Path().apply {
            moveTo(cx, cy - r)
            quadraticTo(cx, cy, cx + r, cy)
            quadraticTo(cx, cy, cx, cy + r)
            quadraticTo(cx, cy, cx - r, cy)
            quadraticTo(cx, cy, cx, cy - r)
            close()
        }
    return fill(path, color)
}

private fun cube(
    cx: Float,
    cy: Float,
    a: Float,
) = box(project(cx, cy, a), 0.0, 0.0, 1.0, 1.0, 1.0, rock)

// 광장: 흰 타원과 보라 테두리
private fun plaza(
    center: Offset,
    a: Float,
    alpha: Float,
): List<SceneShape> {
    val path = ellipse(center, a * 1.05f, a * 0.52f)
    return listOf(fill(path, white, alpha), stroke(path, padRing, 2f, alpha = 0.35f))
}

// 작은 강변 섬 위 표식: 물길과 나무 두 그루(원본 landmark z=1)
private fun riverLandmark(
    p: Projection,
    a: Float,
): List<SceneShape> {
    val m = 1.0
    return listOf(fill(poly(listOf(p.at(2.0, m - 0.55), p.at(2.0, m - 0.05), p.at(0.0, m + 0.75), p.at(0.0, m + 0.25))), water)) +
        tree(p, a, m - 0.5, m - 0.6, 1f, riverTree) +
        tree(p, a, m + 0.5, m + 0.7, 0.9f, riverTree)
}

private fun buildScene(kind: CityIslandSceneKind): Scene =
    when (kind) {
        CityIslandSceneKind.MEASURED -> measuredScene()
        CityIslandSceneKind.START -> startScene(fogged = false)
        CityIslandSceneKind.START_FOGGED -> startScene(fogged = true)
    }

private fun measuredScene(): Scene {
    val shapes = mutableListOf<SceneShape>()
    shapes += puff(58f, 122f, 1.1f)
    shapes += puff(344f, 236f, 0.9f)
    val a = 18f
    val p = project(195f, 112f, a)
    shapes += island(p, 5, 1.2f, 44f, cityPalette)
    val pad = p.at(2.6, 2.9)
    shapes += plaza(pad, a, 0.85f)
    // 건물·나무는 깊이(x+y) 순서로 그린다
    shapes +=
        listOf(
            0.8 to building(p, 0.2, 0.2, 0.9, 0.9, 2.1, lavender),
            2.1 to building(p, 1.5, 0.2, 0.8, 0.8, 1.4, whiteBlock),
            2.4 to building(p, 0.2, 1.5, 0.8, 0.8, 1.2, blue),
            3.7 to building(p, 3.6, 0.3, 0.9, 0.9, 1.8, blue),
            5.0 to tree(p, a, 0.6, 4.4, 0.95f, cityTree),
            8.0 to tree(p, a, 4.4, 3.6, 1.05f, cityTree),
            9.0 to tree(p, a, 4.5, 4.5, 0.85f, cityTree),
        ).sortedBy { it.first }.flatMap { it.second }
    shapes +=
        listOf(
            sparkle(132f, 128f, 9f, white),
            sparkle(262f, 112f, 11f, white),
            sparkle(286f, 168f, 7f, sparkleViolet),
            sparkle(110f, 182f, 6f, sparkleViolet),
            sparkle(240f, 92f, 5f, sparkleGold),
        )
    shapes += cube(96f, 250f, 4.4f)
    shapes += cube(296f, 258f, 3.6f)
    // 원본 SVG는 390×300이다. 위쪽 빈 하늘은 잘라 낸다.
    return Scene(shapes, Rect(0f, 72f, 390f, 300f), Rect(0f, 0f, 390f, 300f), Offset(pad.x, pad.y - NODE_LIFT), StageNodeState.FLAG)
}

private val skyRoadDots = floatArrayOf(0.1f, 9f)
private val pathDots = floatArrayOf(0.1f, 10f)
private val laneDash = floatArrayOf(5f, 6f)
private const val NEXT_ISLAND_OPACITY = 0.72f
private const val FOGGED_ISLAND_OPACITY = 0.45f
private const val FOG_FRONT_OPACITY = 0.9f
private const val FOG_BACK_OPACITY = 0.85f
private val fogShade = Color(0xFFEEF2F9)

private fun startScene(fogged: Boolean): Scene {
    val shapes = mutableListOf<SceneShape>()
    shapes += puff(56f, 236f, 1.5f)
    shapes += puff(352f, 418f, 1.1f)
    val next = project(318f, 140f, 12f)
    val nextOpacity = if (fogged) FOGGED_ISLAND_OPACITY else NEXT_ISLAND_OPACITY
    shapes += (island(next, 2, 0.8f, 14f, riverPalette, vine = false) + riverLandmark(next, 12f)).faded(nextOpacity)
    if (fogged) {
        // 안개: 다음 섬을 구름 두 덩이로 가린다
        shapes += puff(300f, 150f, 1.6f, fogShade).faded(FOG_FRONT_OPACITY)
        shapes += puff(340f, 172f, 1.3f, fogShade).faded(FOG_BACK_OPACITY)
    }
    val a = 23f
    val p = project(195f, 222f, a)
    shapes += island(p, 6, 1.4f, 62f, cityPalette)
    // 다음 섬으로 이어지는 하늘길
    val edge = p.at(6.0, 0.6)
    val skyRoad =
        Path().apply {
            moveTo(edge.x, edge.y)
            cubicTo(352f, 280f, 358f, 222f, 330f, 194f)
        }
    shapes += stroke(skyRoad, white, 4f, skyRoadDots)
    // 차도와 광장
    shapes += fill(poly(listOf(p.at(0.0, 2.5), p.at(6.0, 2.5), p.at(6.0, 3.05), p.at(0.0, 3.05))), road)
    shapes += stroke(polyline(listOf(p.at(0.2, 2.78), p.at(5.8, 2.78))), white, 1.6f, laneDash)
    val pad = p.at(3.6, 4.0)
    shapes += plaza(pad, a, 0.8f)
    shapes += stroke(polyline(listOf(p.at(3.6, 4.0), p.at(4.7, 3.5), p.at(5.5, 2.3), p.at(6.0, 0.6))), white, 5f, pathDots)
    shapes +=
        listOf(
            2.0 to building(p, 1.0, 0.6, 1.1, 0.9, 1.7, whiteBlock),
            2.9 to building(p, 2.5, 0.4, 1.0, 1.0, 2.6, lavender),
            2.9 to building(p, 3.9, 0.5, 0.9, 0.9, 2.0, blue),
            2.6 to building(p, 0.5, 1.8, 0.9, 0.7, 1.0, whiteBlock),
            3.4 to building(p, 2.3, 1.7, 0.8, 0.6, 0.8, blue),
            3.9 to building(p, 4.6, 1.5, 0.7, 0.8, 1.2, lavender),
            4.7 to tree(p, a, 0.8, 3.9, 1f, cityTree),
            6.2 to tree(p, a, 1.4, 4.8, 1.1f, cityTree),
            5.9 to tree(p, a, 0.5, 5.4, 0.9f, cityTree),
            8.0 to tree(p, a, 2.6, 5.4, 1f, cityTree),
            9.8 to tree(p, a, 5.4, 4.4, 1.05f, cityTree),
            10.4 to tree(p, a, 5.0, 5.4, 0.9f, cityTree),
        ).sortedBy { it.first }.flatMap { it.second }
    // 떠다니는 돌조각
    shapes += cube(78f, 388f, 5f)
    shapes += cube(306f, 410f, 4f)
    shapes += cube(122f, 436f, 3.4f)
    // 원본 SVG는 390×474이고 제목이 왼쪽 위 하늘에 겹친다. 여기서는 제목을 장면 위에 따로 두므로 빈 하늘을 잘라 낸다.
    return Scene(shapes, Rect(0f, 126f, 390f, 466f), Rect(0f, 0f, 390f, 474f), Offset(pad.x, pad.y - NODE_LIFT), StageNodeState.CURRENT)
}

@Preview(name = "실력 측정 결과", widthDp = 390)
@Composable
private fun CityIslandSceneMeasuredPreview() {
    PreviewScreen { CityIslandScene(CityIslandSceneKind.MEASURED, Modifier.fillMaxWidth()) }
}

@Preview(name = "출발 단계 추천", widthDp = 390)
@Composable
private fun CityIslandSceneStartPreview() {
    PreviewScreen { CityIslandScene(CityIslandSceneKind.START, Modifier.fillMaxWidth()) }
}

@Preview(name = "출발 단계 추천 · 낮은 높이", widthDp = 320)
@Composable
private fun CityIslandSceneShortPreview() {
    PreviewScreen { CityIslandScene(CityIslandSceneKind.START, Modifier.fillMaxWidth().height(180.dp)) }
}
