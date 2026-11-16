package com.learnrun.feature.onboarding.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.GoalChangeField
import com.learnrun.core.domain.model.GoalChangeReservation
import com.learnrun.core.domain.model.GoalChangeValue
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.UserProfile
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.onboarding.GoalChangePlan
import com.learnrun.core.domain.onboarding.GoalChangePlanner
import com.learnrun.core.domain.onboarding.GoalEdit
import com.learnrun.core.domain.onboarding.GoalProfileMapper
import com.learnrun.core.domain.onboarding.GoalReachability
import com.learnrun.core.domain.onboarding.GoalSettingsRepository
import com.learnrun.core.domain.onboarding.GoalSettingsSnapshot
import com.learnrun.core.domain.onboarding.OnboardingRules
import com.learnrun.core.domain.onboarding.RecordGoalSuggestion
import com.learnrun.core.domain.port.Patch
import com.learnrun.core.domain.port.ProfilePatch
import com.learnrun.core.domain.stage.JourneyGoalSteps
import com.learnrun.core.domain.stage.JourneyPreview
import com.learnrun.core.domain.stage.ProfileStageTarget
import com.learnrun.core.domain.stage.model.AppliedProfileGoal
import com.learnrun.feature.onboarding.goal.GoalUiState
import com.learnrun.feature.onboarding.goal.fixedGoalAxis
import com.learnrun.feature.onboarding.goal.fixedGoalViolations
import com.learnrun.feature.onboarding.goal.kmText
import com.learnrun.feature.onboarding.goal.toFixedGoalInput
import com.learnrun.feature.onboarding.goal.withAxis
import com.learnrun.feature.onboarding.goal.withDistance
import com.learnrun.feature.onboarding.goal.withDuration
import com.learnrun.feature.onboarding.goal.withFixedGoalProfile
import com.learnrun.feature.onboarding.goal.withRecordMinutes
import com.learnrun.feature.onboarding.goal.withRecordMs
import com.learnrun.feature.onboarding.goal.withRecordSeconds
import com.learnrun.feature.onboarding.goal.withSnappedDistance
import com.learnrun.feature.onboarding.goal.withSnappedDuration
import com.learnrun.feature.onboarding.goal.withTargetDistance
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate
import javax.inject.Inject

/** 저장 결과 안내. [Reserved]는 주간 빈도를 예약했다. 바뀐 것이 없으면 "저장"이 잠겨 안내도 없다. */
sealed interface GoalSettingsSaved {
    data object Applied : GoalSettingsSaved

    data object Cancelled : GoalSettingsSaved

    data class Reserved(
        val effectiveOn: LocalDate,
        val appliedImmediately: Boolean = false,
    ) : GoalSettingsSaved
}

/** 닿는 목표 직접 입력을 받을 수 없는 이유. 004 다음 목표 정하기와 같다. */
enum class GoalPickDirectError {
    // 숫자가 아니거나 0 이하이거나 단위(분 정수, km 소수 첫째 자리)보다 잘다.
    INVALID,

    // 이번 여정에서 닿을 수 있는 범위 밖이다.
    OUT_OF_RANGE,
}

/**
 * 저장 전에 닿는 목표를 고르는 단계(FR-029, 004 FR-010). [preview]는 바꾼 목표로 만들 여정 미리보기이고 후보는 하나다.
 * [selectedIndex]는 고른 후보 번호, 직접 입력 값을 쓰는 중이면 -1이다. [directError]는 직접 입력을 넣는 순간 검사한 결과다(T188).
 */
