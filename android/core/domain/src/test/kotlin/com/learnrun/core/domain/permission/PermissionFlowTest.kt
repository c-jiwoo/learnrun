package com.learnrun.core.domain.permission

import com.learnrun.core.domain.model.GrantState
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.LocationPermission
import com.learnrun.core.domain.model.PermissionAction
import com.learnrun.core.domain.model.PermissionState
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant
import java.util.UUID

// T099. 요청 순서는 위치(사용 중) → 위치(항상) → 동작·피트니스 → 알림 → 배터리 안내다(spec Assumptions).
class PermissionFlowTest {
    private fun state(
        location: LocationPermission = LocationPermission.NONE,
        activity: GrantState = GrantState.DENIED,
        notification: GrantState = GrantState.DENIED,
        canRequest: Boolean = true,
        activityApplicable: Boolean = true,
        notificationApplicable: Boolean = true,
        batteryGuideSeen: Boolean = false,
    ) = PermissionState(
        deviceId = Id(UUID.fromString("7f1c2a4e-1b2c-4d3e-8f40-0123456789ab")),
        location = location,
        activity = activity,
        notification = notification,
        batteryGuideSeen = batteryGuideSeen,
        locationCanRequest = canRequest,
        activityApplicable = activityApplicable,
        notificationApplicable = notificationApplicable,
        observedAt = Instant.parse("2026-10-19T00:00:00Z"),
    )

    /** 각 단계를 허용했다고 보고 흐름이 내보내는 action을 끝까지 모은다. */
    private fun runAllGranted(initial: PermissionState): List<PermissionAction> {
        var current = initial
        var progress = PermissionFlowProgress()
        val actions = mutableListOf<PermissionAction>()
        while (true) {
            val action = PermissionFlow.next(current, progress) ?: break
            actions += action
            if (action == PermissionAction.ShowBatteryGuide) break
            current =
                when (action) {
                    PermissionAction.RequestForegroundLocation -> current.copy(location = LocationPermission.WHILE_IN_USE)
                    PermissionAction.ExplainBackgroundLocation -> current.copy(location = LocationPermission.ALWAYS)
                    PermissionAction.RequestActivity -> current.copy(activity = GrantState.GRANTED)
                    PermissionAction.RequestNotification -> current.copy(notification = GrantState.GRANTED)
                    else -> current
                }
            progress = progress.after(action)
        }
        return actions
    }

    @Test
    fun `모두 허용하면 위치 사용 중, 위치 항상, 동작, 알림, 배터리 안내 순서다`() {
        assertEquals(
            listOf(
                PermissionAction.RequestForegroundLocation,
                PermissionAction.ExplainBackgroundLocation,
                PermissionAction.RequestActivity,
                PermissionAction.RequestNotification,
                PermissionAction.ShowBatteryGuide,
            ),
            runAllGranted(state()),
        )
    }

    @Test
    fun `모두 거절해도 같은 흐름에서 같은 권한을 다시 묻지 않고 배터리 안내까지 간다`() {
        var progress = PermissionFlowProgress()
        val denied = state()
        val actions = mutableListOf<PermissionAction>()
        repeat(10) {
            val action = PermissionFlow.next(denied, progress) ?: return@repeat
            actions += action
            progress = progress.after(action)
            if (action == PermissionAction.ShowBatteryGuide) return@repeat
        }
        // 위치가 없으면 백그라운드 위치는 묻지 않는다.
        assertEquals(
            listOf(
                PermissionAction.RequestForegroundLocation,
                PermissionAction.RequestActivity,
                PermissionAction.RequestNotification,
                PermissionAction.ShowBatteryGuide,
            ),
            actions.take(4),
        )
    }

