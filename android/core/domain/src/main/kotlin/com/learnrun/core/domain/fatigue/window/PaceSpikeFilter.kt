package com.learnrun.core.domain.fatigue.window

import com.learnrun.core.domain.fatigue.FrameState
import com.learnrun.core.domain.fatigue.LiveRunFrame

/**
 * 30초(`spikeIgnoreMs`) 이하 급변 걸러내기(FR-007, research 4절). 1분 창을 만들기 전에 RUNNING 프레임의 거리를
 * 앞뒤 [radius]개(기본 6개 = 30초) 프레임 거리의 중앙값으로 바꾼다. 중앙값이라 30초 이하로 튄 값은 지워지고,
 * 30초 넘게 이어진 변화(추세·계단식 저하)는 그대로 남는다.
 *
 * 뒤 [radius]개 프레임이 들어와야 앞 프레임을 내보내므로 판정이 30초 늦어진다. 달리기가 끝나면 [flush]로 남은 프레임을 내보낸다.
 * GAP 거리는 원 거리와 같은 비율로 바꾼다. RUNNING이 아닌 프레임은 그대로 내보내고 중앙값에도 넣지 않는다.
 */
class PaceSpikeFilter(
    private val radius: Int = DEFAULT_RADIUS,
) {
    // 이미 내보낸 프레임 중 뒤 radius개(중앙값의 앞쪽 이웃)와 아직 못 내보낸 프레임.
    private val history = ArrayDeque<LiveRunFrame>()
    private val pending = ArrayDeque<LiveRunFrame>()

    fun add(frame: LiveRunFrame): List<LiveRunFrame> {
        pending.addLast(frame)
        val ready = mutableListOf<LiveRunFrame>()
        while (pending.size > radius) ready += release()
        return ready
    }

    fun flush(): List<LiveRunFrame> {
        val ready = mutableListOf<LiveRunFrame>()
        while (pending.isNotEmpty()) ready += release()
        return ready
    }

    private fun release(): LiveRunFrame {
        val frame = pending.removeFirst()
        val smoothed = if (frame.state == FrameState.RUNNING) smooth(frame) else frame
        history.addLast(frame)
        while (history.size > radius) history.removeFirst()
        return smoothed
    }

    private fun smooth(frame: LiveRunFrame): LiveRunFrame {
        val neighbors = (history + frame + pending.take(radius)).filter { it.state == FrameState.RUNNING }
        val median = neighbors.map { it.routeDeltaMeters }.sorted().let { (it[(it.size - 1) / 2] + it[it.size / 2]) / 2 }
        val original = frame.routeDeltaMeters
        if (median == original) return frame
        val gap = frame.gapDistanceMeters?.let { if (original > 0) it * median / original else median }
        return frame.copy(routeDeltaMeters = median, gapDistanceMeters = gap)
    }

    companion object {
        const val DEFAULT_RADIUS = 6
    }
}
