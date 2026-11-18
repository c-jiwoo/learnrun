package com.learnrun.core.data.network

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.learnrun.core.data.auth.InMemoryDataResetMarkers
import com.learnrun.core.data.auth.StoredTokens
import com.learnrun.core.data.auth.TokenCipher
import com.learnrun.core.data.auth.TokenStore
import com.learnrun.core.data.db.RunFixtures
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AuthClientTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val prefs = context.getSharedPreferences("auth-test", Context.MODE_PRIVATE)

    // Keystore는 Robolectric에서 돌지 않아 뒤집기만 하는 cipher로 바꾼다.
    private val cipher =
        object : TokenCipher {
            override fun encrypt(plain: ByteArray): ByteArray = plain.reversedArray()

            override fun decrypt(encrypted: ByteArray): ByteArray = encrypted.reversedArray()
        }
    private val tokenStore = TokenStore(prefs, cipher)
    private val server = MockWebServer()
    private lateinit var api: FoundationApi

    private val tokens = StoredTokens("access-1", "refresh-1", RunFixtures.USER_ID, "0123456789abcdef")

    @Before
    fun setUp() {
        prefs.edit().clear().commit()
        server.start()
        val refresher = ApiTokenRefresher { api }
        val client =
            OkHttpClient
                .Builder()
                .addInterceptor(AuthInterceptor(tokenStore))
                .authenticator(TokenRefreshAuthenticator(tokenStore, refresher))
                .readTimeout(5, TimeUnit.SECONDS)
                .build()
        api = FoundationApi.create(server.url("/api/v1/").toString(), client)
    }

    @After
    fun tearDown() = server.close()

    private fun json(
        code: Int,
        body: String,
    ) = MockResponse
        .Builder()
        .code(code)
        .addHeader("Content-Type", "application/json")
        .body(body)
        .build()

    private val tokenPair2 =
        """{"accessToken":"access-2","refreshToken":"refresh-2","tokenType":"Bearer","expiresIn":900,
           "userId":"11111111-1111-4111-8111-111111111111"}"""
    private val foundation = """{"revision":1,"updatedAt":"2026-10-19T00:00:00Z","stage":null}"""
    private val deletionChallenge = """{"confirmationToken":"t","expiresAt":"2026-10-19T00:05:00Z"}"""
    private val error401 = """{"error":{"code":"UNAUTHENTICATED","message":"x","traceId":"t","details":{}}}"""

    @Test
    fun `토큰을 암호화해 저장하고 평문을 남기지 않는다`() {
        tokenStore.save(tokens)

        assertEquals(tokens, TokenStore(prefs, cipher).read())
        assertFalse(
            prefs.all.values
                .joinToString()
                .contains("access-1"),
        )
        assertFalse(tokens.toString().contains("access-1") || tokens.toString().contains("refresh-1"))

        tokenStore.clear()
        assertNull(tokenStore.read())
    }

    @Test
    fun `토큰 주인과 열린 계정 DB가 다르면 요청을 보내지 않는다`() =
        runTest {
            tokenStore.save(tokens)
            val other =
                com.learnrun.core.domain.model
                    .Id(java.util.UUID.randomUUID())
            val guarded = guardedApi { other }

            val sent = runCatching { guarded.getFoundation() }

            assertTrue(sent.exceptionOrNull() is AuthInterceptor.AccountChangedException)
            assertEquals(0, server.requestCount)
        }

    @Test
    fun `응답을 기다리는 사이 계정이 바뀌면 응답을 버린다`() =
        runTest {
            tokenStore.save(tokens)
            var opened: com.learnrun.core.domain.model.Id? = tokens.userId
            val guarded = guardedApi { opened }
            server.enqueue(json(200, foundation))
            // 서버가 요청을 받은 직후(응답 전) 다른 계정 DB가 열린 상황.
            val switching =
                okhttp3.Interceptor { chain ->
                    chain.proceed(chain.request()).also {
                        opened =
                            com.learnrun.core.domain.model
                                .Id(java.util.UUID.randomUUID())
                    }
                }
            val api =
                FoundationApi.create(
                    server.url("/api/v1/").toString(),
                    OkHttpClient
                        .Builder()
                        .addInterceptor(AuthInterceptor(tokenStore, openedAccount = { opened }))
                        .addNetworkInterceptor(switching)
                        .build(),
                )

            val received = runCatching { api.getFoundation() }

            assertEquals(1, server.requestCount)
            assertTrue(received.exceptionOrNull() is AuthInterceptor.AccountChangedException)
            // 같은 계정이거나 DB가 닫혀 있으면(로그인 중) 그대로 보낸다.
            opened = tokens.userId
            server.enqueue(json(200, foundation))
            assertTrue(runCatching { guarded.getFoundation() }.isSuccess)
            opened = null
            server.enqueue(json(200, foundation))
            assertTrue(runCatching { guarded.getFoundation() }.isSuccess)
        }

    @Test
    fun `변경 요청도 응답을 기다리는 사이 계정이 바뀌면 응답을 버린다`() =
        runTest {
            tokenStore.save(tokens)
            var opened: com.learnrun.core.domain.model.Id? = tokens.userId
            server.enqueue(json(201, deletionChallenge))
            val switching =
                okhttp3.Interceptor { chain ->
                    chain.proceed(chain.request()).also {
                        opened =
                            com.learnrun.core.domain.model
                                .Id(java.util.UUID.randomUUID())
                    }
                }
            val api =
                FoundationApi.create(
                    server.url("/api/v1/").toString(),
                    OkHttpClient
                        .Builder()
                        .addInterceptor(AuthInterceptor(tokenStore, openedAccount = { opened }))
                        .addNetworkInterceptor(switching)
                        .build(),
                )

            val received = runCatching { api.createDeletionChallenge() }

            // 서버에는 닿았지만 응답은 새 계정 DB에 쓰이지 않게 버린다. 다시 보내는 것은 서버 멱등성(mutationId 등)에 맡긴다.
            assertEquals("POST", server.takeRequest().method)
            assertTrue(received.exceptionOrNull() is AuthInterceptor.AccountChangedException)
        }

    private fun guardedApi(opened: () -> com.learnrun.core.domain.model.Id?): FoundationApi =
        FoundationApi.create(
            server.url("/api/v1/").toString(),
            OkHttpClient.Builder().addInterceptor(AuthInterceptor(tokenStore, openedAccount = opened)).build(),
        )

    @Test
    fun `계정 데이터를 바꾸는 요청에만 기기의 기록 초기화 시각을 붙인다`() =
        runTest {
            tokenStore.save(tokens)
            val markers = InMemoryDataResetMarkers()
            val client = OkHttpClient.Builder().addInterceptor(AuthInterceptor(tokenStore, markers)).build()
            val stamped = FoundationApi.create(server.url("/api/v1/").toString(), client)
            server.enqueue(json(200, foundation))
            server.enqueue(json(201, deletionChallenge))
            server.enqueue(json(201, deletionChallenge))

            stamped.getFoundation()
            stamped.createDeletionChallenge()
            markers.rememberResetAt(tokens.userId, Instant.parse("2026-10-30T01:02:03.456Z"))
            stamped.createDeletionChallenge()

            assertNull(server.takeRequest().headers[AuthInterceptor.DATA_RESET_HEADER])
            assertEquals(AuthInterceptor.DATA_RESET_NONE, server.takeRequest().headers[AuthInterceptor.DATA_RESET_HEADER])
            assertEquals("2026-10-30T01:02:03.456Z", server.takeRequest().headers[AuthInterceptor.DATA_RESET_HEADER])

            // 응답을 놓쳐 서버 초기화 시각을 모르는 동안은 보내지 않는다.
            markers.markResetAtUnknown(tokens.userId)
            server.enqueue(json(201, deletionChallenge))
            stamped.createDeletionChallenge()
            assertNull(server.takeRequest().headers[AuthInterceptor.DATA_RESET_HEADER])
        }

    @Test
    fun `인증 endpoint에는 access token을 붙이고 공개 endpoint에는 붙이지 않는다`() =
        runTest {
            tokenStore.save(tokens)
            server.enqueue(json(200, foundation))
            server.enqueue(json(200, "[]"))

            api.getFoundation()
            api.getConsentDocuments()

            val authed = server.takeRequest()
            assertEquals("/api/v1/me/foundation", authed.url.encodedPath)
            assertEquals("Bearer access-1", authed.headers["Authorization"])
            val open = server.takeRequest()
            assertNull(open.headers["Authorization"])
            assertNull(open.headers[FoundationApi.NO_AUTH_HEADER])
        }

    @Test
    fun `닉네임 확인은 로그인했으면 토큰을 붙이고 가입 전처럼 토큰이 없으면 붙이지 않는다`() =
        runTest {
            val available = """{"available":true}"""
            tokenStore.save(tokens)
            server.enqueue(json(200, available))
            api.getNicknameAvailability("Ryunyoung")
            assertEquals("Bearer access-1", server.takeRequest().headers["Authorization"])

            tokenStore.clear()
            server.enqueue(json(200, available))
            api.getNicknameAvailability("러너")
            val signup = server.takeRequest()
            assertNull(signup.headers["Authorization"])
            assertNull(signup.headers[FoundationApi.NO_AUTH_HEADER])
        }

    @Test
    fun `401이면 refresh를 한 번 하고 새 토큰으로 다시 보낸다`() =
        runTest {
            tokenStore.save(tokens)
            server.enqueue(json(401, error401))
            server.enqueue(json(200, tokenPair2))
            server.enqueue(json(200, foundation))

            val response = api.getFoundation()

            assertEquals(200, response.code())
            server.takeRequest()
            val refresh = server.takeRequest()
            assertEquals("/api/v1/auth/refresh", refresh.url.encodedPath)
            assertNull(refresh.headers["Authorization"])
            assertEquals("""{"refreshToken":"refresh-1"}""", refresh.body!!.utf8())
            assertEquals("Bearer access-2", server.takeRequest().headers["Authorization"])
            // 새 응답에 accountHint가 없으면 이전 값을 유지한다.
            assertEquals(tokens.copy(accessToken = "access-2", refreshToken = "refresh-2"), tokenStore.read())
        }

    @Test
    fun `refresh 뒤에도 401이면 다시 refresh하지 않는다`() =
        runTest {
            tokenStore.save(tokens)
            server.enqueue(json(401, error401))
            server.enqueue(json(200, tokenPair2))
            server.enqueue(json(401, error401))

            val response = api.getFoundation()

            assertEquals(401, response.code())
            assertEquals(3, server.requestCount)
        }

    @Test
    fun `refresh가 거절되면 토큰을 지운다`() =
        runTest {
            tokenStore.save(tokens)
            server.enqueue(json(401, error401))
            server.enqueue(json(401, error401))

            val response = api.getFoundation()

            assertEquals(401, response.code())
            assertEquals(2, server.requestCount)
            assertNull(tokenStore.read())
        }

    @Test
    fun `다른 계정으로 바뀌면 이전 요청을 새 토큰으로 다시 보내지 않는다`() {
        val sent = tokens
        tokenStore.save(sent)
        val request =
            okhttp3.Request
                .Builder()
                .url("https://example.test/me/runs")
                .header("Authorization", "Bearer ${sent.accessToken}")
                .tag(StoredTokens::class.java, sent)
                .build()
        val response =
            okhttp3.Response
                .Builder()
                .request(request)
                .protocol(okhttp3.Protocol.HTTP_1_1)
                .code(401)
                .message("Unauthorized")
                .build()
        val other =
            sent.copy(
                userId =
                    com.learnrun.core.domain.model
                        .Id(java.util.UUID.randomUUID()),
                accessToken = "other",
            )
        tokenStore.save(other)
        val authenticator = TokenRefreshAuthenticator(tokenStore) { error("다른 계정은 갱신하면 안 된다") }
        assertNull(authenticator.authenticate(null, response))
        assertEquals(other, tokenStore.read())
    }

    @Test
    fun `늦은 갱신 응답은 새 로그인 토큰을 덮어쓰지 않는다`() {
        tokenStore.save(tokens)
        val other = tokens.copy(accessToken = "new-login")
        tokenStore.save(other)
        assertFalse(tokenStore.replaceIfCurrent(tokens, tokens.copy(accessToken = "late")))
        assertFalse(tokenStore.replaceIfCurrent(tokens, null))
        assertEquals(other, tokenStore.read())
    }

    @Test
    fun `토큰이 없으면 401에 refresh하지 않는다`() =
        runTest {
            server.enqueue(json(401, error401))

            assertEquals(401, api.getFoundation().code())
            assertEquals(1, server.requestCount)
        }
}
