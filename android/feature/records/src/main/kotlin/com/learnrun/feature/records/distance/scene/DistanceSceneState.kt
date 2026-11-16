package com.learnrun.feature.records.distance.scene

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.random.Random

/** 아이콘 위에서 한 번 터지는 불꽃. [id]로 같은 대상의 두 번째 불꽃도 따로 그린다. */
internal data class SceneBurst(
    val id: Int,
    val key: String,
)

/**
 * 누적 거리 카드 한 번 보여 주기의 상태와 연출. 숫자·문구 롤링·장면 스크롤·마스코트·표시줄을 한곳에서 움직여
 * 문구와 장면이 늘 같은 대상을 가리키게 한다(시안 tapMode "home", goalFocusMode "focus").
 * [phraseOf]는 (누적 거리, 대상 키) → 비교 문구다. [reduced]면 연출 없이 끝 상태만 보여 준다.
 * [entered]면 이번 방문에 이미 등장 연출을 본 것이라 등장만 건너뛰고 끝난 모습으로 시작한다(목록에서 스크롤로 나갔다 돌아온 경우).
 * 이때 [restoredScroll](장면 단위 스크롤 위치, [sceneScroll])이 있으면 내 위치 대신 사용자가 옮겨 둔 곳에서 시작한다.
 */
