package com.learnrun.feature.prerun

import com.learnrun.core.domain.model.PhonePosition
import com.learnrun.core.domain.model.RunMode

/** SC-001·SC-006의 로컬 검증 이벤트. 계정·좌표·체크인 응답은 포함하지 않는다. */
sealed interface PreRunMetric {
    /** GPS 상태와 무관하게 체크인·방식 선택을 처음 마친 시점이다. 화면 밖 시간은 제외한다. */
    data class SelectionReady(
        val elapsedMs: Long,
    ) : PreRunMetric

    /** 실제 시작 또는 워치 전달 성공만 집계한다. 실패·재시도는 분모에 넣지 않는다. */
    data class Started(
        val modeKeptDefault: Boolean,
        val phonePositionKeptDefault: Boolean,
    ) : PreRunMetric
}

/** 화면 첫 상태부터 선택 완료까지만 시간을 잰다. GPS 대기와 백그라운드 시간을 포함하지 않는다. */
internal class PreRunMetrics(
    private val nowMs: () -> Long,
    private val emit: (PreRunMetric) -> Unit,
) {
    private var baseline: Pair<RunMode, PhonePosition?>? = null
    private var activeSince: Long? = null
    private var elapsedMs = 0L
    private var visible = true
    private var ready = false
    private var started = false

    fun observe(
        mode: RunMode,
        position: PhonePosition?,
        selectionComplete: Boolean,
    ) {
        if (baseline == null) baseline = mode to position
        if (ready || !visible) return
        val now = nowMs()
        val since = activeSince ?: now.also { activeSince = it }
        if (selectionComplete) {
            ready = true
            elapsedMs += (now - since).coerceAtLeast(0)
            activeSince = null
            emit(PreRunMetric.SelectionReady(elapsedMs))
        }
    }

    fun pause() {
        activeSince?.let { elapsedMs += (nowMs() - it).coerceAtLeast(0) }
        activeSince = null
        visible = false
    }

    fun resume() {
        visible = true
        if (!ready && baseline != null && activeSince == null) activeSince = nowMs()
    }

    fun started(
        mode: RunMode,
        position: PhonePosition?,
    ) {
        if (started) return
        val initial = baseline ?: return
        started = true
        emit(PreRunMetric.Started(mode == initial.first, mode != RunMode.PHONE || position == initial.second))
    }
}
