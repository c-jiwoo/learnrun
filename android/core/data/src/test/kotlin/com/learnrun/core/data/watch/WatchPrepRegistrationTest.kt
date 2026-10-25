package com.learnrun.core.data.watch

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.watch.WatchMessage
import com.learnrun.core.domain.watch.WatchPrepAck
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.watch.WatchScenarios
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.ZoneId

/** OS 리스너 등록 지연·실패를 재현한다. 전송 직후 ACK가 와도 등록 전에는 요청을 보내면 안 된다. */
@OptIn(ExperimentalCoroutinesApi::class)
class WatchPrepRegistrationTest {
    private val prep = WatchScenarios.watchPrep()
    private val clock = FixedClock(WatchScenarios.STARTED_AT, ZoneId.of("Asia/Seoul"))
    private val inbox = DelayedInbox()
    private var sends = 0
    private val sender =
        PhoneWatchPrepSender(
            WatchMessageOutbox {
                sends++
                inbox.messages.emit(WatchPrepAck(prep.snapshot.runId))
                DomainResult.Success(Unit)
            },
            inbox,
            clock,
        )

    @Test fun `수신 등록 완료 전에는 전송하지 않고 등록 후 즉시 ACK도 받는다`() =
        runTest {
            val result = async { sender.send(prep.request, prep.snapshot) }
            runCurrent()
            assertEquals(0, sends)
            inbox.registered.complete(Unit)
            assertEquals(DomainResult.Success(Unit), result.await())
            assertEquals(1, sends)
        }

    @Test fun `등록 실패는 전송 없이 명시적인 실패가 된다`() =
        runTest {
            val result = async { sender.send(prep.request, prep.snapshot) }
            runCurrent()
            inbox.registered.completeExceptionally(IllegalStateException("listener registration failed"))
            assertTrue(result.await() is DomainResult.Failure)
            assertEquals(0, sends)
        }

    @Test fun `등록 대기 중 취소하면 전송하지 않고 수신 수명도 끝낸다`() =
        runTest {
            val job = launch { sender.send(prep.request, prep.snapshot) }
            runCurrent()
            job.cancelAndJoin()
            assertTrue(job.isCancelled)
            assertTrue(inbox.closed)
            assertEquals(0, sends)
        }

    @Test fun `등록 완료가 없으면 제한 시간 뒤 전송 없이 실패하고 수신을 닫는다`() =
        runTest {
            assertTrue(sender.send(prep.request, prep.snapshot) is DomainResult.Failure)
            assertEquals(0, sends)
            assertTrue(inbox.closed)
        }

    private class DelayedInbox : WatchMessageInbox {
        val registered = CompletableDeferred<Unit>()
        val messages = MutableSharedFlow<WatchMessage>()
        var closed = false

        override fun messages() = messages {}

        override fun messages(onRegistered: () -> Unit) =
            flow {
                try {
                    registered.await()
                    onRegistered()
                    emitAll(messages)
                } finally {
                    closed = true
                }
            }
    }
}
