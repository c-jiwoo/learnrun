package com.learnrun.feature.records.distance.scene

import com.learnrun.core.domain.records.ComparisonUnit
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.math.sin

// 누적 거리 장면의 배치 계산. 시안(distance-strip2)의 layout·markerX·flightY 등을 그대로 옮겼다.
// 좌표 1단위는 1dp이고 Android 의존이 없어 단위 테스트로 값을 확인한다.

/** 장면에 세우는 비교 대상. [fallbackName]·[unit]은 카탈로그에 이 키가 없을 때만 문구에 쓴다. */
internal data class SceneTarget(
    val key: String,
    val meters: Double,
    val fallbackName: String,
    val unit: ComparisonUnit,
)

/** 장면 순서대로 놓은 18개. 키와 거리는 ComparisonTargetCatalog(2026-11-11)와 같다. */
internal val SceneTargets: List<SceneTarget> =
    listOf(
        SceneTarget("EIFFEL_TOWER", 330.0, "에펠탑 높이", ComparisonUnit.COUNT),
        SceneTarget("HALLASAN", 1_950.0, "한라산 높이", ComparisonUnit.COUNT),
        SceneTarget("EVEREST", 8_850.0, "에베레스트 높이", ComparisonUnit.COUNT),
        SceneTarget("MARIANA_TRENCH", 10_994.0, "마리아나 해구 깊이", ComparisonUnit.COUNT),
        SceneTarget("PANAMA_CANAL", 82_000.0, "파나마 운하", ComparisonUnit.TIMES),
        SceneTarget("LONGEST_BRIDGE", 164_800.0, "세계에서 가장 긴 다리", ComparisonUnit.COUNT),
        SceneTarget("JEJU_OLLE", 437_000.0, "제주 올레길 완주", ComparisonUnit.TIMES),
        SceneTarget("CAMINO_DE_SANTIAGO", 800_000.0, "산티아고 순례길", ComparisonUnit.TIMES),
        SceneTarget("SAHARA_CROSSING", 1_800_000.0, "사하라 사막 횡단", ComparisonUnit.TIMES),
        SceneTarget("USA_CROSSING", 3_940_000.0, "미국 대륙 횡단", ComparisonUnit.TIMES),
        SceneTarget("KOREA_COASTLINE", 4_544_000.0, "대한민국 둘레", ComparisonUnit.LAPS),
        SceneTarget("EARTH_CORE", 6_371_000.0, "지구 중심까지", ComparisonUnit.TIMES),
        SceneTarget("GREAT_WALL", 8_852_000.0, "만리장성", ComparisonUnit.TIMES),
        SceneTarget("TRANS_SIBERIAN", 9_289_000.0, "시베리아 횡단 열차", ComparisonUnit.TIMES),
        SceneTarget("POLE_TO_POLE", 20_004_000.0, "북극에서 남극까지", ComparisonUnit.TIMES),
        SceneTarget("GEO_SATELLITE", 35_786_000.0, "천리안 위성 높이", ComparisonUnit.COUNT),
        SceneTarget("EARTH_LAP", 40_075_000.0, "지구 한 바퀴", ComparisonUnit.LAPS),
        SceneTarget("MOON", 384_400_000.0, "달까지 거리", ComparisonUnit.TIMES),
    )

internal data class SceneSlot(
    val index: Int,
    val target: SceneTarget,
    val x: Float,
    /** 하늘에 띄우는 대상의 가운데 높이. null이면 섬 위에 세운다. */
    val skyY: Float?,
) {
    val key: String get() = target.key
    val meters: Double get() = target.meters
}

/** 떠 있는 섬 하나. 앞 모서리 y가 [yF], 뒤 모서리 y가 [yB]이고 [zone]은 지형 색 순서(강변~설원)다. */
internal data class SceneIsland(
    val first: Int,
    val last: Int,
    val xL: Float,
    val xR: Float,
    val yF: Float,
    val yB: Float,
    val zone: Int,
) {
    val mid: Float get() = (yF + yB) / 2
}

