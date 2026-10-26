package com.learnrun.core.domain.fatigue.report

import com.learnrun.core.domain.model.run.FatigueSignalKind
import com.learnrun.core.domain.report.slot.SlotModel

/** 저장된 판정으로 만든 결과 섹션. 배치와 그리기는 009가 맡는다. */
data class FatigueSectionModel(
    val state: FatigueSectionState,
    val notEvaluatedText: String? = null,
    val noSignalText: String? = null,
    val firstSignal: FirstSignalLine? = null,
    val heartRate: HeartRateLine? = null,
    val improvementHint: ImprovementHint? = null,
    val ruleVersion: String,
) : SlotModel

enum class FatigueSectionState { NOT_EVALUATED, NO_SIGNAL, HAS_SIGNAL, PENDING }

data class FirstSignalLine(
    val startedMinute: Int,
    val causes: List<String>,
    val text: String,
    val numbers: Map<String, Double>,
)

data class HeartRateLine(
    val decouplingPct: Double?,
    val overloadTotalMs: Long,
    val text: String,
)

/** 첫 FATIGUE만 고칠 점으로 전달한다. numbers는 화면과 같은 evidence 원본 값이다. */
data class ImprovementHint(
    val startedMinute: Int,
    val primaryCause: String,
    val text: String,
    val numbers: Map<String, Double>,
) {
    val kind: FatigueSignalKind get() = FatigueSignalKind.FATIGUE
}