data class GoalPickUiState(
    val preview: JourneyPreview,
    val selectedIndex: Int = preview.intermediateOptions.lastIndex,
    val directText: String = "",
    val directError: GoalPickDirectError? = null,
    // 늘리기·줄이기 +/− 조절기 값과 고른 값(T192, 004 FR-010 2026-11-10). 조절기가 있으면 후보·직접 입력 대신 쓴다.
    val steps: JourneyGoalSteps? =
        JourneyGoalSteps.of(preview.kind, preview.defaultIntermediate, preview.goalInputRange, preview.finalTarget),
    val stepped: Goal? = steps?.start,
) {
    /** "이 목표로 저장"을 누를 수 있는지. 직접 입력이 오류면 끈다. */
    val canConfirm: Boolean
        get() =
            if (steps != null) {
                stepped != null
            } else {
                directError == null && (selectedIndex in preview.intermediateOptions.indices || directText.isNotBlank())
            }

    /** 조절기로 값을 고른다. 조절기 값이 아니면 그대로다. */
    fun withStep(goal: Goal): GoalPickUiState = if (steps != null && steps.indexOf(goal) >= 0) copy(stepped = goal) else this

    /**
     * 직접 입력 글을 넣는 순간 검사한다(T188, 003 측정 결과·004 다음 목표 정하기와 같음). 글이 있으면 후보 선택을 풀고,
     * 비우면 기본 후보로 돌아간다. 읽을 수 없으면 [GoalPickDirectError.INVALID], 범위 밖이면 [GoalPickDirectError.OUT_OF_RANGE]다.
     */
    fun withDirectText(
        text: String,
        reachability: GoalReachability,
    ): GoalPickUiState {
        if (text.isBlank()) return copy(selectedIndex = preview.intermediateOptions.lastIndex, directText = "", directError = null)
        val goal = reachability.directGoal(preview, text)
        val error =
            when {
                goal == null -> GoalPickDirectError.INVALID
                reachability.accept(preview, goal) == null -> GoalPickDirectError.OUT_OF_RANGE
                else -> null
            }
        return copy(selectedIndex = -1, directText = text, directError = error)
    }

    /** 후보를 고른다. 직접 입력은 비운다. 범위 밖 번호면 그대로다. */
    fun withOption(index: Int): GoalPickUiState =
        if (index in preview.intermediateOptions.indices) copy(selectedIndex = index, directText = "", directError = null) else this

    /** 고른 후보나 직접 입력 값을 [reachability]로 다시 검사한 여정 목표. 받을 수 없으면 null이다. */
    fun chosenGoal(reachability: GoalReachability): Goal? {
        if (steps != null) return stepped?.let { reachability.accept(preview, it) }
        if (directError != null) return null
        val chosen = preview.intermediateOptions.getOrNull(selectedIndex) ?: reachability.directGoal(preview, directText)
        return chosen?.let { reachability.accept(preview, it) }
    }
}

/**
 * 설정 "목표·주간 빈도" 상태. [goal]은 온보딩 목표 단계와 같은 입력 상태이고, [snapshot]은 저장소가 준 현재 값이다.
 * 목표는 현재 프로필로 채우고 주간 빈도 입력에만 대기 예약을 반영한다. 다른 항목을 저장할 때 주간 빈도 예약이 취소되지 않게 한다.
 * [goalPick]이 있으면 닿는 목표 고르기, [confirmJourneyEnd]면 "지금 여정이 끝나고 새 여정을 만들어요" 확인을 저장 전에 띄운다.
 */
data class GoalSettingsUiState(
    val snapshot: GoalSettingsSnapshot? = null,
    val goal: GoalUiState = GoalUiState(),
    val weeklyFrequency: Int = OnboardingRules.WEEKLY_FREQUENCY.first,
    val saving: Boolean = false,
    val saveFailed: Boolean = false,
    val saved: GoalSettingsSaved? = null,
    val goalPick: GoalPickUiState? = null,
    val confirmJourneyEnd: Boolean = false,
    // 닿는 목표를 골라 최종 목표 칸을 바꾸기 전 사용자가 넣었던 목표 입력. 여정 종료 확인을 취소하면 되돌린다(T188).
    val goalBeforePick: GoalUiState? = null,
    // 여정 종료에 동의하고 저장해 새 여정이 생겼다. 화면은 홈으로 보낸 뒤 [GoalSettingsViewModel.consumeJourneyReplaced]로 지운다.
    val journeyReplaced: Boolean = false,
    // 마지막으로 불러오거나 저장한 입력. 지금 입력과 같으면 "저장"을 잠근다.
    val savedGoal: GoalUiState? = null,
    val savedWeeklyFrequency: Int? = null,
) {
    val loaded: Boolean get() = snapshot != null

    /** 불러오거나 저장한 뒤 목표나 주간 빈도를 바꿨는지. */
    val changed: Boolean
        get() = goal.copy(violations = emptyList()) != savedGoal?.copy(violations = emptyList()) || weeklyFrequency != savedWeeklyFrequency
    val hasStage: Boolean get() = snapshot?.stage != null
    val pending: List<GoalChangeReservation>
        get() = snapshot?.pending.orEmpty().filter { it.field == GoalChangeField.WEEKLY_FREQUENCY }
    val canDecrease: Boolean get() = loaded && weeklyFrequency > OnboardingRules.WEEKLY_FREQUENCY.first
    val canIncrease: Boolean get() = loaded && weeklyFrequency < OnboardingRules.WEEKLY_FREQUENCY.last

    /**
     * 거리 고정 목표 기록을 비웠을 때만 마지막 유효 측정의 예상 기록을 참고값으로 보여 준다(T080, FR-029).
     * 고정 거리를 비웠으면 5km로 본다(FR-028).
     */
    val recordSuggestionMs: Long?
        get() {
            if (goal.axis?.fixedGoalAxis() != Axis.DISTANCE || goal.recordMinutes.isNotBlank() || goal.recordSeconds.isNotBlank()) {
                return null
            }
            val distance = goal.toFixedGoalInput().distanceMeters ?: OnboardingRules.DEFAULT_FIXED_DISTANCE_METERS
            return RecordGoalSuggestion.suggest(snapshot?.lastValidMeasurement, distance)
        }
}

