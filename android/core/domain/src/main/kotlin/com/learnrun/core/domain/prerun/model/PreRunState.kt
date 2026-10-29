package com.learnrun.core.domain.prerun.model

import com.learnrun.core.domain.assessment.model.AssessmentPlan
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.interval.IntervalPlan
import com.learnrun.core.domain.model.PhonePosition
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.prerun.PainArea
import com.learnrun.core.domain.stage.model.ResolvedRunTarget
import com.learnrun.core.domain.stage.model.RunSelection
import com.learnrun.core.domain.stage.model.TodayRunPlan
import com.learnrun.core.domain.watch.WatchBatteryPolicy

/** 시작 화면 모드(data-model §2). REDIRECT_*는 화면을 그리지 않고 002·003으로 보낸다(FR-004). */
enum class PreRunScreenMode {
    STAGE,
    ASSESSMENT,
    REDIRECT_ONBOARDING,
    REDIRECT_LADDER_SELECTION,
}

data class PreRunCheckIn(
    val pain: Boolean?,
    val painAreas: Set<PainArea>,
    val fatigue: Int?,
) {
    /** 통증·피로도 두 문항을 모두 답했다. 부위는 고르지 않아도 된다(FR-006). */
    val complete: Boolean get() = pain != null && fatigue != null

    companion object {
        val EMPTY = PreRunCheckIn(pain = null, painAreas = emptySet(), fatigue = null)
    }
}

data class RunModeOption(
    val mode: RunMode,
    val enabled: Boolean,
    val lockReason: RunModeLock?,
)

/** 접힌 한 줄 요약. draft 값이 있으면 우선하고 없으면 프로필 기본값이다(research §7). */
data class RunModeSummary(
    val mode: RunMode,
    val phonePosition: PhonePosition?,
    val autoPause: Boolean,
    val expanded: Boolean,
)

enum class PermissionCardKind {
    PERMISSION,
    LOCATION_OFF,
}

/** 시작 버튼 자리에 둘 것(data-model §2 `primaryAction` 규칙). */
sealed interface PreRunPrimaryAction {
    data class Start(
        val enabled: Boolean,
    ) : PreRunPrimaryAction

    data class SendToWatch(
        val enabled: Boolean,
    ) : PreRunPrimaryAction

    data class PermissionCard(
        val kind: PermissionCardKind,
    ) : PreRunPrimaryAction
}

/**
 * `ObservePreRunState`가 내는 시작 화면 상태(data-model §2). 저장하지 않는다.
 * [todayPlan]·[selection]·[resolvedTarget]·[weekOrdinal]은 STAGE에서만, [assessmentPlan]은 ASSESSMENT에서만,
 * [intervalPlan]은 선택 종류가 INTERVAL일 때만 있다.
 */
data class PreRunState(
    val screenMode: PreRunScreenMode,
    val error: DomainError? = null,
    val todayPlan: TodayRunPlan? = null,
    val selection: RunSelection? = null,
    val resolvedTarget: ResolvedRunTarget? = null,
    val weekOrdinal: Int? = null,
    val assessmentPlan: AssessmentPlan? = null,
    val intervalPlan: IntervalPlan? = null,
    val checkIn: PreRunCheckIn = PreRunCheckIn.EMPTY,
    val runModeOptions: List<RunModeOption> = emptyList(),
    val runModeSummary: RunModeSummary? = null,
    val weather: WindForecast = WindForecast.Loading,
    val gps: GpsStatus = GpsStatus.SEARCHING,
    // 조건을 다 채우기 전에는 시작할 수 없다. 채우는 규칙은 US1~US3에서 붙인다.
    val primaryAction: PreRunPrimaryAction = PreRunPrimaryAction.Start(enabled = false),
    // PHONE_WATCH 시작 응답을 기다리는 동안의 표시 전용 상태다. 실제 확인·fallback은 013·006이 맡는다.
    val waitingForWatchStart: Boolean = false,
    val watchBatteryPercent: Int? = null,
) {
    val watchBatteryLow: Boolean get() = runModeSummary?.mode == RunMode.WATCH && WatchBatteryPolicy.isLow(watchBatteryPercent)
}
