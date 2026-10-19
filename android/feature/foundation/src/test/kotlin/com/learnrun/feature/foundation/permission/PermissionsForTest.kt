package com.learnrun.feature.foundation.permission

import android.Manifest
import com.learnrun.core.domain.model.PermissionAction
import org.junit.Assert.assertArrayEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// OS 버전별로 실제 요청할 권한. 비적용 권한은 빈 배열이라 launcher가 바로 결과를 돌려준다.
@RunWith(RobolectricTestRunner::class)
class PermissionsForTest {
    private val foreground = arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)

    @Test
    @Config(sdk = [28])
    fun `API 28은 전경 위치만 요청한다`() {
        assertArrayEquals(foreground, permissionsFor(PermissionAction.RequestForegroundLocation))
        assertArrayEquals(emptyArray<String>(), permissionsFor(PermissionAction.ExplainBackgroundLocation))
        assertArrayEquals(emptyArray<String>(), permissionsFor(PermissionAction.RequestActivity))
        assertArrayEquals(emptyArray<String>(), permissionsFor(PermissionAction.RequestNotification))
    }

    @Test
    @Config(sdk = [29, 30, 32])
    fun `API 29~32는 백그라운드 위치·동작 권한을 요청하고 알림 권한은 요청하지 않는다`() {
        assertArrayEquals(foreground, permissionsFor(PermissionAction.RequestForegroundLocation))
        assertArrayEquals(
            arrayOf(Manifest.permission.ACCESS_BACKGROUND_LOCATION),
            permissionsFor(PermissionAction.ExplainBackgroundLocation),
        )
        assertArrayEquals(arrayOf(Manifest.permission.ACTIVITY_RECOGNITION), permissionsFor(PermissionAction.RequestActivity))
        assertArrayEquals(emptyArray<String>(), permissionsFor(PermissionAction.RequestNotification))
    }

    @Test
    @Config(sdk = [33, 34, 36])
    fun `API 33 이상은 알림 권한도 요청한다`() {
        assertArrayEquals(foreground, permissionsFor(PermissionAction.RequestForegroundLocation))
        assertArrayEquals(
            arrayOf(Manifest.permission.ACCESS_BACKGROUND_LOCATION),
            permissionsFor(PermissionAction.ExplainBackgroundLocation),
        )
        assertArrayEquals(arrayOf(Manifest.permission.ACTIVITY_RECOGNITION), permissionsFor(PermissionAction.RequestActivity))
        assertArrayEquals(arrayOf(Manifest.permission.POST_NOTIFICATIONS), permissionsFor(PermissionAction.RequestNotification))
    }

    @Test
    @Config(sdk = [34])
    fun `설정 화면과 배터리 안내는 권한을 요청하지 않는다`() {
        assertArrayEquals(emptyArray<String>(), permissionsFor(PermissionAction.OpenAppSettings))
        assertArrayEquals(emptyArray<String>(), permissionsFor(PermissionAction.ShowBatteryGuide))
    }
}
