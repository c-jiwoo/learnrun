package com.learnrun.feature.onboarding.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.GoalChangeField
import com.learnrun.core.domain.model.GoalChangeReservation
import com.learnrun.core.domain.model.GoalChangeValue
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.UserProfile
import com.learnrun.core.domain.onboarding.GoalChangePlan
import com.learnrun.core.domain.onboarding.GoalChangePlanner
import com.learnrun.core.domain.onboarding.GoalEdit
import com.learnrun.core.domain.onboarding.GoalSettingsRepository
import com.learnrun.core.domain.onboarding.GoalSettingsSnapshot
import com.learnrun.core.domain.onboarding.OnboardingRules
import com.learnrun.core.domain.onboarding.RecordGoalSuggestion
import com.learnrun.core.domain.port.ProfilePatch
import com.learnrun.feature.onboarding.goal.GoalUiState
import com.learnrun.feature.onboarding.goal.WeightSubmission
import com.learnrun.feature.onboarding.goal.goalViolations
import com.learnrun.feature.onboarding.goal.kmText
import com.learnrun.feature.onboarding.goal.toGoalInput
import com.learnrun.feature.onboarding.goal.weightSubmission
import com.learnrun.feature.onboarding.goal.withAxis
import com.learnrun.feature.onboarding.goal.withCurrentKg
import com.learnrun.feature.onboarding.goal.withDistance
import com.learnrun.feature.onboarding.goal.withDuration
import com.learnrun.feature.onboarding.goal.withPeriodWeeks
import com.learnrun.feature.onboarding.goal.withProfile
import com.learnrun.feature.onboarding.goal.withRecordMinutes
import com.learnrun.feature.onboarding.goal.withRecordSeconds
import com.learnrun.feature.onboarding.goal.withRecordTime
import com.learnrun.feature.onboarding.goal.withTargetKg
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate
import javax.inject.Inject

/** 저장 결과 안내. [Reserved]면 적용일을 보여 준다. [Unchanged]는 바뀐 것이 없어 저장하지 않았다. */
sealed interface GoalSettingsSaved {
    data object Applied : GoalSettingsSaved

    data object Unchanged : GoalSettingsSaved

    data object Cancelled : GoalSettingsSaved

    data class Reserved(
        val effectiveOn: LocalDate,
        val appliedImmediately: Boolean = false,
    ) : GoalSettingsSaved
}

/**
 * 설정 "목표·주간 빈도" 상태. [goal]은 온보딩 목표 단계와 같은 입력 상태이고, [snapshot]은 저장소가 준 현재 값이다.
 * 목표는 현재 프로필로 채우고 주간 빈도 입력에만 대기 예약을 반영한다. 다른 항목을 저장할 때 주간 빈도 예약이 취소되지 않게 한다.
 */
data class GoalSettingsUiState(
    val snapshot: GoalSettingsSnapshot? = null,
    val goal: GoalUiState = GoalUiState(),
    val weeklyFrequency: Int = OnboardingRules.WEEKLY_FREQUENCY.first,
    val saving: Boolean = false,
    val saveFailed: Boolean = false,
    val saved: GoalSettingsSaved? = null,
) {
    val loaded: Boolean get() = snapshot != null
    val hasStage: Boolean get() = snapshot?.stage != null
    val pending: List<GoalChangeReservation>
        get() = snapshot?.pending.orEmpty().filter { it.field == GoalChangeField.WEEKLY_FREQUENCY }
    val canDecrease: Boolean get() = loaded && weeklyFrequency > OnboardingRules.WEEKLY_FREQUENCY.first
    val canIncrease: Boolean get() = loaded && weeklyFrequency < OnboardingRules.WEEKLY_FREQUENCY.last

    /** 기록 줄이기 목표 기록을 비웠을 때만 마지막 유효 측정의 예상 기록을 추천한다(T080, research R9). */
    val recordSuggestionMs: Long?
        get() {
            if (goal.axis != Axis.RECORD || goal.recordMinutes.isNotBlank() || goal.recordSeconds.isNotBlank()) return null
            val distance = goal.toGoalInput().distanceMeters ?: return null
            return RecordGoalSuggestion.suggest(snapshot?.lastValidMeasurement, distance)
        }
}

