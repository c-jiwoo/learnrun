package com.learnrun.feature.prerun.usecase

import com.learnrun.core.domain.assessment.AssessmentPlanFactory
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.common.validationFailure
import com.learnrun.core.domain.interval.HeartRateBasis
import com.learnrun.core.domain.interval.IntervalPlan
import com.learnrun.core.domain.interval.IntervalPlanInput
import com.learnrun.core.domain.interval.IntervalPlanner
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.UserProfile
import com.learnrun.core.domain.model.run.IntervalSource
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.stage.MeasurementType
import com.learnrun.core.domain.model.stage.StageState
import com.learnrun.core.domain.prerun.RunModePolicy
import com.learnrun.core.domain.prerun.model.GpsStatus
import com.learnrun.core.domain.prerun.model.PreRunCheckIn
import com.learnrun.core.domain.prerun.model.PreRunDraft
import com.learnrun.core.domain.prerun.model.PreRunScreenMode
import com.learnrun.core.domain.prerun.model.PreRunState
import com.learnrun.core.domain.stage.TodayRunPlanReader
import com.learnrun.core.domain.stage.model.ResolvedRunTarget
import com.learnrun.core.domain.stage.model.RunSelection
import com.learnrun.core.domain.stage.model.RunSlotKind
import com.learnrun.core.domain.stage.model.StageReadiness
import com.learnrun.core.domain.stage.model.StageSelection
import com.learnrun.core.domain.stage.model.TodayRunPlan
import com.learnrun.core.domain.stage.usecase.ResolveRunSelection
import com.learnrun.core.domain.tracking.LocationAvailability
import com.learnrun.core.domain.tracking.LocationUpdates
import com.learnrun.core.domain.watch.WatchStatus
import com.learnrun.feature.prerun.PreRunEntry
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf

/**
 * 시작 화면 상태를 만든다(data-model §2). 004 계획·선택·목표와 003 측정 계획을 조립한다.
 * readiness·방식 잠금과 측정·인터벌 계획을 같은 입력으로 조립한다. GPS·날씨 관찰은 별도 책임이다.
 */
