package com.learnrun.core.designsystem.component.diorama

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.learnrun.core.designsystem.component.PreviewScreen
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** 섬을 얼마나 자세히 그릴지. 원본의 lod 0(가까운 섬)·1(지도)·2(작은 타일)와 같다. */
enum class IslandDetail {
    FULL,
    MAP,
    MINI,
}

/**
 * 단계 하나에 하나씩 있는 떠 있는 섬. 단계 번호를 시드로 섬 크기·밑동·소품 배치를 정해서
 * 같은 단계는 늘 같은 섬이고, 같은 지형이라도 단계가 다르면 다른 섬이 된다.
 * 지형은 3단계마다 바뀌고 30단계를 넘으면 마지막 지형(우주)을 쓴다.
 * [pad]는 노드를 올릴 받침대 색이다. null이면 받침대를 그리지 않는다. 섬은 [modifier] 크기 안에 맞춰 그린다.
 */
@Composable
fun Island(
    stage: Int,
    modifier: Modifier = Modifier,
    pad: StageNodeState? = null,
    detail: IslandDetail = IslandDetail.FULL,
    contentDescription: String? = null,
) {
    val drawing =
        remember(stage, pad, detail) {
            val model = islandModel(stage)
            val unit = PREVIEW_UNIT[detail.ordinal]
            drawIsland(model, islandProjection(model, 0.0, 0.0, unit), unit, IslandStyle(pad, detail))
        }
    val bounds = remember(drawing) { drawing.bounds() }
    val draw: DrawScope.() -> Unit = {
        val scale = min(size.width / bounds.width, size.height / bounds.height)
        val left = (size.width - bounds.width * scale) / 2 - bounds.left * scale
        val top = (size.height - bounds.height * scale) / 2 - bounds.top * scale
        withTransform({
            translate(left, top)
            scale(scale, scale, pivot = Offset.Zero)
        }) { drawIslandShapes(drawing.shapes) }
    }
    if (contentDescription != null) {
        Canvas(modifier, contentDescription = contentDescription, onDraw = draw)
    } else {
        Canvas(modifier, onDraw = draw)
    }
}

// 혼자 그리는 섬의 단위 길이. 원본 화면에서 쓰던 크기(가까운 섬 20 · 지도 10 · 타일 5)라 선 두께 비율이 같다.
private val PREVIEW_UNIT = doubleArrayOf(20.0, 10.0, 5.0)

// ---- 그림 결과 ----

/** 원본 SVG path 하나. [measured]는 원본이 화면 범위를 잴 때 쓰는 도형(호·상대 좌표가 없는 path)이다. */
internal class IslandShape(
    val path: Path,
    val fill: Color?,
    val stroke: Color?,
    strokeWidth: Float,
    val alpha: Float,
    dash: FloatArray?,
    val measured: Boolean,
) {
    val strokeStyle: Stroke? =
        stroke?.let {
            Stroke(
                width = strokeWidth,
                cap = StrokeCap.Round,
                join = StrokeJoin.Round,
                pathEffect = dash?.let { PathEffect.dashPathEffect(it) },
            )
        }
    private val width = strokeWidth
    private val dashArray = dash

    fun faded(factor: Float) = IslandShape(path, fill, stroke, width, alpha * factor, dashArray, measured)

    /** 같은 모양을 ([dx], [dy])만큼 옮긴 사본. 섬을 다시 생성하지 않고 자리만 바꿀 때 쓴다. */
    fun moved(
        dx: Float,
        dy: Float,
    ) = IslandShape(Path().apply { addPath(path, Offset(dx, dy)) }, fill, stroke, width, alpha, dashArray, measured)
}

/** 섬 하나를 그린 결과와, 노드·이름표·하늘길을 붙일 기준점(화면 좌표). */
internal class IslandDrawing(
    val shapes: List<IslandShape>,
    val center: GenPt,
    val top: GenPt,
    val padFront: GenPt,
    val entry: GenPt?,
    val exit: GenPt?,
) {
    /** 그림 전체와 기준점을 ([dx], [dy])만큼 옮긴 사본. */
    fun moved(
        dx: Double,
        dy: Double,
    ): IslandDrawing {
        fun GenPt.shift() = GenPt(x + dx, y + dy)
        return IslandDrawing(
            shapes.map { it.moved(dx.toFloat(), dy.toFloat()) },
            center.shift(),
            top.shift(),
            padFront.shift(),
            entry?.shift(),
            exit?.shift(),
        )
    }

    fun bounds(): Rect {
        var rect: Rect? = null
        shapes.forEach { shape ->
            val half = (shape.strokeStyle?.width ?: 0f) / 2
            val b = shape.path.getBounds().inflate(half)
            rect = rect?.let { Rect(min(it.left, b.left), min(it.top, b.top), max(it.right, b.right), max(it.bottom, b.bottom)) } ?: b
        }
        return rect ?: Rect(0f, 0f, 1f, 1f)
    }
}

/** 받침대 상태, 자세히 그리기, 섬 위 길(들어오는 방향·나가는 방향, 지나온 길인지)과 흐리기. */
internal class IslandStyle(
    val pad: StageNodeState?,
    val detail: IslandDetail = IslandDetail.FULL,
    val inAngle: Double? = null,
    val outAngle: Double? = null,
    val inWalked: Boolean = false,
    val outWalked: Boolean = false,
    val fade: Float = 1f,
)

internal fun DrawScope.drawIslandShapes(shapes: List<IslandShape>) {
    shapes.forEach { shape ->
        shape.fill?.let { drawPath(shape.path, it, alpha = shape.alpha) }
        val stroke = shape.stroke
        val style = shape.strokeStyle
        if (stroke != null && style != null) drawPath(shape.path, stroke, alpha = shape.alpha, style = style)
    }
}

// ---- 좌표 도구 ----

internal data class GenPt(
    val x: Double,
    val y: Double,
)

/** 아이소메트릭 투영. 땅 좌표 (x, y, 높이 z)를 화면 좌표로 바꾼다. 원본 `pj`. */
internal class IslandProjection(
    private val ox: Double,
    private val oy: Double,
    private val a: Double,
) {
    operator fun invoke(
        x: Double,
        y: Double,
        z: Double = 0.0,
    ) = GenPt(ox + (x - y) * a, oy + (x + y) * a * 0.5 - z * a * 0.9)

    operator fun invoke(
        p: GenPt,
        z: Double = 0.0,
    ) = invoke(p.x, p.y, z)
}

/** 섬 가운데가 화면 ([sx], [sy])에 오는 투영. 원본 `isleP`. */
internal fun islandProjection(
    model: IslandModel,
    sx: Double,
    sy: Double,
    a: Double,
) = IslandProjection(sx - (model.c.x - model.c.y) * a, sy - (model.c.x + model.c.y) * a * 0.5, a)

/** 화면 방향(sx, sy)을 땅 방향 각도로 바꾼다. 원본 `gAng`. */
internal fun groundAngle(
    sx: Double,
    sy: Double,
) = atan2((2 * sy - sx) / 2, (sx + 2 * sy) / 2)

internal const val TAU = PI * 2

internal fun lerpPt(
    p: GenPt,
    q: GenPt,
    t: Double,
) = GenPt(p.x + (q.x - p.x) * t, p.y + (q.y - p.y) * t)

private fun dPt(
    p: GenPt,
    q: GenPt,
) = hypot(p.x - q.x, p.y - q.y)

private fun dSeg(
    p: GenPt,
    a: GenPt,
    b: GenPt,
): Double {
    val vx = b.x - a.x
    val vy = b.y - a.y
    val l = (vx * vx + vy * vy).takeIf { it != 0.0 } ?: 1e-9
    val t = (((p.x - a.x) * vx + (p.y - a.y) * vy) / l).coerceIn(0.0, 1.0)
    return hypot(a.x + vx * t - p.x, a.y + vy * t - p.y)
}

private fun dLine(
    p: GenPt,
    pts: List<GenPt>,
): Double {
    var m = 1e9
    for (i in 0 until pts.size - 1) m = min(m, dSeg(p, pts[i], pts[i + 1]))
    return m
}

private fun qbez(
    a: GenPt,
    c: GenPt,
    b: GenPt,
    m: Int,
) = List(m + 1) { j ->
    val t = j.toDouble() / m
    val u = 1 - t
    GenPt(u * u * a.x + 2 * u * t * c.x + t * t * b.x, u * u * a.y + 2 * u * t * c.y + t * t * b.y)
}

private fun unit(
    x: Double,
    y: Double,
): GenPt {
    val l = hypot(x, y).takeIf { it != 0.0 } ?: 1.0
    return GenPt(x / l, y / l)
}

private class GenHit(
    val pt: GenPt,
    val dir: GenPt,
)

/** 두 선분이 만나는 점. 원본 `cross`. */
private fun cross(
    p: GenPt,
    p2: GenPt,
    q: GenPt,
    q2: GenPt,
): GenHit? {
    val rx = p2.x - p.x
    val ry = p2.y - p.y
    val sx = q2.x - q.x
    val sy = q2.y - q.y
    val d = rx * sy - ry * sx
    if (abs(d) < 1e-9) return null
    val t = ((q.x - p.x) * sy - (q.y - p.y) * sx) / d
    val u = ((q.x - p.x) * ry - (q.y - p.y) * rx) / d
    return if (t in 0.0..1.0 && u in 0.0..1.0) GenHit(GenPt(p.x + rx * t, p.y + ry * t), unit(rx, ry)) else null
}

// ---- 난수 ----

/** 원본 `rngOf`(mulberry32). 32비트 정수 연산을 그대로 따른다. */
internal class GenRng(
    seed: Int,
) {
    private var s = seed

    fun next(): Double {
        s += 0x6D2B79F5
        var t = (s xor (s ushr 15)) * (1 or s)
        t = (t + ((t xor (t ushr 7)) * (61 or t))) xor t
        return ((t xor (t ushr 14)).toLong() and 0xFFFFFFFFL).toDouble() / 4294967296.0
    }

    fun rg(
        lo: Double,
        hi: Double,
    ) = lo + (hi - lo) * next()

    fun int(
        lo: Int,
        hi: Int,
    ) = lo + floor((hi - lo + 1) * next()).toInt()

    fun ch(p: Double) = next() < p
}

internal fun seedOf(n: Int): Int = ((n + 17) * 0x9E3779B1L.toInt()) xor ((n * 31 + 7) * 0x85EBCA6BL.toInt())

// ---- 색 ----

private fun hex(value: Long) = Color(value)

private fun rgba(
    r: Int,
    g: Int,
    b: Int,
    a: Float,
) = Color(r, g, b, (a * 255 + 0.5f).toInt())

private val white = hex(0xFFFFFFFF)

/** 지형별 섬 색: 윗면 두 톤, 옆면 띠(왼쪽 밝게·오른쪽 어둡게), 밑동 바위, 넝쿨. 원본 `PAL`(바다 윗면은 `ISLE_PAL`). */
internal class GenPalette(
    val top: Color,
    val alt: Color,
    val lip: List<Color>,
    val soil: List<Color>,
    val rock: List<Color>,
    val under: List<Color>,
    val vine: Color?,
)

private fun palette(
    top: Long,
    alt: Long,
    lip: Pair<Long, Long>,
    soil: Pair<Long, Long>,
    rock: Pair<Long, Long>,
    under: Pair<Long, Long>,
    vine: Long? = null,
) = GenPalette(
    hex(top),
    hex(alt),
    listOf(hex(lip.first), hex(lip.second)),
    listOf(hex(soil.first), hex(soil.second)),
    listOf(hex(rock.first), hex(rock.second)),
    listOf(hex(under.first), hex(under.second)),
    vine?.let(::hex),
)

