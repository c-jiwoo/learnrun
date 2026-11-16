package com.learnrun.feature.foundation.permission

import com.learnrun.core.designsystem.component.diorama.PermBadge
import com.learnrun.core.designsystem.component.diorama.SettingsObjectKind
import com.learnrun.core.domain.model.GrantState
import com.learnrun.core.domain.model.LocationPermission
import com.learnrun.core.domain.model.PermissionState
import com.learnrun.core.fixtures.fake.FakePermissionStateProvider
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.time.Instant

/** 권한 화면 머리 그림 배지가 권한 상태를 따른다(S15P31E104-640). */
class PermissionHeaderObjectTest {
    private fun permission(
        location: LocationPermission,
        activity: GrantState = GrantState.GRANTED,
        activityApplicable: Boolean = true,
        notification: GrantState = GrantState.GRANTED,
    ) = PermissionState(
        deviceId = FakePermissionStateProvider.DEVICE_ID,
        location = location,
        activity = activity,
        notification = notification,
        batteryGuideSeen = false,
        locationCanRequest = true,
        activityApplicable = activityApplicable,
        notificationApplicable = true,
        observedAt = Instant.parse("2026-11-16T00:00:00Z"),
    )

    @Test
    fun `위치는 항상 허용 사용 중에만 꺼짐을 나누고 동작·알림은 켜짐과 꺼짐만 본다`() {
        assertEquals(SettingsObjectKind.Perm(), permission(LocationPermission.ALWAYS).headerObject())
        assertEquals(
            SettingsObjectKind.Perm(location = PermBadge.PARTIAL, motion = PermBadge.OFF, notification = PermBadge.OFF),
            permission(LocationPermission.WHILE_IN_USE, activity = GrantState.DENIED, notification = GrantState.DENIED).headerObject(),
        )
        assertEquals(SettingsObjectKind.Perm(location = PermBadge.OFF), permission(LocationPermission.NONE).headerObject())
        // 동작 권한이 해당 없는 OS는 허용으로 그린다.
        assertEquals(
            SettingsObjectKind.Perm(),
            permission(LocationPermission.ALWAYS, activity = GrantState.DENIED, activityApplicable = false).headerObject(),
        )
    }
}
