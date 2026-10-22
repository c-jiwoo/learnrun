package com.learnrun.core.domain.stage.model

import com.learnrun.core.domain.model.GoalChangeReservation
import com.learnrun.core.domain.model.UserProfile
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.stage.MeasurementResult

/** 저장소가 읽은 교체 입력. 출발 검증에 성공할 때만 [applyReassessment]를 켜고 결과 전체를 저장한다. */
data class ReplacementPreparationContext(
    val profile: UserProfile,
    val ladder: StageLadder?,
    val goalChanges: List<GoalChangeReservation>,
    val runs: List<RunRecord>,
    val measurements: List<MeasurementResult>,
    val applyReassessment: Boolean,
)