    @Test
    fun `위치를 다시 묻지 못하면 첫 단계와 재요청 모두 OS 설정으로 보낸다`() {
        val blocked = state(canRequest = false)

        assertEquals(PermissionAction.OpenAppSettings, PermissionFlow.next(blocked, PermissionFlowProgress()))
        assertEquals(PermissionAction.OpenAppSettings, PermissionFlow.retryLocation(blocked))
        assertEquals(PermissionAction.RequestForegroundLocation, PermissionFlow.retryLocation(state(canRequest = true)))
    }

    @Test
    fun `설정으로 보낸 위치 단계를 끝내면 동작 권한으로 넘어간다`() {
        val blocked = state(canRequest = false)
        val progress = PermissionFlowProgress().after(PermissionAction.OpenAppSettings)

        assertEquals(PermissionAction.RequestActivity, PermissionFlow.next(blocked, progress))
    }

    @Test
    fun `API 28은 동작 권한, API 32 이하는 알림 권한 단계를 건너뛴다`() {
        val api28 =
            state(
                location = LocationPermission.ALWAYS,
                activity = GrantState.GRANTED,
                notification = GrantState.GRANTED,
                activityApplicable = false,
                notificationApplicable = false,
            )
        assertEquals(PermissionAction.ShowBatteryGuide, PermissionFlow.next(api28, PermissionFlowProgress()))

        // 비적용 권한은 값이 DENIED여도 묻지 않는다.
        val api32 =
            state(
                location = LocationPermission.ALWAYS,
                activity = GrantState.GRANTED,
                notification = GrantState.DENIED,
                notificationApplicable = false,
            )
        assertEquals(PermissionAction.ShowBatteryGuide, PermissionFlow.next(api32, PermissionFlowProgress()))
        assertEquals(
            listOf(PermissionAction.RequestForegroundLocation, PermissionAction.ShowBatteryGuide),
            runAllGranted(state(activityApplicable = false, notificationApplicable = false)).let { listOf(it.first(), it.last()) },
        )
        assertFalse(PermissionAction.RequestActivity in runAllGranted(state(activityApplicable = false)))
        assertFalse(PermissionAction.RequestNotification in runAllGranted(state(notificationApplicable = false)))
    }

    @Test
    fun `이미 허용한 권한은 묻지 않고, 배터리 안내를 봤으면 더 할 일이 없다`() {
        val allGranted =
            state(
                location = LocationPermission.ALWAYS,
                activity = GrantState.GRANTED,
                notification = GrantState.GRANTED,
            )
        assertEquals(PermissionAction.ShowBatteryGuide, PermissionFlow.next(allGranted, PermissionFlowProgress()))
        assertNull(PermissionFlow.next(allGranted.copy(batteryGuideSeen = true), PermissionFlowProgress()))
    }

    @Test
    fun `사용 중 위치만 있으면 항상 허용 안내부터 한다`() {
        assertEquals(
            PermissionAction.ExplainBackgroundLocation,
            PermissionFlow.next(state(location = LocationPermission.WHILE_IN_USE), PermissionFlowProgress()),
        )
    }

    @Test
    fun `위치 NONE은 달리기 시작만 막고 권한 흐름은 다음 단계로 간다`() {
        val noLocation = state(location = LocationPermission.NONE, activity = GrantState.GRANTED, notification = GrantState.GRANTED)
        val afterLocation = PermissionFlowProgress().after(PermissionAction.RequestForegroundLocation)

        assertFalse(noLocation.canStartRun)
        assertEquals(PermissionAction.ShowBatteryGuide, PermissionFlow.next(noLocation, afterLocation))
        assertTrue(state(location = LocationPermission.WHILE_IN_USE).canStartRun)
    }

    @Test
    fun `동작 권한 거절은 달리기를 막지 않고 케이던스만 비운다`() {
        val activityDenied = state(location = LocationPermission.ALWAYS, activity = GrantState.DENIED)

        assertTrue(activityDenied.canStartRun)
        assertFalse(activityDenied.cadenceAvailable)
        assertTrue(activityDenied.copy(activityApplicable = false).cadenceAvailable)
    }
}
