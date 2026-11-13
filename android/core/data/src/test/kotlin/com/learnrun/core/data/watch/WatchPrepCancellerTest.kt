package com.learnrun.core.data.watch

import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.watch.WatchMessage
import com.learnrun.core.domain.watch.WatchPrepCancel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** S15P31E104-598: 휴대폰에서 워치 연결을 끊으면 워치에 남은 "워치만" 준비값을 거두라고 한 번 보낸다(QA 5차 F62). */
@OptIn(ExperimentalCoroutinesApi::class)
class WatchPrepCancellerTest {
    private val sent = mutableListOf<WatchMessage>()
    private val outbox =
        WatchMessageOutbox {
            sent += it
            DomainResult.Success(Unit)
        }

    @Test
    fun `앱을 켤 때는 보내지 않고 연결이 꺼지는 순간에만 한 번 보낸다`() =
        runTest {
            val links = WatchLinkStore().apply { setLinked(true, "owner") }
            WatchPrepCanceller(links, outbox, backgroundScope).start()
            runCurrent()
            assertEquals(emptyList<WatchMessage>(), sent)

            links.setLinked(false)
            runCurrent()
            assertEquals(listOf<WatchMessage>(WatchPrepCancel()), sent)

            // 이미 꺼진 상태에서 다시 저장해도 더 보내지 않는다.
            links.setLinked(false)
            runCurrent()
            assertEquals(1, sent.size)
        }

    // 계정이 바뀌며 연결 의도가 꺼지는 것은 사용자가 끊은 것이 아니다. 새 계정이 곧바로 보낼 준비를 취소가 지우지 않게 한다.
    @Test
    fun `계정이 바뀌며 연결이 꺼지면 보내지 않는다`() =
        runTest {
            val links = WatchLinkStore().apply { setLinked(true, "owner-a") }
            WatchPrepCanceller(links, outbox, backgroundScope).start()
            runCurrent()

            links.setLinked(false, "owner-b")
            runCurrent()

            assertEquals(emptyList<WatchMessage>(), sent)
        }

    @Test
    fun `보내지 못해도 예외 없이 넘어가고 다음 해제 때 다시 보낸다`() =
        runTest {
            var attempts = 0
            val failing =
                WatchMessageOutbox {
                    attempts++
                    DomainResult.Failure(DomainError.Offline)
                }
            val links = WatchLinkStore().apply { setLinked(true, "owner") }
            WatchPrepCanceller(links, failing, backgroundScope).start()
            runCurrent()

            links.setLinked(false)
            runCurrent()
            links.setLinked(true)
            runCurrent()
            links.setLinked(false)
            runCurrent()

            assertEquals(2, attempts)
        }

    @Test
    fun `처음부터 꺼져 있으면 보내지 않는다`() =
        runTest {
            val links = WatchLinkStore()
            WatchPrepCanceller(links, outbox, backgroundScope).start()
            runCurrent()

            assertEquals(emptyList<WatchMessage>(), sent)
        }
}
