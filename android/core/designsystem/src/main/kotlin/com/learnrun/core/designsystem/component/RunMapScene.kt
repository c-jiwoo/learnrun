package com.learnrun.core.designsystem.component

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.font.FontWeight
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

// 디자인 캔버스 `AllRunMap`(maplib/map.js)의 가상 강변 동네 지도를 그대로 옮긴 것이다.
// 세계 좌표 u는 강을 따라 동쪽, v는 강을 가로질러 남쪽이고 단위는 m다. 화면 좌표는 dp 단위로 낸다.
// 아래 색·거리 값은 지도 그림 데이터라 토큰으로 빼지 않는다.

private val MapLand = Color(0xFFF2F0EB)
private val MapBuilding = Color(0xFFE3DFD6)
private val MapBuildingLine = Color(0xFFD2CDC2)
private val MapApartment = Color(0xFFE6E2EC)
private val MapApartmentLine = Color(0xFFCFC9D9)
private val MapPark = Color(0xFFCDE7BF)
private val MapParkLine = Color(0xFFB6D9A6)
private val MapField = Color(0xFFBFE0AE)
private val MapSchool = Color(0xFFF2EADB)
private val MapWater = Color(0xFFAAD3EE)
private val MapWaterLine = Color(0xFF90C2E4)
private val MapSand = Color(0xFFEFE6CF)
private val MapWhite = Color(0xFFFFFFFF)
private val MapRoadLine = Color(0xFFD6DAE0)
private val MapMajorRoad = Color(0xFFFFE6A3)
private val MapMajorRoadLine = Color(0xFFE4BE6E)
private val MapTrailLine = Color(0xFFB5D7A4)
private val MapTree = Color(0xFFA9D493)
private val MapBridgeLine = Color(0xFFC9CED6)
private val MapLabelText = Color(0xFF6B7280)
private val MapWaterText = Color(0xFF4C87B6)
private val MapParkText = Color(0xFF4D8A3D)
private val MapMajorRoadText = Color(0xFF7A5A12)
private val MapPlaceText = Color(0xFF868B95)
internal val MapPinShadow = Color(0x38141A2E)

private const val TREE_ALPHA = 0.9f

/** 지도 바닥색. 지도를 다 그리기 전 바탕으로도 쓴다. */
internal val RunMapLand = MapLand

// 지도를 강 방향으로 살짝 돌려 그린다(rad).
private const val TILT = -0.12
private val TILT_COS = cos(TILT)
private val TILT_SIN = sin(TILT)

// 강 폭과 강 가운데 선에서 각 길까지의 거리(m).
private const val RIVER_WIDTH = 260.0
private const val GRID_U = 210.0
private const val GRID_V = 150.0
private const val NORTH0 = -238.0
private const val SOUTH0 = 222.0
private const val MAP_SEED = 7

// 달리기 화면 지도 축척(dp/m). 원본 zoom 기본값이다.
private const val ZOOM = 0.19
private const val PAD_SIDE = 34.0

private fun riverCenter(u: Double) = 38 * sin(u / 640 + 0.6) + 14 * sin(u / 260 + 1.7)

private fun roadNorth(u: Double) = riverCenter(u) - 238

private fun roadSouth(u: Double) = riverCenter(u) + 222

private fun pathNorth1(u: Double) = riverCenter(u) - 196

private fun pathNorth2(u: Double) = riverCenter(u) - 152

private fun pathSouth(u: Double) = riverCenter(u) + 166

private class Bridge(
    val u: Double,
    val name: String,
)

/** 지도 위 길·건물 한 덩어리. 좌표는 dp다. */
internal class MapShape(
    val path: Path,
    val fill: Color? = null,
    val stroke: Color? = null,
    val strokeWidth: Float = 0f,
    val dash: FloatArray? = null,
    val alpha: Float = 1f,
    val cap: StrokeCap = StrokeCap.Round,
)

/** 지도 이름표. [x]는 글자 가운데, [y]는 글자 기준선이다. 크기는 모두 dp다. */
internal class MapLabel(
    val x: Float,
    val y: Float,
    val text: String,
    val fontSize: Float,
    val weight: FontWeight,
    val fill: Color,
    val halo: Color?,
    val haloWidth: Float,
    val rotation: Float,
    val letterSpacing: Float,
)

/** 다 그린 지도. [me]는 지금 위치(dp), [heading]은 진행 방향(rad)이다. */
internal class RunMapScene(
    val shapes: List<MapShape>,
    val labels: List<MapLabel>,
    val me: Offset,
    val heading: Float,
    // 1km 표시 동그라미 가운데(dp). 1km부터 차례로 둔다.
    val kilometers: List<Offset> = emptyList(),
)