class ObservePreRunState(
    private val plans: TodayRunPlanReader,
    private val resolve: (TodayRunPlan, RunSelection) -> DomainResult<ResolvedRunTarget> = ResolveRunSelection()::invoke,
    private val profiles: Flow<UserProfile?> = flowOf(null),
    private val stages: Flow<StageState?> = flowOf(null),
    private val heartRateBasis: Flow<HeartRateBasis?> = flowOf(null),
    private val locations: LocationUpdates? = null,
    private val watchStatuses: Flow<WatchStatus> = flowOf(WatchStatus.NOT_PAIRED),
    private val watchBattery: Flow<Int?> = flowOf(null),
) {
    /**
     * [selection]은 사용자가 고른 값이다. null이면 004 기본 선택을 쓴다.
     * 고른 값이 새 계획에서 해석되지 않아 기본 선택으로 되돌리면 [onInvalidSelection]으로 그 값을 알린다.
     * 보관하는 쪽이 이 값을 비워야 나중 계획에서 다시 유효해져도 사용자 조작 없이 되살아나지 않는다.
     */
    operator fun invoke(
        entry: PreRunEntry,
        selection: Flow<RunSelection?>,
        drafts: Flow<PreRunDraft?> = flowOf(null),
        onInvalidSelection: (RunSelection) -> Unit = {},
    ): Flow<PreRunState> =
        when (entry) {
            is PreRunEntry.Stage -> {
                combine(
                    plans.observe(),
                    selection,
                    profiles,
                    drafts,
                    combine(heartRateBasis, watchStatuses, ::Pair),
                ) { plan, chosen, profile, draft, (heartRate, watch) ->
                    when (plan.readiness) {
                        StageReadiness.NEEDS_ONBOARDING -> return@combine PreRunState(PreRunScreenMode.REDIRECT_ONBOARDING)

                        StageReadiness.NEEDS_LADDER_SELECTION -> return@combine PreRunState(PreRunScreenMode.REDIRECT_LADDER_SELECTION)

                        StageReadiness.NEEDS_FIRST_ASSESSMENT -> return@combine withRunMode(
                            assessmentState(MeasurementType.FIRST, profile, null),
                            profile,
                            draft,
                            watch,
                        )

                        StageReadiness.READY -> Unit
                    }
                    // 초안이 있으면 초안 선택이 기준이다. 홈에서 고른 도전 단계는 초안을 열 때 이미 써 두었다(PreRunDraftSession.open).
                    // 초안 없이 여는 경우(로그인 전·테스트)만 진입 경로의 도전 단계를 바로 쓴다.
                    val stored =
                        if (draft == null) {
                            entry.challengeTarget?.let(RunSelection::challenge)
                        } else {
                            draft.selectionKind?.let { kind ->
                                RunSlotKind.entries.find { it.name == kind.name }?.let {
                                    RunSelection(
                                        it,
                                        draft.selectionLowerStage?.let(StageSelection::Lower) ?: StageSelection.Current,
                                        draft.selectionChallengeTarget.takeIf { _ -> it == RunSlotKind.CHALLENGE },
                                    )
                                }
                            }
                        }
                    val selected = select(plan, chosen ?: stored, onInvalidSelection)
                    val target = resolve(plan, selected).getOrNull()
                    val interval =
                        if (selected.kind == RunSlotKind.INTERVAL && target != null) {
                            val mode =
                                profile?.let {
                                    RunModePolicy
                                        .evaluate(
                                            it,
                                            draft,
                                            watch,
                                            assessment = false,
                                            interval = true,
                                        ).summary.mode
                                }
                            // 잠긴 WATCH는 선택 변경 안내로 처리하고, 유효한 방식을 고르기 전에는 구성을 만들지 않는다.
                            if (mode == RunMode.WATCH) null else intervalPlan(plan, target, profile, mode, heartRate)
                        } else {
                            null
                        }
                    val state =
                        PreRunState(
                            screenMode = PreRunScreenMode.STAGE,
                            error = (interval as? DomainResult.Failure)?.error,
                            todayPlan = plan,
                            selection = selected,
                            resolvedTarget = target,
                            intervalPlan = interval?.getOrNull(),
                            weekOrdinal = plan.completedRuns?.plus(1),
                            checkIn = draft?.let { PreRunCheckIn(it.pain, it.painAreas, it.fatigue) } ?: PreRunCheckIn.EMPTY,
                        )
                    withRunMode(state, profile, draft, watch)
                }
            }

            is PreRunEntry.Assessment -> {
                combine(profiles, stages, drafts, watchStatuses) { profile, stage, draft, watch ->
                    withRunMode(assessmentState(entry.type, profile, stage), profile, draft, watch)
                }
            }
        }.let { states ->
            combine(states, locations?.availability() ?: flowOf(LocationAvailability.AVAILABLE)) { state, availability ->
                state.copy(gps = if (availability == LocationAvailability.OFF) GpsStatus.LOCATION_OFF else GpsStatus.SEARCHING)
            }
        }.combine(watchBattery) { state, percent -> state.copy(watchBatteryPercent = percent) }

    private fun withRunMode(
        state: PreRunState,
        profile: UserProfile?,
        draft: PreRunDraft?,
        watch: WatchStatus,
    ): PreRunState {
        if (profile == null) return state
        val policy =
            RunModePolicy.evaluate(
                profile,
                draft,
                watch,
                assessment = state.screenMode == PreRunScreenMode.ASSESSMENT,
                interval = state.selection?.kind == RunSlotKind.INTERVAL,
            )
        return state.copy(runModeOptions = policy.options, runModeSummary = policy.summary)
    }

    private fun intervalPlan(
        today: TodayRunPlan,
        target: ResolvedRunTarget,
        profile: UserProfile?,
        chosenMode: RunMode?,
        heartRate: HeartRateBasis?,
    ): DomainResult<IntervalPlan> {
        if (profile == null) return validationFailure(ValidationCodes.REQUIRED, "profile")
        val experience = profile.experience ?: return validationFailure(ValidationCodes.REQUIRED, "experience")
        val mode = chosenMode ?: profile.defaultRunMode
        return IntervalPlanner.build(
            IntervalPlanInput(
                selectedKind = RunKind.INTERVAL,
                source =
                    if (today.defaultSelection?.kind ==
                        RunSlotKind.INTERVAL
                    ) {
                        IntervalSource.PLACEMENT
                    } else {
                        IntervalSource.USER_SELECTED
                    },
                experience = experience,
                selectedStageNumber = target.selectedStageNumber,
                stageTargetPace = target.paceRange,
                mode = mode,
                heartRateBasis = if (mode == RunMode.PHONE_WATCH) heartRate else null,
            ),
        )
    }

    private fun assessmentState(
        type: MeasurementType,
        profile: UserProfile?,
        stage: StageState?,
    ): PreRunState {
        val error =
            when {
                profile == null -> {
                    DomainError.Validation(ValidationCodes.REQUIRED, "profile")
                }

                type == MeasurementType.REASSESSMENT && stage == null -> {
                    DomainError.Validation(ValidationCodes.REQUIRED, "stage")
                }

                stage != null && type == MeasurementType.REASSESSMENT && stage.userId != profile.userId -> {
                    DomainError.Validation(
                        ValidationCodes.MISMATCH,
                        "userId",
                    )
                }

                else -> {
                    null
                }
            }
        if (error != null) return PreRunState(PreRunScreenMode.ASSESSMENT, error = error)
        return when (
            val result =
                AssessmentPlanFactory.create(
                    requireNotNull(profile),
                    if (type ==
                        MeasurementType.FIRST
                    ) {
                        null
                    } else {
                        stage
                    },
                )
        ) {
            is DomainResult.Success -> PreRunState(PreRunScreenMode.ASSESSMENT, assessmentPlan = result.value)
            is DomainResult.Failure -> PreRunState(PreRunScreenMode.ASSESSMENT, error = result.error)
        }
    }

    // 기본 선택은 현재 단계다. 고른 선택이 바뀐 계획(새 사다리 등)에서 해석되지 않으면 기본 선택으로 되돌린다.
    private fun select(
        plan: TodayRunPlan,
        chosen: RunSelection?,
        onInvalidSelection: (RunSelection) -> Unit,
    ): RunSelection {
        if (chosen != null && resolves(plan, chosen)) return chosen
        chosen?.let(onInvalidSelection)
        val default = plan.defaultSelection?.copy(stage = StageSelection.Current) ?: RunSelection(RunSlotKind.MAINTENANCE)
        return if (resolves(plan, default)) default else RunSelection(RunSlotKind.MAINTENANCE)
    }

    private fun resolves(
        plan: TodayRunPlan,
        selection: RunSelection,
    ): Boolean = resolve(plan, selection) is DomainResult.Success
}
