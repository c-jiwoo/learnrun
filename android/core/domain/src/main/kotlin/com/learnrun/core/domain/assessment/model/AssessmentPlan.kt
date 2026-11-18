package com.learnrun.core.domain.assessment.model

import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.stage.AssessmentConfiguration
import com.learnrun.core.domain.model.stage.MeasurementType

/**
 * 측정 시작 때 확정하는 계획(data-model 5절, FR-002). 측정 중에는 바꾸지 않는다.
 * 005가 run 시작 값을, 006이 종료 판정·음성 일정을 여기서 읽는다.
 */
data class AssessmentPlan(
    val type: MeasurementType,
    val configuration: AssessmentConfiguration,
    val axis: Axis,
    // RECORD 축의 목표 거리. 다른 축은 null.
    val targetDistanceMeters: Double?,
    // run goalSnapshot.goal·MeasurementResult.goal에 넣는 값(research R3). 목표가 없으면 null.
    val goal: Goal?,
    // 목표 도달로 끝낼 기준. 목표에 거리·시간이 없으면(WEIGHT 등) null이고 안전 상한만 쓴다.
    val endTarget: EndTarget?,
    val safetyLimitMs: Long,
    val segments: List<Segment>,
    val voiceCues: List<VoiceCue>,
    val rulesVersion: String,
) {
    /** 경과 시간 [elapsedMs]가 속한 구간. 안전 상한을 넘으면 마지막 구간이다. */
    fun segmentAt(elapsedMs: Long): Segment = segments.firstOrNull { elapsedMs < it.endMs } ?: segments.last()
}

enum class SegmentKind {
    RUN,
    WALK,
}

/** 출발부터의 경과 시간 [startMs, endMs). 일정이 경과 시간에만 기대므로 같은 샘플이면 같은 구간이 나온다(research R2). */
data class Segment(
    val kind: SegmentKind,
    val startMs: Long,
    val endMs: Long,
)

/** 경과 시간 [atElapsedMs]에 재생할 음성. 문구는 [phraseKey]로 001 PhraseRegistry에서 찾는다. */
data class VoiceCue(
    val atElapsedMs: Long,
    val phraseKey: String,
)

/** 목표 도달 기준. 시간은 쉬지 않고 버틴 시간, 거리는 누적 거리로 본다(research R3). */
sealed interface EndTarget {
    data class Duration(
        val durationMs: Long,
    ) : EndTarget

    data class Distance(
        val distanceMeters: Double,
    ) : EndTarget
}