internal val ISLAND_PALETTES =
    listOf(
        palette(
            0xFFCFE6C1,
            0xFFD8EBCC,
            0xFF93C27F to 0xFF7BAE69,
            0xFFDDB892 to 0xFFC29A72,
            0xFFAE9E91 to 0xFF918276,
            0xFF9A8A7D to 0xFF7A6B60,
            0xFF7BAE69,
        ),
        palette(
            0xFFBFE3AE,
            0xFFC9E8BA,
            0xFF8CC377 to 0xFF76AE62,
            0xFFD9B48F to 0xFFBE966F,
            0xFFA8988C to 0xFF8C7D72,
            0xFF968578 to 0xFF77685E,
            0xFF6FA95C,
        ),
        palette(
            0xFFA9D899,
            0xFFB4DDA5,
            0xFF74B262 to 0xFF5F9D4F,
            0xFFC9A07A to 0xFFAD845F,
            0xFF97887D to 0xFF7B6D63,
            0xFF87786D to 0xFF695C53,
            0xFF4F8F43,
        ),
        palette(
            0xFFF2E2BA,
            0xFFF7EBCB,
            0xFFE8CF97 to 0xFFD7BC82,
            0xFFEED7A8 to 0xFFD6BC8A,
            0xFFB3A18D to 0xFF968572,
            0xFF9F8E7B to 0xFF807062,
        ),
        palette(
            0xFFF6E3B9,
            0xFFF9EAC8,
            0xFFEACB91 to 0xFFD7B57A,
            0xFFE4BA84 to 0xFFCA9E69,
            0xFFCB9165 to 0xFFAD7850,
            0xFFB98057 to 0xFF966545,
        ),
        palette(
            0xFFF1D4BA,
            0xFFF4DCC6,
            0xFFE3AA86 to 0xFFCF9171,
            0xFFD98860 to 0xFFBE6F4B,
            0xFFB66141 to 0xFF974D33,
            0xFFA3563A to 0xFF80432D,
        ),
        palette(
            0xFFF1F6FC,
            0xFFF8FAFE,
            0xFFDCE8F5 to 0xFFC8D9EC,
            0xFFC4D6EB to 0xFFAAC0DB,
            0xFF9BA9BF to 0xFF808EA6,
            0xFF8C9AB1 to 0xFF6F7D95,
        ),
        palette(
            0xFFE4ECF7,
            0xFFECF2FA,
            0xFFCCDAEE to 0xFFB6C9E4,
            0xFFB5C8E2 to 0xFF9AB0D0,
            0xFF8E9CB6 to 0xFF74829C,
            0xFF7F8DA7 to 0xFF64728C,
        ),
        palette(
            0xFFFFFFFF,
            0xFFF3F8FF,
            0xFFE8F1FC to 0xFFD5E4F7,
            0xFFEDF4FD to 0xFFDAE7F8,
            0xFFD2E1F5 to 0xFFBDD1EE,
            0xFFE3EDFA to 0xFFC9DAF2,
        ),
        palette(
            0xFF3A3F8F,
            0xFF42489C,
            0xFF8A63FF to 0xFF7048F0,
            0xFF2D3176 to 0xFF242862,
            0xFF1E2155 to 0xFF171944,
            0xFF171A47 to 0xFF101233,
        ),
    )

internal const val ZONE_LAST = 9

private fun colors(vararg values: Long) = values.map(::hex)

private val GREENS =
    listOf(
        colors(0xFF7CC46A, 0xFF5FA954, 0xFFA6DD8F),
        colors(0xFF86C973, 0xFF6AAE5C, 0xFFB3E39E),
        colors(0xFF6DBB63, 0xFF54A14E, 0xFF9BD487),
        colors(0xFF94CF6E, 0xFF76B457, 0xFFBFE69C),
    )
private val JUNGLE =
    listOf(
        colors(0xFF4FA35A, 0xFF3C8A47, 0xFF7CC77E),
        colors(0xFF3E9450, 0xFF2E7A3E, 0xFF69B86C),
        colors(0xFF58A84E, 0xFF428E3C, 0xFF86C774),
    )
private val PINES = listOf(colors(0xFF3E9450, 0xFF2C7A3D), colors(0xFF4A9E58, 0xFF347F43), colors(0xFF357F48, 0xFF256536))
private val SNOW_PINES = listOf(colors(0xFFE8F0FA, 0xFFBFD0E6), colors(0xFFF2F6FC, 0xFFC9D7EA), colors(0xFFDDE8F6, 0xFFB3C6E0))
private val BUILDINGS =
    listOf(
        colors(0xFFE9ECFF, 0xFFC7CEF5, 0xFFA8B1E4),
        colors(0xFFFFFFFF, 0xFFE3E7F0, 0xFFC9CFDC),
        colors(0xFFFFF3E4, 0xFFF2DCC0, 0xFFD9BE9C),
        colors(0xFFE4F4FF, 0xFFBFDDF2, 0xFF9FC3DE),
        colors(0xFFFFE9EC, 0xFFF5C9D0, 0xFFDCA6B0),
    )
private val ROCKS =
    listOf(
        colors(0xFFB9AA9C, 0xFFA08F81),
        colors(0xFFB9AA9C, 0xFFA08F81),
        colors(0xFFA99C8F, 0xFF8E8073),
        colors(0xFFC9BBA8, 0xFFAE9E8A),
        colors(0xFFD9A577, 0xFFBC8458),
        colors(0xFFC97A55, 0xFFA65E3E),
        colors(0xFFA9B4C6, 0xFF8E9AB0),
        colors(0xFFA3AFC4, 0xFF8692AC),
        colors(0xFFE3EDFA, 0xFFC9DAF2),
        colors(0xFF5A5FA8, 0xFF3F4488),
    )
private val CRYSTALS = listOf(colors(0xFFC6B3FF, 0xFF8A63FF), colors(0xFFBDF3FF, 0xFF5FC9E8), colors(0xFFFFC6EC, 0xFFE070C0))
private val PEAKS = listOf(colors(0xFFA9BCDA, 0xFF8197BF), colors(0xFFB5C6E0, 0xFF8DA2C6), colors(0xFF9FB3D6, 0xFF7690BC))
private val STREAM_WATER = colors(0xFF8CCBEE, 0xFFA9DDF7)
private val STREAM_DRY = colors(0xFFE8C6A6, 0xFFD7A985)
private val DEBRIS = colors(0xFFB9AA9C, 0xFFA08F81, 0xFF85766A)
private val CLOUD_PUFF = colors(0xFFFFFFFF, 0xFFE3ECF9)

private fun padColors(state: StageNodeState) =
    when (state) {
        StageNodeState.DONE, StageNodeState.FLAG -> colors(0xFFFFFFFF, 0xFFE3E8FA, 0xFFC3CCF2)
        StageNodeState.CURRENT -> colors(0xFFB4C0FF, 0xFF6D83FF, 0xFF4A5BD8)
        StageNodeState.NEXT -> colors(0xFFF6F1FF, 0xFFDCCFFF, 0xFFB9A3F7)
        StageNodeState.LOCKED -> colors(0xFFF1F3F7, 0xFFD9DEE7, 0xFFBCC3D0)
    }

private fun <T> pick(
    list: List<T>,
    v: Double,
) = list[min(list.size - 1, floor(v * list.size).toInt())]

// ---- 모델 ----

internal enum class GenPropKind {
    TREE,
    PINE,
    SNOW_PINE,
    JUNGLE_TREE,
    BUSH,
    FERN,
    SHRUB,
    SKY_BUSH,
    ROCK,
    SNOW_ROCK,
    REEDS,
    LOG,
    MUSHROOM,
    BUILDING,
    PALM,
    LIGHTHOUSE,
    CACTUS,
    DUNE,
    PYRAMID,
    MESA,
    SPIRE,
    SNOWMAN,
    PEAK,
    CLOUD,
    BALLOON,
    RAINBOW,
    CRYSTAL,
    FLAG,
}

/** 원본 `put`의 extra. 소품 크기와 상자·봉우리 치수다. */
internal class GenPropExtra(
    val s: Double = 1.0,
    val w: Double = 0.0,
    val d: Double = 0.0,
    val h: Double = 0.0,
    val hw: Double = 0.0,
    val hd: Double = 0.0,
    val flag: Boolean = false,
)

internal class GenProp(
    val kind: GenPropKind,
    val x: Double,
    val y: Double,
    val r: Double,
    val extra: GenPropExtra,
    val v: DoubleArray,
) {
    val s get() = extra.s
}

internal enum class GenFlatKind { ROAD, PARK, FLOWERS, SHELLS, CRACK, CRATER, DRIFT }

internal class GenFlat(
    val kind: GenFlatKind,
    val p: GenPt,
    val r: Double,
    val ph: Double,
    val angle: Double = 0.0,
    val end: GenPt? = null,
)

internal sealed interface GenWater

internal class GenStream(
    val pts: List<GenPt>,
    val w: Double,
    val dry: Boolean,
    val fall: Boolean,
) : GenWater

internal enum class GenPondType { POND, LAGOON, ICE }

internal class GenPond(
    val type: GenPondType,
    val p: GenPt,
    val r: Double,
    val ph: Double,
    val wob: Double,
    val sq: Double,
) : GenWater

internal class GenDebris(
    val u: Double,
    val v: Double,
    val s: Double,
)

internal class GenVine(
    val t: Double,
    val l: Double,
)

internal class GenBird(
    val u: Double,
    val v: Double,
    val s: Double,
)

private class GenObstacle(
    val p: GenPt?,
    val pts: List<GenPt>?,
    val r: Double,
)

/** 원본 `isle(n)`의 결과. 윗면은 크기 [w]인 아이소 정사각형이다. */
internal class IslandModel(
    val zone: Int,
    val w: Double,
    val c: GenPt,
    private val radius: Double,
    val t: Double,
    val du: Double,
    val tip: GenPt,
    val bp: DoubleArray,
    val bend: DoubleArray,
    val pad: GenPt,
    val palette: GenPalette,
) {
    val padH = 0.55
    val debris = mutableListOf<GenDebris>()
    val vines = mutableListOf<GenVine>()
    val water = mutableListOf<GenWater>()
    val flats = mutableListOf<GenFlat>()
    val props = mutableListOf<GenProp>()
    val birds = mutableListOf<GenBird>()

    // 원본은 둘레 물결 진폭을 0으로 두어 지수 40의 둥근 정사각형만 남는다.
    fun rad(t: Double): Double {
        val cs = abs(cos(t))
        val sn = abs(sin(t))
        return radius * (cs.pow(SQUARE_EXPONENT) + sn.pow(SQUARE_EXPONENT)).pow(-1 / SQUARE_EXPONENT)
    }

    fun pt(
        t: Double,
        f: Double,
    ): GenPt {
        val r = rad(t) * f
        return GenPt(c.x + cos(t) * r, c.y + sin(t) * r)
    }

    fun edgeDist(p: GenPt): Double {
        val dx = p.x - c.x
        val dy = p.y - c.y
        val t = atan2(dy, dx)
        return (1 - hypot(dx, dy) / rad(t)) * rad(t)
    }

    /** 바깥 둘레가 보는 쪽(앞)을 향하는지. */
    fun visAt(t: Double): Boolean {
        val p1 = pt(t - 0.01, 1.0)
        val p2 = pt(t + 0.01, 1.0)
        return (p2.y - p1.y) - (p2.x - p1.x) > 0
    }

    private companion object {
        const val SQUARE_EXPONENT = 40.0
    }
}

/**
 * 원본 `isle(n)`을 그대로 옮겼다. 난수를 뽑는 순서가 같아야 같은 섬이 나오므로 쓰지 않는 값(가시·지형 얼룩 등)도 뽑기만 한다.
 */
