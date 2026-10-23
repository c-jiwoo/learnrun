package com.learnrun.feature.prerun.usecase

import com.learnrun.core.domain.assessment.AssessmentStartMapper
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.common.map
import com.learnrun.core.domain.common.validationFailure
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.UserProfile
import com.learnrun.core.domain.model.run.CheckInInput
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.port.StartRequest
import com.learnrun.core.domain.prerun.PainArea
import com.learnrun.core.domain.prerun.PreRunValidator
import com.learnrun.core.domain.prerun.model.GpsStatus
import com.learnrun.core.domain.prerun.model.PreRunDraft
import com.learnrun.core.domain.prerun.model.PreRunMode
import com.learnrun.core.domain.prerun.model.PreRunScreenMode
import com.learnrun.core.domain.prerun.model.PreRunState
import com.learnrun.core.domain.prerun.model.WindForecast
import com.learnrun.core.domain.stage.model.StageReadiness
import com.learnrun.core.domain.stage.usecase.ResolveRunSelection
import com.learnrun.core.domain.tracking.NoPolicyInput
import com.learnrun.core.domain.tracking.PolicyInput
import com.learnrun.core.domain.tracking.RunStartRequest

/** 준비 화면의 값을 006 시작 요청으로 조립한다(prerun-handoff §3). */
class PreRunStartRequestFactory(
    private val resolve: ResolveRunSelection = ResolveRunSelection(),
) {
    /** GPS와 PHONE 위치를 다시 검사한다. run 생성·id 발급·draft 삭제는 소비 측이 맡는다. */
    fun create(
        draft: PreRunDraft,
        state: PreRunState,
        profile: UserProfile,
    ): DomainResult<RunStartRequest> = build(draft, state, profile, watchOnly = false)

    /** 워치 전달 경로만 GPS 검사를 생략한다. 휴대폰 시작 경로에서는 WATCH를 계속 거부한다. */
    fun createForWatch(
        draft: PreRunDraft,
        state: PreRunState,
        profile: UserProfile,
    ): DomainResult<RunStartRequest> = build(draft, state, profile, watchOnly = true)

    private fun build(
        draft: PreRunDraft,
        state: PreRunState,
        profile: UserProfile,
        watchOnly: Boolean,
    ): DomainResult<RunStartRequest> {
        if (draft.userId != profile.userId) return validationFailure(ValidationCodes.MISMATCH, "userId")
        state.error?.let { return DomainResult.Failure(it) }
        val assessment = state.screenMode == PreRunScreenMode.ASSESSMENT
        val expectedMode = if (assessment) PreRunMode.ASSESSMENT else PreRunMode.STAGE
        if (state.screenMode !in setOf(PreRunScreenMode.STAGE, PreRunScreenMode.ASSESSMENT) || draft.mode != expectedMode) {
            return validationFailure(ValidationCodes.NOT_ALLOWED, "screenMode")
        }
        val summary = state.runModeSummary
        val mode = summary?.mode ?: draft.runMode ?: profile.defaultRunMode
        val position =
            if (mode !=
                RunMode.PHONE
            ) {
                null
            } else if (summary != null) {
                summary.phonePosition
            } else {
                draft.phonePosition ?: profile.defaultPhonePosition
            }
        if ((mode == RunMode.WATCH) != watchOnly) return validationFailure(ValidationCodes.NOT_ALLOWED, "mode")
        if (watchOnly &&
            (assessment || state.selection?.kind?.name == RunKind.INTERVAL.name)
        ) {
            return validationFailure(ValidationCodes.NOT_ALLOWED, "mode")
        }
        if (state.runModeOptions.any { it.mode == mode && !it.enabled }) return validationFailure(ValidationCodes.NOT_ALLOWED, "mode")
        if (!watchOnly && state.gps != GpsStatus.READY) return validationFailure(ValidationCodes.NOT_ALLOWED, "gps")
        if (mode == RunMode.PHONE && position == null) return validationFailure(ValidationCodes.REQUIRED, "phonePosition")
        val autoPause = summary?.autoPause ?: profile.autoPause
        val weather = (state.weather as? WindForecast.Loaded)?.hours.orEmpty()
        if (assessment) {
            val plan = state.assessmentPlan ?: return validationFailure(ValidationCodes.REQUIRED, "assessmentPlan")
            if (draft.assessmentType != plan.type) return validationFailure(ValidationCodes.MISMATCH, "assessmentType")
            return AssessmentStartMapper.toStartRequest(plan, mode, position, autoPause).map {
                RunStartRequest(start = it.copy(weather = weather), policyInput = NoPolicyInput)
            }
        }
        val completedAt = draft.checkInCompletedAt
        if (!PreRunValidator.isCheckInComplete(draft.mode, draft.pain, draft.fatigue) || completedAt == null) {
            return validationFailure(ValidationCodes.REQUIRED, "checkIn")
        }
        val plan = state.todayPlan ?: return validationFailure(ValidationCodes.REQUIRED, "todayPlan")
        if (plan.readiness != StageReadiness.READY) return validationFailure("STAGE_NOT_READY")
        val selection = state.selection ?: return validationFailure(ValidationCodes.REQUIRED, "selection")
        val kind = RunKind.valueOf(selection.kind.name)
        val policy: PolicyInput =
            if (kind == RunKind.INTERVAL) {
                val interval = state.intervalPlan ?: return validationFailure(ValidationCodes.REQUIRED, "intervalPlan")
                if ((mode == RunMode.PHONE_WATCH) !=
                    (interval.heartRateBasis != null)
                ) {
                    return validationFailure(ValidationCodes.MISMATCH, "intervalPlan.heartRateBasis")
                }
                when (val valid = interval.validate()) {
                    is DomainResult.Failure -> return valid
                    is DomainResult.Success -> interval
                }
            } else {
                NoPolicyInput
            }
        val start =
            StartRequest(
                runId = null,
                kind = kind,
                goalSnapshot = null,
                mode = mode,
                phonePosition = position,
                checkIn =
                    CheckInInput(
                        pain = requireNotNull(draft.pain),
                        painAreas =
                            PainArea.displayOrder
                                .filter {
                                    it in
                                        PreRunValidator.normalizedPainAreas(
                                            draft.pain,
                                            draft.painAreas,
                                        )
                                }.map { it.name },
                        fatigue = requireNotNull(draft.fatigue),
                        recordedAt = completedAt,
                    ),
                autoPause = autoPause,
                weather = weather,
                selection = selection,
                preparedPlanVersion = plan.version,
            )
        // INTERVAL의 최종 해석은 004 Phase 7이 맡는다. 005는 화면에 보인 구성만 전달한다.
        return if (kind == RunKind.INTERVAL) {
            DomainResult.Success(RunStartRequest(start, policy))
        } else {
            resolve(plan, selection).map { RunStartRequest(start, policy) }
        }
    }
}
