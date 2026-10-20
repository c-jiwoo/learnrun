package com.learnrun.core.domain.assessment

import com.learnrun.core.domain.assessment.model.AssessmentPlan
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.common.validationFailure
import com.learnrun.core.domain.model.PhonePosition
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.GoalSnapshot
import com.learnrun.core.domain.model.run.GoalSnapshotKind
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.port.StartRequest

/**
 * [AssessmentPlan] → 001 [StartRequest](data-model 1절). 005가 측정 run을 시작할 때 쓴다.
 * 시작 snapshot(체중·동의·달력 소속)은 005·006이 채우므로 여기서는 비워 둔다.
 */
object AssessmentStartMapper {
    /** 워치 단독은 Validation(NOT_ALLOWED, "mode")이다(FR-007). 휴대폰만이면 [phonePosition]이 있어야 한다. */
    fun toStartRequest(
        plan: AssessmentPlan,
        mode: RunMode,
        phonePosition: PhonePosition?,
        autoPause: Boolean,
    ): DomainResult<StartRequest> {
        if (mode == RunMode.WATCH) return validationFailure(ValidationCodes.NOT_ALLOWED, "mode")
        if (mode == RunMode.PHONE && phonePosition == null) return validationFailure(ValidationCodes.REQUIRED, "phonePosition")
        return DomainResult.Success(
            StartRequest(
                runId = null,
                kind = RunKind.ASSESSMENT,
                goalSnapshot =
                    GoalSnapshot(
                        kind = GoalSnapshotKind.ASSESSMENT,
                        goal = plan.goal,
                        ladderId = null,
                        stageNumber = null,
                        assessmentConfiguration = plan.configuration,
                        safetyLimitMs = plan.safetyLimitMs,
                    ),
                mode = mode,
                phonePosition = if (mode == RunMode.PHONE) phonePosition else null,
                // 측정은 체크인을 묻지 않는다(FR-007).
                checkIn = null,
                autoPause = autoPause,
            ),
        )
    }
}
