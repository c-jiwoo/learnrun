package com.learnrun.core.designsystem.component.diorama

import androidx.compose.ui.graphics.ImageBitmap
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * S15P31E104-680: 홈 섬을 끌다 멈출 때마다 마스코트가 다시 들어오며 시트(걷기 1536×1024)를 메인 스레드에서 다시 디코딩해
 * 멈추는 프레임이 50ms 넘게 밀렸다. 한 번 디코딩한 시트는 다시 쓰고, 미리 풀어 둔 시트는 그릴 때 디코딩하지 않는다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StageMascotSheetsTest {
    private val decoded = mutableListOf<StageMascotMotion>()
    private val sheets =
        StageMascotSheets { motion ->
            decoded += motion
            ImageBitmap(1, 1)
        }

    @Test
    fun `같은 동작 시트는 한 번만 디코딩한다`() {
        val first = sheets.sheet(StageMascotMotion.RUN)
        repeat(5) { assertSame(first, sheets.sheet(StageMascotMotion.RUN)) }
        assertEquals(listOf(StageMascotMotion.RUN), decoded)
    }

    @Test
    fun `미리 풀어 두면 동작이 바뀌어도 그릴 때 디코딩하지 않는다`() {
        sheets.sheet(StageMascotMotion.RUN)
        runBlocking { sheets.preload() }
        assertEquals(StageMascotMotion.entries.toSet(), decoded.toSet())
        assertEquals(StageMascotMotion.entries.size, decoded.size)

        StageMascotMotion.entries.forEach { sheets.sheet(it) }
        assertEquals(StageMascotMotion.entries.size, decoded.size)
    }
}