internal fun islandModel(stage: Int): IslandModel {
    val n = max(1, stage)
    val rng = GenRng(seedOf(n))
    val z = min(ZONE_LAST, (n - 1) / 3)
    val k = (n - 1) % 3
    val w = rng.rg(6.0, 7.4)
    val c = GenPt(w / 2, w / 2)
    // 예전 둥근 윤곽용 난수와 둘레 물결 네 개. 소품 배치 순서를 지키려고 뽑기만 한다.
    rng.next()
    rng.next()
    repeat(4) {
        rng.next()
        rng.next()
    }
    val t = 1.15 + 0.5 * (rng.rg(1.0, 1.6) - 1.0)
    val du = rng.rg(1.7, 2.9)
    val tip = GenPt(c.x + rng.rg(-0.7, 0.7), c.y + rng.rg(-0.7, 0.7))
    val bp = doubleArrayOf(rng.rg(0.0, TAU), rng.rg(0.0, TAU))
    rng.rg(0.18, 0.28)
    rng.rg(0.45, 0.62)
    val bend = doubleArrayOf(rng.rg(-0.6, 0.6), rng.rg(-0.6, 0.6))
    val pad = GenPt(c.x + rng.rg(-0.35, 0.35), c.y + rng.rg(-0.35, 0.35))
    val model = IslandModel(z, w, c, w / 2, t, du, tip, bp, bend, pad, ISLAND_PALETTES[z])
    // 가시
    repeat(rng.int(3, 6)) {
        rng.next()
        rng.next()
        rng.next()
    }
    repeat(rng.int(1, 3)) { model.debris += GenDebris(rng.rg(-1.0, 1.0), rng.rg(0.4, 1.0), rng.rg(0.6, 1.2)) }
    repeat(rng.int(2, 5)) { model.vines += GenVine(rng.rg(0.0, TAU), rng.rg(0.4, 1.1)) }
    // 지형 얼룩
    repeat(rng.int(3, 6)) {
        rng.next()
        rng.next()
        rng.next()
        rng.next()
    }
    IslandPlacer(model, rng, n, z, k).placeAll()
    return model
}

/** 원본의 자리 고르기(거절 표본)와 지형별 배치 규칙. 받침대·물·길·다른 소품과 겹치지 않게 놓는다. */
private class IslandPlacer(
    private val model: IslandModel,
    private val rng: GenRng,
    private val n: Int,
    private val z: Int,
    private val k: Int,
) {
    private val obs = mutableListOf(GenObstacle(model.pad, null, 1.15))
    private val pad = model.pad
    private val w = model.w

    private fun free(
        p: GenPt,
        r: Double,
    ): Boolean {
        if (model.edgeDist(p) < r + 0.12) return false
        for (o in obs) {
            val d = if (o.pts != null) dLine(p, o.pts) else dPt(p, requireNotNull(o.p))
            if (d < r + o.r) return false
        }
        return true
    }

    private fun sample(region: ((GenPt) -> Boolean)? = null): GenPt {
        repeat(30) {
            val p = model.pt(rng.next() * TAU, sqrt(rng.next()) * 0.95)
            if (region == null || region(p)) return p
        }
        return model.pt(rng.next() * TAU, sqrt(rng.next()) * 0.9)
    }

    private fun depth(p: GenPt) = (p.x + p.y) / (2 * w)

    private fun put(
        kind: GenPropKind,
        r: Double,
        extra: GenPropExtra = GenPropExtra(),
        region: ((GenPt) -> Boolean)? = null,
        near: (() -> GenPt)? = null,
    ): GenProp? {
        repeat(40) {
            val p = if (near != null) near() else sample(region)
            if (!free(p, r)) return@repeat
            val prop = GenProp(kind, p.x, p.y, r, extra, doubleArrayOf(rng.next(), rng.next(), rng.next(), rng.next()))
            model.props += prop
            obs += GenObstacle(p, null, r * 0.85)
            return prop
        }
        return null
    }

    private fun many(
        lo: Int,
        hi: Int,
        fn: (Int) -> Unit,
    ) {
        val m = rng.int(lo, hi)
        for (i in 0 until m) fn(i)
    }

    private fun addStream(
        wLo: Double,
        wHi: Double,
        fallP: Double,
        dry: Boolean = false,
    ): GenStream? {
        repeat(14) {
            var tA = rng.next() * TAU
            var tB = tA + PI + rng.rg(-0.8, 0.8)
            if (!model.visAt(tB) && model.visAt(tA)) {
                val swap = tA
                tA = tB
                tB = swap
            }
            val a = model.pt(tA, 0.97)
            val b = model.pt(tB, 1.0)
            val m = lerpPt(a, b, 0.5)
            val l = dPt(a, b).takeIf { it != 0.0 } ?: 1.0
            val pp = GenPt(-(b.y - a.y) / l, (b.x - a.x) / l)
            val off = rng.rg(-1.4, 1.4)
            val pts = qbez(a, GenPt(m.x + pp.x * off, m.y + pp.y * off), b, 18)
            val sw = rng.rg(wLo, wHi)
            if (dLine(pad, pts) < sw / 2 + 1.05) return@repeat
            val stream = GenStream(pts, sw, dry, !dry && model.visAt(tB) && rng.ch(fallP))
            model.water += stream
            obs += GenObstacle(null, pts, sw / 2 + 0.08)
            return stream
        }
        return null
    }

    private fun addPond(
        rLo: Double,
        rHi: Double,
        type: GenPondType = GenPondType.POND,
    ): GenPond? {
        repeat(30) {
            val r = rng.rg(rLo, rHi)
            val p = sample()
            val ring = if (type == GenPondType.LAGOON) 0.3 else 0.0
            if (!free(p, r + ring + 0.1)) return@repeat
            val pond = GenPond(type, p, r, rng.rg(0.0, TAU), rng.rg(0.05, 0.16), rng.rg(0.8, 1.25))
            model.water += pond
            obs += GenObstacle(p, null, r + ring + 0.05)
            return pond
        }
        return null
    }

    private fun addRoad() {
        repeat(20) {
            val p = sample()
            val l = rng.rg(1.4, 2.8)
            val alongX = rng.ch(0.5)
            val a = if (alongX) GenPt(p.x - l / 2, p.y) else GenPt(p.x, p.y - l / 2)
            val b = if (alongX) GenPt(p.x + l / 2, p.y) else GenPt(p.x, p.y + l / 2)
            if (model.edgeDist(a) < 0.35 || model.edgeDist(b) < 0.35 || dSeg(pad, a, b) < 1.4) return@repeat
            model.flats += GenFlat(GenFlatKind.ROAD, a, 0.0, 0.0, end = b)
            obs += GenObstacle(null, listOf(a, b), 0.32)
            return
        }
    }

    private fun addFlat(
        kind: GenFlatKind,
        r: Double,
        block: Boolean,
        angle: Double = 0.0,
    ) {
        repeat(25) {
            val p = sample()
            if (!free(p, r)) return@repeat
            val ph = rng.rg(0.0, TAU)
            repeat(4) { rng.next() }
            model.flats += GenFlat(kind, p, r, ph, angle)
            if (block) obs += GenObstacle(p, null, r * 0.9)
            return
        }
    }

    private fun nearWater(stream: GenStream): () -> GenPt =
        {
            val j = rng.int(1, stream.pts.size - 2)
            val p = stream.pts[j]
            val tg = unit(stream.pts[j + 1].x - stream.pts[j - 1].x, stream.pts[j + 1].y - stream.pts[j - 1].y)
            val side = if (rng.ch(0.5)) 1 else -1
            val off = stream.w / 2 + rng.rg(0.3, 0.65)
            GenPt(p.x - tg.y * off * side, p.y + tg.x * off * side)
        }

    private fun nearPt(
        q: GenPt,
        lo: Double,
        hi: Double,
    ): () -> GenPt =
        {
            val t = rng.next() * TAU
            val d = rng.rg(lo, hi)
            GenPt(q.x + cos(t) * d, q.y + sin(t) * d)
        }

    private fun s(
        lo: Double,
        hi: Double,
    ) = GenPropExtra(s = rng.rg(lo, hi))

    fun placeAll() {
        val zr = GenRng(seedOf(1000 + z))
        val perm = intArrayOf(0, 1, 2)
        for (i in 2 downTo 1) {
            val j = floor(zr.next() * (i + 1)).toInt()
            val tmp = perm[i]
            perm[i] = perm[j]
            perm[j] = tmp
        }
        val mode = perm[k]
        when (z) {
            0 -> city(mode)
            1 -> river()
            2 -> forest(mode)
            3 -> sea(mode)
            4 -> desert(mode)
            5 -> canyon(mode)
            6 -> snowfield(mode)
            7 -> mountain(mode)
            8 -> sky(mode)
            else -> space()
        }
    }

    // 도시: 뒤쪽은 숲(3단계로 갈수록 넓어진다), 앞쪽은 건물·공원·연못·찻길
    private fun city(mode: Int) {
        val back = { p: GenPt -> depth(p) < 0.3 + 0.12 * k }
        if (mode != 1) addPond(0.45, 0.75)
        many(1, 2) { addRoad() }
        if (mode != 2) addFlat(GenFlatKind.PARK, rng.rg(0.6, 0.9), true)
        many(3 + 3 * k, 4 + 3 * k) { put(if (rng.ch(0.55)) GenPropKind.PINE else GenPropKind.TREE, 0.36, s(0.8, 1.15), back) }
        many(3 - k, 5 - k) {
            val bw = rng.rg(0.6, 1.05)
            val bd = rng.rg(0.6, 1.0)
            put(GenPropKind.BUILDING, max(bw, bd) * 0.62, GenPropExtra(w = bw, d = bd, h = rng.rg(0.9, 2.8)), { p -> !back(p) })
        }
        many(2, 4) { put(GenPropKind.TREE, 0.34, s(0.7, 0.95), { p -> !back(p) }) }
        many(1, 3) { put(GenPropKind.BUSH, 0.25, s(0.7, 1.0)) }
        many(2, 4) { addFlat(GenFlatKind.FLOWERS, 0.3, false) }
    }

    // 강변: 섬마다 물길이 다르게 흐르고, 앞쪽 가장자리로 나가면 폭포가 되기도 한다
    private fun river() {
        val stream = addStream(0.5, 0.78, 0.65)
        if (stream != null) {
            many(3, 6) { put(GenPropKind.REEDS, 0.22, s(0.8, 1.1), null, nearWater(stream)) }
            many(1, 3) { put(GenPropKind.ROCK, 0.24, s(0.7, 1.1), null, nearWater(stream)) }
        }
        many(4, 8) { put(GenPropKind.TREE, 0.36, s(0.8, 1.15)) }
        many(2, 4) { put(GenPropKind.BUSH, 0.25, s(0.7, 1.05)) }
        many(1, 3) { put(GenPropKind.ROCK, 0.26, s(0.7, 1.2)) }
        many(2, 5) { addFlat(GenFlatKind.FLOWERS, 0.3, false) }
    }

    // 숲: 침엽수·활엽수, 9단계로 갈수록 정글
    private fun forest(mode: Int) {
        val jungle = doubleArrayOf(0.1, 0.45, 0.85)[k]
        when (mode) {
            0 -> addPond(0.5, 0.85)
            1 -> addStream(0.4, 0.6, 0.7)
            else -> addPond(0.35, 0.5)
        }
        many(9, 13) {
            if (rng.ch(jungle)) {
                put(GenPropKind.JUNGLE_TREE, 0.46, s(0.95, 1.3))
            } else {
                put(if (rng.ch(0.7)) GenPropKind.PINE else GenPropKind.TREE, 0.36, s(0.85, 1.25))
            }
        }
        many(1, 2) { put(GenPropKind.LOG, 0.5, s(0.8, 1.1)) }
        many(1, 3) { put(GenPropKind.MUSHROOM, 0.18, s(0.8, 1.2)) }
        many(2, 4) { put(GenPropKind.ROCK, 0.26, s(0.7, 1.15)) }
        many(2 + 2 * k, 4 + 2 * k) { put(GenPropKind.FERN, 0.24, s(0.8, 1.1)) }
        many(1, 3) { addFlat(GenFlatKind.FLOWERS, 0.3, false) }
    }

    // 바다: 모래섬과 석호, 야자수, 가끔 등대
    private fun sea(mode: Int) {
        if (mode == 0) put(GenPropKind.LIGHTHOUSE, 0.42, s(0.9, 1.15))
        val lagoon = addPond(if (mode == 2) 0.7 else 1.0, if (mode == 2) 1.0 else 1.6, GenPondType.LAGOON)
        if (lagoon == null || mode == 2) addPond(0.45, 0.7, GenPondType.LAGOON)
        many(3, 6) { put(GenPropKind.PALM, 0.36, s(0.8, 1.15)) }
        many(2, 4) { put(GenPropKind.ROCK, 0.26, s(0.7, 1.2)) }
        many(2, 4) { addFlat(GenFlatKind.SHELLS, 0.25, false) }
    }

    // 사막: 모래 언덕, 선인장, 바위, 가끔 오아시스나 피라미드
    private fun desert(mode: Int) {
        if (mode == 0) {
            val oasis = addPond(0.5, 0.7)
            if (oasis != null) many(1, 2) { put(GenPropKind.PALM, 0.34, s(0.8, 1.0), null, nearPt(oasis.p, oasis.r + 0.4, oasis.r + 0.9)) }
        }
        if (mode == 1) put(GenPropKind.PYRAMID, 0.95, s(0.9, 1.25))
        many(2, 4) { put(GenPropKind.DUNE, 0.7, s(0.75, 1.1)) }
        many(3, 5) { put(GenPropKind.CACTUS, 0.26, s(0.8, 1.2)) }
        many(2, 3) { put(GenPropKind.ROCK, 0.26, s(0.7, 1.2)) }
    }

    // 협곡: 층층 메사, 뾰족 바위, 갈라진 땅, 마른 덤불, 가끔 마른 물길
    private fun canyon(mode: Int) {
        if (mode == 0) addStream(0.35, 0.5, 0.0, dry = true)
        many(2, 3) {
            val mw = rng.rg(0.8, 1.4)
            val md = rng.rg(0.7, 1.2)
            put(GenPropKind.MESA, max(mw, md) * 0.62, GenPropExtra(w = mw, d = md, h = rng.rg(0.8, 1.8)))
        }
        many(2, 4) { put(GenPropKind.SPIRE, 0.3, s(0.8, 1.3)) }
        many(1, 3) { addFlat(GenFlatKind.CRACK, 0.6, false, angle = rng.next() * TAU) }
        many(2, 4) { put(GenPropKind.SHRUB, 0.22, s(0.7, 1.05)) }
        many(2, 3) { put(GenPropKind.ROCK, 0.26, s(0.7, 1.2)) }
    }

    // 설원: 눈 쌓인 침엽수, 얼음 연못, 가끔 눈사람
    private fun snowfield(mode: Int) {
        if (mode != 1) addPond(0.6, 1.0, GenPondType.ICE)
        if (mode != 0) put(GenPropKind.SNOWMAN, 0.3, s(0.9, 1.15))
        many(5, 8) { put(GenPropKind.SNOW_PINE, 0.34, s(0.8, 1.2)) }
        many(2, 3) { put(GenPropKind.SNOW_ROCK, 0.26, s(0.7, 1.2)) }
        many(2, 3) { addFlat(GenFlatKind.DRIFT, rng.rg(0.4, 0.7), false) }
    }

    // 설산: 모양이 다른 봉우리, 바위, 얼음, 24단계 정상에는 깃발. 봉우리는 앞을 가리지 않게 뒤쪽 절반에 세운다
    private fun mountain(mode: Int) {
        val backHalf = { p: GenPt -> depth(p) < 0.5 }
        many(2, 3) { i ->
            val hw = rng.rg(0.6, 1.05)
            val hd = rng.rg(0.6, 1.05)
            val summit = n == SUMMIT_STAGE && i == 0
            val h = if (summit) 3.9 else rng.rg(1.8, 3.3)
            put(GenPropKind.PEAK, max(hw, hd) * 0.8, GenPropExtra(hw = hw, hd = hd, h = h, flag = summit), backHalf)
        }
        if (mode != 2) addPond(0.45, 0.75, GenPondType.ICE)
        many(2, 4) { put(GenPropKind.SNOW_ROCK, 0.26, s(0.7, 1.2)) }
        many(2, 4) { put(GenPropKind.SNOW_PINE, 0.32, s(0.7, 1.0)) }
    }

    // 하늘: 구름 덩이, 가끔 열기구·무지개, 새
    private fun sky(mode: Int) {
        if (mode != 1) put(GenPropKind.BALLOON, 0.45, s(0.85, 1.15))
        if (mode != 0) put(GenPropKind.RAINBOW, 0.95, s(0.8, 1.05))
        many(4, 7) {
            val size = rng.rg(0.7, 1.2)
            put(GenPropKind.CLOUD, 0.48, GenPropExtra(s = size, h = rng.rg(0.3, 1.1)))
        }
        many(2, 3) { put(GenPropKind.SKY_BUSH, 0.24, s(0.7, 1.05)) }
        repeat(rng.int(2, 4)) { model.birds += GenBird(rng.rg(-0.9, 0.9), rng.rg(1.2, 2.4), rng.rg(0.7, 1.1)) }
    }

    // 우주: 수정, 크레이터, 바위, 30단계에는 깃발
    private fun space() {
        if (n == LAST_STAGE) put(GenPropKind.FLAG, 0.3, GenPropExtra(s = 1.2))
        many(2, 4) { addFlat(GenFlatKind.CRATER, rng.rg(0.4, 0.75), true) }
        many(5, 9) { put(GenPropKind.CRYSTAL, 0.28, s(0.7, 1.35)) }
        many(2, 4) { put(GenPropKind.ROCK, 0.26, s(0.7, 1.2)) }
    }

    private companion object {
        const val SUMMIT_STAGE = 24
        const val LAST_STAGE = 30
    }
}