/**
 * 목표는 바로 적용하고 주간 빈도만 스테이지 뒤 다음 주 월요일 적용으로 예약한다(T098).
 * 목표 종류는 온보딩과 같은 시간 고정·거리 고정 두 개이고 입력·검사도 온보딩과 같다(T182, FR-005). 예전 체중 줄이기는 목표 값 없는
 * 시간 고정, 예전 기록 줄이기는 거리 고정 + 목표 기록으로 보이고 다시 저장하면 그 축으로 바뀐다([withFixedGoalProfile]).
 *
 * 저장 전 확인 두 가지(T182, FR-018·029):
 * 1. 첫 유효 측정 뒤 바꾼 최종 목표가 30단계로 닿지 않으면 [GoalReachability]로 닿는 목표를 고르게 하고 그 값을 최종 목표로 저장한다.
 * 2. 여정 도중 축·고정값·최종 목표가 바뀌면 지금 여정이 끝나고 새 여정을 만든다는 확인을 받는다. 주간 빈도만 바꾸면 묻지 않는다.
 */
@HiltViewModel
class GoalSettingsViewModel
    @Inject
    constructor(
        private val settings: GoalSettingsRepository,
        private val clock: Clock,
    ) : ViewModel() {
        private val _state = MutableStateFlow(GoalSettingsUiState())
        val state: StateFlow<GoalSettingsUiState> = _state.asStateFlow()

        // 004 목표 변경 여정과 같은 규칙으로 닿는지 본다. 주입 그래프를 늘리지 않으려고 기본 규칙을 직접 만든다(NextGoalViewModel과 같음).
        private val reachability = GoalReachability()

        init {
            viewModelScope.launch {
                settings.observe().collect { snapshot ->
                    _state.update { current ->
                        if (current.loaded) {
                            current.copy(snapshot = snapshot)
                        } else {
                            val planned = snapshot.profile.withPending(snapshot.pending)
                            // 비어 있는 고정값은 설정 목록 행과 같이 기본값(30분·5km)으로 채워 보인다.
                            val goal = GoalUiState(loaded = true).withFixedGoalProfile(planned).withDefaultFixedValue()
                            val frequency = planned.weeklyFrequency ?: OnboardingRules.WEEKLY_FREQUENCY.first
                            current.copy(
                                snapshot = snapshot,
                                goal = goal,
                                weeklyFrequency = frequency,
                                savedGoal = goal,
                                savedWeeklyFrequency = frequency,
                            )
                        }
                    }
                }
            }
        }

        /** 적용 시점 안내의 기준 날짜. 예약 날짜와 같은 [clock]으로 계산해 안내 문구와 실제 예약 날짜가 어긋나지 않게 한다. */
        fun today(): LocalDate = clock.now().atZone(clock.zoneId()).toLocalDate()

        fun selectAxis(axis: Axis) = editGoal { it.withAxis(axis).withDefaultFixedValue() }

        fun changeDuration(text: String) = editGoal { it.withDuration(text) }

        fun changeDistance(text: String) = editGoal { it.withDistance(text) }

        fun changeTargetDistance(text: String) = editGoal { it.withTargetDistance(text) }

        fun choosePreset(meters: Double) = editGoal { it.copy(distanceKm = kmText(meters)) }

        fun changeRecordMinutes(text: String) = editGoal { it.withRecordMinutes(text) }

        fun changeRecordSeconds(text: String) = editGoal { it.withRecordSeconds(text) }

        /** 칸에서 초점이 빠지면 단위를 맞춘다. 온보딩 목표 화면과 같다(019 research R19). */
        fun snapDuration() = editGoal { it.withSnappedDuration() }

        fun snapDistance() = editGoal { it.withSnappedDistance() }

        /** 추천값은 사용자가 고를 때만 목표 기록에 넣는다. 목표 기록은 분 단위라 쉬운 쪽(올림)으로 맞춘다(FR-008). */
        fun useRecordSuggestion() {
            val ms = _state.value.recordSuggestionMs ?: return
            val minutes = (ms + MINUTE_MS - 1) / MINUTE_MS
            editGoal { it.copy(recordMinutes = minutes.toString(), recordSeconds = "") }
        }

        fun decrease() {
            if (_state.value.canDecrease) edit { it.copy(weeklyFrequency = it.weeklyFrequency - 1) }
        }

        fun increase() {
            if (_state.value.canIncrease) edit { it.copy(weeklyFrequency = it.weeklyFrequency + 1) }
        }

        /** 횟수 키(1~7회)로 바로 고른다. 범위 밖 값은 무시한다. */
        fun selectWeeklyFrequency(count: Int) {
            if (_state.value.loaded && count in OnboardingRules.WEEKLY_FREQUENCY) edit { it.copy(weeklyFrequency = count) }
        }

        fun submit() {
            val current = _state.value
            if (current.saving || current.goalPick != null || current.confirmJourneyEnd) return
            // 고정값 칸을 비우고 저장하면 칸 안내대로 기본값(30분·5km)으로 저장한다(2026-11-16).
            _state.update { it.copy(goal = it.goal.withDefaultFixedValue()) }
            val prepared = prepareSave() ?: return
            // 첫 유효 측정 전이면 범위·세계 기록 검사만 한다(FR-029).
            if (!prepared.journeyChanged || prepared.snapshot.lastValidMeasurement == null) {
                confirmOrSave(prepared)
                return
            }
            // 최종 목표를 비우면 여정 도중일 때만 새 여정의 기본 여정 목표를 최종 목표로 채운다(아래).
            if (!prepared.hasFinalTarget && prepared.snapshot.stage?.journeyId == null) {
                confirmOrSave(prepared)
                return
            }
            _state.update { it.copy(saving = true, saveFailed = false, saved = null) }
            viewModelScope.launch {
                val preview = settings.journeyBasis()?.let { reachability.preview(it, prepared.target) }
                val defaultGoal = preview?.takeIf { it.kind != JourneyKind.HOLD }?.defaultIntermediate
                if (preview != null && defaultGoal != null && !reachability.needsPick(preview) && preview.finalTarget != defaultGoal) {
                    // 최종 목표가 비었거나 1단계보다 쉬우면 새 여정은 기본 여정 목표로 만들고, 그 값이 곧 최종 목표다(목표 하나로 합치기,
                    // FR-029). 프로필에도 같은 값을 저장해야 서버가 새 여정을 받는다. 고르기 창 없이 여정 종료 확인으로 이어 가며,
                    // 취소하면 넣었던 값으로 되돌린다.
                    _state.update {
                        it.copy(
                            saving = false,
                            goal = it.goal.withJourneyGoal(preview.kind, defaultGoal).copy(violations = emptyList()),
                            goalBeforePick = it.goal,
                        )
                    }
                    val filled = prepareSave()
                    if (filled == null) restoreGoalBeforePick() else confirmOrSave(filled)
                    return@launch
                }
                if (preview != null && reachability.needsPick(preview)) {
                    _state.update { it.copy(saving = false, goalPick = GoalPickUiState(preview)) }
                } else {
                    _state.update { it.copy(saving = false) }
                    confirmOrSave(prepared)
                }
            }
        }

        /** 닿는 목표 후보를 고른다. 직접 입력은 비운다. */
        fun selectPickOption(index: Int) {
            val pick = _state.value.goalPick ?: return
            _state.update { it.copy(goalPick = pick.withOption(index)) }
        }

        /** 조절기로 닿는 목표를 고른다(T192). */
        fun stepPick(goal: Goal) {
            val pick = _state.value.goalPick ?: return
            _state.update { it.copy(goalPick = pick.withStep(goal)) }
        }

        /** 직접 입력. 넣는 순간 범위를 검사하고 오류면 "이 목표로 저장"을 끈다(T188). 비우면 기본 후보로 돌아간다. */
        fun changePickInput(text: String) {
            val pick = _state.value.goalPick ?: return
            _state.update { it.copy(goalPick = pick.withDirectText(text, reachability)) }
        }

        /**
         * 고른 값을 다시 검사해 최종 목표 칸에 넣고 저장을 이어 간다. 늘리기·줄이기는 고른 값이 곧 프로필 최종 목표다
         * (목표 하나로 합치기, FR-029). 받을 수 없는 값이면 저장하지 않는다. 바꾸기 전 입력은 [GoalSettingsUiState.goalBeforePick]에
         * 남겨 여정 종료 확인을 취소하면 되돌린다(T188).
         */
        fun confirmPick() {
            val pick = _state.value.goalPick ?: return
            val accepted = pick.chosenGoal(reachability)
            if (accepted == null) {
                _state.update { it.copy(goalPick = pick.withDirectText(pick.directText, reachability)) }
                return
            }
            _state.update {
                it.copy(
                    goal = it.goal.withJourneyGoal(pick.preview.kind, accepted).copy(violations = emptyList()),
                    goalPick = null,
                    goalBeforePick = it.goal,
                )
            }
            val prepared = prepareSave()
            if (prepared == null) {
                restoreGoalBeforePick()
                return
            }
            confirmOrSave(prepared)
        }

        /** 고르기 창을 닫으면 최종 목표 칸은 사용자가 넣었던 값 그대로다(T188). */
        fun dismissPick() =
            _state.update { current ->
                current.copy(goal = current.goalBeforePick ?: current.goal, goalPick = null, goalBeforePick = null)
            }

        /** "지금 여정이 끝나고 새 여정을 만들어요"에 동의하면 저장한다. */
        fun confirmJourneyEnd() {
            if (!_state.value.confirmJourneyEnd) return
            _state.update { it.copy(confirmJourneyEnd = false) }
            val prepared = prepareSave() ?: return
            save(prepared.plan, replacesJourney = true)
        }

        /** 홈으로 보냈으면 신호를 지워 다시 열었을 때 또 보내지 않게 한다. */
        fun consumeJourneyReplaced() = _state.update { it.copy(journeyReplaced = false) }

        /** 여정 종료 확인을 취소하면 닿는 목표로 바꿨던 최종 목표 칸을 사용자가 넣었던 값으로 되돌린다(T188). */
        fun dismissJourneyEnd() {
            _state.update { it.copy(confirmJourneyEnd = false) }
            restoreGoalBeforePick()
        }

        private fun restoreGoalBeforePick() =
            _state.update { current ->
                current.copy(goal = current.goalBeforePick ?: current.goal, goalBeforePick = null)
            }

        /**
         * 주간 빈도 예약만 취소한다. 주간 빈도 입력을 적용 중인 값으로 돌리고 편집 중인 목표는 유지한다.
         */
        fun cancel(reservationId: Id) {
            val current = _state.value
            val snapshot = current.snapshot ?: return
            current.pending.firstOrNull { it.id == reservationId } ?: return
            if (current.saving) return
            _state.update { it.copy(saving = true, saveFailed = false, saved = null) }
            viewModelScope.launch {
                val result = settings.cancel(reservationId)
                _state.update {
                    val applied = snapshot.profile.weeklyFrequency ?: OnboardingRules.WEEKLY_FREQUENCY.first
                    it.copy(
                        weeklyFrequency = if (result is DomainResult.Success) applied else it.weeklyFrequency,
                        savedWeeklyFrequency = if (result is DomainResult.Success) applied else it.savedWeeklyFrequency,
                        saving = false,
                        saveFailed = result is DomainResult.Failure,
                        saved = GoalSettingsSaved.Cancelled.takeIf { result is DomainResult.Success },
                    )
                }
            }
        }

        /**
         * 입력을 검사하고 저장 계획을 만든다. 위반이 있거나 바뀐 것이 없으면 상태에 알리고 null을 돌려준다.
         * [PreparedSave.journeyChanged]는 004가 여정을 견주는 값(축·고정값·최종 목표, [AppliedProfileGoal.forJourney])이 바뀌었는지다.
         * 예전 기록 줄이기를 같은 값의 거리 고정으로 다시 저장하는 것처럼 여정 값이 같으면 바뀌지 않은 것으로 본다.
         */
        private fun prepareSave(): PreparedSave? {
            val current = _state.value
            val snapshot = current.snapshot ?: return null
            val axis = current.goal.axis?.fixedGoalAxis() ?: return null
            val violations = current.goal.fixedGoalViolations()
            if (violations.isNotEmpty()) {
                _state.update { it.copy(goal = it.goal.copy(violations = violations)) }
                return null
            }
            val input = current.goal.withoutShownDefault(snapshot.profile).toFixedGoalInput()
            val edit = GoalEdit(axis, input, current.weeklyFrequency)
            val plan = GoalChangePlanner.plan(snapshot.profile, snapshot.stage, snapshot.pending, edit, clock)
            when {
                plan is GoalChangePlan.Rejected -> {
                    _state.update { it.copy(goal = it.goal.copy(violations = listOf(plan.violation)), saved = null) }
                    return null
                }

                // 글자는 달라도 저장 값이 같으면(예: "30"과 빈 칸의 기본 30분) 바뀐 것이 없다. 저장한 값으로 보고 "저장"을 잠근다.
                (plan is GoalChangePlan.Reserve && plan.isEmpty) ||
                    (plan is GoalChangePlan.ImmediatePatch && plan.patch == ProfilePatch() && plan.cancelIds.isEmpty()) -> {
                    _state.update { it.copy(saveFailed = false, savedGoal = it.goal, savedWeeklyFrequency = it.weeklyFrequency) }
                    return null
                }
            }
            val newGoal =
                when (val wanted = GoalProfileMapper.toPatch(axis, input).goal) {
                    is Patch.Set -> wanted.value
                    Patch.Keep -> null
                }
            val target = ProfileStageTarget.of(axis, newGoal, null)
            val journeyGoal = journeyGoalOf(target)
            val currentJourneyGoal = ProfileStageTarget.of(snapshot.profile)?.let(::journeyGoalOf)
            val hasFinalTarget =
                when (axis) {
                    Axis.DURATION -> journeyGoal?.distanceMeters != null
                    else -> journeyGoal?.targetTimeMs != null
                }
            return PreparedSave(snapshot, plan, target, journeyChanged = journeyGoal != currentJourneyGoal, hasFinalTarget = hasFinalTarget)
        }

        /** 여정 도중이고 여정 값이 바뀌면 먼저 확인을 받고, 아니면 바로 저장한다(FR-018). */
        private fun confirmOrSave(prepared: PreparedSave) {
            if (prepared.journeyChanged && prepared.snapshot.stage?.journeyId != null) {
                _state.update { it.copy(confirmJourneyEnd = true, saveFailed = false, saved = null) }
            } else {
                save(prepared.plan)
            }
        }

        private fun save(
            plan: GoalChangePlan,
            replacesJourney: Boolean = false,
        ) {
            if (_state.value.saving) return
            _state.update { it.copy(saving = true, saveFailed = false, saved = null, goalBeforePick = null) }
            viewModelScope.launch {
                val result = settings.apply(plan)
                _state.update {
                    it.copy(
                        saving = false,
                        saveFailed = result is DomainResult.Failure,
                        saved = plan.toSaved().takeIf { result is DomainResult.Success },
                        journeyReplaced = replacesJourney && result is DomainResult.Success,
                        savedGoal = if (result is DomainResult.Success) it.goal else it.savedGoal,
                        savedWeeklyFrequency = if (result is DomainResult.Success) it.weeklyFrequency else it.savedWeeklyFrequency,
                    )
                }
            }
        }

        private fun editGoal(change: (GoalUiState) -> GoalUiState) = edit { it.copy(goal = change(it.goal).copy(violations = emptyList())) }

        private fun edit(change: (GoalSettingsUiState) -> GoalSettingsUiState) {
            if (!_state.value.loaded) return
            _state.update { change(it).copy(saveFailed = false, saved = null) }
        }

        /** 저장하기 직전 값. [target]은 바꾼 목표로 만든 스테이지 목표, [hasFinalTarget]은 최종 목표를 넣었는지다. */
        private class PreparedSave(
            val snapshot: GoalSettingsSnapshot,
            val plan: GoalChangePlan,
            val target: ProfileStageTarget,
            val journeyChanged: Boolean,
            val hasFinalTarget: Boolean,
        )

        private companion object {
            const val MINUTE_MS = 60_000L
        }
    }

