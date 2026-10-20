package com.learnrun.feature.tracking.service

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// T003: 위치 FGS 선언과 권한(FR-001). 사용 중 위치 권한만 쓰고 ACCESS_BACKGROUND_LOCATION은 선언하지 않는다(research 1절).
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RunTrackingServiceManifestTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun `RunTrackingService는 location 타입 foreground service로 내보내지 않고 선언한다`() {
        val info =
            context.packageManager.getServiceInfo(
                ComponentName(context, RunTrackingService::class.java),
                0,
            )

        assertEquals(ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION, info.foregroundServiceType)
        assertFalse(info.exported)
    }

    @Test
    fun `기록에 필요한 권한은 선언하고 백그라운드 위치 권한은 선언하지 않는다`() {
        val requested =
            context.packageManager
                .getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS)
                .requestedPermissions
                .orEmpty()
                .toSet()

        val required =
            setOf(
                "android.permission.ACCESS_COARSE_LOCATION",
                "android.permission.ACCESS_FINE_LOCATION",
                "android.permission.FOREGROUND_SERVICE",
                "android.permission.FOREGROUND_SERVICE_LOCATION",
                "android.permission.POST_NOTIFICATIONS",
                "android.permission.ACTIVITY_RECOGNITION",
                "android.permission.WAKE_LOCK",
            )
        assertTrue("빠진 권한: ${required - requested}", requested.containsAll(required))
        assertFalse(requested.contains("android.permission.ACCESS_BACKGROUND_LOCATION"))
    }
}