internal data class ScenePoint(
    val x: Float,
    val y: Float,
)

internal data class SceneStar(
    val x: Float,
    val y: Float,
    val radius: Float,
    val alpha: Float,
)

internal enum class SlotState { DONE, NEXT, LATER }

/** 아래 표시줄 종류. NEXT는 내 위치 기준 다음 대상, LEFT·OVER는 눌러 본 대상 기준이다. */
internal enum class GoalKind { NEXT, LEFT, OVER }

internal data class GoalInfo(
    val kind: GoalKind,
    val km: String,
    val progress: Float,
)

@Suppress("TooManyFunctions")
internal class DistanceSceneLayout(
    targets: List<SceneTarget> = SceneTargets,
) {
    val slots: List<SceneSlot>
    val width: Float
    val islands: List<SceneIsland>
    val groundEnd: Float

    /** 섬 윗면 길의 꺾인 점들. 섬마다 왼쪽 끝·오른쪽 끝 두 점이다. */
    val path: List<ScenePoint>

    init {
        var x = X0
        slots =
            targets.mapIndexed { i, t ->
                if (i > 0) x += SLOT_W + max(extraGap(t.key), extraGap(targets[i - 1].key))
                SceneSlot(i, t, x, SKY_Y[t.key])
            }
        width = slots.last().x + END_MARGIN
        islands =
            ISLAND_DEFS.map { (a, b, dy, zone) ->
                // 섬 끝에 넓은 아이콘이 오면 섬도 늘려 아이콘이 섬 밖으로 삐져나오지 않게 한다. 첫 섬은 장면 왼쪽 끝부터 땅이 보이게 한다.
                val xL = if (a == 0) FIRST_ISLAND_LEFT else slots[a].x - if (slots[a].key in WIDE_KEYS) WIDE_LEFT else LEFT
                val xR = slots[b].x + if (slots[b].key in WIDE_KEYS) WIDE_RIGHT else RIGHT
                val yF = G + ISLAND_DROP + dy
                SceneIsland(a, b, xL, xR, yF, yF - ISLAND_DEPTH, zone)
            }
        groundEnd = islands.last().xR + DX
        path = islands.flatMap { listOf(ScenePoint(it.xL + DX * LANE + 4, laneY(it)), ScenePoint(it.xR + DX * LANE - 4, laneY(it))) }
    }

    val pathStartX: Float get() = path.first().x

    /** 섬 윗면에서 길이 지나는 높이. 앞 모서리에서 [LANE]만큼 뒤로 들어간다. */
    fun laneY(island: SceneIsland): Float = island.yF - (island.yF - island.yB) * LANE + 1

    fun islandAt(x: Float): SceneIsland? = islands.find { x >= it.xL && x <= it.xR + DX }

    /** 대상·소품을 세우는 바닥 높이. */
    fun baseY(x: Float): Float = islandAt(x)?.let { it.mid - 1 } ?: G

    fun pathY(x: Float): Float {
        if (x <= path.first().x) return path.first().y
        for (i in 0 until path.size - 1) {
            val a = path[i]
            val b = path[i + 1]
            if (x <= b.x) return a.y + (b.y - a.y) * ((x - a.x) / (b.x - a.x))
        }
        return path.last().y
    }

    fun isFlying(x: Float): Boolean = x > groundEnd

    /** 마지막 섬 길 끝에서 이륙해 [FLY_Y]까지 부드럽게 오르는 정도(0~1). */
    fun liftEase(x: Float): Float {
        val t = ((x - groundEnd) / LIFT_SPAN).coerceIn(0f, 1f)
        return t * t * (3 - 2 * t)
    }

    /** 우주 구간 비행 높이. 땅 위에서는 길 높이와 같다. */
    fun flightY(x: Float): Float {
        if (x <= groundEnd) return pathY(x)
        val y0 = pathY(groundEnd)
        val e = liftEase(x)
        return y0 + (FLY_Y - y0) * e + sin((x - groundEnd) / FLY_WAVE) * FLY_AMPLITUDE * e
    }

    /** 비행 자국은 발끝이 아니라 몸통 높이를 지난다. */
    fun trailY(x: Float): Float = flightY(x) - TRAIL_LIFT * liftEase(x)

    /** 마스코트 발이 닿는 높이. */
    fun mascotY(x: Float): Float = if (isFlying(x)) flightY(x) else pathY(x)

    /** 누적 거리 → 장면 x. 대상 사이는 실제 거리 비율대로 놓는다. */
    fun markerX(total: Double): Float {
        val start = pathStartX
        val first = slots.first()
        if (total <= 0) return start
        if (total < first.meters) return start + (first.x - start) * (total / first.meters).toFloat()
        for (i in 0 until slots.size - 1) {
            val a = slots[i]
            val b = slots[i + 1]
            if (total < b.meters) return a.x + (b.x - a.x) * ((total - a.meters) / (b.meters - a.meters)).toFloat()
        }
        return slots.last().x
    }

    /** 장면 x → 누적 거리([markerX]의 역함수). 달리는 마스코트에 맞춰 숫자를 올릴 때 쓴다. */
    fun metersAtX(x: Float): Double {
        val start = pathStartX
        val first = slots.first()
        if (x <= start) return 0.0
        if (x < first.x) return first.meters * (x - start) / (first.x - start)
        for (i in 0 until slots.size - 1) {
            val a = slots[i]
            val b = slots[i + 1]
            if (x < b.x) return a.meters + (b.meters - a.meters) * (x - a.x) / (b.x - a.x)
        }
        return slots.last().meters
    }

    /** 아직 못 간 첫 대상. 다 지났으면 -1. */
    fun nextSlotIndex(total: Double): Int = slots.indexOfFirst { it.meters > total }

    fun slotState(
        index: Int,
        total: Double,
    ): SlotState {
        val n = nextSlotIndex(total)
        return when {
            n == -1 || index < n -> SlotState.DONE
            index == n -> SlotState.NEXT
            else -> SlotState.LATER
        }
    }

    /** 내 위치 문구의 대상: 마지막으로 지난 대상, 하나도 못 지났으면 첫 대상. */
    fun homeKey(total: Double): String {
        val n = nextSlotIndex(total)
        val i = if (n == -1) slots.lastIndex else n - 1
        return slots[max(0, i)].key
    }

    /** [from] 이하에서 마지막으로 지난 대상. 달려오기 전 문구에 쓴다. */
    fun lastPassedKey(from: Double): String = (slots.lastOrNull { it.meters <= from } ?: slots.first()).key

    fun slotOf(key: String): SceneSlot? = slots.find { it.key == key }

    /** 다음 대상까지 남은 거리와 지난 대상~다음 대상 구간 진행률. 다 지났으면 null. */
    fun goal(total: Double): GoalInfo? {
        val n = nextSlotIndex(total)
        if (n == -1) return null
        val target = slots[n]
        val prev = if (n > 0) slots[n - 1].meters else 0.0
        val progress = ((total - prev) / (target.meters - prev)).coerceIn(0.0, 1.0)
        return GoalInfo(GoalKind.NEXT, kmLeftText((target.meters - total) / 1_000), progress.toFloat())
    }

    /** 눌러 본 대상 기준: 아직이면 남은 거리와 출발점부터의 비율, 지났으면 더 달린 거리와 가득 찬 막대. */
    fun focusGoal(
        key: String,
        total: Double,
    ): GoalInfo {
        val target = slotOf(key) ?: return goal(total) ?: GoalInfo(GoalKind.OVER, kmLeftText(0.0), 1f)
        return if (total < target.meters) {
            GoalInfo(GoalKind.LEFT, kmLeftText((target.meters - total) / 1_000), (total / target.meters).toFloat())
        } else {
            GoalInfo(GoalKind.OVER, kmLeftText((total - target.meters) / 1_000), 1f)
        }
    }

    /** 장면 가운데가 [centerX]일 때 화면 안에 다 보이는 대상과 '나' 양옆 대상. 내 위치에서 카드를 누를 때 차례로 돈다. */
    fun visibleKeys(
        total: Double,
        centerX: Float,
        viewport: Float,
    ): List<String> {
        val half = viewport / 2 - VISIBLE_INSET
        val n = nextSlotIndex(total)
        val around = setOf(n - 1, if (n == -1) slots.lastIndex else n).filter { it >= 0 }
        return slots.filter { it.index in around || abs(it.x - centerX) <= half }.map { it.key }
    }

    fun nextInCycle(
        keys: List<String>,
        current: String?,
    ): String? {
        if (keys.isEmpty()) return null
        val i = keys.indexOf(current)
        return keys[(i + 1) % keys.size]
    }

    fun nearestSlotKey(centerX: Float): String = slots.minBy { abs(it.x - centerX) }.key

    /** 내 위치가 가운데 오는 스크롤 위치(장면 단위). */
    fun homeScroll(
        total: Double,
        viewport: Float,
    ): Float = centeredScroll(markerX(total), viewport)

    fun centeredScroll(
        x: Float,
        viewport: Float,
    ): Float = (x - viewport / 2).coerceIn(0f, max(0f, width - viewport))

    /** 스냅 지점: 대상마다 + '나' 위치. '나'도 있어야 내 위치로 맞춘 뒤 가까운 아이콘으로 다시 끌려가지 않는다. */
    fun snapXs(total: Double): List<Float> = slots.map { it.x } + markerX(total)

    /** 지난번 보여 준 거리 이후 처음 지난 대상. */
    fun newlyPassed(
        from: Double,
        to: Double,
    ): List<String> = slots.filter { it.meters > from && it.meters <= to }.map { it.key }

    /** 이번 달리기가 짧아도 달리는 모습이 보이게 최소 [RUN_MIN_BACK] 뒤에서 출발한다. */
    fun runStartX(
        from: Double,
        to: Double,
    ): Float = max(pathStartX, min(markerX(from), markerX(to) - RUN_MIN_BACK))

    fun runDurationMillis(
        from: Double,
        to: Double,
    ): Int = ((markerX(to) - runStartX(from, to)) * RUN_MILLIS_PER_UNIT).roundToInt().coerceIn(RUN_MIN_MILLIS, RUN_MAX_MILLIS)

    /** 첫 진입 때 마스코트가 달려 들어오는 출발점. */
    fun runInStartX(total: Double): Float = max(pathStartX, markerX(total) - RUN_IN_BACK)

    /** 슬롯머신 문구가 굴러가며 보여 줄, 누적 거리와 가까운 대상들(거리 비의 로그가 작은 순). */
    fun nearKeys(
        total: Double,
        count: Int = 5,
    ): List<String> {
        val base = max(total, 1.0)
        return slots.sortedBy { abs(ln(it.meters / base)) }.take(count).map { it.key }
    }

    // 별: 땅이 끝나 갈수록 짙어지고, 우주 구간은 아래쪽까지 채운다. 시드가 고정이라 늘 같은 하늘이다.
    val stars: List<SceneStar> by lazy {
        val result = mutableListOf<SceneStar>()
        val r = SeededRandom(STAR_SEED)
        val fadeFrom = islands[islands.size - 2].xL
        repeat(STAR_COUNT) {
            val x = r.next() * width
            val y = r.next() * (G - 20)
            val op = ((x - fadeFrom) / (groundEnd - fadeFrom)).coerceIn(0f, 1f)
            if (op > MIN_STAR_ALPHA && (x > groundEnd || y < G - 70)) {
                val radius = 0.6f + r.next() * 1.1f
                result += SceneStar(x, y, radius, op * (0.5f + r.next() * 0.5f))
            }
        }
        val r2 = SeededRandom(SPACE_STAR_SEED)
        val spaceW = width - groundEnd
        repeat((spaceW / SPACE_STAR_SPACING).roundToInt()) {
            val x = groundEnd + r2.next() * spaceW
            val y = (G - 20) + r2.next() * (H - G + 14)
            val op = min(1f, (x - groundEnd) / 60)
            if (op > MIN_STAR_ALPHA) {
                val radius = 0.6f + r2.next() * 1.1f
                result += SceneStar(x, y, radius, op * (0.5f + r2.next() * 0.5f))
            }
        }
        result
    }

    /** 섬 아래로 뾰족하게 내려오는 바위 테두리. [k]는 섬 순서라 섬마다 들쭉날쭉이 다르다. */
    fun rockOutline(
        island: SceneIsland,
        k: Int,
    ): List<ScenePoint> {
        val (xL, xR, yF) = Triple(island.xL, island.xR, island.yF)
        val n = max(3, ((xR - xL) / 48).roundToInt())
        val points = mutableListOf(ScenePoint(xL, yF + BAND))
        for (i in 0 until n) {
            val tipX = xL + (xR - xL) * (i + 0.5f) / n
            val depth = 16 + ((i * 7 + k * 3) % 3) * 8 + if (i == n / 2) 18 else 0
            points += ScenePoint(tipX, yF + BAND + depth)
            points += if (i == n - 1) ScenePoint(xR, yF + BAND) else ScenePoint(xL + (xR - xL) * (i + 1) / n, yF + BAND + 5)
        }
        return points
    }

    /** 비행 자국 점들. 마지막 섬 끝 조금 앞에서 장면 끝 앞까지. */
    val flightTrail: List<ScenePoint> by lazy {
        val points = mutableListOf<ScenePoint>()
        var x = groundEnd - 8
        while (x <= width - 30) {
            points += ScenePoint(x, trailY(x))
            x += 6
        }
        points
    }

    /** 섬마다 양 끝 근처와 첫 섬 안쪽 하나에 지형 소품을 세운다. */
    val decoXs: List<Float> by lazy { islands.flatMap { listOf(it.xL + 24, it.xR + 4) } + (islands.first().xL + 82) }

    companion object {
        const val SLOT_W = 148f
        const val X0 = 190f
        const val END_MARGIN = 190f
        const val H = 230f
        const val G = 150f
        const val DX = 20f
        const val BAND = 14f
        const val LANE = 0.16f
        const val FLY_Y = 128f
        const val TRAIL_LIFT = 21f
        const val MASCOT = 46f
        const val LABEL_ROW = 34f
        const val LABEL_WIDTH = 112f
        const val HOME_TOLERANCE = 40f
        const val RUN_IN_MILLIS = 1_400
        private const val LIFT_SPAN = 110f
        private const val FLY_WAVE = 64f
        private const val FLY_AMPLITUDE = 5f
        private const val ISLAND_DROP = 12f
        private const val ISLAND_DEPTH = 24f
        private const val FIRST_ISLAND_LEFT = 22f
        private const val LEFT = 60f
        private const val RIGHT = 44f
        private const val WIDE_LEFT = 74f
        private const val WIDE_RIGHT = 62f
        private const val VISIBLE_INSET = 24f
        private const val RUN_MIN_BACK = 110f
        private const val RUN_IN_BACK = 150f
        private const val RUN_MILLIS_PER_UNIT = 6f
        private const val RUN_MIN_MILLIS = 1_600
        private const val RUN_MAX_MILLIS = 2_600
        private const val STAR_SEED = 7L
        private const val SPACE_STAR_SEED = 11L
        private const val STAR_COUNT = 110
        private const val SPACE_STAR_SPACING = 16f
        private const val MIN_STAR_ALPHA = 0.02f

        private val WIDE_KEYS = setOf("HALLASAN", "EVEREST", "TRANS_SIBERIAN", "GREAT_WALL", "LONGEST_BRIDGE")
        private val EXTRA_GAP =
            mapOf(
                "MARIANA_TRENCH" to 30f,
                "PANAMA_CANAL" to 30f,
                "LONGEST_BRIDGE" to 16f,
                "GREAT_WALL" to 16f,
                "HALLASAN" to 34f,
                "EVEREST" to 34f,
                "TRANS_SIBERIAN" to 16f,
                "GEO_SATELLITE" to 16f,
                "EARTH_LAP" to 16f,
                "MOON" to 16f,
            )
        private val SKY_Y = mapOf("GEO_SATELLITE" to 90f, "EARTH_LAP" to 112f, "MOON" to 106f)

        // [첫 칸, 끝 칸, 높낮이, 지형 색 순서]. 섬 다섯 개에 세 칸씩, 남은 셋은 우주다.
        private val ISLAND_DEFS =
            listOf(
                IslandDef(0, 2, 0f, 0),
                IslandDef(3, 5, -8f, 1),
                IslandDef(6, 8, 6f, 2),
                IslandDef(9, 11, -4f, 3),
                IslandDef(12, 14, 4f, 4),
            )

        private fun extraGap(key: String): Float = EXTRA_GAP[key] ?: 0f
    }
}

