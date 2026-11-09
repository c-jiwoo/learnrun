package com.learnrun.core.domain.model.stage

/**
 * 측정 run에서 가장 길게 쉬지 않고 달린 구간(004 stage-interfaces §5).
 * 저장하지 않는 값이라 003이 측정 run에서 다시 구해 [com.learnrun.core.domain.port.StageRepository.selectLadder]로 넘긴다.
 */
data class ContinuousSegment(
    val durationMs: Long,
    val distanceMeters: Double,
)
