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

// S15P31E104-275: debug 빌드는 샘플·시뮬레이터·기록 확인 화면을 launcher로 더 둔다. 기록 확인 화면은 앱 기본 taskAffinity를 쓴다.
// debug manifest가 MainActivity에만 INFO category를 붙이고, getLaunchIntentForPackage는 INFO를 LAUNCHER보다 먼저 찾으므로
// 알림은 그 화면들이 아니라 MainActivity를 열어 달리기 화면으로 간다.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RunNotificationTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun `debug launcher가 여럿이어도 알림은 INFO 진입점인 MainActivity를 연다`() {
        // 실제 기기는 manifest 선언 순서로 고른다. Robolectric은 순서를 따르지 않아 우선순위로 debug 화면이 먼저 오게 한다.
        addLauncher("com.learnrun.debug.SampleInjectorActivity", taskAffinity = "com.learnrun.debug.sample", priority = 1)
        addLauncher("com.learnrun.app.records.RecordsDebugActivity", taskAffinity = context.applicationInfo.taskAffinity, priority = 1)
        addLauncher("com.learnrun.MainActivity", taskAffinity = context.applicationInfo.taskAffinity, category = Intent.CATEGORY_INFO)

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
        category: String = Intent.CATEGORY_LAUNCHER,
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
                addCategory(category)
                this.priority = priority
            },
        )
    }
}
