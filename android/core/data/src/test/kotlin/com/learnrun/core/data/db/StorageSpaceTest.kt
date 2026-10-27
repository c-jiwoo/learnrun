package com.learnrun.core.data.db

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.learnrun.core.data.db.entity.OutboxEntity
import com.learnrun.core.data.db.entity.OutboxKind
import com.learnrun.core.data.network.FoundationApi
import com.learnrun.core.data.network.TransmissionBlockInterceptor
import com.learnrun.core.data.sync.SyncCoordinatorImpl
import com.learnrun.core.data.sync.SyncScheduler
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.run.SyncState
import com.learnrun.core.domain.port.SyncReason
import com.learnrun.core.fixtures.fake.FixedClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.test.runTest
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException
import java.lang.reflect.Proxy
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

// T015: 015 시뮬레이터 테스트 저장 공간. 운영 DB·outbox와 섞이지 않고, 들어가 있는 동안 동기화·네트워크 전송이 막힌다.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class StorageSpaceTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val user = Id(UUID.fromString("dddddddd-dddd-4ddd-8ddd-000000000001"))
    private val space = MutableSpace()
    private val provider = UserDatabaseProvider(context, space)

    @After
    fun tearDown() =
        runTest {
            provider.lock()
            context.deleteDatabase(UserDatabaseProvider.fileName(user))
            context.deleteDatabase(UserDatabaseProvider.fileName(user, NAMESPACE))
        }

    @Test
    fun `테스트 공간은 운영 DB와 다른 파일을 열고 outbox가 서로 보이지 않는다`() =
        runTest {
            val production = provider.open(user)
            production.outboxDao().insert(mutation(1))

            space.current = NAMESPACE
            val simulated = provider.open(user)
            assertNotSame(production, simulated)
            assertFalse(production.isOpen)
            assertEquals(NAMESPACE, provider.current.value?.namespace)
            assertTrue(simulated.outboxDao().listReady(FAR_FUTURE).isEmpty())
            simulated.outboxDao().insert(mutation(2))

            space.current = null
            val reopened = provider.open(user)
            assertEquals(listOf(mutation(1).mutationId), reopened.outboxDao().listReady(FAR_FUTURE).map { it.mutationId })
            assertTrue(context.getDatabasePath(UserDatabaseProvider.fileName(user, NAMESPACE)).exists())
        }

    @Test
    fun `전송이 막힌 동안 동기화는 예약도 전송도 하지 않는다`() =
        runTest {
            space.current = NAMESPACE
            val db = provider.open(user)
            db.outboxDao().insert(mutation(1))
            val scheduler = RecordingScheduler()
            val apiCalls = mutableListOf<String>()
            val coordinator =
                SyncCoordinatorImpl(
                    databases = provider,
                    api = recordingApi(apiCalls),
                    sessionRefresher = { false },
                    scheduler = scheduler,
                    clock = FixedClock(Instant.parse("2026-10-23T00:00:00Z"), ZoneId.of("Asia/Seoul")),
                    scope = CoroutineScope(SupervisorJob()),
                    space = space,
                )

            coordinator.requestSync(SyncReason.RUN_FINISHED)
            coordinator.syncFor(user, SyncReason.MANUAL)

            assertEquals(0, scheduler.enqueued)
            assertTrue(apiCalls.isEmpty())
            assertEquals(SyncState.PENDING, db.outboxDao().get(mutation(1).mutationId)?.state)
        }

    @Test
    fun `전송이 막힌 동안 네트워크 요청은 서버에 닿지 않고 오프라인처럼 실패한다`() {
        var reached = 0
        val client =
            OkHttpClient
                .Builder()
                .addInterceptor(TransmissionBlockInterceptor(space))
                .addInterceptor(
                    Interceptor { chain ->
                        reached++
                        Response
                            .Builder()
                            .request(chain.request())
                            .protocol(Protocol.HTTP_1_1)
                            .code(200)
                            .message("OK")
                            .body("{}".toResponseBody())
                            .build()
                    },
                ).build()
        val request = Request.Builder().url("https://api.example.test/v1/runs").build()

        space.current = NAMESPACE
        assertThrows(IOException::class.java) { client.newCall(request).execute() }
        assertEquals(0, reached)

        space.current = null
        client.newCall(request).execute().close()
        assertEquals(1, reached)
    }

    private fun mutation(n: Int) =
        OutboxEntity(
            mutationId = UUID.fromString("eeeeeeee-eeee-4eee-8eee-%012d".format(n)).toString(),
            userId = user.toString(),
            entityId = UUID.fromString("ffffffff-ffff-4fff-8fff-%012d".format(n)).toString(),
            kind = OutboxKind.RUN,
            section = "start",
            baseRevision = 0,
            localRevision = 1,
            payload = """{"kind":"ASSESSMENT"}""",
            state = SyncState.PENDING,
            attempts = 0,
            nextAttemptAt = null,
            lastError = null,
        )

    private fun recordingApi(calls: MutableList<String>): FoundationApi =
        Proxy.newProxyInstance(FoundationApi::class.java.classLoader, arrayOf(FoundationApi::class.java)) { _, method, _ ->
            calls += method.name
            throw IOException("unexpected call ${method.name}")
        } as FoundationApi

    private class MutableSpace : StorageSpace {
        var current: String? = null

        override fun namespace(): String? = current

        override fun transmissionBlocked(): Boolean = current != null
    }

    private class RecordingScheduler : SyncScheduler {
        var enqueued = 0

        override fun enqueue(
            userId: Id,
            delay: Duration,
        ) {
            enqueued++
        }

        override fun cancel(userId: Id) = Unit
    }

    private companion object {
        const val NAMESPACE = "sim-1"
        val FAR_FUTURE: Instant = Instant.parse("2100-01-01T00:00:00Z")
    }
}
