package com.learnrun.feature.foundation.battery

import android.content.ActivityNotFoundException
import android.content.ContextWrapper
import android.content.Intent
import android.provider.Settings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

// 제조사 ROM이 화면을 빼 두거나(ActivityNotFoundException) 막아 두면(SecurityException) 다음 화면으로 넘어간다.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class BatterySettingsLauncherTest {
    private class RecordingContext(
        private val failures: Map<String, () -> Exception>,
    ) : ContextWrapper(RuntimeEnvironment.getApplication()) {
        val tried = mutableListOf<String>()

        override fun startActivity(intent: Intent) {
            val action = intent.action!!
            tried += action
            failures[action]?.let { throw it() }
        }
    }

    @Test
    fun `배터리 최적화는 런런 앱 정보를 먼저 연다`() {
        val context = RecordingContext(emptyMap())

        assertTrue(openSettings(context, BatterySettingsTarget.BATTERY_OPTIMIZATION))
        assertEquals(listOf(Settings.ACTION_APPLICATION_DETAILS_SETTINGS), context.tried)
    }

    @Test
    fun `앱 정보가 SecurityException을 던지면 배터리 최적화 목록으로 넘어간다`() {
        val context =
            RecordingContext(mapOf(Settings.ACTION_APPLICATION_DETAILS_SETTINGS to { SecurityException("blocked") }))

        assertTrue(openSettings(context, BatterySettingsTarget.BATTERY_OPTIMIZATION))
        assertEquals(
            listOf(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
            context.tried,
        )
    }

    @Test
    fun `모든 화면을 못 열면 false를 돌려준다`() {
        val context =
            RecordingContext(
                mapOf(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS to { ActivityNotFoundException() },
                    Settings.ACTION_SETTINGS to { SecurityException("blocked") },
                ),
            )

        assertFalse(openSettings(context, BatterySettingsTarget.APP_DETAILS))
        assertEquals(settingsActions(BatterySettingsTarget.APP_DETAILS), context.tried)
    }
}