/** 경로·핀에 쓰는 테마 색. */
internal data class RunMapPalette(
    val paceInRange: Color,
    val paceFast: Color,
    val paceSlow: Color,
    val weak: Color,
    val intervalFast: Color,
    val intervalEasy: Color,
    val warmup: Color,
    val start: Color,
    val kilometer: Color,
) {
    fun of(pace: RunMapPace): Color =
        when (pace) {
            RunMapPace.IN_RANGE -> paceInRange
            RunMapPace.FAST -> paceFast
            RunMapPace.SLOW -> paceSlow
            RunMapPace.WEAK_GPS -> weak
            RunMapPace.INTERVAL_FAST -> intervalFast
            RunMapPace.INTERVAL_EASY -> intervalEasy
            RunMapPace.WARMUP -> warmup
        }
}

/** 지도에 쓰는 지명. 문구라 strings.xml에서 받는다. */
internal data class RunMapNames(
    val river: String,
    val riversideRoad: String,
    val park: String,
    val townNorth: String,
    val townSouth: String,
    val streetNorth: String,
    val bridgeWest: String,
    val bridgeEast: String,
)

private data class Pt(
    val u: Double,
    val v: Double,
)

// JS Math.round와 같게 .5는 올린다.
private fun jsRound(n: Double) = floor(n + 0.5)

private fun r1(n: Double) = jsRound(n * 10) / 10

private fun clamp(
    n: Double,
    a: Double,
    b: Double,
) = max(a, min(b, n))

/** 원본과 같은 mulberry32 난수. 같은 시드면 같은 지도가 나온다. */
private class Mulberry32(
    seed: Int,
) {
    private var a = seed

    fun next(): Double {
        a += 0x6D2B79F5
        var t = (a xor (a ushr 15)) * (1 or a)
        t = (t + (t xor (t ushr 7)) * (61 or t)) xor t
        return ((t xor (t ushr 14)).toLong() and 0xFFFFFFFFL).toDouble() / 4294967296.0
    }
}

private fun cellRng(
    i: Int,
    j: Int,
    s: Int,
) = Mulberry32((i.toLong() * 73856093).toInt() xor (j.toLong() * 19349663).toInt() xor (s.toLong() * 83492791).toInt())

private fun gridU(i: Int) = i * GRID_U + (cellRng(i, 7, 11).next() - 0.5) * 60

// 길 함수를 따라 u0→u1을 st m 간격으로 찍는다.
private fun along(
    fn: (Double) -> Double,
    u0: Double,
    u1: Double,
    st: Double = 10.0,
): List<Pt> {
    val n = max(1, jsRound(abs(u1 - u0) / st).toInt())
    return (0..n).map { k ->
        val u = u0 + (u1 - u0) * k / n
        Pt(u, fn(u))
    }
}

private fun across(
    u: Double,
    va: Double,
    vb: Double,
): List<Pt> {
    val n = max(1, jsRound(abs(vb - va) / 10).toInt())
    return (0..n).map { k -> Pt(u, va + (vb - va) * k / n) }
}

private fun length(pts: List<Pt>): Double {
    var d = 0.0
    for (k in 1 until pts.size) d += hypot(pts[k].u - pts[k - 1].u, pts[k].v - pts[k - 1].v)
    return d
}

private fun join(vararg parts: List<Pt>): List<Pt> {
    val out = mutableListOf<Pt>()
    parts.forEach { p -> out += if (out.isEmpty()) p else p.drop(1) }
    return out
}

// 강변 반환 코스: 안쪽 길로 동쪽, 반환점에서 물가 길로 건너와 서쪽으로 돌아온다.
private fun outAndBack(
    distance: Double,
    u0: Double,
): List<Pt> {
    fun course(ut: Double) = join(along(::pathNorth1, u0, ut), across(ut, pathNorth1(ut), pathNorth2(ut)), along(::pathNorth2, ut, u0 + 90))
    var lo = u0 + 100
    var hi = u0 + distance
    var ut = lo
    repeat(40) {
        ut = (lo + hi) / 2
        if (length(course(ut)) > distance) hi = ut else lo = ut
    }
    return course(ut)
}

private class PaceSpan(
    val from: Double,
    val to: Double,
    val pace: RunMapPace,
)

private fun paceByDistance(
    distance: Double,
    chunk: Double,
    spans: List<PaceSpan>,
    base: RunMapPace,
): List<RunMapPace> {
    val n = ceil(distance / chunk).toInt()
    return (0 until n).map { k ->
        val m = (k + 0.5) * chunk
        spans.firstOrNull { m >= it.from && m < it.to }?.pace ?: base
    }
}

private class Course(
    val pts: List<Pt>,
    val chunk: Double,
    val pace: List<RunMapPace>,
)

