package com.learnrun.core.domain.permission

import com.learnrun.core.domain.model.GrantState
import com.learnrun.core.domain.model.LocationPermission
import com.learnrun.core.domain.model.PermissionAction
import com.learnrun.core.domain.model.PermissionState

enum class PermissionStep {
    FOREGROUND_LOCATION,
    BACKGROUND_LOCATION,
    ACTIVITY,
    NOTIFICATION,
}

/** 이번 권한 흐름에서 이미 묻거나 건너뛴 단계. 거절한 권한을 같은 흐름에서 또 묻지 않으려고 둔다. */
data class PermissionFlowProgress(
    val done: Set<PermissionStep> = emptySet(),
) {
    fun after(action: PermissionAction): PermissionFlowProgress {
        val step =
            when (action) {
                // 흐름 안에서 설정으로 보내는 건 위치 단계뿐이다.
                PermissionAction.RequestForegroundLocation, PermissionAction.OpenAppSettings -> PermissionStep.FOREGROUND_LOCATION

                PermissionAction.ExplainBackgroundLocation -> PermissionStep.BACKGROUND_LOCATION

                PermissionAction.RequestActivity -> PermissionStep.ACTIVITY

                PermissionAction.RequestNotification -> PermissionStep.NOTIFICATION

                PermissionAction.ShowBatteryGuide -> return this
            }
        return copy(done = done + step)
    }
}

/**
 * 권한 다음 행동 규칙(FR-006~FR-010). 순서는 위치(사용 중) → 위치(항상) → 동작·피트니스 → 알림 → 배터리 안내다.
 * OS 버전상 비적용인 권한은 묻지 않는다(data-model 13절).
 */
object PermissionFlow {
    fun next(
        state: PermissionState,
        progress: PermissionFlowProgress,
    ): PermissionAction? {
        val done = progress.done
        return when {
            PermissionStep.FOREGROUND_LOCATION !in done && state.location == LocationPermission.NONE -> {
                retryLocation(state)
            }

            PermissionStep.BACKGROUND_LOCATION !in done && state.location == LocationPermission.WHILE_IN_USE -> {
                PermissionAction.ExplainBackgroundLocation
            }

            PermissionStep.ACTIVITY !in done && state.activityApplicable && state.activity == GrantState.DENIED -> {
                PermissionAction.RequestActivity
            }

            PermissionStep.NOTIFICATION !in done && state.notificationApplicable && state.notification == GrantState.DENIED -> {
                PermissionAction.RequestNotification
            }

            !state.batteryGuideSeen -> {
                PermissionAction.ShowBatteryGuide
            }

            else -> {
                null
            }
        }
    }

    /** 위치 재요청 버튼. OS가 더 묻지 않으면 설정 화면으로 보낸다(FR-010). */
    fun retryLocation(state: PermissionState): PermissionAction =
        if (state.locationCanRequest) PermissionAction.RequestForegroundLocation else PermissionAction.OpenAppSettings
}
