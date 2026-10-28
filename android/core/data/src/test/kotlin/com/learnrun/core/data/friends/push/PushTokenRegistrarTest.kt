package com.learnrun.core.data.friends.push

import com.learnrun.core.data.friends.FriendsApi
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.port.AuthRepository
import com.learnrun.core.domain.port.DeletionChallenge
import com.learnrun.core.domain.port.DeletionReceipt
import com.learnrun.core.domain.port.GoogleCredential
import com.learnrun.core.domain.port.Session
import com.learnrun.core.domain.port.SignupInput
import com.learnrun.core.domain.port.UnsyncedPolicy
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.UUID
import java.util.concurrent.TimeUnit

// T075·T078: 로그인 직후·앱 시작·onNewToken 때 PUT, 실패해도 다음 시작 때 다시, 로그아웃 직전 DELETE와 로그아웃 뒤 token 삭제,
// Firebase 미초기화면 아무것도 하지 않음.
@OptIn(ExperimentalCoroutinesApi::class)
class PushTokenRegistrarTest {
    private val server = MockWebServer()
    private val device = Id(UUID.fromString("33333333-3333-4333-8333-333333333333"))
    private val session = MutableStateFlow<Session?>(null)
    private val tokens = FakeTokens("token-1")
    private lateinit var registrar: PushTokenRegistrar

    @BeforeEach
    fun start() {
        server.start()
        val api = FriendsApi.create(server.url("/api/v1/").toString(), OkHttpClient())
        registrar = PushTokenRegistrar(api, tokens, FakeAuth(session), { device }, "0.1.0")
    }

    @AfterEach
    fun stop() {
        server.close()
    }

    @Test
    fun `로그인하면 기기 id로 token을 PUT한다`() =
        runTest(UnconfinedTestDispatcher()) {
            server.enqueue(MockResponse.Builder().code(204).build())
            registrar.install(backgroundScope)

            session.value = Session(Id(UUID.randomUUID()), "0123456789abcdef")

            val request = server.takeRequest(1, TimeUnit.SECONDS)!!
            assertEquals("PUT", request.method)
            assertEquals("/api/v1/me/push-devices/$device", request.url.encodedPath)
            val body = Json.parseToJsonElement(request.body!!.utf8()).jsonObject
            assertEquals("token-1", body.getValue("fcmToken").jsonPrimitive.content)
            assertEquals("ANDROID", body.getValue("platform").jsonPrimitive.content)
            assertEquals("0.1.0", body.getValue("appVersion").jsonPrimitive.content)
        }

    @Test
    fun `실패하면 false이고 다음 시작 때 다시 보낸다`() =
        runTest {
            session.value = Session(Id(UUID.randomUUID()), "0123456789abcdef")
            server.enqueue(MockResponse.Builder().code(500).build())
            server.enqueue(MockResponse.Builder().code(204).build())

            assertFalse(registrar.register())
            assertTrue(registrar.register())
            assertEquals(2, server.requestCount)
        }

    @Test
    fun `로그인 전 새 token은 보내지 않고 로그인 뒤 보낸다`() =
        runTest {
            registrar.onNewToken("token-2")
            assertEquals(0, server.requestCount)

            session.value = Session(Id(UUID.randomUUID()), "0123456789abcdef")
            server.enqueue(MockResponse.Builder().code(204).build())
            registrar.onNewToken("token-2")
            assertTrue(
                server
                    .takeRequest(1, TimeUnit.SECONDS)!!
                    .body!!
                    .utf8()
                    .contains("token-2"),
            )
        }

    @Test
    fun `Firebase가 초기화되지 않았으면 아무것도 보내지 않는다`() =
        runTest {
            session.value = Session(Id(UUID.randomUUID()), "0123456789abcdef")
            tokens.value = null

            assertFalse(registrar.register())
            assertEquals(0, server.requestCount)
        }

    @Test
    fun `로그아웃하면 이 기기 token을 지운다`() =
        runTest(UnconfinedTestDispatcher()) {
            server.enqueue(MockResponse.Builder().code(204).build())
            registrar.install(backgroundScope)
            session.value = Session(Id(UUID.randomUUID()), "0123456789abcdef")
            assertEquals(0, tokens.deleted)

            session.value = null

            assertEquals(1, tokens.deleted)
        }

    @Test
    fun `로그아웃 직전에는 이 기기 행을 DELETE한다`() =
        runTest {
            session.value = Session(Id(UUID.randomUUID()), "0123456789abcdef")
            server.enqueue(MockResponse.Builder().code(204).build())

            assertTrue(registrar.unregister())

            val request = server.takeRequest(1, TimeUnit.SECONDS)!!
            assertEquals("DELETE", request.method)
            assertEquals("/api/v1/me/push-devices/$device", request.url.encodedPath)
        }

    @Test
    fun `DELETE가 실패하면 false다`() =
        runTest {
            server.enqueue(MockResponse.Builder().code(503).build())

            assertFalse(registrar.unregister())
        }

    private class FakeTokens(
        var value: String?,
    ) : FcmTokenSource {
        var deleted = 0

        override suspend fun token(): String? = value

        override suspend fun deleteToken() {
            deleted++
        }
    }

    private class FakeAuth(
        private val session: MutableStateFlow<Session?>,
    ) : AuthRepository {
        override fun observeSession(): Flow<Session?> = session

        override suspend fun signIn(
            credential: GoogleCredential,
            signup: SignupInput?,
        ): DomainResult<Session> = error("not used")

        override suspend fun logout(policy: UnsyncedPolicy): DomainResult<Unit> = error("not used")

        override suspend fun requestDeletion(): DomainResult<DeletionChallenge> = error("not used")

        override suspend fun confirmDeletion(token: String): DomainResult<DeletionReceipt> = error("not used")
    }
}