/**
 * 목표는 바로 적용하고 주간 빈도만 스테이지 뒤 다음 주 월요일 적용으로 예약한다(T098).
 * 체중 줄이기를 고르면 체중 입력([GoalUiState.weight])을 같이 받고, 현재 체중이 프로필과 다르거나 없던 값이면
 * 저장할 때 011 `addManual(..., GOAL_CHANGE)`로 함께 저장한다(T079). 스테이지는 목표 없는 이어 달리는 시간 사다리로 이어진다.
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

        init {
            viewModelScope.launch {
                settings.observe().collect { snapshot ->
                    _state.update { current ->
                        if (current.loaded) {
                            current.copy(snapshot = snapshot)
                        } else {
                            val planned = snapshot.profile.withPending(snapshot.pending)
                            current.copy(
                                snapshot = snapshot,
                                goal = GoalUiState(loaded = true).withProfile(planned),
                                weeklyFrequency = planned.weeklyFrequency ?: OnboardingRules.WEEKLY_FREQUENCY.first,
                            )
                        }
                    }
                }
            }
        }

        /** 적용 시점 안내의 기준 날짜. 예약 날짜와 같은 [clock]으로 계산해 안내 문구와 실제 예약 날짜가 어긋나지 않게 한다. */
        fun today(): LocalDate = clock.now().atZone(clock.zoneId()).toLocalDate()

        fun selectAxis(axis: Axis) = editGoal { it.withAxis(axis) }

        fun changeDuration(text: String) = editGoal { it.withDuration(text) }

        fun changeDistance(text: String) = editGoal { it.withDistance(text) }

        fun choosePreset(meters: Double) = editGoal { it.copy(distanceKm = kmText(meters)) }

        fun changeRecordMinutes(text: String) = editGoal { it.withRecordMinutes(text) }

        fun changeRecordSeconds(text: String) = editGoal { it.withRecordSeconds(text) }

        fun changeCurrentWeight(text: String) = editGoal { it.copy(weight = it.weight.withCurrentKg(text)) }

        fun changeTargetWeight(text: String) = editGoal { it.copy(weight = it.weight.withTargetKg(text)) }

        fun changePeriodWeeks(text: String) = editGoal { it.copy(weight = it.weight.withPeriodWeeks(text)) }

        /** 추천값은 사용자가 고를 때만 목표 기록에 넣는다. */
        fun useRecordSuggestion() {
            val ms = _state.value.recordSuggestionMs ?: return
            editGoal { it.withRecordTime(ms) }
        }

        fun decrease() {
            if (_state.value.canDecrease) edit { it.copy(weeklyFrequency = it.weeklyFrequency - 1) }
        }

        fun increase() {
            if (_state.value.canIncrease) edit { it.copy(weeklyFrequency = it.weeklyFrequency + 1) }
        }

        /** 횟수 키(2~5회)로 바로 고른다. 범위 밖 값은 무시한다. */
        fun selectWeeklyFrequency(count: Int) {
            if (_state.value.loaded && count in OnboardingRules.WEEKLY_FREQUENCY) edit { it.copy(weeklyFrequency = count) }
        }

        fun submit() {
            val current = _state.value
            val snapshot = current.snapshot ?: return
            val axis = current.goal.axis ?: return
            if (current.saving) return
            var input = current.goal.toGoalInput()
            var weightKg: Double? = null
            if (axis == Axis.WEIGHT) {
                when (val result = current.goal.weight.weightSubmission()) {
                    is WeightSubmission.Blocked -> {
                        _state.update { it.copy(goal = it.goal.copy(weight = result.state), saved = null) }
                        return
                    }

                    is WeightSubmission.Ready -> {
                        input = result.input.goal
                        // 프로필과 같은 체중이면 체중 기록을 또 만들지 않는다.
                        weightKg = result.input.currentWeightKg.takeIf { it != snapshot.profile.currentWeightKg }
                    }
                }
            } else {
                val violations = current.goal.goalViolations()
                if (violations.isNotEmpty()) {
                    _state.update { it.copy(goal = it.goal.copy(violations = violations)) }
                    return
                }
            }
            val edit = GoalEdit(axis, input, current.weeklyFrequency)
            val plan = GoalChangePlanner.plan(snapshot.profile, snapshot.stage, snapshot.pending, edit, clock)
            when {
                weightKg != null && plan !is GoalChangePlan.Rejected -> {
                    Unit
                }

                plan is GoalChangePlan.Rejected -> {
                    _state.update { it.copy(goal = it.goal.copy(violations = listOf(plan.violation)), saved = null) }
                    return
                }

                plan is GoalChangePlan.Reserve && plan.isEmpty -> {
                    _state.update { it.copy(saveFailed = false, saved = GoalSettingsSaved.Unchanged) }
                    return
                }

                plan is GoalChangePlan.ImmediatePatch && plan.patch == ProfilePatch() && plan.cancelIds.isEmpty() -> {
                    _state.update { it.copy(saveFailed = false, saved = GoalSettingsSaved.Unchanged) }
                    return
                }
            }
            _state.update { it.copy(saving = true, saveFailed = false, saved = null) }
            viewModelScope.launch {
                val result = settings.apply(plan, weightKg)
                _state.update {
                    it.copy(
                        saving = false,
                        saveFailed = result is DomainResult.Failure,
                        saved = plan.toSaved(weightSaved = weightKg != null).takeIf { result is DomainResult.Success },
                    )
                }
            }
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
                    it.copy(
                        weeklyFrequency =
                            if (result is DomainResult.Success) {
                                snapshot.profile.weeklyFrequency ?: OnboardingRules.WEEKLY_FREQUENCY.first
                            } else {
                                it.weeklyFrequency
                            },
                        saving = false,
                        saveFailed = result is DomainResult.Failure,
                        saved = GoalSettingsSaved.Cancelled.takeIf { result is DomainResult.Success },
                    )
                }
            }
        }

        private fun editGoal(change: (GoalUiState) -> GoalUiState) = edit { it.copy(goal = change(it.goal).copy(violations = emptyList())) }

        private fun edit(change: (GoalSettingsUiState) -> GoalSettingsUiState) {
            if (!_state.value.loaded) return
            _state.update { change(it).copy(saveFailed = false, saved = null) }
        }
    }

private fun GoalChangePlan.toSaved(weightSaved: Boolean = false): GoalSettingsSaved =
    when (this) {
        is GoalChangePlan.ImmediatePatch -> {
            if (patch == ProfilePatch() && !weightSaved) GoalSettingsSaved.Cancelled else GoalSettingsSaved.Applied
        }

        is GoalChangePlan.Reserve -> {
            when {
                changes.isNotEmpty() -> GoalSettingsSaved.Reserved(effectiveOn, appliedImmediately = patch != ProfilePatch())
                patch != ProfilePatch() || weightSaved -> GoalSettingsSaved.Applied
                else -> GoalSettingsSaved.Cancelled
            }
        }

        is GoalChangePlan.Rejected -> {
            GoalSettingsSaved.Unchanged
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