@Stable
@Suppress("TooManyFunctions")
internal class DistanceSceneState(
    val layout: DistanceSceneLayout,
    val total: Double,
    private val runFrom: Double?,
    private val reduced: Boolean,
    private val scope: CoroutineScope,
    private val density: Float,
    private val phraseOf: (Double, String) -> String,
    private val random: Random = Random.Default,
    private val entered: Boolean = false,
    restoredScroll: Float? = null,
) {
    /** 목록 스크롤로 다시 만들어질 때 돌아갈 위치. 새 방문(등장 연출을 다시 하는 경우)에는 내 위치에서 시작한다. */
    private val restoreTo: Float? = restoredScroll?.takeIf { entered }

    /** 등장 연출 없이 끝 상태로 시작하는지. */
    private val instantEntry: Boolean get() = reduced || entered

    val scroll = ScrollState(0)
    var viewportPx by mutableIntStateOf(0)
        private set

    /** 큰 숫자에 보이는 누적 거리. */
    var displayMeters by mutableDoubleStateOf(if (instantEntry) total else 0.0)
        private set

    var mascotX by mutableFloatStateOf(layout.markerX(total))
        private set

    /** 지나온 길을 채우는 끝. 달려오는 동안만 마스코트를 따라간다. */
    var walkedX by mutableFloatStateOf(layout.markerX(total))
        private set

    /** 이번에 처음 지났지만 아직 마스코트가 닿지 않은 대상. 닿기 전까지 '아직'으로 그린다. */
    val fresh = mutableStateListOf<String>()
    val hops = mutableStateMapOf<String, Int>()
    val glows = mutableStateMapOf<String, Int>()
    val bursts = mutableStateListOf<SceneBurst>()

    /** 아래 라벨에서 강조할 대상(마지막으로 누르거나 지난 대상). */
    var litKey by mutableStateOf<String?>(null)
        private set

    /** 표시줄 기준 대상. null이면 내 위치 기준 다음 대상이다. */
    var focusKey by mutableStateOf<String?>(null)
        private set

    var celebrating by mutableStateOf(false)
        private set

    /** 등장 연출(또는 되살리기)이 끝났는지. 끝나기 전 위치는 연출이 만든 중간 위치라 목록 재생성 때 되살리지 않는다. */
    var entryDone by mutableStateOf(false)
        private set
    var goalVisible by mutableStateOf(true)
        private set
    var goalPops by mutableIntStateOf(0)
        private set
    var goalEnters by mutableIntStateOf(0)
        private set

    // 문구 슬롯: [reelLines]를 위로 굴려 마지막 줄에서 멈춘다. [reelOffset]은 줄 단위 위치다.
    var reelLines by mutableStateOf(listOf(if (instantEntry) phraseOf(total, layout.homeKey(total)) else ""))
        private set
    val reelOffset = Animatable(0f)
    var reelSpinning by mutableStateOf(false)
        private set
    val reelLand = Animatable(1f)

    private var phraseKey: String? = layout.homeKey(total)
    private var rollJob: Job? = null
    private var burstId = 0
    private var started = false
    private var userScrollPending = false

    private val unit: Float get() = density
    private val viewport: Float get() = viewportPx / unit
    private val centerX: Float get() = scroll.value / unit + viewport / 2

    /** 지금 장면 스크롤 위치(장면 단위). 카드가 목록에서 나갔다 돌아올 때 [restoredScroll]로 되돌려 준다. */
    val sceneScroll: Float get() = scroll.value / unit

    val goal: GoalInfo?
        get() = focusKey?.let { layout.focusGoal(it, total) } ?: layout.goal(total)

    fun isFresh(key: String) = key in fresh

    /** 지금 스크롤이 내 위치 근처인지. */
    fun atHome(): Boolean = abs(scroll.value - layout.homeScroll(total, viewport) * unit) < DistanceSceneLayout.HOME_TOLERANCE * unit

    fun snapTargetsPx(): List<Float> = layout.snapXs(total).map { layout.centeredScroll(it, viewport) * unit }

    /**
     * 장면 칸 폭을 알려 준다. 처음 알게 됐을 때 바로 내 위치(달려오기면 출발점)로 옮겨, 연출이 시작되기 전에도
     * 엉뚱한 곳(장면 왼쪽 끝)이 보이지 않게 한다. 미리보기처럼 효과가 돌지 않는 곳도 이 위치로 그린다.
     */
    fun attachViewport(px: Int) {
        if (px <= 0 || px == viewportPx) return
        val first = viewportPx == 0
        viewportPx = px
        if (first) {
            val x = if (runFrom != null && !instantEntry) layout.runStartX(runFrom, total) else layout.markerX(total)
            val target = restoreTo?.let(::px) ?: px(layout.centeredScroll(x, viewport))
            scroll.dispatchRawDelta(target - scroll.value.toFloat())
        }
    }

    /** 화면 폭을 안 뒤 한 번 부른다. 첫 진입 연출이나 지난번 위치에서 달려오기를 고른다. */
    suspend fun enter() {
        if (started) return
        started = true
        var completed = false
        try {
            when {
                restoreTo != null -> {
                    scroll.scrollTo(px(restoreTo))
                    displayMeters = total
                    reelLines = listOf(phraseOf(total, layout.homeKey(total)))
                    // 표시줄도 옮겨 둔 곳 기준으로 맞춘다. 내 위치 근처면 다음 대상 기준(null)이다.
                    if (total > 0 && !atHome()) focusKey = layout.nearestSlotKey(centerX)
                }

                instantEntry || total <= 0 -> {
                    scroll.scrollTo(px(layout.homeScroll(total, viewport)))
                    displayMeters = total
                    reelLines = listOf(phraseOf(total, layout.homeKey(total)))
                }

                runFrom != null -> {
                    runFromLastShown(runFrom)
                }

                else -> {
                    fullEntry()
                }
            }
            rollJob?.join()
            completed = true
            entryDone = true
        } finally {
            if (!completed) {
                rollJob?.cancel()
                reelSpinning = false
                fresh.clear()
                celebrating = false
                goalVisible = true
                started = false
            }
        }
    }

    /** 숫자 0에서 올라가기 + 문구 슬롯 + 마스코트 달려 들어오기 + 표시줄 떠오르며 막대 채우기. */
    private suspend fun fullEntry() =
        coroutineScope {
            scroll.scrollTo(px(layout.homeScroll(total, viewport)))
            phraseKey = layout.homeKey(total)
            goalEnters++
            val countJob =
                launch {
                    animate(0f, 1f, animationSpec = tween(COUNT_UP_MILLIS, easing = EaseOutCubic)) { v, _ -> displayMeters = total * v }
                    displayMeters = total
                }
            launch {
                delay(ENTRY_ROLL_DELAY_MILLIS)
                roll(phraseOf(total, layout.homeKey(total)), spins = 8, durationMillis = 1_100, from = "")
            }
            val target = layout.markerX(total)
            if (!layout.isFlying(target)) {
                val from = layout.runInStartX(total)
                mascotX = from
                animate(
                    from,
                    target,
                    animationSpec = tween(DistanceSceneLayout.RUN_IN_MILLIS, easing = RunInEasing),
                ) { v, _ -> mascotX = v }
            }
            mascotX = target
            countJob.join()
        }

    /** 지난번 보여 준 위치에서 지금 위치까지 길을 따라 달린다. 처음 지나는 대상마다 빛나고 튀며 불꽃이 터진다. */
    private suspend fun runFromLastShown(from: Double) {
        val pending = layout.newlyPassed(from, total).toMutableList()
        val startX = layout.runStartX(from, total)
        val endX = layout.markerX(total)
        celebrating = true
        goalVisible = false
        fresh.addAll(pending)
        phraseKey = layout.lastPassedKey(from)
        reelLines = listOf(phraseOf(from, layout.lastPassedKey(from)))
        displayMeters = from
        mascotX = startX
        walkedX = startX
        scroll.scrollTo(px(layout.centeredScroll(startX, viewport)))
        animate(0f, 1f, animationSpec = tween(layout.runDurationMillis(from, total), easing = EaseInOutQuad)) { t, _ ->
            val x = startX + (endX - startX) * t
            mascotX = x
            walkedX = x
            scroll.dispatchRawDelta(layout.centeredScroll(x, viewport) * unit - scroll.value)
            displayMeters = if (t < 1f) min(total, maxOf(from, layout.metersAtX(x))) else total
            while (pending.isNotEmpty() && layout.slotOf(pending.first())!!.x <= x + 0.5f) {
                val key = pending.removeAt(0)
                displayMeters = min(total, maxOf(layout.slotOf(key)!!.meters, layout.metersAtX(x)))
                celebrate(key)
            }
        }
        pending.forEach(::celebrate)
        mascotX = endX
        walkedX = endX
        displayMeters = total
        fresh.clear()
        celebrating = false
        goalVisible = true
        goalEnters++
    }

    private fun celebrate(key: String) {
        fresh.remove(key)
        glows[key] = (glows[key] ?: 0) + 1
        hops[key] = (hops[key] ?: 0) + 1
        bursts += SceneBurst(burstId++, key)
        litKey = key
        phraseKey = key
        roll(phraseOf(total, key), spins = 5, durationMillis = 700)
    }

    fun burstDone(burst: SceneBurst) {
        bursts.remove(burst)
    }

    /**
     * 카드 문구 영역을 눌렀을 때. 다른 곳을 보고 있으면 내 위치와 내 위치 문구로 돌아오고,
     * 내 위치에서는 장면은 두고 '나' 양옆과 화면에 다 보이는 대상 사이에서 문구만 차례로 바꾼다.
     */
    fun onCardTap() {
        if (celebrating || total <= 0) return
        if (!atHome()) {
            goHome()
            return
        }
        val key = layout.nextInCycle(layout.visibleKeys(total, centerX, viewport), phraseKey)
        when (key) {
            null -> {
                goHome()
            }

            phraseKey -> {
                lightUp(key)
            }

            else -> {
                phraseKey = key
                roll(phraseOf(total, key), spins = 4, durationMillis = 600)
                lightUpLater(key)
            }
        }
    }

    fun goHome() {
        if (celebrating) return
        focusKey = null
        val key = layout.homeKey(total)
        phraseKey = key
        roll(phraseOf(total, key), spins = 4, durationMillis = 600)
        scrollToScene(layout.homeScroll(total, viewport))
        lightUpLater(key)
    }

    /** 아이콘이나 라벨을 눌렀을 때: 그 대상으로 옮기고 문구·표시줄도 그 대상 기준으로. */
    fun focusTarget(key: String) {
        if (celebrating) return
        val slot = layout.slotOf(key) ?: return
        scrollToScene(layout.centeredScroll(slot.x, viewport))
        focusKey = key
        if (total > 0) {
            phraseKey = key
            roll(phraseOf(total, key), spins = 4, durationMillis = 600)
        }
        lightUpLater(key)
    }

    /** 손으로 넘기다 멈췄을 때 표시줄이 가운데 대상을 따라간다. 내 위치 근처면 다음 대상 기준으로 돌아간다. */
    fun onScrollSettled() {
        if (celebrating || !started || !userScrollPending) return
        userScrollPending = false
        val key = if (atHome()) null else layout.nearestSlotKey(centerX)
        if (key == focusKey) return
        focusKey = key
        if (!reduced) goalPops++
    }

    private fun scrollToScene(sceneScroll: Float) {
        userScrollPending = false
        scope.launch { if (reduced) scroll.scrollTo(px(sceneScroll)) else scroll.animateScrollTo(px(sceneScroll)) }
    }

    fun onUserScrollStarted() {
        userScrollPending = true
    }

    private fun lightUpLater(key: String) {
        scope.launch {
            if (!reduced) delay(LIGHT_UP_DELAY_MILLIS)
            lightUp(key)
        }
    }

    private fun lightUp(key: String) {
        litKey = key
        if (reduced) return
        hops[key] = (hops[key] ?: 0) + 1
        goalPops++
    }

    /**
     * 문구 슬롯: 지금 보이는 줄 → 가까운 대상 문구 몇 줄 → [finalText]에서 멈춘다.
     * 굴러가는 중에 다시 부르면 그 순간 보이는 줄에서 이어 굴린다. 마지막 줄을 지나치지 않는 easing을 쓰고 멈춘 뒤 살짝 커졌다 돌아온다.
     */
    private fun roll(
        finalText: String,
        spins: Int,
        durationMillis: Int,
        from: String? = null,
    ) {
        rollJob?.cancel()
        if (reduced) {
            reelLines = listOf(finalText)
            return
        }
        val start = from ?: reelLines.getOrElse(reelOffset.value.roundToInt().coerceIn(0, reelLines.lastIndex)) { "" }
        val pool = layout.nearKeys(total).map { phraseOf(total, it) }.filter { it != finalText }
        val spinLines = mutableListOf<String>()
        repeat(spins) { i ->
            val previous = if (i == 0) start else spinLines[i - 1]
            val choices = pool.filter { it != previous }.ifEmpty { pool }.ifEmpty { listOf(finalText) }
            spinLines += choices.random(random)
        }
        val lines = listOf(start) + spinLines + finalText
        rollJob =
            scope.launch {
                reelLines = lines
                reelSpinning = true
                reelOffset.snapTo(0f)
                reelOffset.animateTo(lines.lastIndex.toFloat(), tween(durationMillis, easing = ReelEasing))
                reelSpinning = false
                reelLines = listOf(finalText)
                reelOffset.snapTo(0f)
                reelLand.snapTo(1f)
                reelLand.animateTo(LAND_SCALE, tween(LAND_UP_MILLIS, easing = LinearEasing))
                reelLand.animateTo(1f, tween(LAND_DOWN_MILLIS, easing = EaseOutCubic))
            }
    }

    private fun px(sceneUnits: Float): Int = (sceneUnits * unit).roundToInt()

    companion object {
        private const val COUNT_UP_MILLIS = 1_000
        private const val ENTRY_ROLL_DELAY_MILLIS = 150L
        private const val LIGHT_UP_DELAY_MILLIS = 280L
        private const val LAND_SCALE = 1.04f
        private const val LAND_UP_MILLIS = 104
        private const val LAND_DOWN_MILLIS = 156

        /** 오버슈트 없는 감속(cubic-bezier(.2, .75, .25, 1)). 빈칸이 보이지 않게 마지막 줄을 지나치지 않는다. */
        val ReelEasing = CubicBezierEasing(0.2f, 0.75f, 0.25f, 1f)
        val EaseOutCubic = Easing { t -> 1 - (1 - t).pow(3) }
        val RunInEasing = Easing { t -> 1 - (1 - t).pow(2.2f) }
        val EaseInOutQuad = Easing { t -> if (t < 0.5f) 2 * t * t else 1 - (-2 * t + 2).pow(2) / 2 }
    }
}