private fun course(route: RunMapRoute): Course =
    when (route) {
        // 오늘 6단계 기록 도전: 2.88km 반환 코스, 범위 안 약 75%
        RunMapRoute.OUT_AND_BACK -> {
            val pts = outAndBack(2880.0, -150.0)
            val spans =
                listOf(
                    PaceSpan(0.0, 200.0, RunMapPace.FAST),
                    PaceSpan(2000.0, 2400.0, RunMapPace.SLOW),
                    PaceSpan(2600.0, 2700.0, RunMapPace.FAST),
                )
            Course(pts, 100.0, paceByDistance(length(pts), 100.0, spans, RunMapPace.IN_RANGE))
        }

        // 기록 유지 루프: 새벽교 → 북쪽 강변길 → 누리교 → 남쪽 강변길 → 새벽교, 약 2.6km
        RunMapRoute.LOOP -> {
            val pts =
                join(
                    along(::pathNorth2, 40.0, 1010.0),
                    across(1010.0, pathNorth2(1010.0), pathSouth(1010.0)),
                    along(::pathSouth, 1010.0, 0.0),
                    across(0.0, pathSouth(0.0), pathNorth2(0.0)),
                    along(::pathNorth2, 0.0, 40.0),
                )
            val spans = listOf(PaceSpan(0.0, 300.0, RunMapPace.FAST), PaceSpan(1500.0, 1900.0, RunMapPace.SLOW))
            Course(pts, 100.0, paceByDistance(length(pts), 100.0, spans, RunMapPace.IN_RANGE))
        }

        // 인터벌 26분: 워밍업 5분 → (빠르게 1분 + 천천히 2분) × 6 → 쿨다운 3분, 약 3.12km
        RunMapRoute.INTERVAL -> {
            val pts = outAndBack(3120.0, -420.0)
            val spans = mutableListOf(PaceSpan(0.0, 600.0, RunMapPace.WARMUP))
            var d = 600.0
            repeat(6) {
                spans += PaceSpan(d, d + 150, RunMapPace.INTERVAL_FAST)
                spans += PaceSpan(d + 150, d + 410, RunMapPace.INTERVAL_EASY)
                d += 410
            }
            spans += PaceSpan(d, 3200.0, RunMapPace.WARMUP)
            Course(pts, 10.0, paceByDistance(length(pts), 10.0, spans, RunMapPace.INTERVAL_EASY))
        }
    }

/**
 * 오늘 코스를 [meters]까지 잘라 지도를 만든다. 남은 길은 아직 모르니 그리지 않는다.
 * [width]·[height]·[padTop]·[padBottom]은 dp 값이다.
 */
internal fun buildRunMapScene(
    width: Float,
    height: Float,
    meters: Int,
    route: RunMapRoute,
    paceSpans: List<RunMapPaceSpan>,
    padTop: Float,
    padBottom: Float,
    palette: RunMapPalette,
    names: RunMapNames,
    fit: Boolean = false,
    padSide: Float = PAD_SIDE.toFloat(),
): RunMapScene {
    val base = course(route)
    val cut = max(0, meters).toDouble()
    val pts = mutableListOf(base.pts[0])
    var acc = 0.0
    var i = 1
    while (i < base.pts.size && acc < cut) {
        val a0 = base.pts[i - 1]
        val b0 = base.pts[i]
        val l = hypot(b0.u - a0.u, b0.v - a0.v)
        if (acc + l >= cut) {
            val t = (cut - acc) / (if (l == 0.0) 1.0 else l)
            pts += Pt(a0.u + (b0.u - a0.u) * t, a0.v + (b0.v - a0.v) * t)
            acc = cut
            break
        }
        pts += b0
        acc += l
        i++
    }
    // 출발 전(0m): 출발 지점에 1m짜리 길을 둬서 지도 가운데를 출발 지점에 맞춘다
    if (pts.size < 2 || acc < 1) {
        val p0 = pts[0]
        pts.clear()
        pts += p0
        pts += Pt(p0.u + 1, p0.v)
    }
    val pace =
        if (paceSpans.isNotEmpty()) {
            val spans = paceSpans.map { PaceSpan(it.fromMeters.toDouble(), it.toMeters.toDouble(), it.pace) }
            paceByDistance(max(length(pts), base.chunk), base.chunk, spans, RunMapPace.IN_RANGE)
        } else {
            base.pace
        }
    return RunMapBuilder(
        w = width.toDouble(),
        h = height.toDouble(),
        pts = pts,
        chunk = base.chunk,
        pace = pace,
        showStartPin = cut > 5,
        padTop = padTop.toDouble(),
        padBottom = padBottom.toDouble(),
        palette = palette,
        names = names,
        fit = fit,
        padSide = padSide.toDouble(),
    ).build()
}

