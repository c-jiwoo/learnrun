package com.learnrun.core.designsystem.component

import android.provider.Settings
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 001 T248: 마스코트·지형 연출 루프는 시스템 애니메이션 배율을 상쇄해 실제 시간 속도로 돌고, 애니메이션 끄기면 멈춘다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class ContentLoopTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun `배율을 나눠 실제 시간 한 바퀴가 되게 한다`() {
        assertEquals(500, contentLoopMillis(500, 1f))
        // 0.5배면 Compose가 길이를 절반으로 줄이니 두 배로 둔다. 2배면 반으로 둔다.
        assertEquals(1_000, contentLoopMillis(500, 0.5f))
        assertEquals(250, contentLoopMillis(500, 2f))
    }

    @Test
    fun `애니메이션 끄기면 루프를 돌리지 않는다`() {
        assertNull(contentLoopMillis(500, 0f))
    }

    @Test
    fun `설정 값을 읽고 바뀌면 다시 읽는다`() {
        val resolver = ApplicationProvider.getApplicationContext<android.app.Application>().contentResolver
        Settings.Global.putFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0.5f)
        var read = 0f
        compose.setContent { read = animatorDurationScale() }
        compose.waitForIdle()
        assertEquals(0.5f, read)

        Settings.Global.putFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1.5f)
        compose.waitForIdle()
        assertEquals(1.5f, read)
    }
}
