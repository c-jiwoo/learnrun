package com.learnrun.feature.fatigue

import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.run.FatigueSignal
import com.learnrun.core.domain.model.run.FatigueSignalKind
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant
import java.util.UUID

@OptIn(ExperimentalCoroutinesApi::class)
class FatigueSignalFeedTest {
    private val runId = Id(UUID(0, 1))
    private val at = Instant.parse("2026-10-20T06:00:00Z")

    private fun signal(n: Int) =
        FatigueSignal(Id(UUID(0, n.toLong())), FatigueSignalKind.FATIGUE, at, null, emptyList(), emptyMap(), false, false, "test")

    @Test
    fun `느린 구독자가 있어도 buffer보다 많은 이벤트를 빠짐없이 전달한다`() =
        runTest {
            val feed = FatigueSignalFeed()
            val gate = CompletableDeferred<Unit>()
            val received = mutableListOf<FatigueSignal>()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                feed.events.collect {
                    received += it
                    gate.await()
                }
            }
            val expected = (1..40).map(::signal)
            val producer = async { expected.forEach { feed.publish(runId, it) } }
            runCurrent()
            assertFalse(producer.isCompleted)
            gate.complete(Unit)
            producer.await()
            runCurrent()
            assertEquals(expected, received)
        }

    @Test
    fun `종료는 기존 관찰자에게 알려 주고 지난 run 상태를 보관하지 않는다`() =
        runTest {
            val feed = FatigueSignalFeed()
            repeat(100) { n ->
                val id = Id(UUID(0, n.toLong()))
                val state = feed.observe(id)
                feed.publish(id, signal(1))
                feed.finish(id)
                assertTrue(state.value.closed)
                assertTrue(state.value.signals.isEmpty())
            }
            assertEquals(0, feed.retainedRunCount)
        }
}
