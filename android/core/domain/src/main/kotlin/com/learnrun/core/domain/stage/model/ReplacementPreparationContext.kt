package com.learnrun.core.domain.stage.model

import com.learnrun.core.domain.model.GoalChangeReservation
import com.learnrun.core.domain.model.UserProfile
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.stage.MeasurementResult

/**
 * 저장소가 읽은 여정 전환 입력(research §8). [runs]는 근거 기록(가장 최근 통과한 기록 도전)과 "해 본 고정값" 판단에,
 * [measurements]는 통과한 도전이 없을 때의 마지막 적용 측정에 쓴다.
 * [applyReassessment]는 재측정 교체 예약을 출발 때 적용하던 이전 입력이다. stage-2.0.0부터 읽지 않으며 T133에서 지운다.
 */
data class ReplacementPreparationContext(
    val profile: UserProfile,
    val ladder: StageLadder?,
    val goalChanges: List<GoalChangeReservation>,
    val runs: List<RunRecord>,
    val measurements: List<MeasurementResult>,
    val applyReassessment: Boolean = false,
)