private class RunMapBuilder(
    private val w: Double,
    private val h: Double,
    private val pts: List<Pt>,
    private val chunk: Double,
    private val pace: List<RunMapPace>,
    private val showStartPin: Boolean,
    padTop: Double,
    padBottom: Double,
    private val palette: RunMapPalette,
    private val names: RunMapNames,
    fit: Boolean,
    padSide: Double,
) {
    private val s: Double
    private val k: Double
    private val ox: Double
    private val oy: Double
    private val out = mutableListOf<MapShape>()
    private val labels = mutableListOf<MapLabel>()
    private val kilometers = mutableListOf<Offset>()

    init {
        // 화면 맞춤: 경로를 돌린 좌표로 상자를 구해 가운데를 맞춘다
        var bx0 = 1e9
        var by0 = 1e9
        var bx1 = -1e9
        var by1 = -1e9
        pts.forEach { p ->
            val q = rot(p)
            bx0 = min(bx0, q.u)
            by0 = min(by0, q.v)
            bx1 = max(bx1, q.u)
            by1 = max(by1, q.v)
        }
        // fit이면 원본 routeMap처럼 달린 길이 여백 안에 꽉 차게 축척을 정하고, 아니면 달리기 화면 기본 축척을 쓴다
        s =
            if (fit) {
                min((w - padSide * 2) / max(1.0, bx1 - bx0), (h - padTop - padBottom) / max(1.0, by1 - by0))
            } else {
                ZOOM
            }
        k = clamp(s / 0.19, 0.85, 1.6)
        ox = padSide + ((w - padSide * 2) - (bx1 - bx0) * s) / 2 - bx0 * s
        oy = padTop + ((h - padTop - padBottom) - (by1 - by0) * s) / 2 - by0 * s
    }

    private fun rot(p: Pt) = Pt(p.u * TILT_COS - p.v * TILT_SIN, p.u * TILT_SIN + p.v * TILT_COS)

    private fun screen(p: Pt): Pt {
        val q = rot(p)
        return Pt(ox + q.u * s, oy + q.v * s)
    }

    private fun inv(
        sx: Double,
        sy: Double,
    ): Pt {
        val x = (sx - ox) / s
        val y = (sy - oy) / s
        return Pt(x * TILT_COS + y * TILT_SIN, -x * TILT_SIN + y * TILT_COS)
    }

    private fun onScreen(
        pts: List<Pt>,
        m: Double,
    ) = pts.any { p ->
        val q = screen(p)
        q.u > -m && q.u < w + m && q.v > -m && q.v < h + m
    }

    private fun rect(
        u0: Double,
        v0: Double,
        u1: Double,
        v1: Double,
    ) = listOf(Pt(u0, v0), Pt(u1, v0), Pt(u1, v1), Pt(u0, v1))

    private fun line(
        pts: List<Pt>,
        close: Boolean = false,
    ): Path =
        Path().apply {
            pts.forEachIndexed { index, p ->
                val q = screen(p)
                if (index == 0) moveTo(q.u.toFloat(), q.v.toFloat()) else lineTo(q.u.toFloat(), q.v.toFloat())
            }
            if (close) close()
        }

    private fun circle(
        c: Pt,
        r: Double,
    ): Path = Path().apply { addOval(Rect(Offset(c.u.toFloat(), c.v.toFloat()), r.toFloat())) }

    private fun area(
        pts: List<Pt>,
        fill: Color,
        stroke: Color? = null,
        width: Double = 0.0,
    ) {
        out += MapShape(line(pts, close = true), fill = fill, stroke = stroke, strokeWidth = width.toFloat())
    }

    private fun stroke(
        path: Path,
        color: Color,
        width: Double,
        dash: FloatArray? = null,
        cap: StrokeCap = StrokeCap.Round,
    ) {
        out += MapShape(path, stroke = color, strokeWidth = width.toFloat(), dash = dash, cap = cap)
    }

    // 보이는 세계 범위
    private val corners = listOf(inv(0.0, 0.0), inv(w, 0.0), inv(0.0, h), inv(w, h))
    private val u0View = corners.minOf { it.u } - 60
    private val u1View = corners.maxOf { it.u } + 60
    private val v0View = corners.minOf { it.v } - 60
    private val v1View = corners.maxOf { it.v } + 60

    fun build(): RunMapScene {
        out += MapShape(Path().apply { addRect(Rect(0f, 0f, w.toFloat(), h.toFloat())) }, fill = MapLand)
        val rowsN = mutableListOf<Double>()
        val rowsS = mutableListOf<Double>()
        var v = NORTH0 - GRID_V
        while (v > v0View - GRID_V) {
            rowsN += v
            v -= GRID_V
        }
        v = SOUTH0 + GRID_V
        while (v < v1View + GRID_V) {
            rowsS += v
            v += GRID_V
        }
        val i0 = floor(u0View / GRID_U).toInt() - 1
        val i1 = ceil(u1View / GRID_U).toInt() + 1
        drawBlocks(i0, i1, rowsN, rowsS)
        drawStreets(i0, i1, rowsN, rowsS)
        drawRiverside()
        drawMajorRoads()
        drawNames(rowsN)
        val me = drawRoute()
        return RunMapScene(out.toList(), labels.toList(), me.first, me.second, kilometers.toList())
    }

    // 1) 블록 안 건물·공원·학교
    private fun drawBlocks(
        i0: Int,
        i1: Int,
        rowsN: List<Double>,
        rowsS: List<Double>,
    ) {
        class Band(
            val va: Double,
            val vb: Double,
            val j: Int,
            val north: Boolean,
        )

        fun cellsOf(
            lines: List<Double>,
            north: Boolean,
        ) = (0 until lines.size - 1).map { j -> Band(min(lines[j], lines[j + 1]), max(lines[j], lines[j + 1]), j, north) }
        val bands = cellsOf(listOf(NORTH0) + rowsN, true) + cellsOf(listOf(SOUTH0) + rowsS, false)
        for (i in i0 until i1) {
            val ua = gridU(i)
            val ub = gridU(i + 1)
            bands.forEach { band ->
                drawBlock(
                    ua,
                    ub,
                    band.va,
                    band.vb,
                    band.j,
                    band.north,
                    cellRng(
                        i,
                        if (band.north) {
                            band.j
                        } else {
                            100 +
                                band.j
                        },
                        MAP_SEED,
                    ),
                )
            }
        }
    }

    private fun drawBlock(
        ua: Double,
        ub: Double,
        va: Double,
        vb: Double,
        j: Int,
        north: Boolean,
        rng: Mulberry32,
    ) {
        val m = 11.0
        var vTop = va + m
        var vBot = vb - m
        // 강변로에 맞닿은 첫 줄은 강을 따라 굽은 길과 맞도록 v를 길 쪽으로 늘인다
        if (j == 0) {
            if (north) vBot = min(vBot, roadNorth((ua + ub) / 2) - 14) else vTop = max(vTop, roadSouth((ua + ub) / 2) + 14)
        }
        val u0 = ua + m
        val u1 = ub - m
        if (vBot - vTop < 30 || !onScreen(rect(u0, vTop, u1, vBot), 40.0)) return
        val roll = rng.next()
        if (roll < 0.08) {
            area(rect(u0, vTop, u1, vBot), MapPark, MapParkLine, 0.8)
            return
        }
        if (roll < 0.12) {
            area(rect(u0, vTop, u1, vBot), MapSchool, MapBuildingLine, 0.6)
            val fu = (u0 + u1) / 2
            val fv = (vTop + vBot) / 2
            area(rect(fu - 50, fv - 26, fu + 30, fv + 26), MapField, MapWhite, 0.8)
            area(rect(fu + 40, vTop + 10, u1 - 8, vBot - 10), MapBuilding, MapBuildingLine, 0.6)
            return
        }
        // 강변 첫 두 줄(북쪽)은 아파트 단지: 긴 동이 강을 보고 줄지어 선다
        if (north && j <= 1) {
            val rows = max(1, floor((vBot - vTop) / 46).toInt())
            val n = 2 + floor(rng.next() * 2).toInt()
            for (a in 0 until rows) {
                for (b in 0 until n) {
                    val lu = (u1 - u0) / n
                    val su = u0 + b * lu + 6 + rng.next() * 6
                    val eu = su + lu - 16 - rng.next() * 10
                    val sv = vTop + 8 + a * ((vBot - vTop - 16) / rows)
                    val ev = sv + 15 + rng.next() * 4
                    if (eu - su > 18) area(rect(su, sv, eu, ev), MapApartment, MapApartmentLine, 0.7)
                }
            }
            return
        }
        // 나머지는 크고 작은 건물 필지
        val nu = 2 + floor(rng.next() * 2).toInt()
        val nv = 2
        for (a in 0 until nu) {
            for (b in 0 until nv) {
                if (rng.next() < 0.18) continue
                val lu = (u1 - u0) / nu
                val lv = (vBot - vTop) / nv
                val su = u0 + a * lu + 4 + rng.next() * 6
                val sv = vTop + b * lv + 4 + rng.next() * 6
                val eu = su + lu * (0.5 + rng.next() * 0.35)
                val ev = sv + lv * (0.5 + rng.next() * 0.35)
                area(rect(su, sv, eu, ev), MapBuilding, MapBuildingLine, 0.6)
            }
        }
    }

    // 2) 동네 길: 테두리 먼저, 흰 길을 나중에
    private fun drawStreets(
        i0: Int,
        i1: Int,
        rowsN: List<Double>,
        rowsS: List<Double>,
    ) {
        val minor = mutableListOf<List<Pt>>()
        for (i in i0..i1) {
            val u = gridU(i)
            val r = cellRng(i, 3, MAP_SEED)
            val nTop = if (r.next() < 0.85) v0View else NORTH0 - GRID_V * 2
            minor += across(u, nTop, roadNorth(u))
            if (r.next() < 0.8) minor += across(u, roadSouth(u), v1View)
        }
        (rowsN + rowsS).forEach { v -> minor += listOf(Pt(u0View, v), Pt(u1View, v)) }
        val visible =
            minor.filter { m ->
                val mid = Pt((m.first().u + m.last().u) / 2, (m.first().v + m.last().v) / 2)
                onScreen(m + mid, 60.0)
            }
        visible.forEach { stroke(line(it), MapRoadLine, r1(5.2 * k)) }
        visible.forEach { stroke(line(it), MapWhite, r1(3.4 * k)) }
    }

    // 3) 둔치 공원(북·남), 모래톱, 강, 산책로, 나무
    private fun drawRiverside() {
        fun uStep(fn: (Double) -> Double) = along(fn, u0View, u1View, 36.0)

        fun band(
            top: (Double) -> Double,
            bottom: (Double) -> Double,
        ) = uStep(top) + uStep(bottom).reversed()
        area(band({ riverCenter(it) - 226 }, { riverCenter(it) - 128 }), MapPark, MapParkLine, 0.8)
        area(band({ riverCenter(it) + 128 }, { riverCenter(it) + 210 }), MapPark, MapParkLine, 0.8)
        area(band({ riverCenter(it) - 134 }, { riverCenter(it) - 124 }), MapSand)
        area(band({ riverCenter(it) - RIVER_WIDTH / 2 }, { riverCenter(it) + RIVER_WIDTH / 2 }), MapWater, MapWaterLine, 1.0)
        listOf(::pathNorth1, ::pathNorth2, ::pathSouth).forEach { fn ->
            val trail = uStep(fn)
            stroke(line(trail), MapTrailLine, r1(3.2 * k))
            stroke(line(trail), MapWhite, r1(1.9 * k))
        }
        val tr = Mulberry32(MAP_SEED * 31 + 5)
        var u = ceil(u0View / 60) * 60
        while (u < u1View) {
            val c = riverCenter(u)
            listOf(c - 214 to c - 206, c - 175 to c - 170, c + 190 to c + 196).forEach { (b0, b1) ->
                if (tr.next() < 0.55) return@forEach
                val tu = u + tr.next() * 20
                val tv = b0 + tr.next() * (b1 - b0)
                val rr = r1((2.2 + tr.next() * 1.4) * k)
                out += MapShape(circle(screen(Pt(tu, tv)), rr), fill = MapTree, alpha = TREE_ALPHA)
            }
            u += 60
        }
    }

    // 4) 강변 큰길(노란 길)과 다리
    private fun drawMajorRoads() {
        listOf(::roadNorth, ::roadSouth).forEach { fn ->
            val road = along(fn, u0View, u1View, 36.0)
            stroke(line(road), MapMajorRoadLine, r1(8.4 * k))
            stroke(line(road), MapMajorRoad, r1(6 * k))
        }
        bridges().forEach { b ->
            val bridge = listOf(Pt(b.u, roadNorth(b.u)), Pt(b.u, roadSouth(b.u)))
            if (!onScreen(bridge, 30.0)) return@forEach
            stroke(line(bridge), MapBridgeLine, r1(8.2 * k), cap = StrokeCap.Butt)
            stroke(line(bridge), MapWhite, r1(5.6 * k), cap = StrokeCap.Butt)
        }
    }

    private fun bridges() = listOf(Bridge(0.0, names.bridgeWest), Bridge(1010.0, names.bridgeEast))

    private class LabelStyle(
        val fs: Double,
        val weight: FontWeight = FontWeight.Medium,
        val fill: Color = MapLabelText,
        val halo: Color? = MapWhite,
        val haloWidth: Double = 2.6,
        val rotation: Double,
        val letterSpacing: Double = 0.0,
    )

    // 5) 이름표: 경로·핀과 겹치지 않는 첫 후보 자리에 이름을 둔다
    private fun drawNames(rowsN: List<Double>) {
        val deg = r1(TILT * 180 / PI)
        val routeOnScreen = pts.filterIndexed { index, _ -> index % 2 == 0 }.map(::screen)
        val small = r1(8.5 * min(k, 1.25))

        fun lab(
            candidates: List<Pt>,
            text: String,
            o: LabelStyle,
        ) {
            val half = (text.length * o.fs * 0.95 + text.length * o.letterSpacing) / 2
            for (p in candidates) {
                val q = screen(p)
                val vertical = abs(o.rotation) > 45
                val ends =
                    if (vertical) {
                        listOf(
                            Pt(q.u, q.v - half),
                            Pt(q.u, q.v + half),
                        )
                    } else {
                        listOf(Pt(q.u - half, q.v), Pt(q.u + half, q.v))
                    }
                if (ends.any { e -> e.u < 8 || e.u > w - 8 || e.v < 12 || e.v > h - 8 }) continue
                val probe =
                    listOf(
                        q,
                        ends[0],
                        ends[1],
                        Pt((q.u + ends[0].u) / 2, (q.v + ends[0].v) / 2),
                        Pt(
                            (q.u + ends[1].u) / 2,
                            (q.v + ends[1].v) / 2,
                        ),
                    ).map { e -> Pt(e.u, e.v - o.fs * 0.35) }
                if (probe.any { e -> routeOnScreen.any { r -> hypot(r.u - e.u, r.v - e.v) < 9 + o.fs * 0.5 } }) continue
                if (labels.any { l -> abs(l.x - r1(q.u)) < half + 14 && abs(l.y - r1(q.v)) < o.fs + 4 }) continue
                labels +=
                    MapLabel(
                        x = r1(q.u).toFloat(),
                        y = r1(q.v).toFloat(),
                        text = text,
                        fontSize = o.fs.toFloat(),
                        weight = o.weight,
                        fill = o.fill,
                        halo = o.halo,
                        haloWidth = o.haloWidth.toFloat(),
                        rotation = o.rotation.toFloat(),
                        letterSpacing = o.letterSpacing.toFloat(),
                    )
                return
            }
        }

        val uc = inv(w / 2, h / 2).u
        val span = u1View - u0View
        val fractions = listOf(0.12, -0.18, 0.32, -0.34, 0.0, 0.42, -0.06)

        fun at(fn: (Double) -> Double) = fractions.map { f -> Pt(uc + span * f, fn(uc + span * f)) }
        val big = r1(11 * min(k, 1.3))
        val town = r1(10 * min(k, 1.3))
        lab(
            at { riverCenter(it) + 4 },
            names.river,
            // Figma 시안은 강 이름 자간을 넓히지 않는다
            LabelStyle(big, FontWeight.Bold, MapWaterText, halo = null, haloWidth = 0.0, rotation = deg),
        )
        lab(
            at { roadNorth(it) + 2 } + at { roadSouth(it) + 2 },
            names.riversideRoad,
            LabelStyle(small, fill = MapMajorRoadText, halo = MapMajorRoad, haloWidth = 1.5, rotation = deg),
        )
        lab(at { riverCenter(it) + 196 }, names.park, LabelStyle(small, fill = MapParkText, rotation = deg))
        lab(
            at { NORTH0 - GRID_V * 1.6 },
            names.townNorth,
            LabelStyle(town, FontWeight.Bold, MapPlaceText, rotation = deg, letterSpacing = 2.0),
        )
        lab(
            at { SOUTH0 + GRID_V * 1.5 },
            names.townSouth,
            LabelStyle(town, FontWeight.Bold, MapPlaceText, rotation = deg, letterSpacing = 2.0),
        )
        rowsN.getOrNull(1)?.let { row -> lab(at { row + 3 }.reversed(), names.streetNorth, LabelStyle(small, rotation = deg)) }
        bridges().forEach { b ->
            val c = riverCenter(b.u)
            lab(
                listOf(Pt(b.u - 22, c + 60), Pt(b.u - 22, c - 40), Pt(b.u + 22, c + 60)),
                b.name,
                LabelStyle(r1(7.5 * min(k, 1.25)), rotation = r1(deg + 90)),
            )
        }
    }

    // 6) 경로: 10m 간격으로 다시 찍어 거리별 색을 입힌다. 지금 위치와 진행 방향을 돌려준다
    private fun drawRoute(): Pair<Offset, Float> {
        val dense = mutableListOf(pts[0])
        val dist = mutableListOf(0.0)
        for (a in 1 until pts.size) {
            val p = pts[a - 1]
            val q = pts[a]
            val l = hypot(q.u - p.u, q.v - p.v)
            val n = max(1, jsRound(l / 10).toInt())
            for (b in 1..n) {
                dense += Pt(p.u + (q.u - p.u) * b / n, p.v + (q.v - p.v) * b / n)
                dist += dist.last() + l / n
            }
        }
        val stop = dist.last()

        fun at(m: Double): Pt {
            var a = 1
            while (a < dist.size - 1 && dist[a] < m) a++
            val t = (m - dist[a - 1]) / max(1e-6, dist[a] - dist[a - 1])
            return Pt(dense[a - 1].u + (dense[a].u - dense[a - 1].u) * t, dense[a - 1].v + (dense[a].v - dense[a - 1].v) * t)
        }

        fun upto(
            m0: Double,
            m1: Double,
        ): List<Pt> {
            val out = mutableListOf(at(m0))
            dist.forEachIndexed { a, d -> if (d > m0 && d < m1 && a % 3 == 0) out += dense[a] }
            out += at(m1)
            return out
        }

        stroke(line(upto(0.0, stop)), MapWhite, r1(8.6 * k))

        fun cls(m: Double) = pace[clamp(floor(m / chunk), 0.0, (pace.size - 1).toDouble()).toInt()]
        var runStart = 0.0
        var m = chunk
        while (m <= stop + chunk) {
            val e = min(m, stop)
            if (e >= stop || cls(m) != cls(runStart)) {
                val c = cls(runStart)
                val dash = if (c == RunMapPace.WEAK_GPS) floatArrayOf(r1(3 * k).toFloat(), r1(5.5 * k).toFloat()) else null
                stroke(line(upto(runStart, e)), palette.of(c), r1(4.8 * k), dash)
                runStart = e
                if (e >= stop) break
            }
            m += chunk
        }
        drawKilometerMarks(stop, ::at)
        if (showStartPin) drawPin(at(0.0), palette.start, big = true)
        val end = screen(at(stop))
        val prev = screen(at(max(0.0, stop - 25)))
        val me = Pt(r1(end.u), r1(end.v))
        val heading = if (showStartPin) atan2(me.v - prev.v, me.u - prev.u) else 0.0
        return Offset(me.u.toFloat(), me.v.toFloat()) to heading.toFloat()
    }

    // 1km 표시: 반환 코스에서 갈 때·올 때 표시가 겹치면 서로 위아래로 벌린다
    private fun drawKilometerMarks(
        stop: Double,
        at: (Double) -> Pt,
    ) {
        class Mark(
            var c: Pt,
            val n: Int,
        )
        val marks = mutableListOf<Mark>()
        var m = 1000.0
        while (m < stop - 60) {
            var c = screen(at(m))
            val near = marks.firstOrNull { o -> hypot(o.c.u - c.u, o.c.v - c.v) < 16 * k }
            if (near != null) {
                val up = if (near.c.v <= c.v) 1 else -1
                val gap = (16 * k - abs(near.c.v - c.v)) / 2 + 1
                near.c = Pt(near.c.u, near.c.v - up * gap)
                c = Pt(c.u, c.v + up * gap)
            }
            marks += Mark(c, (m / 1000).toInt())
            m += 1000
        }
        marks.forEach { o ->
            kilometers += Offset(o.c.u.toFloat(), o.c.v.toFloat())
            out += MapShape(circle(o.c, r1(6.6 * k)), fill = MapWhite, stroke = palette.kilometer, strokeWidth = r1(1.6 * k).toFloat())
            labels +=
                MapLabel(
                    x = r1(o.c.u).toFloat(),
                    y = r1(o.c.v + 3 * k).toFloat(),
                    text = o.n.toString(),
                    fontSize = r1(8 * k).toFloat(),
                    weight = FontWeight.ExtraBold,
                    fill = palette.kilometer,
                    halo = null,
                    haloWidth = 0f,
                    rotation = 0f,
                    letterSpacing = 0f,
                )
        }
    }

    // 핀: 물방울 모양, 가운데 흰 점
    private fun drawPin(
        p: Pt,
        color: Color,
        big: Boolean,
    ) {
        val q = screen(p)
        val r = r1((if (big) 7.6 else 6.4) * k)
        val cy = q.v - r * 1.65
        val shadow = Path().apply { addOval(Rect(Offset(q.u.toFloat(), q.v.toFloat()), (r * 0.7).toFloat()).scaleHeight(0.4f)) }
        out += MapShape(shadow, fill = MapPinShadow)
        val drop =
            Path().apply {
                moveTo(q.u.toFloat(), q.v.toFloat())
                lineTo((q.u - 0.777 * r).toFloat(), (cy + 0.629 * r).toFloat())
                arcTo(Rect(Offset(q.u.toFloat(), cy.toFloat()), r.toFloat()), PIN_ARC_START, PIN_ARC_SWEEP, false)
                close()
            }
        out += MapShape(drop, fill = color, stroke = MapWhite, strokeWidth = r1(1.8 * k).toFloat())
        out += MapShape(circle(Pt(q.u, cy), r1(r * 0.38)), fill = MapWhite)
    }
}

// 핀 물방울: 왼쪽 아래(−0.777, 0.629)에서 위를 돌아 오른쪽 아래(0.777, 0.629)까지 그리는 큰 호
private val PIN_ARC_START = Math.toDegrees(atan2(0.629, -0.777)).toFloat()
private val PIN_ARC_SWEEP = 180f + 2 * Math.toDegrees(atan2(0.629, 0.777)).toFloat()

/** 세로를 [ratio]만큼 줄인 사각형. 핀 그림자 타원(가로 0.7r, 세로 0.28r)에 쓴다. */
private fun Rect.scaleHeight(ratio: Float): Rect {
    val half = height * ratio / 2
    return Rect(left, center.y - half, right, center.y + half)
}
