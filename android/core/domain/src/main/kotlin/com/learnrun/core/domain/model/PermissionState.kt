package com.learnrun.core.domain.model

import java.time.Instant

enum class LocationPermission {
    NONE,
    WHILE_IN_USE,
    ALWAYS,
}

enum class GrantState {
    GRANTED,
    DENIED,
}

/**
 * 기기 권한 상태(data-model 13절). OS가 원본이며 서버에 저장하지 않는다.
 * OS 버전상 해당 없는 권한은 applicable=false로 구분한다.
 */
data class PermissionState(
    val deviceId: Id,
    val location: LocationPermission,
    val activity: GrantState,
    val notification: GrantState,
    // 안내를 봤다는 뜻이지 배터리 최적화 제외 상태가 아니다.
    val batteryGuideSeen: Boolean,
    val locationCanRequest: Boolean,
    val activityApplicable: Boolean,
    val notificationApplicable: Boolean,
    val observedAt: Instant,
) {
    /** 위치 NONE은 달리기 시작만 막는다. */
    val canStartRun: Boolean get() = location != LocationPermission.NONE

    /** 동작 권한 거절은 달리기를 허용하되 케이던스를 비운다. */
    val cadenceAvailable: Boolean get() = !activityApplicable || activity == GrantState.GRANTED
}

/** domain이 내보내는 권한 다음 행동. Activity 실행은 UI adapter가 한다. */
enum class PermissionAction {
    RequestForegroundLocation,
    ExplainBackgroundLocation,
    OpenAppSettings,
    RequestActivity,
    RequestNotification,
    ShowBatteryGuide,
}

/** 위치 권한이 [previous]에서 [current]로 낮아진 것을 [observedAt]에 확인했다. */
data class LocationRevocation(
    val previous: LocationPermission,
    val current: LocationPermission,
    val observedAt: Instant,
)