private data class IslandDef(
    val first: Int,
    val last: Int,
    val dy: Float,
    val zone: Int,
)

/** 시안의 rng(seed)와 같은 Park–Miller 난수. */
private class SeededRandom(
    private var seed: Long,
) {
    fun next(): Float {
        seed = seed * 16_807 % 2_147_483_647
        return (seed.toDouble() / 2_147_483_647).toFloat()
    }
}

/** 큰 숫자: 192,200.00처럼 천 단위 쉼표와 소수 둘째 자리. */
internal fun totalKmText(meters: Double): String = String.format(Locale.KOREA, "%,.2f", meters / 1_000)

/** 남은·더 달린 거리: 100km 이상은 정수(쉼표), 10km 이상은 소수 한 자리, 그 밑은 두 자리. */
internal fun kmLeftText(km: Double): String =
    when {
        km >= 100 -> String.format(Locale.KOREA, "%,d", km.roundToLong())
        km >= 10 -> String.format(Locale.KOREA, "%.1f", km)
        else -> String.format(Locale.KOREA, "%.2f", km)
    }

/** 아이콘 밑 라벨의 대상 거리. 10~100km는 소수 한 자리이되 .0은 뗀다. */
internal fun kmLabelText(meters: Double): String {
    val km = meters / 1_000
    return when {
        km >= 1_000 -> {
            String.format(Locale.KOREA, "%,d", km.roundToLong())
        }

        km >= 100 -> {
            km.roundToLong().toString()
        }

        km >= 10 -> {
            val tenths = (km * 10).roundToLong()
            if (tenths % 10 == 0L) (tenths / 10).toString() else String.format(Locale.KOREA, "%.1f", tenths / 10.0)
        }

        else -> {
            String.format(Locale.KOREA, "%.2f", km)
        }
    }
}

