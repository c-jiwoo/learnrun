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
import com.learnrun.feature.onboarding.goal.GoalUiState
import com.learnrun.feature.onboarding.goal.goalViolations
import com.learnrun.feature.onboarding.goal.kmText
import com.learnrun.feature.onboarding.goal.toGoalInput
import com.learnrun.feature.onboarding.goal.withAxis
import com.learnrun.feature.onboarding.goal.withDistance
import com.learnrun.feature.onboarding.goal.withDuration
import com.learnrun.feature.onboarding.goal.withProfile
import com.learnrun.feature.onboarding.goal.withRecordMinutes
import com.learnrun.feature.onboarding.goal.withRecordSeconds
import com.learnrun.feature.onboarding.goal.withRecordTime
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

    data class Reserved(
        val effectiveOn: LocalDate,
    ) : GoalSettingsSaved
}

/**
 * 설정 "목표·주간 빈도" 상태. [goal]은 온보딩 목표 단계와 같은 입력 상태이고, [snapshot]은 저장소가 준 현재 값이다.
 * 편집 칸은 처음 불러올 때 적용 중인 값에 대기 예약을 덮어 채운다. 그래야 다른 항목만 바꿔 저장해도 대기 예약이 취소되지 않는다.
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
    val pending: List<GoalChangeReservation> get() = snapshot?.pending.orEmpty()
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
 * 설정 "목표·주간 빈도"(T077, research R5~R9). 스테이지 전이면 바로, 스테이지가 있으면 다음 주 월요일 적용 예약으로 저장한다.
 * 체중 줄이기는 진입 조건대로 아직 고를 수 없다(T079).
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

        fun selectAxis(axis: Axis) = editGoal { it.withAxis(axis) }

        fun changeDuration(text: String) = editGoal { it.withDuration(text) }

        fun changeDistance(text: String) = editGoal { it.withDistance(text) }

        fun choosePreset(meters: Double) = editGoal { it.copy(distanceKm = kmText(meters)) }

        fun changeRecordMinutes(text: String) = editGoal { it.withRecordMinutes(text) }

        fun changeRecordSeconds(text: String) = editGoal { it.withRecordSeconds(text) }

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
            val violations = current.goal.goalViolations()
            if (violations.isNotEmpty()) {
                _state.update { it.copy(goal = it.goal.copy(violations = violations)) }
                return
            }
            val edit = GoalEdit(axis, current.goal.toGoalInput(), current.weeklyFrequency)
            val plan = GoalChangePlanner.plan(snapshot.profile, snapshot.stage, snapshot.pending, edit, clock)
            when {
                plan is GoalChangePlan.Rejected -> {
                    _state.update { it.copy(goal = it.goal.copy(violations = listOf(plan.violation)), saved = null) }
                    return
                }

                plan is GoalChangePlan.Reserve && plan.isEmpty -> {
                    _state.update { it.copy(saveFailed = false, saved = GoalSettingsSaved.Unchanged) }
                    return
                }
            }
            _state.update { it.copy(saving = true, saveFailed = false, saved = null) }
            viewModelScope.launch {
                val result = settings.apply(plan)
                _state.update {
                    it.copy(
                        saving = false,
                        saveFailed = result is DomainResult.Failure,
                        saved = plan.toSaved().takeIf { result is DomainResult.Success },
                    )
                }
            }
        }

        /**
         * 예약을 취소한다. 축 변경과 새 축의 목표 예약은 함께 취소한다([GoalChangePlanner.cancelGroup]).
         * 취소하면 그 항목의 편집 칸을 남은 예약 기준 값으로 되돌린다. 칸에 취소한 값이 남아 있으면
         * 다른 항목만 바꿔 저장할 때 planner가 그 값을 새 변경으로 보고 다시 예약한다.
         */
        fun cancel(reservationId: Id) {
            val current = _state.value
            val snapshot = current.snapshot ?: return
            val target = snapshot.pending.firstOrNull { it.id == reservationId } ?: return
            if (current.saving) return
            val ids = GoalChangePlanner.cancelGroup(snapshot.profile, snapshot.pending, reservationId)
            val cancelled = snapshot.pending.filter { it.id in ids }
            _state.update { it.copy(saving = true, saveFailed = false, saved = null) }
            viewModelScope.launch {
                val result = settings.apply(GoalChangePlan.Reserve(emptyList(), ids, target.effectiveOn))
                _state.update {
                    val reverted = if (result is DomainResult.Success) it.revert(snapshot, cancelled) else it
                    reverted.copy(saving = false, saveFailed = result is DomainResult.Failure)
                }
            }
        }

        private fun editGoal(change: (GoalUiState) -> GoalUiState) = edit { it.copy(goal = change(it.goal).copy(violations = emptyList())) }

        private fun edit(change: (GoalSettingsUiState) -> GoalSettingsUiState) {
            if (!_state.value.loaded) return
            _state.update { change(it).copy(saveFailed = false, saved = null) }
        }
    }

private fun GoalSettingsUiState.revert(
    snapshot: GoalSettingsSnapshot,
    cancelled: List<GoalChangeReservation>,
): GoalSettingsUiState {
    val planned = snapshot.profile.withPending(snapshot.pending - cancelled.toSet())
    val fields = cancelled.map { it.field }.toSet()
    var reverted = this
    if (GoalChangeField.AXIS in fields || GoalChangeField.GOAL in fields) {
        reverted = reverted.copy(goal = GoalUiState(loaded = true).withProfile(planned))
    }
    if (GoalChangeField.WEEKLY_FREQUENCY in fields) {
        reverted = reverted.copy(weeklyFrequency = planned.weeklyFrequency ?: OnboardingRules.WEEKLY_FREQUENCY.first)
    }
    return reverted
}

private fun GoalChangePlan.toSaved(): GoalSettingsSaved =
    when (this) {
        is GoalChangePlan.ImmediatePatch -> GoalSettingsSaved.Applied
        is GoalChangePlan.Reserve -> GoalSettingsSaved.Reserved(effectiveOn)
        is GoalChangePlan.Rejected -> GoalSettingsSaved.Unchanged
    }

/** 적용 중인 프로필에 대기 예약 값을 덮는다. 예약 Goal의 RECORD 목표 거리는 goal.distanceMeters다. */
internal fun UserProfile.withPending(pending: List<GoalChangeReservation>): UserProfile =
    pending.fold(this) { profile, reservation ->
        when (val value = reservation.newValue) {
            is GoalChangeValue.AxisValue -> {
                profile.copy(axis = value.axis)
            }

            is GoalChangeValue.GoalValue -> {
                profile.copy(
                    goal = value.goal,
                    targetDistanceMeters = if (value.goal.axis == Axis.RECORD) value.goal.distanceMeters else profile.targetDistanceMeters,
                )
            }

            is GoalChangeValue.WeeklyFrequency -> {
                profile.copy(weeklyFrequency = value.count)
            }
        }
    }