// ---- 도형 만들기 ----

private fun pointsPath(
    ps: List<GenPt>,
    close: Boolean,
) = Path().apply {
    ps.forEachIndexed { i, p -> if (i == 0) moveTo(p.x.toFloat(), p.y.toFloat()) else lineTo(p.x.toFloat(), p.y.toFloat()) }
    if (close) close()
}

private fun ovalPath(
    c: GenPt,
    rx: Double,
    ry: Double,
) = Path().apply { addOval(Rect((c.x - rx).toFloat(), (c.y - ry).toFloat(), (c.x + rx).toFloat(), (c.y + ry).toFloat())) }

private fun poly(
    ps: List<GenPt>,
    color: Color,
    o: Float = 1f,
) = IslandShape(pointsPath(ps, true), color, null, 0f, o, null, true)

private fun line(
    ps: List<GenPt>,
    color: Color,
    width: Double,
    o: Float = 1f,
    dash: FloatArray? = null,
) = IslandShape(pointsPath(ps, false), null, color, width.toFloat(), o, dash, true)

private fun ell(
    c: GenPt,
    rx: Double,
    ry: Double,
    color: Color,
    o: Float = 1f,
) = IslandShape(ovalPath(c, rx, ry), color, null, 0f, o, null, false)

private fun ellStroke(
    c: GenPt,
    rx: Double,
    ry: Double,
    color: Color,
    width: Double,
    o: Float = 1f,
) = IslandShape(ovalPath(c, rx, ry), null, color, width.toFloat(), o, null, false)

/** 2차 곡선 한 개. 원본의 상대 좌표 `q`는 화면 범위를 잴 때 빠지므로 [measured]를 끈다. */
private fun quad(
    start: GenPt,
    ctrl: GenPt,
    end: GenPt,
    color: Color,
    width: Double,
    o: Float = 1f,
    measured: Boolean = true,
) = IslandShape(
    Path().apply {
        moveTo(start.x.toFloat(), start.y.toFloat())
        quadraticTo(ctrl.x.toFloat(), ctrl.y.toFloat(), end.x.toFloat(), end.y.toFloat())
    },
    null,
    color,
    width.toFloat(),
    o,
    null,
    measured,
)

/** 원본 `sky path`: 아래 섬에서 위 섬으로 휘어 오르는 점선. */
internal fun skyPathShape(
    a: GenPt,
    b: GenPt,
    o: Float,
): IslandShape {
    val dx = b.x - a.x
    val dy = a.y - b.y
    val path =
        Path().apply {
            moveTo(a.x.toFloat(), a.y.toFloat())
            cubicTo(
                (a.x + dx * 0.1).toFloat(),
                (a.y - dy * 0.5).toFloat(),
                (b.x - dx * 0.1).toFloat(),
                (b.y + dy * 0.5).toFloat(),
                b.x.toFloat(),
                b.y.toFloat(),
            )
        }
    return IslandShape(path, null, white, SKY_PATH_WIDTH, o, floatArrayOf(DOT_ON, SKY_PATH_GAP), true)
}

private const val SKY_PATH_WIDTH = 4f
private const val SKY_PATH_GAP = 9f
private const val DOT_ON = 0.1f

internal fun ellipseShape(
    c: GenPt,
    rx: Double,
    ry: Double,
    color: Color,
    o: Float = 1f,
) = ell(c, rx, ry, color, o)

internal fun ellipseStrokeShape(
    c: GenPt,
    rx: Double,
    ry: Double,
    color: Color,
    width: Double,
) = ellStroke(c, rx, ry, color, width)

// ---- 공용 소품(원본 v1/iso.js 도구) ----

/** 상자(건물·받침대): 앞왼쪽 면, 앞오른쪽 면, 윗면. */
private fun box(
    p: IslandProjection,
    x: Double,
    y: Double,
    w: Double,
    d: Double,
    h: Double,
    col: List<Color>,
    z0: Double = 0.0,
) = listOf(
    poly(listOf(p(x, y + d, z0 + h), p(x + w, y + d, z0 + h), p(x + w, y + d, z0), p(x, y + d, z0)), col[1]),
    poly(listOf(p(x + w, y, z0 + h), p(x + w, y + d, z0 + h), p(x + w, y + d, z0), p(x + w, y, z0)), col[2]),
    poly(listOf(p(x, y, z0 + h), p(x + w, y, z0 + h), p(x + w, y + d, z0 + h), p(x, y + d, z0 + h)), col[0]),
)

internal fun cubeShapes(
    cx: Double,
    cy: Double,
    a: Double,
    col: List<Color>,
) = box(IslandProjection(cx, cy, a), 0.0, 0.0, 1.0, 1.0, 1.0, col)

internal fun puffShapes(
    c: GenPt,
    s: Double,
    col: List<Color>,
) = listOf(
    ell(GenPt(c.x - 9 * s, c.y), 9 * s, 7 * s, col[1]),
    ell(GenPt(c.x + 9 * s, c.y), 10 * s, 7 * s, col[1]),
    ell(GenPt(c.x, c.y - 6 * s), 12 * s, 10 * s, col[0]),
    ell(GenPt(c.x - 10 * s, c.y - 1 * s), 8 * s, 6 * s, col[0]),
)

private fun windows(
    p: IslandProjection,
    x: Double,
    y: Double,
    w: Double,
    d: Double,
    h: Double,
    ink: List<Color>,
): List<IslandShape> {
    val out = mutableListOf<IslandShape>()
    var zz = 0.35
    while (zz < h - 0.3) {
        out +=
            poly(
                listOf(
                    p(x + w * 0.2, y + d, zz + 0.2),
                    p(x + w * 0.8, y + d, zz + 0.2),
                    p(x + w * 0.8, y + d, zz),
                    p(x + w * 0.2, y + d, zz),
                ),
                ink[0],
            )
        out +=
            poly(
                listOf(
                    p(x + w, y + d * 0.2, zz + 0.2),
                    p(x + w, y + d * 0.8, zz + 0.2),
                    p(x + w, y + d * 0.8, zz),
                    p(x + w, y + d * 0.2, zz),
                ),
                ink[1],
            )
        zz += 0.5
    }
    return out
}

private val WINDOW_INK = listOf(rgba(255, 255, 255, 0.8f), rgba(255, 255, 255, 0.5f))

private fun building(
    p: IslandProjection,
    x: Double,
    y: Double,
    w: Double,
    d: Double,
    h: Double,
    col: List<Color>,
) = box(p, x, y, w, d, h, col) + windows(p, x, y, w, d, h, WINDOW_INK)

private val TRUNK = hex(0xFF8A6A4E)
private val TREE_SHADOW = rgba(30, 50, 30, 0.18f)

