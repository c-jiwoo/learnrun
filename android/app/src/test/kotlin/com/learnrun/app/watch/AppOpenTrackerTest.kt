package com.learnrun.app.watch

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class AppOpenTrackerTest {
    private val tracker = AppOpenTracker()

    @Test
    fun `보이는 Activity가 없다가 생길 때마다 한 번 센다`() {
        assertEquals(0, tracker.opens.value)

        tracker.started()
        assertEquals(1, tracker.opens.value)

        tracker.stopped(changingConfigurations = false)
        tracker.started()
        assertEquals(2, tracker.opens.value)
    }

    @Test
    fun `앱 안에서 다른 Activity로 넘어가는 것은 앱을 연 것으로 세지 않는다`() {
        tracker.started()
        tracker.started()
        tracker.stopped(changingConfigurations = false)

        assertEquals(1, tracker.opens.value)
    }

    @Test
    fun `화면 회전으로 Activity가 다시 만들어지는 것은 세지 않는다`() {
        tracker.started()
        tracker.stopped(changingConfigurations = true)
        tracker.started()
        assertEquals(1, tracker.opens.value)

        tracker.stopped(changingConfigurations = false)
        tracker.started()
        assertEquals(2, tracker.opens.value)
    }
}