/** 004가 여정을 견주는 프로필 값(고정값을 비우면 30분·5km). 만들 수 없는 값이면 null이다. */
private fun journeyGoalOf(target: ProfileStageTarget): Goal? = runCatching { AppliedProfileGoal.forJourney(target).goal }.getOrNull()

/** 비어 있는 고정값 칸을 기본값(시간 고정 30분, 거리 고정 5km)으로 채운다. 설정 목록 행과 칸 안내가 말하는 값이다. */
internal fun GoalUiState.withDefaultFixedValue(): GoalUiState =
    when (axis?.fixedGoalAxis()) {
        Axis.DURATION -> {
            if (durationMinutes.isBlank()) {
                copy(durationMinutes = (OnboardingRules.DEFAULT_FIXED_DURATION_MS / MINUTE_MILLIS).toString())
            } else {
                this
            }
        }

        Axis.DISTANCE -> {
            if (distanceKm.isBlank()) copy(distanceKm = kmText(OnboardingRules.DEFAULT_FIXED_DISTANCE_METERS)) else this
        }

        else -> {
            this
        }
    }

/**
 * 프로필에 고정값이 비어 있어(기본값으로 쓰는 중) 칸에 기본값만 채워 보인 것이면 저장할 때도 비운 채로 둔다.
 * 주간 빈도만 바꿨는데 목표까지 바뀐 것으로 저장되지 않게 한다. 최종 목표를 넣었으면 고정값이 필수라 그대로 둔다.
 */