/** 둥근 나무: 그림자 → 줄기 → 수관(밝은 면·그늘·하이라이트). */
private fun tree(
    p: IslandProjection,
    a: Double,
    x: Double,
    y: Double,
    s: Double,
    col: List<Color>,
): List<IslandShape> {
    val b = p(x, y, 0.0)
    val t = p(x, y, 0.5 * s)
    return listOf(
        ell(b, a * 0.34 * s, a * 0.16 * s, TREE_SHADOW),
        poly(listOf(GenPt(b.x - a * 0.06, b.y), GenPt(b.x + a * 0.06, b.y), GenPt(t.x + a * 0.06, t.y), GenPt(t.x - a * 0.06, t.y)), TRUNK),
        ell(GenPt(t.x, t.y - a * 0.22 * s), a * 0.36 * s, a * 0.34 * s, col[0]),
        ell(GenPt(t.x + a * 0.11 * s, t.y - a * 0.14 * s), a * 0.22 * s, a * 0.2 * s, col[1]),
        ell(GenPt(t.x - a * 0.11 * s, t.y - a * 0.36 * s), a * 0.12 * s, a * 0.11 * s, col[2]),
    )
}

/** 뾰족한 나무(숲·설원). */
private fun pine(
    p: IslandProjection,
    a: Double,
    x: Double,
    y: Double,
    s: Double,
    col: List<Color>,
): List<IslandShape> {
    val b = p(x, y, 0.0)
    val h = a * 1.05 * s
    val w = a * 0.34 * s
    val cx = b.x

    fun tier(
        ay: Double,
        by: Double,
        hw: Double,
    ) = listOf(
        poly(listOf(GenPt(cx, b.y - ay), GenPt(cx - hw, b.y - by), GenPt(cx, b.y - by + hw * 0.3)), col[0]),
        poly(listOf(GenPt(cx, b.y - ay), GenPt(cx + hw, b.y - by), GenPt(cx, b.y - by + hw * 0.3)), col[1]),
    )
    return listOf(
        ell(b, a * 0.28 * s, a * 0.13 * s, TREE_SHADOW),
        poly(
            listOf(
                GenPt(cx - a * 0.05, b.y),
                GenPt(cx + a * 0.05, b.y),
                GenPt(cx + a * 0.05, b.y - h * 0.2),
                GenPt(
                    cx - a * 0.05,
                    b.y - h * 0.2,
                ),
            ),
            hex(0xFF7A5B42),
        ),
    ) + tier(h * 0.72, h * 0.14, w) + tier(h, h * 0.46, w * 0.74)
}

/** 사각뿔 산(설산), 눈 덮인 꼭대기. */
private fun peak(
    p: IslandProjection,
    x0: Double,
    y0: Double,
    x1: Double,
    y1: Double,
    h: Double,
    col: List<Color>,
): List<IslandShape> {
    val ap = p((x0 + x1) / 2, (y0 + y1) / 2, h)
    val lc = p(x0, y1, 0.0)
    val fc = p(x1, y1, 0.0)
    val rc = p(x1, y0, 0.0)
    val l0 = lerpPt(ap, lc, 0.34)
    val l1 = lerpPt(ap, fc, 0.34)
    val r0 = lerpPt(ap, fc, 0.34)
    val r1 = lerpPt(ap, rc, 0.34)
    val lm = lerpPt(l0, l1, 0.5)
    val rm = lerpPt(r0, r1, 0.5)
    return listOf(
        poly(listOf(ap, lc, fc), col[0]),
        poly(listOf(ap, fc, rc), col[1]),
        poly(listOf(ap, l0, lerpPt(l0, l1, 0.35), GenPt(lm.x, lm.y - 4), l1), white),
        poly(listOf(ap, r0, GenPt(rm.x, rm.y - 3), r1), hex(0xFFE3ECF8)),
    )
}

private fun pyr(
    p: IslandProjection,
    x0: Double,
    y0: Double,
    x1: Double,
    y1: Double,
    h: Double,
    col: List<Color>,
    z0: Double = 0.0,
): List<IslandShape> {
    val ap = p((x0 + x1) / 2, (y0 + y1) / 2, z0 + h)
    return listOf(poly(listOf(ap, p(x0, y1, z0), p(x1, y1, z0)), col[0]), poly(listOf(ap, p(x1, y1, z0), p(x1, y0, z0)), col[1]))
}

private val SHADOW_DEFAULT = rgba(30, 40, 60, 0.16f)

private fun shadowE(
    b: GenPt,
    rx: Double,
    ry: Double,
    col: Color = SHADOW_DEFAULT,
) = ell(GenPt(b.x, b.y + ry * 0.3), rx, ry, col)

// ---- 지형 소품 ----

private fun rockS(
    p: IslandProjection,
    a: Double,
    pr: GenProp,
    col: List<Color>,
    cap: Boolean,
): List<IslandShape> {
    val v = pr.v
    val s = pr.s
    val b = p(pr.x, pr.y, 0.0)
    val w = a * 0.34 * s * (0.8 + v[0] * 0.5)
    val h = a * 0.42 * s * (0.7 + v[1] * 0.6)
    val j = (v[2] - 0.5) * w * 0.5
    val lb = GenPt(b.x - w, b.y)
    val rb = GenPt(b.x + w, b.y)
    val ls = GenPt(b.x - w * 0.75, b.y - h * 0.55)
    val tp = GenPt(b.x + j, b.y - h)
    val rs = GenPt(b.x + w * 0.8, b.y - h * 0.5)
    val bt = GenPt(b.x + j * 0.3, b.y + w * 0.32)
    val out =
        mutableListOf(shadowE(b, w * 1.1, w * 0.36), poly(listOf(lb, ls, tp, rs, rb, bt), col[1]), poly(listOf(lb, ls, tp, bt), col[0]))
    out +=
        if (cap) {
            poly(listOf(ls, tp, rs, GenPt(tp.x + w * 0.1, tp.y + h * 0.42), GenPt(tp.x - w * 0.3, tp.y + h * 0.36)), white)
        } else {
            poly(listOf(ls, tp, GenPt(tp.x - w * 0.25, tp.y + h * 0.28)), rgba(255, 255, 255, 0.35f))
        }
    return out
}

private val BUSH_SHADOW = rgba(30, 50, 30, 0.16f)

private fun bushS(
    p: IslandProjection,
    a: Double,
    x: Double,
    y: Double,
    s: Double,
    col: List<Color>,
): List<IslandShape> {
    val b = p(x, y, 0.0)
    return listOf(
        shadowE(b, a * 0.3 * s, a * 0.1 * s, BUSH_SHADOW),
        ell(GenPt(b.x - a * 0.12 * s, b.y - a * 0.1 * s), a * 0.19 * s, a * 0.15 * s, col[1]),
        ell(GenPt(b.x + a * 0.11 * s, b.y - a * 0.09 * s), a * 0.19 * s, a * 0.15 * s, col[1]),
        ell(GenPt(b.x, b.y - a * 0.2 * s), a * 0.21 * s, a * 0.17 * s, col[0]),
    )
}

private fun reedsS(
    p: IslandProjection,
    a: Double,
    pr: GenProp,
): List<IslandShape> {
    val b = p(pr.x, pr.y, 0.0)
    val s = pr.s
    val v = pr.v
    val out = mutableListOf<IslandShape>()
    for (i in 0 until 4) {
        val dx = (i - 1.5) * a * 0.08 * s
        val h = a * (0.45 + 0.3 * ((v[i] + i * 0.37) % 1)) * s
        val lean = (v[(i + 1) % 4] - 0.5) * a * 0.14
        out += line(listOf(GenPt(b.x + dx, b.y), GenPt(b.x + dx + lean, b.y - h)), hex(0xFF5E9E50), max(1.0, a * 0.06))
        if (i % 2 == 0) out += ell(GenPt(b.x + dx + lean * 0.92, b.y - h * 0.86), a * 0.045, a * 0.1, TRUNK)
    }
    return out
}

private fun mushS(
    p: IslandProjection,
    a: Double,
    pr: GenProp,
): List<IslandShape> {
    val m = p(pr.x, pr.y, 0.0)
    val k = a / 22 * pr.s
    val cap = if (pr.v[0] < 0.6) hex(0xFFFF6B4A) else hex(0xFFF2B33D)
    return listOf(
        poly(
            listOf(
                GenPt(m.x - 1.5 * k, m.y),
                GenPt(m.x + 1.5 * k, m.y),
                GenPt(m.x + 1.5 * k, m.y - 6 * k),
                GenPt(
                    m.x - 1.5 * k,
                    m.y - 6 * k,
                ),
            ),
            hex(0xFFF4EBDD),
        ),
        ell(GenPt(m.x, m.y - 7 * k), 6 * k, 4 * k, cap),
        ell(GenPt(m.x - 2 * k, m.y - 8 * k), 1.2 * k, 1 * k, white),
    )
}

private fun palmS(
    p: IslandProjection,
    a: Double,
    pr: GenProp,
): List<IslandShape> {
    val s = pr.s
    val v = pr.v
    val b = p(pr.x, pr.y, 0.0)
    val h = a * 1.25 * s
    val lean = (v[0] - 0.5) * a * 0.7
    val t = GenPt(b.x + lean, b.y - h)
    val out =
        mutableListOf(
            shadowE(b, a * 0.32 * s, a * 0.11 * s, BUSH_SHADOW),
            quad(b, GenPt(b.x + lean * 0.1, b.y - h * 0.6), t, hex(0xFF9C7A55), max(1.2, a * 0.13 * s)),
        )
    for (i in 0 until 6) {
        val ang = i / 6.0 * TAU + v[1] * 2
        val l = a * 0.55 * s
        val ex = t.x + cos(ang) * l
        val ey = t.y + sin(ang) * l * 0.45 + a * 0.18 * s
        val color = if (i % 2 == 1) hex(0xFF4FA35A) else hex(0xFF6DBB63)
        out += quad(t, GenPt((t.x + ex) / 2, min(t.y, ey) - a * 0.16 * s), GenPt(ex, ey), color, max(1.2, a * 0.14 * s))
    }
    out += ell(GenPt(t.x, t.y + a * 0.05), a * 0.08 * s, a * 0.07 * s, hex(0xFF8A6440))
    return out
}

private val ROOF_RED = colors(0xFFFF8A6B, 0xFFFF6B4A, 0xFFD9482A)
private val TOWER_WHITE = colors(0xFFFFFFFF, 0xFFF2F4F8, 0xFFD9DEE8)

private fun lighthouseS(
    p: IslandProjection,
    a: Double,
    pr: GenProp,
): List<IslandShape> {
    val s = pr.s
    val w = 0.42 * s
    val h = 2.0 * s
    val x0 = pr.x - w / 2
    val y0 = pr.y - w / 2
    val out = mutableListOf(shadowE(p(pr.x, pr.y, 0.0), a * 0.42 * s, a * 0.15 * s))
    out += box(p, x0, y0, w, w, h, TOWER_WHITE)
    for (zz in doubleArrayOf(0.45, 1.15)) out += box(p, x0 - 0.01, y0 - 0.01, w + 0.02, w + 0.02, 0.28 * s, ROOF_RED, zz * s)
    out += box(p, x0 + 0.06 * s, y0 + 0.06 * s, w - 0.12 * s, w - 0.12 * s, 0.32 * s, colors(0xFFFFF4C2, 0xFFFFE27A, 0xFFF2C53D), h)
    out += pyr(p, x0 - 0.04, y0 - 0.04, x0 + w + 0.04, y0 + w + 0.04, 0.3 * s, colors(0xFFFF6B4A, 0xFFD9482A), h + 0.32 * s)
    return out
}

private val CACTUS_GREEN = colors(0xFF86C973, 0xFF5FA954, 0xFF4C8F45)

private fun cactusS(
    p: IslandProjection,
    a: Double,
    pr: GenProp,
): List<IslandShape> {
    val s = pr.s
    val v = pr.v
    val x = pr.x
    val y = pr.y
    val w = 0.2 * s
    val h = (0.8 + v[0] * 0.6) * s
    val g = CACTUS_GREEN
    val out = mutableListOf(shadowE(p(x, y, 0.0), a * 0.22 * s, a * 0.09 * s, rgba(60, 40, 20, 0.16f)))
    if (v[1] > 0.3) {
        out += box(p, x - w / 2 - 0.26 * s, y - 0.08 * s, 0.26 * s, 0.16 * s, 0.14 * s, g, h * 0.45)
        out += box(p, x - w / 2 - 0.26 * s, y - 0.08 * s, 0.14 * s, 0.16 * s, 0.34 * s, g, h * 0.45)
    }
    out += box(p, x - w / 2, y - w / 2, w, w, h, g)
    if (v[2] > 0.4) {
        out += box(p, x + w / 2, y - 0.08 * s, 0.24 * s, 0.16 * s, 0.14 * s, g, h * 0.35)
        out += box(p, x + w / 2 + 0.1 * s, y - 0.08 * s, 0.14 * s, 0.16 * s, 0.3 * s, g, h * 0.35)
    }
    return out
}

