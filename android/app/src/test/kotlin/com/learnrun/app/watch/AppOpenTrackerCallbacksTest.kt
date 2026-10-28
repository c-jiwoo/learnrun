package com.learnrun.app.watch

import android.app.Activity
import android.app.Application
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], manifest = Config.NONE)
class AppOpenTrackerCallbacksTest {
    private val tracker = AppOpenTracker()

    @Test
    fun `Activity 콜백은 일반 정지 뒤 다시 시작할 때 횟수를 올린다`() {
        val activity = ChangingActivity()
        tracker.onActivityStarted(activity)
        tracker.onActivityStopped(activity)
        tracker.onActivityStarted(activity)

        assertEquals(2, tracker.opens.value)
    }

    @Test
    fun `Activity 콜백은 구성 변경 여부를 전달해 회전을 세지 않는다`() {
        val activity = ChangingActivity()
        tracker.onActivityStarted(activity)
        activity.changing = true
        tracker.onActivityStopped(activity)
        tracker.onActivityStarted(ChangingActivity())
        assertEquals(1, tracker.opens.value)

        tracker.onActivityStopped(ChangingActivity())
        tracker.onActivityStarted(ChangingActivity())
        assertEquals(2, tracker.opens.value)
    }

    @Test
    fun `install로 등록하면 실제 Activity 시작과 정지 콜백을 받는다`() {
        val application = RuntimeEnvironment.getApplication()
        tracker.install(application)
        val controller = Robolectric.buildActivity(Activity::class.java)
        try {
            controller.create().start().resume()
            assertEquals(1, tracker.opens.value)
            controller.pause().stop()
            controller.restart().start().resume()
            assertEquals(2, tracker.opens.value)
            controller.pause().stop().destroy()
        } finally {
            application.unregisterActivityLifecycleCallbacks(tracker)
        }
    }

    private class ChangingActivity : Activity() {
        var changing = false

        override fun isChangingConfigurations(): Boolean = changing
    }
}
