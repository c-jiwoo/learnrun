package com.learnrun.core.map

import android.graphics.Bitmap
import android.view.View
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * 지도 pause 덮개 순서(S15P31E104-650). 실제 MapView 대신 틀 View와 가짜 캡처로 본다.
 * resume하면 덮개는 반드시 걷히고 틀은 VISIBLE로 돌아와야 한다. 지도 pause는 캡처가 끝난 뒤에 부른다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MapPauseControllerTest {
    private val cover = MapPauseCover()
    private val container = View(RuntimeEnvironment.getApplication())
    private val calls = mutableListOf<String>()
    private val pending = mutableListOf<(Bitmap?) -> Unit>()

    private val controller =
        MapPauseController(
            cover = cover,
            container = container,
            capture = { onDone ->
                calls += "capture"
                pending += onDone
            },
            pauseMap = { calls += "pause" },
            resumeMap = { calls += "resume" },
        )

    private fun bitmap(): Bitmap = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888)

    private fun finishCapture(result: Bitmap?) = pending.removeAt(0).invoke(result)

    private fun assertMapShown() {
        assertFalse(cover.shown)
        assertNull(cover.snapshot)
        assertEquals(View.VISIBLE, container.visibility)
    }

    @Test
    fun `앱을 백그라운드로 보냈다 돌아오면 덮개를 걷고 지도를 다시 보인다`() {
        controller.onResume()
        controller.onPause()
        finishCapture(bitmap())

        assertTrue(cover.shown)
        assertNotNull(cover.snapshot)
        assertEquals(View.INVISIBLE, container.visibility)

        controller.onResume()

        assertMapShown()
        assertEquals(listOf("resume", "capture", "pause", "resume"), calls)
    }

    @Test
    fun `캡처에 실패해도 바탕색 덮개를 깔고 돌아오면 걷는다`() {
        controller.onResume()
        controller.onPause()
        finishCapture(null)

        assertTrue(cover.shown)
        assertNull(cover.snapshot)
        assertEquals(View.INVISIBLE, container.visibility)

        controller.onResume()

        assertMapShown()
    }

    @Test
    fun `지도 pause는 캡처가 끝난 뒤에 부른다`() {
        controller.onResume()
        controller.onPause()

        assertEquals(listOf("resume", "capture"), calls)

        finishCapture(null)

        assertEquals(listOf("resume", "capture", "pause"), calls)
    }

    @Test
    fun `캡처 전에 resume하면 늦게 온 그림은 recycle하고 지도는 그대로 둔다`() {
        controller.onResume()
        controller.onPause()
        controller.onResume()
        val late = bitmap()

        finishCapture(late)

        assertTrue(late.isRecycled)
        assertMapShown()
        // 지도는 pause되지 않았으니 다시 resume하지도 않는다.
        assertEquals(listOf("resume", "capture"), calls)
    }

    @Test
    fun `이전 pause의 그림은 recycle하고 새 pause 그림으로 덮는다`() {
        controller.onResume()
        controller.onPause()
        controller.onResume()
        controller.onPause()
        val old = bitmap()
        val current = bitmap()

        finishCapture(old)
        finishCapture(current)

        assertTrue(old.isRecycled)
        assertFalse(current.isRecycled)
        assertTrue(cover.shown)
        assertEquals(View.INVISIBLE, container.visibility)
        controller.onResume()
        assertMapShown()
    }

    @Test
    fun `해제한 뒤 온 그림은 recycle하고 지도를 건드리지 않는다`() {
        controller.onResume()
        controller.onPause()
        controller.dispose()
        val late = bitmap()

        finishCapture(late)

        assertTrue(late.isRecycled)
        assertFalse(cover.shown)
        assertEquals(listOf("resume", "capture"), calls)
    }
}
