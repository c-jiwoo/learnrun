package com.learnrun.feature.stage.home

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.Velocity
import com.learnrun.core.designsystem.theme.LearnRunMotion
import com.learnrun.core.designsystem.theme.LearnRunTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * 홈에서 끌어 보는 단계. [position]은 실수 단계로, 4.3이면 4단계에서 5단계 쪽으로 30% 옮겨 간 상태다.
 * 1단계 앞·[upper] 뒤로 끌면 고무줄처럼 덜 따라오고, 손을 떼면 가까운 단계로 스프링을 타고 멈춘다.
 */
@Stable
internal class StageBrowser(
    val current: Int,
    val upper: Int,
    private val scope: CoroutineScope,
    private val motion: LearnRunMotion,
) {
    var position by mutableFloatStateOf(current.toFloat())
        private set
    var dragging by mutableStateOf(false)
        private set
    private var raw = position
    private var start = current
    private var job: Job? = null

    fun dragBy(stages: Float) {
        if (!dragging) {
            job?.cancel()
            dragging = true
            raw = position
            start = position.roundToInt()
        }
        raw += stages
        position = rubberStage(raw, upper, motion.stageEdgeResistance)
    }

    /** 손을 뗐다. [velocity]는 초당 단계 수다. */
    fun release(velocity: Float) {
        if (!dragging) return
        dragging = false
        settle(snapTarget(position, velocity, start, upper, motion.stageFlingMillis, motion.stageFlingMax), velocity)
    }

    /** [stage]로 미끄러져 간다. 끝까지 가면(중간에 끌어 멈추지 않으면) [onArrive]를 부른다. */
    fun goTo(
        stage: Int,
        onArrive: () -> Unit = {},
    ) = settle(stage.coerceIn(1, upper), 0f, onArrive)

    /** 움직임 없이 바로 옮긴다. 전체 여정처럼 홈을 덮은 화면에서 단계를 고를 때 쓴다. */
    fun snapTo(stage: Int) {
        job?.cancel()
        dragging = false
        position = stage.coerceIn(1, upper).toFloat()
    }

    private fun settle(
        target: Int,
        velocity: Float,
        onArrive: () -> Unit = {},
    ) {
        job?.cancel()
        job =
            scope.launch {
                animate(
                    initialValue = position,
                    targetValue = target.toFloat(),
                    initialVelocity = velocity,
                    animationSpec = spring(snapDamping(target, upper, motion), motion.stageSnapStiffness),
                ) { value, _ -> position = value }
                position = target.toFloat()
                onArrive()
            }
    }
}

@Composable
internal fun rememberStageBrowser(
    current: Int,
    upper: Int,
): StageBrowser {
    val scope = rememberCoroutineScope()
    val motion = LearnRunTheme.motion
    val browser = remember(current, upper) { StageBrowser(current, upper, scope, motion) }
    val haptic = LocalHapticFeedback.current
    // 단계를 하나 넘을 때마다 짧게 진동한다.
    LaunchedEffect(browser) {
        snapshotFlow { browser.position.roundToInt() }
            .distinctUntilChanged()
            .drop(1)
            .collect { haptic.performHapticFeedback(HapticFeedbackType.SegmentTick) }
    }
    return browser
}

/**
 * 멈출 때 감쇠비. 1단계·마지막 단계로 돌아갈 때 넘치면 범위 안쪽 다음 단계 쪽으로 잠깐 옮겨 가는 장면이 돼
 * 이름표가 사라졌다 다시 떠오르므로, 끝 단계는 넘치지 않게 멈춘다.
 */
internal fun snapDamping(
    target: Int,
    upper: Int,
    motion: LearnRunMotion,
): Float = if (target <= 1 || target >= upper) motion.stageEdgeDamping else motion.stageSnapDamping