private fun duneS(
    p: IslandProjection,
    a: Double,
    pr: GenProp,
): List<IslandShape> {
    val b = p(pr.x, pr.y, 0.0)
    val rx = a * 0.95 * pr.s
    val ry = a * 0.38 * pr.s
    return listOf(
        ell(b, rx, ry, hex(0xFFE9C98E)),
        ell(GenPt(b.x - rx * 0.18, b.y - ry * 0.45), rx * 0.7, ry * 0.55, hex(0xFFF6DDA9)),
        quad(
            GenPt(b.x - rx * 0.8, b.y - ry * 0.1),
            GenPt(b.x, b.y - ry * 1.3),
            GenPt(b.x + rx * 0.7, b.y - ry * 0.05),
            white,
            1.2,
            o = 0.6f,
        ),
    )
}

private val MESA_LOW = colors(0xFFE9B08D, 0xFFD98860, 0xFFB66141)

private fun mesaS(
    p: IslandProjection,
    a: Double,
    pr: GenProp,
): List<IslandShape> {
    val e = pr.extra
    val x0 = pr.x - e.w / 2
    val y0 = pr.y - e.d / 2
    val h1 = e.h * 0.6
    return listOf(shadowE(p(pr.x, pr.y, 0.0), a * e.w * 0.8, a * e.d * 0.3, rgba(80, 30, 10, 0.16f))) +
        box(p, x0, y0, e.w, e.d, h1, MESA_LOW) +
        box(p, x0 + 0.08, y0 + 0.08, e.w - 0.16, e.d - 0.16, e.h - h1, colors(0xFFF1C2A0, 0xFFE09A72, 0xFFC1714E), h1) +
        line(
            listOf(p(x0, y0 + e.d, h1 * 0.5), p(x0 + e.w, y0 + e.d, h1 * 0.5), p(x0 + e.w, y0, h1 * 0.5)),
            rgba(120, 50, 20, 0.25f),
            max(1.0, a * 0.05),
        )
}

private fun snowmanS(
    p: IslandProjection,
    a: Double,
    pr: GenProp,
): List<IslandShape> {
    val b = p(pr.x, pr.y, 0.0)
    val q = a * 0.26 * pr.s
    val r2 = a * 0.18 * pr.s
    val c1 = GenPt(b.x, b.y - q * 0.8)
    val c2 = GenPt(b.x, c1.y - q - r2 * 0.7)
    return listOf(
        shadowE(b, q * 1.1, q * 0.36, rgba(60, 80, 120, 0.16f)),
        ell(c1, q, q * 0.92, white),
        ell(GenPt(c1.x + q * 0.25, c1.y + q * 0.15), q * 0.7, q * 0.6, hex(0xFFE3ECF8)),
        ell(c2, r2, r2 * 0.95, white),
        poly(
            listOf(GenPt(c2.x + r2 * 0.2, c2.y), GenPt(c2.x + r2 * 0.9, c2.y + r2 * 0.15), GenPt(c2.x + r2 * 0.2, c2.y + r2 * 0.3)),
            hex(0xFFFF8A3D),
        ),
        poly(
            listOf(
                GenPt(c2.x - r2 * 0.7, c2.y - r2 * 0.75),
                GenPt(c2.x + r2 * 0.7, c2.y - r2 * 0.75),
                GenPt(c2.x + r2 * 0.5, c2.y - r2 * 1.6),
                GenPt(c2.x - r2 * 0.5, c2.y - r2 * 1.6),
            ),
            hex(0xFF2A3046),
        ),
    )
}

private fun balloonS(
    p: IslandProjection,
    a: Double,
    pr: GenProp,
): List<IslandShape> {
    val s = pr.s
    val v = pr.v
    val g = p(pr.x, pr.y, 0.0)
    val c = p(pr.x, pr.y, 2.4 + v[0] * 0.8)
    val rb = a * 0.42 * s
    val col = if (v[1] < 0.5) colors(0xFFFF8A6B, 0xFFFFD25A) else colors(0xFF8C7BFF, 0xFF7FD1F5)
    val rope = hex(0xFF8A6A4E)
    return listOf(
        shadowE(g, a * 0.25 * s, a * 0.09 * s, rgba(40, 60, 100, 0.12f)),
        ell(c, rb, rb * 1.1, col[0]),
        ell(c, rb * 0.42, rb * 1.08, col[1]),
        ell(GenPt(c.x - rb * 0.35, c.y - rb * 0.45), rb * 0.18, rb * 0.22, rgba(255, 255, 255, 0.5f)),
        line(listOf(GenPt(c.x - rb * 0.5, c.y + rb * 0.85), GenPt(c.x - rb * 0.22, c.y + rb * 1.55)), rope, 1.0),
        line(listOf(GenPt(c.x + rb * 0.5, c.y + rb * 0.85), GenPt(c.x + rb * 0.22, c.y + rb * 1.55)), rope, 1.0),
        poly(
            listOf(
                GenPt(c.x - rb * 0.25, c.y + rb * 1.55),
                GenPt(c.x + rb * 0.25, c.y + rb * 1.55),
                GenPt(c.x + rb * 0.2, c.y + rb * 1.85),
                GenPt(c.x - rb * 0.2, c.y + rb * 1.85),
            ),
            hex(0xFFA97E52),
        ),
    )
}

private fun rainbowS(
    p: IslandProjection,
    a: Double,
    pr: GenProp,
): List<IslandShape> {
    val s = pr.s
    val start = p(pr.x - 0.8 * s, pr.y + 0.8 * s, 0.0)
    val end = p(pr.x + 0.8 * s, pr.y - 0.8 * s, 0.0)
    val bw = a * 0.12
    val out = mutableListOf<IslandShape>()
    colors(0xFFFF8A8A, 0xFFFFD25A, 0xFF8CCBEE).forEachIndexed { i, col ->
        val r = (end.x - start.x) / 2 - i * bw
        val cx = (start.x + end.x) / 2
        // 원본 `A r r 0 0 1`: 왼쪽 끝에서 위로 넘어가는 반원
        val arc =
            Path().apply {
                moveTo((start.x + i * bw).toFloat(), start.y.toFloat())
                arcTo(Rect((cx - r).toFloat(), (start.y - r).toFloat(), (cx + r).toFloat(), (start.y + r).toFloat()), 180f, 180f, false)
            }
        out += IslandShape(arc, null, col, (bw * 1.05).toFloat(), 1f, null, false)
    }
    out += puffShapes(GenPt(start.x + bw, start.y), a / 26, CLOUD_PUFF)
    out += puffShapes(GenPt(end.x - bw, end.y), a / 26, CLOUD_PUFF)
    return out
}

private fun crystalS(
    p: IslandProjection,
    a: Double,
    pr: GenProp,
): List<IslandShape> {
    val b = p(pr.x, pr.y, 0.0)
    val h = a * 1.1 * pr.s
    val w = a * 0.22 * pr.s
    val col = pick(CRYSTALS, pr.v[0])
    return listOf(
        ell(b, a * 0.26 * pr.s, a * 0.12 * pr.s, rgba(0, 0, 0, 0.25f)),
        poly(listOf(GenPt(b.x, b.y - h), GenPt(b.x - w, b.y - h * 0.45), b), col[0]),
        poly(listOf(GenPt(b.x, b.y - h), GenPt(b.x + w, b.y - h * 0.45), b), col[1]),
    )
}

private fun flagS(
    p: IslandProjection,
    a: Double,
    x: Double,
    y: Double,
    zz: Double,
    s: Double,
): List<IslandShape> {
    val b = p(x, y, zz)
    val t = GenPt(b.x, b.y - a * 1.3 * s)
    return listOf(
        line(listOf(b, t), hex(0xFF4B5570), max(1.2, a * 0.08)),
        poly(
            listOf(GenPt(t.x + 1, t.y), GenPt(t.x + a * 0.75 * s, t.y + a * 0.22 * s), GenPt(t.x + 1, t.y + a * 0.45 * s)),
            hex(0xFFFF6B4A),
        ),
    )
}

private val LOG_COLORS = colors(0xFFC49A6C, 0xFFA97E52, 0xFF8A6440)

private fun drawProp(
    pr: GenProp,
    p: IslandProjection,
    a: Double,
    zone: Int,
): List<IslandShape> {
    val s = pr.s
    val v = pr.v
    val x = pr.x
    val y = pr.y
    return when (pr.kind) {
        GenPropKind.TREE -> {
            tree(p, a, x, y, s, pick(GREENS, v[0]))
        }

        GenPropKind.PINE -> {
            pine(p, a, x, y, s, pick(PINES, v[0]))
        }

        GenPropKind.SNOW_PINE -> {
            pine(p, a, x, y, s, pick(SNOW_PINES, v[0]))
        }

        GenPropKind.JUNGLE_TREE -> {
            val col = pick(JUNGLE, v[0])
            val b = p(x, y, 0.75 * s)
            tree(p, a, x, y, s, col) +
                listOf(
                    ell(GenPt(b.x - a * 0.32 * s, b.y - a * 0.08 * s), a * 0.22 * s, a * 0.16 * s, col[1]),
                    ell(GenPt(b.x + a * 0.3 * s, b.y - a * 0.2 * s), a * 0.2 * s, a * 0.15 * s, col[0]),
                    // 원본 상대 좌표 `q 2 … -1 …`: 늘어진 덩굴
                    quad(
                        GenPt(b.x - a * 0.25 * s, b.y),
                        GenPt(b.x - a * 0.25 * s + 2, b.y + a * 0.35 * s),
                        GenPt(b.x - a * 0.25 * s - 1, b.y + a * 0.55 * s),
                        hex(0xFF3C8A47),
                        max(1.0, a * 0.05),
                        measured = false,
                    ),
                )
        }

        GenPropKind.BUSH -> {
            bushS(p, a, x, y, s, pick(GREENS, v[0]))
        }

        GenPropKind.FERN -> {
            bushS(p, a, x, y, s, pick(JUNGLE, v[0]))
        }

        GenPropKind.SHRUB -> {
            bushS(p, a, x, y, s, colors(0xFFB8B36A, 0xFF9A9A52))
        }

        GenPropKind.SKY_BUSH -> {
            bushS(p, a, x, y, s, colors(0xFFFFFFFF, 0xFFD5E4F7))
        }

        GenPropKind.ROCK -> {
            rockS(p, a, pr, ROCKS[zone], cap = false)
        }

        GenPropKind.SNOW_ROCK -> {
            rockS(p, a, pr, ROCKS[zone], cap = true)
        }

        GenPropKind.REEDS -> {
            reedsS(p, a, pr)
        }

        GenPropKind.LOG -> {
            if (v[0] < 0.5) {
                box(p, x - 0.6 * s, y - 0.14 * s, 1.2 * s, 0.28 * s, 0.26 * s, LOG_COLORS)
            } else {
                box(p, x - 0.14 * s, y - 0.6 * s, 0.28 * s, 1.2 * s, 0.26 * s, LOG_COLORS)
            }
        }

        GenPropKind.MUSHROOM -> {
            mushS(p, a, pr)
        }

        GenPropKind.BUILDING -> {
            val e = pr.extra
            val col = pick(BUILDINGS, v[0])
            val x0 = x - e.w / 2
            val y0 = y - e.d / 2
            val body = building(p, x0, y0, e.w, e.d, e.h, col).toMutableList()
            if (v[1] >
                0.55
            ) {
                body +=
                    box(p, x0 + e.w * 0.25, y0 + e.d * 0.25, e.w * 0.4, e.d * 0.4, 0.22, colors(0xFFDDE2EE, 0xFFC3CADA, 0xFFA9B1C4), e.h)
            }
            listOf(shadowE(p(x, y, 0.0), a * e.w * 0.9, a * e.d * 0.32)) + body
        }

        GenPropKind.PALM -> {
            palmS(p, a, pr)
        }

        GenPropKind.LIGHTHOUSE -> {
            lighthouseS(p, a, pr)
        }

        GenPropKind.CACTUS -> {
            cactusS(p, a, pr)
        }

        GenPropKind.DUNE -> {
            duneS(p, a, pr)
        }

        GenPropKind.PYRAMID -> {
            listOf(shadowE(p(x, y, 0.0), a * 0.9 * s, a * 0.3 * s, rgba(80, 50, 10, 0.15f))) +
                pyr(p, x - 0.75 * s, y - 0.75 * s, x + 0.75 * s, y + 0.75 * s, 1.5 * s, colors(0xFFF0D29A, 0xFFD6B070))
        }

        GenPropKind.MESA -> {
            mesaS(p, a, pr)
        }

        GenPropKind.SPIRE -> {
            box(p, x - 0.22 * s, y - 0.22 * s, 0.44 * s, 0.44 * s, 0.25 * s, MESA_LOW) +
                pyr(p, x - 0.2 * s, y - 0.2 * s, x + 0.2 * s, y + 0.2 * s, (1.2 + v[0] * 0.9) * s, colors(0xFFE09A72, 0xFFB66141), 0.25 * s)
        }

        GenPropKind.SNOWMAN -> {
            snowmanS(p, a, pr)
        }

        GenPropKind.PEAK -> {
            val e = pr.extra
            val body = peak(p, x - e.hw, y - e.hd, x + e.hw, y + e.hd, e.h, pick(PEAKS, v[0]))
            if (e.flag) body + flagS(p, a, x, y, e.h, 0.8) else body
        }

        GenPropKind.CLOUD -> {
            val g = p(x, y, 0.0)
            val c = p(x, y, pr.extra.h)
            listOf(shadowE(g, a * 0.4 * s, a * 0.12 * s, rgba(60, 90, 140, 0.1f))) + puffShapes(c, a / 22 * s, CLOUD_PUFF)
        }

        GenPropKind.BALLOON -> {
            balloonS(p, a, pr)
        }

        GenPropKind.RAINBOW -> {
            rainbowS(p, a, pr)
        }

        GenPropKind.CRYSTAL -> {
            crystalS(p, a, pr)
        }

        GenPropKind.FLAG -> {
            listOf(shadowE(p(x, y, 0.0), a * 0.2, a * 0.07)) + flagS(p, a, x, y, 0.0, s)
        }
    }
}