private fun GoalUiState.withoutShownDefault(profile: UserProfile): GoalUiState {
    if (profile.axis?.fixedGoalAxis() != axis?.fixedGoalAxis()) return this
    val default = copy(durationMinutes = "", distanceKm = "").withDefaultFixedValue()
    return when (axis?.fixedGoalAxis()) {
        Axis.DURATION -> {
            val unsaved = profile.goal?.durationMs == null && targetDistanceKm.isBlank()
            if (unsaved && durationMinutes == default.durationMinutes) copy(durationMinutes = "") else this
        }

        Axis.DISTANCE -> {
            val stored = profile.goal?.distanceMeters ?: profile.targetDistanceMeters
            val unsaved = stored == null && recordMinutes.isBlank() && recordSeconds.isBlank()
            if (unsaved && distanceKm == default.distanceKm) copy(distanceKm = "") else this
        }

        else -> {
            this
        }
    }
}

private const val MINUTE_MILLIS = 60_000L

/** 고른 여정 목표를 최종 목표 칸에 넣는다. 늘리기는 목표 거리, 줄이기는 목표 기록이다. */
private fun GoalUiState.withJourneyGoal(
    kind: JourneyKind,
    goal: Goal,
): GoalUiState =
    when (kind) {
        JourneyKind.EXTEND -> goal.distanceMeters?.let { copy(targetDistanceKm = kmText(it)) } ?: this
        JourneyKind.REDUCE -> withRecordMs(goal.targetTimeMs)
        JourneyKind.HOLD -> this
    }