/**
 * 이름 줄 높이(dp 값). 기본은 [DistanceSceneLayout.LABEL_ROW]이고, 이름·거리 두 줄을 잰 높이([textDp])와 위 여백([top])이
 * 그보다 크면 그만큼 늘린다. 고정 높이로 두면 시스템 글꼴 1.1배부터 거리 글자가 잘린다.
 */
internal fun labelRowHeight(
    textDp: Float,
    top: Float,
): Float = max(DistanceSceneLayout.LABEL_ROW, top + textDp)

/**
 * 이름 칸 왼쪽 끝(px). 대상 가운데([center]) 아래에 두되, 가운데가 보이는 동안에는 칸 전체가 보이는 영역 안에 들어오게 민다.
 * 가운데가 영역 밖으로 나가면 나간 거리의 두 배만큼 따라 나가, 반 칸을 더 가면 원래 자리로 돌아온다. 경계에서 위치가 튀지 않는다.
 */
internal fun labelLeft(
    center: Float,
    width: Float,
    scroll: Float,
    viewport: Float,
): Float {
    val left = center - width / 2
    if (viewport <= 0f || width >= viewport) return left
    val end = scroll + viewport
    val min = minOf(scroll, 2 * center - scroll)
    val max = maxOf(end - width, 2 * center - end - width)
    return left.coerceIn(min, max)
}