// ---- 땅 그림·물 ----

/** 땅 위 원(조금 일그러진). 원본 `gpoly`. */
private fun gpoly(
    p: IslandProjection,
    x: Double,
    y: Double,
    r: Double,
    wob: Double = 0.0,
    ph: Double = 0.0,
    sq: Double = 1.0,
    m: Int = 18,
): List<GenPt> =
    List(m) { i ->
        val t = i.toDouble() / m * TAU
        val rr = r * (1 + wob * sin(3 * t + ph))
        p(x + cos(t) * rr * sq, y + sin(t) * rr / sq, 0.0)
    }

private fun drawFlat(
    f: GenFlat,
    p: IslandProjection,
    a: Double,
    detail: IslandDetail,
): List<IslandShape> {
    val out = mutableListOf<IslandShape>()
    when (f.kind) {
        GenFlatKind.ROAD -> {
            val start = f.p
            val end = requireNotNull(f.end)
            val d = unit(end.x - start.x, end.y - start.y)
            val nn = GenPt(-d.y * 0.3, d.x * 0.3)
            out +=
                poly(
                    listOf(
                        p(start.x + nn.x, start.y + nn.y),
                        p(end.x + nn.x, end.y + nn.y),
                        p(end.x - nn.x, end.y - nn.y),
                        p(start.x - nn.x, start.y - nn.y),
                    ),
                    hex(0xFFCDD3E0),
                )
            val dash = (a * 0.3).toFloat()
            out += line(listOf(p(start), p(end)), white, max(1.0, a * 0.07), 0.9f, floatArrayOf(dash, dash))
        }

        GenFlatKind.PARK -> {
            out += poly(gpoly(p, f.p.x, f.p.y, f.r, 0.08, f.ph, 1.15), hex(0xFF9FD38A))
            out += poly(gpoly(p, f.p.x, f.p.y, f.r * 0.45, 0.1, f.ph, 0.9), hex(0xFFB6E2A2))
        }

        GenFlatKind.FLOWERS -> {
            if (detail == IslandDetail.FULL) {
                colors(0xFFFFFFFF, 0xFFFFD25A, 0xFFFF9EB5, 0xFFC9B6FF).forEachIndexed { i, col ->
                    val t = f.ph + i * 1.7
                    out += ell(p(f.p.x + cos(t) * f.r * 0.6, f.p.y + sin(t) * f.r * 0.6), a * 0.06, a * 0.04, col)
                }
            }
        }

        GenFlatKind.SHELLS -> {
            if (detail == IslandDetail.FULL) {
                for (i in 0 until 3) {
                    val t = f.ph + i * 2.1
                    out +=
                        ell(
                            p(f.p.x + cos(t) * f.r * 0.5, f.p.y + sin(t) * f.r * 0.5),
                            a * 0.07,
                            a * 0.045,
                            if (i >
                                0
                            ) {
                                white
                            } else {
                                hex(0xFFFFB3A6)
                            },
                        )
                }
            }
        }

        GenFlatKind.CRACK -> {
            val ps =
                List(6) { i ->
                    val t = i / 5.0 - 0.5
                    val j = (if (i % 2 == 1) 1 else -1) * 0.12
                    p(f.p.x + cos(f.angle) * t * f.r * 2 - sin(f.angle) * j, f.p.y + sin(f.angle) * t * f.r * 2 + cos(f.angle) * j)
                }
            out += line(ps, hex(0xFF9A4E33), max(1.0, a * 0.07), 0.6f)
        }

        GenFlatKind.CRATER -> {
            out += poly(gpoly(p, f.p.x, f.p.y, f.r, 0.06, f.ph), hex(0xFF2D3176))
            out += poly(gpoly(p, f.p.x + 0.05, f.p.y + 0.05, f.r * 0.72, 0.05, f.ph), hex(0xFF262A66))
            out += ellStroke(p(f.p), a * f.r * 1.25, a * f.r * 0.55, hex(0xFF5A60B8), max(1.0, a * 0.06), 0.8f)
        }

        GenFlatKind.DRIFT -> {
            out += poly(gpoly(p, f.p.x + 0.08, f.p.y + 0.08, f.r, 0.12, f.ph, 1.3), hex(0xFFDCE8F5))
            out += poly(gpoly(p, f.p.x, f.p.y, f.r, 0.12, f.ph, 1.3), white)
        }
    }
    return out
}

private fun drawWater(
    w: GenWater,
    p: IslandProjection,
    a: Double,
    model: IslandModel,
    detail: IslandDetail,
): List<IslandShape> {
    val out = mutableListOf<IslandShape>()
    when (w) {
        is GenStream -> {
            val col = if (w.dry) STREAM_DRY else STREAM_WATER
            val left = mutableListOf<GenPt>()
            val right = mutableListOf<GenPt>()
            val h = w.w / 2
            w.pts.forEachIndexed { j, pt ->
                val q0 = w.pts[max(0, j - 1)]
                val q1 = w.pts[min(w.pts.size - 1, j + 1)]
                val tg = unit(q1.x - q0.x, q1.y - q0.y)
                left += p(pt.x - tg.y * h, pt.y + tg.x * h)
                right += p(pt.x + tg.y * h, pt.y - tg.x * h)
            }
            out += poly(left + right.reversed(), col[0])
            if (detail != IslandDetail.MINI) {
                out +=
                    line(
                        w.pts.map { p(it) },
                        if (w.dry) col[1] else white,
                        max(1.0, a * 0.07),
                        0.75f,
                        floatArrayOf((a * 0.3).toFloat(), (a * 0.45).toFloat()),
                    )
            }
            if (w.fall) {
                val m = w.pts.size - 1
                val b = w.pts[m]
                val tg = unit(b.x - w.pts[m - 1].x, b.y - w.pts[m - 1].y)
                val g1 = GenPt(b.x - tg.y * h, b.y + tg.x * h)
                val g2 = GenPt(b.x + tg.y * h, b.y - tg.x * h)
                val drop = model.t + model.du * 0.55
                out += poly(listOf(p(g1), p(g2), p(g2, -drop - 0.3), p(g1, -drop)), col[1], 0.92f)
                out += line(listOf(p(b, -0.1), p(b, -drop)), white, max(1.0, a * 0.07), 0.8f)
                val mist = p(b, -drop - 0.2)
                out += puffShapes(GenPt(mist.x, mist.y + a * 0.15), a / 40, colors(0xFFFFFFFF, 0xFFDCEFFB))
            }
        }

        is GenPond -> {
            if (w.type == GenPondType.LAGOON) {
                out += poly(gpoly(p, w.p.x, w.p.y, w.r + 0.3, w.wob, w.ph, w.sq), hex(0xFFF7EBCB))
                out += poly(gpoly(p, w.p.x, w.p.y, w.r, w.wob, w.ph, w.sq), hex(0xFF7CC6EE))
                out += poly(gpoly(p, w.p.x - 0.1, w.p.y - 0.1, w.r * 0.55, w.wob, w.ph + 1, w.sq), hex(0xFFA9DDF7))
            } else {
                val ice = w.type == GenPondType.ICE
                out += poly(gpoly(p, w.p.x, w.p.y, w.r, w.wob, w.ph, w.sq), if (ice) hex(0xFFDCEBFA) else hex(0xFF8CCBEE))
                out +=
                    poly(
                        gpoly(p, w.p.x - 0.08, w.p.y - 0.08, w.r * 0.6, w.wob, w.ph + 1, w.sq),
                        if (ice) hex(0xFFEEF5FD) else hex(0xFFA9DDF7),
                    )
                if (detail != IslandDetail.MINI) {
                    val c = p(w.p)
                    out +=
                        line(
                            listOf(GenPt(c.x - a * w.r * 0.6, c.y - a * 0.05), GenPt(c.x - a * w.r * 0.1, c.y - a * 0.2)),
                            white,
                            max(
                                1.0,
                                a * 0.07,
                            ),
                            0.85f,
                        )
                }
            }
        }
    }
    return out
}

// ---- 섬 그리기 ----

private val EDGE_HIGHLIGHT = rgba(255, 255, 255, 0.75f)
private val CRACK_LINE = rgba(0, 0, 0, 0.12f)
private val PAD_CLEARING = rgba(255, 255, 255, 0.32f)
private val BIRD = hex(0xFF56607A)
private val BRIDGE_LOW = hex(0xFF9C774F)
private val BRIDGE_TOP = hex(0xFFD2AC7C)
private val BRIDGE_PLANK = hex(0xFFB08A5E)
private val BRIDGE_RAIL = hex(0xFF8A6440)

/**
 * 원본 `drawIsle`을 그대로 옮겼다. 바둑판 윗면 → 앞 두 면 지층(풀 → 흙 → 바위) → 한 점으로 모이는 역피라미드 밑동,
 * 그 위에 땅 그림·길·물·다리·소품·받침대를 깊이 순서로 얹는다.
 */