/** 가운데 둔 단계. 1단계 앞·마지막 단계 뒤로 넘친 위치는 끝 단계로 본다. */
internal fun browseBase(
    position: Float,
    upper: Int,
): Int = floor(position.coerceIn(1f, upper.toFloat())).toInt()

/**
 * 단계 사이를 옮겨 가는 중인지. 1단계 앞·마지막 단계 뒤로 넘친 만큼은 고무줄로 장면만 밀 뿐 옮겨 가는 게 아니므로
 * 끝 단계로 자른 위치로 판단한다. 그래야 끝에서 끌거나 놓을 때 이름표·추천 알약이 사라지지 않는다.
 */
internal fun browseMoving(
    position: Float,
    upper: Int,
): Boolean {
    val clamped = position.coerceIn(1f, upper.toFloat())
    return clamped != floor(clamped)
}

/**
 * 지금 화면 하늘을 주로 차지한 단계. 단계 사이를 옮기는 동안 다음 지형 하늘이 절반 넘게 겹치면 그 단계로 본다.
 * 하늘 위에 바로 쓰는 글자(홈 위 줄)의 지형 글자색을 고를 때 쓴다.
 */
internal fun browseSkyStage(
    position: Float,
    upper: Int,
): Int = position.coerceIn(1f, upper.toFloat()).roundToInt()

/** 고무줄 저항: 1단계 앞·[upper] 뒤로 넘친 만큼은 [resistance] 비율로만 따라온다. */
internal fun rubberStage(
    raw: Float,
    upper: Int,
    resistance: Float,
): Float =
    when {
        raw < 1f -> 1f - (1f - raw) * resistance
        raw > upper -> upper + (raw - upper) * resistance
        else -> raw
    }

/**
 * 손을 뗀 뒤 멈출 단계. 지금 위치에서 [velocity]로 [flingMillis] 동안 더 간 곳에 가장 가까운 단계이고,
 * 끌기 시작한 단계([start])에서 [flingMax]보다 멀리 가지 않으며 1~[upper]를 벗어나지 않는다.
 */
internal fun snapTarget(
    position: Float,
    velocity: Float,
    start: Int,
    upper: Int,
    flingMillis: Int,
    flingMax: Int,
): Int {
    val projected = (position + velocity * flingMillis / 1000f).roundToInt()
    return projected.coerceIn(start - flingMax, start + flingMax).coerceIn(1, upper)
}

/**
 * 섬 끌기. 손가락이 처음 움직인 축 하나만 따른다. 왼쪽·아래로 끌면 다음 단계, 오른쪽·위로 끌면 지난 단계 쪽이다.
 * 끌기로 판단하면 그 뒤 움직임을 먼저 가져가(초기 단계에서 소비) 노드 탭이 눌리지 않게 한다.
 */
internal fun Modifier.stageSwipe(
    enabled: Boolean,
    stepPx: Float,
    browser: StageBrowser,
): Modifier =
    if (!enabled) {
        this
    } else {
        pointerInput(browser, stepPx) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                val tracker = VelocityTracker()
                tracker.addPosition(down.uptimeMillis, down.position)
                var horizontal: Boolean? = null
                var total = Offset.Zero

                fun along(delta: Offset) = if (horizontal == true) -delta.x / stepPx else delta.y / stepPx
                try {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) break
                        tracker.addPosition(change.uptimeMillis, change.position)
                        val delta = change.positionChange()
                        if (horizontal == null) {
                            total += delta
                            if (total.getDistance() < viewConfiguration.touchSlop) continue
                            horizontal = abs(total.x) >= abs(total.y)
                        }
                        change.consume()
                        browser.dragBy(along(delta))
                    }
                } finally {
                    // 손을 떼거나 제스처가 취소돼도(화면 전환 등) 가까운 단계에 멈춘다.
                    if (horizontal != null) {
                        val velocity: Velocity = tracker.calculateVelocity()
                        browser.release(along(Offset(velocity.x, velocity.y)))
                    }
                }
            }
        }
    }
