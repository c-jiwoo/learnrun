package com.learnrun.core.domain.tracking

import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.CadenceSource
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.RunRecord
import kotlin.math.roundToInt

/**
 * 메트로놈 목표 케이던스(FR-026, research 12절, T068).
 * 첫 측정 기록과 최근 5회 기록 중 이번 달리기와 케이던스 출처가 같고 `cadenceValid=true`인 기록의 기록별 SPM 중앙값을 모아 다시 중앙값을 낸다.
 * 쓸 기록이 없으면 170SPM이다. 결과는 120~220으로 자른다. 001 `runs` 값을 읽기만 하고 다시 쓰지 않는다.
 */
object MetronomeTarget {
    data class Result(
        val spm: Int,
        val source: MetronomeTargetSource,
    )

    /** [history]는 끝난 기록(진행 중 제외)이다. 순서는 상관없다. */
    fun compute(
        history: List<RunRecord>,
        mode: RunMode,
        config: TrackingRuleConfig = TrackingRuleConfig.DEFAULT,
    ): Result {
        val source = sourceOf(mode) ?: return default(config)
        val finished = history.filter { !it.inProgress }
        val first = finished.filter { it.kind == RunKind.ASSESSMENT }.minByOrNull { it.startedAt }
        val recent = finished.sortedByDescending { it.startedAt }.take(config.metronomeRecentRuns)
        val medians =
            (listOfNotNull(first) + recent)
                .distinctBy { it.id }
                .filter { it.tracking.cadenceValid == true }
                .mapNotNull { record ->
                    record.tracking.cadenceSamples
                        .filter { it.source == source }
                        .map { it.spm }
                        .takeIf { it.isNotEmpty() }
                        ?.let(::median)
                }
        if (medians.isEmpty()) return default(config)
        val spm = median(medians).roundToInt().coerceIn(config.metronomeMinSpm, config.metronomeMaxSpm)
        return Result(spm, MetronomeTargetSource.RECENT)
    }

    /** 휴대폰만은 휴대폰 걸음, 휴대폰+워치는 워치 값. 예전 "워치만" 기록은 006 대상이 아니다. */
    fun sourceOf(mode: RunMode): CadenceSource? =
        when (mode) {
            RunMode.PHONE -> CadenceSource.PHONE
            RunMode.PHONE_WATCH -> CadenceSource.WATCH
            RunMode.WATCH -> null
        }

    private fun default(config: TrackingRuleConfig) = Result(config.metronomeDefaultSpm, MetronomeTargetSource.DEFAULT)

    private fun median(values: List<Double>): Double {
        val sorted = values.sorted()
        val mid = sorted.size / 2
        return if (sorted.size % 2 == 1) sorted[mid] else (sorted[mid - 1] + sorted[mid]) / 2
    }
}
