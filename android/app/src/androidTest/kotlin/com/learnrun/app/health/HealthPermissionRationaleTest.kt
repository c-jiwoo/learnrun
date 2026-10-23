package com.learnrun.app.health

import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * T050: Health Connect가 여는 두 진입점이 같은 사용 목적 안내 화면으로 가는지 본다(contracts/health-connect.md 1절).
 * Android 14 이상 alias는 START_VIEW_PERMISSION_USAGE 권한이 있어야 열 수 있어 해석 결과만 확인한다.
 */
@RunWith(AndroidJUnit4::class)
class HealthPermissionRationaleTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val target = HealthPermissionRationaleActivity::class.java.name

    private fun resolve(intent: Intent): ResolveInfo {
        val matches = context.packageManager.queryIntentActivities(intent.setPackage(context.packageName), PackageManager.MATCH_ALL)
        assertEquals("앱 안에서 한 화면만 받아야 한다", 1, matches.size)
        return matches.single()
    }

    // alias면 targetActivity, 아니면 자기 이름이 실제로 뜨는 화면이다.
    private fun ResolveInfo.screen(): String = activityInfo.targetActivity ?: activityInfo.name

    @Test
    fun rationaleActionOpensRationaleScreen() {
        val info = resolve(Intent(ACTION_SHOW_PERMISSIONS_RATIONALE))

        assertEquals(target, info.screen())
        assertTrue(info.activityInfo.exported)
    }

    @Test
    fun permissionUsageAliasOpensSameScreen() {
        val info = resolve(Intent(ACTION_VIEW_PERMISSION_USAGE).addCategory(CATEGORY_HEALTH_PERMISSIONS))

        assertEquals(target, info.screen())
        assertEquals(START_VIEW_PERMISSION_USAGE, info.activityInfo.permission)
    }

    @Test
    fun rationaleScreenLaunches() {
        val intent = Intent(ACTION_SHOW_PERMISSIONS_RATIONALE).setPackage(context.packageName)

        ActivityScenario.launch<HealthPermissionRationaleActivity>(intent).use { scenario ->
            scenario.onActivity { activity -> assertEquals(target, activity::class.java.name) }
        }
    }

    private companion object {
        const val ACTION_SHOW_PERMISSIONS_RATIONALE = "androidx.health.ACTION_SHOW_PERMISSIONS_RATIONALE"
        const val ACTION_VIEW_PERMISSION_USAGE = "android.intent.action.VIEW_PERMISSION_USAGE"
        const val CATEGORY_HEALTH_PERMISSIONS = "android.intent.category.HEALTH_PERMISSIONS"
        const val START_VIEW_PERMISSION_USAGE = "android.permission.START_VIEW_PERMISSION_USAGE"
    }
}
