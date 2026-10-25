package com.learnrun.core.data.watch

import android.content.Context
import android.net.Uri
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.google.android.gms.common.api.GoogleApi
import com.google.android.gms.tasks.Task
import com.google.android.gms.tasks.TaskCompletionSource
import com.google.android.gms.tasks.Tasks
import com.google.android.gms.wearable.MessageClient
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode

/** 실제 adapter의 Google Task 콜백을 검증한다. 무선 통신 대신 등록 완료와 main looper 실행 시점을 제어한다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@LooperMode(LooperMode.Mode.PAUSED)
@OptIn(ExperimentalCoroutinesApi::class)
class GmsWatchMessageChannelTest {
    private val client = FakeClient()
    private val channel = GmsWatchMessageChannel(client) { "watch" }

    @Test fun `등록 Task 성공 전에는 준비를 알리지 않고 성공 뒤 한 번 알린다`() =
        runTest {
            var ready = 0
            val job = launch { channel.messages { ready++ }.collect() }
            runCurrent()
            assertEquals(1, client.added.size)
            assertEquals(0, ready)
            assertEquals(0, client.removed.size)

            client.registration.setResult(null)
            shadowOf(Looper.getMainLooper()).idle()
            runCurrent()

            assertEquals(1, ready)
            assertEquals(0, client.removed.size)
            job.cancelAndJoin()
        }

    @Test fun `정상 등록 뒤 구독을 취소하면 같은 리스너를 해제한다`() =
        runTest {
            val job = launch { channel.messages {}.collect() }
            runCurrent()
            client.registration.setResult(null)
            shadowOf(Looper.getMainLooper()).idle()
            runCurrent()

            job.cancelAndJoin()

            assertEquals(1, client.removed.size)
            assertSame(client.added.single(), client.removed.single())
        }

    @Test fun `등록 실패는 준비 알림 없이 원래 오류로 Flow를 닫고 리스너를 해제한다`() =
        runTest {
            var ready = 0
            val error = IllegalStateException("listener registration failed")
            val result = async { runCatching { channel.messages { ready++ }.first() } }
            runCurrent()

            client.registration.setException(error)
            shadowOf(Looper.getMainLooper()).idle()
            runCurrent()

            // 비동기 경계의 예외 객체 동일성 대신 실패 종류와 메시지 전파를 확인한다.
            val failure = result.await().exceptionOrNull()
            assertEquals(error.javaClass, failure?.javaClass)
            assertEquals(error.message, failure?.message)
            assertEquals(0, ready)
            assertEquals(1, client.removed.size)
            assertSame(client.added.single(), client.removed.single())
        }

    @Test fun `취소 후 등록에 성공해도 준비 알림 없이 리스너를 다시 해제한다`() =
        runTest {
            var ready = 0
            val job = launch { channel.messages { ready++ }.collect() }
            runCurrent()
            job.cancelAndJoin()
            assertEquals(1, client.removed.size)

            client.registration.setResult(null)
            shadowOf(Looper.getMainLooper()).idle()
            runCurrent()

            assertEquals(0, ready)
            assertEquals(2, client.removed.size)
            client.removed.forEach { assertSame(client.added.single(), it) }
        }

    @Test fun `성공 콜백이 main looper에서 대기 중일 때 취소해도 준비를 알리지 않는다`() =
        runTest {
            var ready = 0
            val job = launch { channel.messages { ready++ }.collect() }
            runCurrent()
            client.registration.setResult(null)
            job.cancelAndJoin()

            shadowOf(Looper.getMainLooper()).idle()
            runCurrent()

            assertEquals(0, ready)
            assertEquals(2, client.removed.size)
            client.removed.forEach { assertSame(client.added.single(), it) }
        }

    /** 등록·해제만 흉내 낸다. 호출하지 않아야 할 통신 API는 즉시 실패시킨다. */
    private class FakeClient : MessageClient(ApplicationProvider.getApplicationContext<Context>(), GoogleApi.Settings.DEFAULT_SETTINGS) {
        val registration = TaskCompletionSource<Void>()
        val added = mutableListOf<OnMessageReceivedListener>()
        val removed = mutableListOf<OnMessageReceivedListener>()

        override fun addListener(listener: OnMessageReceivedListener): Task<Void> {
            added += listener
            return registration.task
        }

        override fun removeListener(listener: OnMessageReceivedListener): Task<Boolean> {
            removed += listener
            return Tasks.forResult(true)
        }

        override fun sendMessage(
            nodeId: String,
            path: String,
            data: ByteArray?,
        ): Task<Int> = error("unused")

        override fun sendRequest(
            nodeId: String,
            path: String,
            data: ByteArray?,
        ): Task<ByteArray> = error("unused")

        override fun addListener(
            listener: OnMessageReceivedListener,
            uri: Uri,
            filterType: Int,
        ): Task<Void> = error("unused")

        override fun addRpcService(
            service: RpcService,
            path: String,
        ): Task<Void> = error("unused")

        override fun addRpcService(
            service: RpcService,
            nodeId: String,
            path: String,
        ): Task<Void> = error("unused")

        override fun removeRpcService(service: RpcService): Task<Boolean> = error("unused")
    }
}