private fun GoalChangePlan.toSaved(): GoalSettingsSaved =
    when (this) {
        is GoalChangePlan.ImmediatePatch -> {
            if (patch == ProfilePatch()) GoalSettingsSaved.Cancelled else GoalSettingsSaved.Applied
        }

        is GoalChangePlan.Reserve -> {
            when {
                changes.isNotEmpty() -> GoalSettingsSaved.Reserved(effectiveOn, appliedImmediately = patch != ProfilePatch())
                patch != ProfilePatch() -> GoalSettingsSaved.Applied
                else -> GoalSettingsSaved.Cancelled
            }
        }

        is GoalChangePlan.Rejected -> {
            // prepareSave가 걸러 저장까지 오지 않는다.
            GoalSettingsSaved.Applied
        }
    }

/** 목표 입력에는 현재 프로필을 쓰고, 주간 빈도에만 대기 예약을 반영한다. 이전 축·목표 예약은 저장 시 planner가 정리한다. */
internal fun UserProfile.withPending(pending: List<GoalChangeReservation>): UserProfile =
    pending.fold(this) { profile, reservation ->
        when (val value = reservation.newValue) {
            is GoalChangeValue.WeeklyFrequency -> profile.copy(weeklyFrequency = value.count)
            else -> profile
        }
    }