internal fun drawIsland(
    model: IslandModel,
    p: IslandProjection,
    a: Double,
    style: IslandStyle,
): IslandDrawing {
    val detail = style.detail
    val pal = model.palette
    val t = model.t
    val w = model.w
    val out = mutableListOf<IslandShape>()
    val cen = p(model.c.x, model.c.y)
    val lt = p(0.0, w)
    val ft = p(w, w)
    val rt = p(w, 0.0)
    val l = p(0.0, w, -t)
    val f = p(w, w, -t)
    val r = p(w, 0.0, -t)
    // 밑동 끝: 앞 꼭짓점 바로 아래, 단계마다 조금 옆으로
    val tdx = ((model.tip.x - model.c.x) - (model.tip.y - model.c.y)) * a * 0.35
    val d = (2.2 + (model.du - 1.7) / 1.2 * 0.5) * a
    val tip = GenPt(f.x + tdx, f.y + d)
    // 떠다니는 돌조각
    if (detail != IslandDetail.MINI) {
        model.debris.forEach { db -> out += cubeShapes(cen.x + db.u * w * a * 0.95, f.y + d * (0.25 + 0.5 * db.v), a * 0.2 * db.s, DEBRIS) }
    }

    // 밑동 두 면: 바깥 모서리는 들쭉날쭉한 바위 결
    fun jag(
        from: GenPt,
        to: GenPt,
        dir: Int,
        ph: Double,
    ): List<GenPt> {
        val m = if (detail == IslandDetail.MINI) 3 else 6
        return (1 until m).map { i ->
            val u = i.toDouble() / m
            val b = lerpPt(from, to, u)
            val bow = sin(PI * u) * d * 0.3
            val j = if (detail == IslandDetail.MINI) 0.0 else (if (i % 2 == 1) 1 else -1) * d * 0.07 * (0.85 + 0.3 * abs(sin(ph + i * 1.7)))
            GenPt(b.x + dir * bow * 0.55, b.y + bow * 0.5 + j)
        }
    }
    out += poly(listOf(l, f, tip) + jag(l, tip, -1, model.bp[0]).reversed(), pal.under[0])
    out += poly(listOf(f, r) + jag(r, tip, 1, model.bp[1]) + tip, pal.under[1])
    if (detail != IslandDetail.MINI) {
        out +=
            line(
                listOf(lerpPt(f, tip, 0.25), GenPt(tip.x - d * 0.12, tip.y - d * 0.35), lerpPt(f, tip, 0.8)),
                CRACK_LINE,
                max(
                    1.0,
                    a * 0.065,
                ),
            )
    }
    // 옆면 지층: 띠 경계만 살짝 물결
    val bands = doubleArrayOf(0.0, min(0.22, t * 0.3), t * 0.58, t)

    fun face(
        edge: (Double, Double) -> GenPt,
        cols: List<Color>,
        ph: Double,
    ) {
        if (detail == IslandDetail.MINI) {
            out += poly(listOf(edge(0.0, 0.0), edge(1.0, 0.0), edge(1.0, -t), edge(0.0, -t)), cols[1])
            return
        }
        val m = if (detail == IslandDetail.MAP) 8 else 12

        fun bd(
            k: Int,
            u: Double,
        ) = if (k == 0 || k == 3) -bands[k] else -(bands[k] + sin(u * 9 + ph + k * 2) * min(0.07, t * 0.08))
        for (k in 0 until 3) {
            val top = (0..m).map { i -> edge(i.toDouble() / m, bd(k, i.toDouble() / m)) }
            val bot = (0..m).map { i -> edge(i.toDouble() / m, bd(k + 1, i.toDouble() / m)) }
            out += poly(top + bot.reversed(), cols[k])
        }
    }
    face({ u, zz -> p(u * w, w, zz) }, listOf(pal.lip[0], pal.soil[0], pal.rock[0]), model.bp[0])
    face({ u, zz -> p(w, w - u * w, zz) }, listOf(pal.lip[1], pal.soil[1], pal.rock[1]), model.bp[1])
    val vine = pal.vine
    if (detail != IslandDetail.MINI && vine != null) {
        model.vines.take(3).forEachIndexed { i, vn ->
            val u = 0.12 + 0.76 * (vn.t / TAU)
            val b = p(u * w, w, -t)
            val start = GenPt(b.x, b.y - a * 0.09)
            val ctrl = GenPt(start.x + a * 0.13, start.y + a * (0.26 + 0.13 * i))
            val end = GenPt(start.x - a * 0.04, start.y + a * (0.52 + 0.22 * i) * (0.8 + 0.4 * vn.l))
            out += quad(start, ctrl, end, vine, max(1.0, a * 0.087), measured = false)
        }
    }
    // 윗면
    out += poly(listOf(p(0.0, 0.0), rt, ft, lt), pal.top)
    if (detail != IslandDetail.MINI) {
        val nt = max(3, floor(w + 0.5).toInt())
        val q = w / nt
        for (i in 0 until nt) {
            for (j in 0 until nt) {
                if ((i + j) % 2 == 1) {
                    out += poly(listOf(p(i * q, j * q), p((i + 1) * q, j * q), p((i + 1) * q, (j + 1) * q), p(i * q, (j + 1) * q)), pal.alt)
                }
            }
        }
    }
    out += line(listOf(lt, ft, rt), EDGE_HIGHLIGHT, max(1.0, a * 0.07))
    val padTop = p(model.pad, model.padH)
    val padFront = p(model.pad.x + 0.5, model.pad.y + 0.5)
    if (detail == IslandDetail.MINI) return IslandDrawing(out.faded(style.fade), cen, padTop, padFront, null, null)

    // 바닥 그림(길·공원·꽃 등)
    model.flats.forEach { out += drawFlat(it, p, a, detail) }
    // 받침대 주변 빈터
    if (style.pad != null) out += poly(gpoly(p, model.pad.x, model.pad.y, 0.95, 0.06, 0.4, 1.0, 14), PAD_CLEARING)

    // 섬 위 길: 들어오는 곳 → 받침대 → 나가는 곳
    fun seg(
        from: GenPt,
        to: GenPt,
        bend: Double,
    ): List<GenPt> {
        val m = lerpPt(from, to, 0.5)
        val len = dPt(from, to).takeIf { it != 0.0 } ?: 1.0
        val pp = GenPt(-(to.y - from.y) / len, (to.x - from.x) / len)
        return qbez(from, GenPt(m.x + pp.x * bend, m.y + pp.y * bend), to, 10)
    }
    val pathIn = style.inAngle?.let { seg(model.pt(it, 1.0), model.pad, model.bend[0]) }
    val pathOut = style.outAngle?.let { seg(model.pad, model.pt(it, 1.0), model.bend[1]) }

    fun pathLine(
        pts: List<GenPt>,
        walked: Boolean,
    ) = if (walked) {
        line(pts.map { p(it) }, white, max(1.5, a * 0.32), 0.95f)
    } else {
        line(pts.map { p(it) }, white, max(1.5, a * 0.26), 0.9f, floatArrayOf(DOT_ON, max(4.0, a * 0.5).toFloat()))
    }
    if (pathIn != null) out += pathLine(pathIn, style.inWalked)
    if (pathOut != null) out += pathLine(pathOut, style.outWalked)
    // 물(길 위로 흐르고, 만나는 곳에는 다리를 놓는다)
    model.water.forEach { out += drawWater(it, p, a, model, detail) }
    val objs = mutableListOf<Pair<Double, List<IslandShape>>>()
    val paths = listOfNotNull(pathIn, pathOut)
    model.water.filterIsInstance<GenStream>().forEach { stream ->
        paths.forEach { pp ->
            for (i in 0 until pp.size - 1) {
                for (j in 0 until stream.pts.size - 1) {
                    val hit = cross(pp[i], pp[i + 1], stream.pts[j], stream.pts[j + 1]) ?: continue
                    objs += (hit.pt.x + hit.pt.y + 0.05) to bridge(p, a, hit, stream.w / 2 + 0.28)
                }
            }
        }
    }
    // 소품(길 위에 놓인 것은 뺀다)과 받침대를 깊이 순서로
    model.props.forEach { pr ->
        val onPath = paths.any { dLine(GenPt(pr.x, pr.y), it) < pr.r * 0.8 + 0.32 }
        if (!onPath) objs += (pr.x + pr.y) to drawProp(pr, p, a, model.zone)
    }
    style.pad?.let { state ->
        objs += (model.pad.x + model.pad.y + 0.01) to box(p, model.pad.x - 0.5, model.pad.y - 0.5, 1.0, 1.0, model.padH, padColors(state))
    }
    objs.sortedBy { it.first }.forEach { out += it.second }
    // 새(하늘 섬, 가까이서만)
    if (detail == IslandDetail.FULL) {
        model.birds.forEach { bird ->
            val c = GenPt(cen.x + bird.u * w * a * 0.8, cen.y - bird.v * a * 1.6)
            val bw = a * 0.22 * bird.s
            out += line(listOf(GenPt(c.x - bw, c.y - bw * 0.4), c, GenPt(c.x + bw, c.y - bw * 0.4)), BIRD, max(1.0, a * 0.06))
        }
    }
    return IslandDrawing(
        out.faded(style.fade),
        cen,
        padTop,
        padFront,
        style.inAngle?.let { p(model.pt(it, 1.0)) },
        style.outAngle?.let { p(model.pt(it, 1.0)) },
    )
}

private fun List<IslandShape>.faded(factor: Float) = if (factor < 1f) map { it.faded(factor) } else this

/** 물길과 섬 위 길이 만나는 곳의 나무다리. */
private fun bridge(
    p: IslandProjection,
    a: Double,
    hit: GenHit,
    half: Double,
): List<IslandShape> {
    val d = hit.dir
    val nn = GenPt(-d.y * 0.3, d.x * 0.3)
    val q = hit.pt

    fun cnr(
        sa: Double,
        sb: Double,
        zz: Double,
    ) = p(q.x + d.x * half * sa + nn.x * sb, q.y + d.y * half * sa + nn.y * sb, zz)
    val plank =
        mutableListOf(
            poly(listOf(cnr(-1.0, 1.0, 0.0), cnr(1.0, 1.0, 0.0), cnr(1.0, -1.0, 0.0), cnr(-1.0, -1.0, 0.0)), BRIDGE_LOW),
            poly(listOf(cnr(-1.0, 1.0, 0.12), cnr(1.0, 1.0, 0.12), cnr(1.0, -1.0, 0.12), cnr(-1.0, -1.0, 0.12)), BRIDGE_TOP),
        )
    for (u in doubleArrayOf(-0.5, 0.0, 0.5)) plank += line(listOf(cnr(u, 1.0, 0.12), cnr(u, -1.0, 0.12)), BRIDGE_PLANK, max(1.0, a * 0.04))
    val rail = max(1.0, a * 0.06)
    for (sb in doubleArrayOf(1.0, -1.0)) {
        plank += line(listOf(cnr(-1.0, sb, 0.42), cnr(1.0, sb, 0.42)), BRIDGE_RAIL, rail)
        plank += line(listOf(cnr(-1.0, sb, 0.12), cnr(-1.0, sb, 0.42)), BRIDGE_RAIL, rail)
        plank += line(listOf(cnr(1.0, sb, 0.12), cnr(1.0, sb, 0.42)), BRIDGE_RAIL, rail)
    }
    return plank
}

// ---- 미리보기 ----

@Preview(name = "지형 10종 · 각 지형 첫 단계")
@Composable
private fun IslandZonesPreview() {
    PreviewScreen {
        for (row in 0 until 2) {
            Row {
                for (zone in row * 5 until row * 5 + 5) {
                    Island(
                        stage = zone * 3 + 1,
                        modifier = Modifier.size(64.dp),
                        pad = StageNodeState.CURRENT,
                    )
                }
            }
        }
    }
}

@Preview(name = "같은 지형 · 단계마다 다른 섬")
@Composable
private fun IslandStagesPreview() {
    PreviewScreen {
        Row {
            for (stage in 4..6) Island(stage = stage, modifier = Modifier.size(110.dp), pad = StageNodeState.DONE)
        }
        Row {
            for (stage in listOf(22, 23, 24)) Island(stage = stage, modifier = Modifier.size(110.dp), pad = StageNodeState.NEXT)
        }
    }
}

@Preview(name = "자세히 · 지도 · 타일")
@Composable
private fun IslandDetailPreview() {
    PreviewScreen {
        Row {
            Island(stage = 9, modifier = Modifier.size(120.dp), pad = StageNodeState.CURRENT)
            Island(stage = 9, modifier = Modifier.size(120.dp), detail = IslandDetail.MAP, pad = StageNodeState.LOCKED)
            Island(stage = 9, modifier = Modifier.size(64.dp), detail = IslandDetail.MINI)
        }
    }
}
