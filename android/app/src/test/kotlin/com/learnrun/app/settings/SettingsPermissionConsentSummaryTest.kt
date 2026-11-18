package com.learnrun.app.settings

import com.learnrun.core.domain.model.GrantState
import com.learnrun.core.domain.model.LocationPermission
import com.learnrun.core.domain.model.PermissionState
import com.learnrun.core.domain.model.consent.ConsentKind
import com.learnrun.core.domain.model.consent.ConsentState
import com.learnrun.core.domain.model.consent.ConsentStatus
import com.learnrun.core.domain.model.consent.EffectiveConsent
import com.learnrun.core.fixtures.fake.FakePermissionStateProvider
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.time.DayOfWeek
import java.time.Instant

/** 설정 목록 "권한"·"동의 관리" 값(S15P31E104-640)과 러닝 알림 요일 값. */
@OptIn(ExperimentalCoroutinesApi::class)
class SettingsPermissionConsentSummaryTest {
    private fun permission(
        location: LocationPermission = LocationPermission.ALWAYS,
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

    private fun consents(vararg granted: ConsentKind) =
        ConsentState(
            ConsentKind.entries.associateWith {
                EffectiveConsent(it, if (it in granted) ConsentStatus.GRANTED else ConsentStatus.WITHDRAWN, null, false)
            },
        )

    @Test
    fun `위치 항상 허용과 동작·알림이 모두 켜져야 모두 허용이고 동의는 효력 있는 것만 센다`() =
        runTest(UnconfinedTestDispatcher()) {
            val permissions = MutableStateFlow(permission())
            val consent = MutableStateFlow(consents(ConsentKind.AI_FEEDBACK, ConsentKind.TRAINING))
            val seen = mutableListOf<SettingsSummary>()
            flowOf(SettingsSummary()).withPermissionsAndConsents(permissions, consent).onEach(seen::add).launchIn(backgroundScope)

            assertEquals(true, seen.last().allPermissionsGranted)
            assertEquals(2, seen.last().grantedConsents)

            permissions.value = permission(location = LocationPermission.WHILE_IN_USE)
            assertEquals(false, seen.last().allPermissionsGranted)

            // 동작 권한이 해당 없는 OS(API 28)는 동작을 따지지 않는다.
            permissions.value = permission(activity = GrantState.DENIED, activityApplicable = false)
            assertEquals(true, seen.last().allPermissionsGranted)

            permissions.value = permission(activity = GrantState.DENIED)
            assertEquals(false, seen.last().allPermissionsGranted)

            permissions.value = permission(notification = GrantState.DENIED)
            assertEquals(false, seen.last().allPermissionsGranted)

            consent.value = consents(ConsentKind.AI_FEEDBACK)
            assertEquals(1, seen.last().grantedConsents)
        }

    @Test
    fun `러닝 알림 요일은 월요일부터 이어 쓴다`() {
        assertEquals("월·수·금", dayNames(setOf(DayOfWeek.FRIDAY, DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY), "·"))
        assertEquals("일", dayNames(setOf(DayOfWeek.SUNDAY), "·"))
    }
}
