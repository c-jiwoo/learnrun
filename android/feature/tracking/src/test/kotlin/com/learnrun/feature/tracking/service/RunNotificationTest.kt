package com.learnrun.feature.tracking.service

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

// S15P31E104-275: debug 빌드는 샘플·시뮬레이터 화면을 taskAffinity가 다른 launcher로 먼저 선언한다.
// 알림은 그 화면이 아니라 앱 기본 task의 launcher를 열어야 달리기 화면으로 간다.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RunNotificationTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun `다른 task의 launcher가 먼저 있어도 알림은 앱 기본 task의 launcher를 연다`() {
        // 실제 기기는 manifest 선언 순서로 고른다. Robolectric은 순서를 따르지 않아 우선순위로 샘플 화면이 먼저 오게 한다.
        addLauncher("com.learnrun.debug.SampleInjectorActivity", taskAffinity = "com.learnrun.debug.sample", priority = 1)
        addLauncher("com.learnrun.MainActivity", taskAffinity = context.applicationInfo.taskAffinity)

        val notification = RunNotification(context).build(null)

        val opened = shadowOf(notification.contentIntent).savedIntent
        assertEquals(ComponentName(context.packageName, "com.learnrun.MainActivity"), opened.component)
        assertTrue(opened.getBooleanExtra(RunNotification.EXTRA_OPEN_RUN, false))
        val finish = notification.actions.last().actionIntent
        assertEquals(opened.component, shadowOf(finish).savedIntent.component)
    }

    private fun addLauncher(
        name: String,
        taskAffinity: String,
        priority: Int = 0,
    ) {
        val packageManager = shadowOf(context.packageManager)
        val component = ComponentName(context.packageName, name)
        packageManager.addOrUpdateActivity(
            ActivityInfo().apply {
                this.name = name
                packageName = context.packageName
                this.taskAffinity = taskAffinity
                applicationInfo = context.applicationInfo
                exported = true
            },
        )
        packageManager.addIntentFilterForActivity(
            component,
            IntentFilter(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_LAUNCHER)
                this.priority = priority
            },
        )
    }
}
