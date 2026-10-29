package com.learnrun.core.map

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

// 017 T007: 지도 생명주기 연결. 실제 MapView 대신 호출 기록으로 resume·pause·finish 순서를 본다.
class MapViewLifecycleTest {
    private val calls = mutableListOf<String>()
    private val owner =
        object : LifecycleOwner {
            override val lifecycle: LifecycleRegistry = LifecycleRegistry.createUnsafe(this)
        }

    private fun bind(): () -> Unit =
        bindMapViewLifecycle(
            owner.lifecycle,
            onResume = { calls += "resume" },
            onPause = { calls += "pause" },
            onFinish = { calls += "finish" },
        )

    @Test
    fun `화면이 보이면 resume, 가려지거나 꺼지면 pause한다`() {
        bind()

        owner.lifecycle.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
        owner.lifecycle.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
        owner.lifecycle.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)

        assertEquals(listOf("resume", "pause", "resume"), calls)
    }

    @Test
    fun `해제하면 finish를 한 번 부르고 이후 생명주기는 받지 않는다`() {
        val dispose = bind()
        owner.lifecycle.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)

        dispose()
        dispose()
        owner.lifecycle.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)

        assertEquals(listOf("resume", "finish"), calls)
    }

    @Test
    fun `이미 RESUMED인 화면에 붙이면 바로 resume한다`() {
        owner.lifecycle.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)

        bind()

        assertEquals(listOf("resume"), calls)
    }
}
