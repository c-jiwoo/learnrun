package com.learnrun.core.data.auth

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.learnrun.core.data.db.LearnRunDatabase
import com.learnrun.core.data.db.RunFixtures
import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.db.entity.SyncCursorEntity
import com.learnrun.core.data.db.mapper.toDomain
import com.learnrun.core.data.network.FoundationApi
import com.learnrun.core.data.network.NetworkJson
import com.learnrun.core.data.network.dto.AuthChallengeDto
import com.learnrun.core.data.network.dto.AvatarSavedDto
import com.learnrun.core.data.network.dto.BatchItemResultDto
import com.learnrun.core.data.network.dto.BatchResultDto
import com.learnrun.core.data.network.dto.ConsentCreateDto
import com.learnrun.core.data.network.dto.ConsentDocumentDto
import com.learnrun.core.data.network.dto.ConsentRecordDto
import com.learnrun.core.data.network.dto.ConsentViewDto
import com.learnrun.core.data.network.dto.ConsentWithdrawDto
import com.learnrun.core.data.network.dto.DataResetReceiptDto
import com.learnrun.core.data.network.dto.DeletionChallengeDto
import com.learnrun.core.data.network.dto.DeletionReceiptDto
import com.learnrun.core.data.network.dto.EffectiveConsentDto
import com.learnrun.core.data.network.dto.ErrorBodyDto
import com.learnrun.core.data.network.dto.ErrorDto
import com.learnrun.core.data.network.dto.FoundationMutationDto
import com.learnrun.core.data.network.dto.FoundationStateDto
import com.learnrun.core.data.network.dto.GoogleSignInDto
import com.learnrun.core.data.network.dto.NicknameAvailabilityDto
import com.learnrun.core.data.network.dto.ProfileDto
import com.learnrun.core.data.network.dto.ProfileFieldsDto
import com.learnrun.core.data.network.dto.ProfilePatchDto
import com.learnrun.core.data.network.dto.ProfileViewDto
import com.learnrun.core.data.network.dto.RefreshRequestDto
import com.learnrun.core.data.network.dto.RunBatchDto
import com.learnrun.core.data.network.dto.RunDto
import com.learnrun.core.data.network.dto.RunPageDto
import com.learnrun.core.data.network.dto.SectionRevisionsDto
import com.learnrun.core.data.network.dto.TokenPairDto
import com.learnrun.core.data.network.dto.UserDto
import com.learnrun.core.data.network.dto.toDto
import com.learnrun.core.data.network.dto.toStartDto
import com.learnrun.core.data.repository.ConsentRepositoryImpl
import com.learnrun.core.data.repository.RepositoryFixtures
import com.learnrun.core.data.repository.RunCompletionNotifier
import com.learnrun.core.data.repository.RunRepositoryImpl
import com.learnrun.core.data.sync.ConsentDocumentStore
import com.learnrun.core.data.sync.InitialRestore
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.data.sync.SessionRefresher
import com.learnrun.core.data.sync.SyncCoordinatorImpl
import com.learnrun.core.data.sync.SyncScheduler
import com.learnrun.core.data.sync.journeyFixture
import com.learnrun.core.data.watch.PendingHeartRateBackfillStore
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.errorOrNull
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.consent.ConsentKind
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.port.CompletionOrigin
import com.learnrun.core.domain.port.RunCompleted
import com.learnrun.core.domain.port.Session
import com.learnrun.core.domain.port.SignupConsent
import com.learnrun.core.domain.port.SignupInput
import com.learnrun.core.domain.port.UnsyncedPolicy
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import retrofit2.Response
import java.io.IOException
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

// T086. 서버 없이 쓰는 API 대역을 두어 fake·server 두 flavor에서 같이 돈다.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AuthRepositoryImplTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val clock = FixedClock(RunFixtures.START, RunFixtures.SEOUL)
    private val ids = SeededIdGenerator(7)
    private val api = ScriptedApi()
    private val scheduler = RecordingScheduler()
    private val notifier = RunCompletionNotifier()
    private lateinit var databases: UserDatabaseProvider
    private lateinit var tokenStore: TokenStore
    private lateinit var runs: RunRepositoryImpl
    private lateinit var restore: InitialRestore
    private lateinit var auth: AuthRepositoryImpl
    private val backgroundScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var credentialClears = 0

    // null이면 nonce를 붙인 token을 준다.
    private var nextIdToken: GoogleIdTokenResult? = null
    private val deletionHookCalls = mutableListOf<Id?>()

    // true면 계정 DB를 새로 만들지 못한다(디스크 오류).
    private var failOpen = false

    // 계정 DB를 지우는 도중(삭제 훅이 도는 때) 화면 게이트가 본 세션.
    private val gateSessionsDuringWipe = mutableListOf<Session?>()
    private val pendingHeartRate = PendingHeartRateBackfillStore()
    private val logoutHookCalls = mutableListOf<String>()
    private val resetMarkers = InMemoryDataResetMarkers()
    private var failLogoutHook = false

    // Keystore는 Robolectric에서 돌지 않아 그대로 두는 cipher로 바꾼다.
    private val cipher =
        object : TokenCipher {
            override fun encrypt(plain: ByteArray): ByteArray = plain

            override fun decrypt(encrypted: ByteArray): ByteArray = encrypted
        }

    @Before
    fun setUp() {
        // 로그아웃 뒤에도 파일이 남아야 하므로 계정별 파일 DB를 쓴다.
        databases =
            UserDatabaseProvider(context) { ctx, name ->
                if (failOpen) throw android.database.sqlite.SQLiteException("disk full")
                Room.databaseBuilder(ctx, LearnRunDatabase::class.java, name).allowMainThreadQueries().build()
            }
        tokenStore = TokenStore(context.getSharedPreferences("auth-repository-test", Context.MODE_PRIVATE), cipher)
        tokenStore.clear()
        val outbox = OutboxWriter(ids)
        val consents = ConsentRepositoryImpl(databases, outbox, clock, ids, ConsentDocumentStore(api))
        runs = RunRepositoryImpl(databases, outbox, clock, ids, notifier, consents)
        restore = InitialRestore(api, databases, runs, clock)
        val sync =
            SyncCoordinatorImpl(
                databases = databases,
                api = api,
                sessionRefresher = SessionRefresher { false },
                scheduler = scheduler,
                clock = clock,
                // requestSync가 띄우는 즉시 전송은 돌리지 않는다. 전송은 syncNow로만 확인한다.
                scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher()),
            )
        auth =
            AuthRepositoryImpl(
                api = api,
                tokenStore = tokenStore,
                databases = databases,
                sync = sync,
                scheduler = scheduler,
                restore = restore,
                credentials =
                    object : GoogleCredentialAdapter {
                        override suspend fun requestIdToken(nonce: String): GoogleIdTokenResult =
                            nextIdToken ?: GoogleIdTokenResult.Obtained("google-id-token:$nonce")

                        override suspend fun clearCredentialState() {
                            credentialClears += 1
                        }
                    },
                scope = backgroundScope,
                deletionHooks =
                    listOf(
                        AccountDeletionHook {
                            deletionHookCalls += it
                            gateSessionsDuringWipe += auth.observeOpenedSession().first()
                        },
                        pendingHeartRate,
                    ),
                logoutHooks =
                    listOf(
                        LogoutHook { userId ->
                            logoutHookCalls += "$userId token=${tokenStore.read() != null} serverLogout=${"logout" in api.calls}"
                            if (failLogoutHook) error("hook failed")
                        },
                    ),
                resetMarkers = resetMarkers,
                clock = clock,
            )
    }

    @After
    fun tearDown() {
        backgroundScope.cancel()
        runBlocking {
            databases.lock()
            listOf(USER_A, USER_B).forEach { context.deleteDatabase(UserDatabaseProvider.fileName(it)) }
        }
        tokenStore.clear()
    }

    private suspend fun signIn(
        userId: Id = USER_A,
        hint: String? = HINT_A,
        signup: SignupInput? = null,
    ): DomainResult<Session> {
        api.userId = userId.value
        api.accountHint = hint
        val credential = auth.requestGoogleCredential().getOrNull()!!
        return auth.signIn(credential, signup)
    }

    private suspend fun finishedRun(runId: Id = RepositoryFixtures.WATCH_RUN_ID) {
        runs.start(RepositoryFixtures.maintenanceStart(runId = runId))
        runs.finish(runId, RepositoryFixtures.finished())
    }

    private suspend fun outboxCount(): Int =
        databases
            .require()
            .outboxDao()
            .listAll()
            .size

    private fun dbFileExists(userId: Id): Boolean = context.getDatabasePath(UserDatabaseProvider.fileName(userId)).exists()

    @Test
    fun `로그인 응답 accountHint를 세션·토큰·users 행에 보관한다`() =
        runTest {
            val session = signIn().getOrNull()!!

            assertEquals(Session(USER_A, HINT_A), session)
            assertEquals(HINT_A, tokenStore.read()?.accountHint)
            assertEquals(Session(USER_A, HINT_A), auth.observeSession().first())
            assertEquals(USER_A, databases.currentUserId())
            assertEquals(
                HINT_A,
                databases
                    .require()
                    .userDao()
                    .get(USER_A.toString())
                    ?.accountHint,
            )
            // 로그인에 쓴 challenge와 그 nonce로 받은 Google token을 같이 보낸다.
            assertEquals(CHALLENGE_ID, api.lastSignIn?.challengeId)
        }

    @Test
    fun `신규 계정은 SIGNUP_REQUIRED이고 AI 피드백 동의 없는 가입 입력은 서버에 보내지 않는다`() =
        runTest {
            api.signupRequired = true

            assertEquals(DomainError.Conflict(AuthRepositoryImpl.SIGNUP_REQUIRED), signIn().errorOrNull())
            assertNull(tokenStore.read())

            val noAi = signupInput(aiAgreed = false)
            val callsBefore = api.calls.count { it == "signInGoogle" }
            assertEquals(DomainError.ConsentRequired(ConsentKind.AI_FEEDBACK), signIn(signup = noAi).errorOrNull())
            assertEquals(callsBefore, api.calls.count { it == "signInGoogle" })
            assertNull(tokenStore.read())

            assertEquals(Session(USER_A, HINT_A), signIn(signup = signupInput(aiAgreed = true)).getOrNull())
            assertEquals("러너01", api.lastSignIn?.signup?.nickname)
        }

    // 019 FR-014: 409 SIGNUP_REQUIRED면 서버 트랜잭션이 롤백돼 challenge가 남는다. 계정 선택 창을 다시 띄우지 않고 같은 credential로 가입한다.
    @Test
    fun `SIGNUP_REQUIRED 뒤 같은 credential과 challenge로 가입을 확정한다`() =
        runTest {
            api.signupRequired = true
            val credential = auth.requestGoogleCredential().getOrNull()!!
            assertEquals(DomainError.Conflict(AuthRepositoryImpl.SIGNUP_REQUIRED), auth.signIn(credential, null).errorOrNull())

            assertEquals(Session(USER_A, HINT_A), auth.signIn(credential, signupInput(aiAgreed = true)).getOrNull())

            assertEquals(1, api.calls.count { it == "createAuthChallenge" })
            assertEquals(CHALLENGE_ID, api.lastSignIn?.challengeId)
            assertNotNull(api.lastSignIn?.signup)
        }

    @Test
    fun `가입을 마친 challenge와 SIGNUP_REQUIRED가 아닌 응답을 받은 challenge는 다시 쓰지 않는다`() =
        runTest {
            api.signupRequired = true
            val credential = auth.requestGoogleCredential().getOrNull()!!
            auth.signIn(credential, null)
            auth.signIn(credential, signupInput(aiAgreed = true))
            val calls = api.calls.count { it == "signInGoogle" }

            assertEquals(
                DomainError.Validation("REQUIRED", AuthRepositoryImpl.CHALLENGE_FIELD),
                auth.signIn(credential, signupInput(aiAgreed = true)).errorOrNull(),
            )
            assertEquals(calls, api.calls.count { it == "signInGoogle" })
        }

    @Test
    fun `가입 확정이 네트워크 오류로 실패해도 challenge를 남겨 같은 credential로 다시 보낸다`() =
        runTest {
            api.signupRequired = true
            val credential = auth.requestGoogleCredential().getOrNull()!!
            auth.signIn(credential, null)
            api.offline = true
            assertEquals(DomainError.Offline, auth.signIn(credential, signupInput(aiAgreed = true)).errorOrNull())

            api.offline = false
            assertEquals(Session(USER_A, HINT_A), auth.signIn(credential, signupInput(aiAgreed = true)).getOrNull())
            assertEquals(1, api.calls.count { it == "createAuthChallenge" })
        }

    @Test
    fun `만료된 challenge는 서버에 보내지 않고 credential을 새로 받으라고 알린다`() =
        runTest {
            api.signupRequired = true
            val credential = auth.requestGoogleCredential().getOrNull()!!
            auth.signIn(credential, null)
            val calls = api.calls.count { it == "signInGoogle" }
            // 대역 challenge는 5분 뒤 만료된다.
            clock.advance(Duration.ofMinutes(5))

            assertEquals(
                DomainError.Validation("REQUIRED", AuthRepositoryImpl.CHALLENGE_FIELD),
                auth.signIn(credential, signupInput(aiAgreed = true)).errorOrNull(),
            )
            assertEquals(calls, api.calls.count { it == "signInGoogle" })
        }

    @Test
    fun `UPLOAD_FIRST는 미반영 기록을 올린 뒤 로그아웃한다`() =
        runTest {
            signIn()
            finishedRun()
            assertTrue(outboxCount() > 0)

            assertEquals(DomainResult.Success(Unit), auth.logout(UnsyncedPolicy.UPLOAD_FIRST))

            assertTrue("syncRuns" in api.calls)
            assertTrue("logout" in api.calls)
            assertNull(tokenStore.read())
            assertNull(databases.current.value)
            assertNull(auth.observeSession().first())
            assertEquals(1, credentialClears)
            // 다 올렸으므로 같은 계정으로 다시 열어도 outbox가 비어 있다.
            databases.open(USER_A)
            assertEquals(0, outboxCount())
        }

    @Test
    fun `UPLOAD_FIRST에서 올리지 못하면 로그아웃하지 않고 기록을 남긴다`() =
        runTest {
            signIn()
            finishedRun()
            val pending = outboxCount()
            api.syncOffline = true

            assertEquals(DomainError.Offline, auth.logout(UnsyncedPolicy.UPLOAD_FIRST).errorOrNull())

            assertNotNull(tokenStore.read())
            assertEquals(USER_A, databases.currentUserId())
            assertEquals(pending, outboxCount())
            assertFalse("logout" in api.calls)
            assertTrue(logoutHookCalls.isEmpty())
            assertEquals(0, credentialClears)
        }

    @Test
    fun `UPLOAD_FIRST 재시도는 앞선 네트워크 실패의 backoff를 기다리지 않고 바로 올린다`() =
        runTest {
            signIn()
            finishedRun()
            api.syncOffline = true
            assertEquals(DomainError.Offline, auth.logout(UnsyncedPolicy.UPLOAD_FIRST).errorOrNull())
            val firstTries = api.calls.count { it == "syncRuns" }
            api.syncOffline = false

            // S15P31E104-682: 예전에는 자동 전송처럼 backoff를 지켜 아무것도 보내지 않고 같은 실패를 돌려줬다.
            assertEquals(DomainResult.Success(Unit), auth.logout(UnsyncedPolicy.UPLOAD_FIRST))

            assertTrue(api.calls.count { it == "syncRuns" } > firstTries)
            assertNull(tokenStore.read())
            databases.open(USER_A)
            assertEquals(0, outboxCount())
        }

    @Test
    fun `UPLOAD_FIRST는 서버가 거절을 확정한 기록에 막히지 않고 기기에 잠가 둔 채 로그아웃한다`() =
        runTest {
            signIn()
            finishedRun()
            val pending = outboxCount()
            api.syncStatus = 422

            assertEquals(DomainResult.Success(Unit), auth.logout(UnsyncedPolicy.UPLOAD_FIRST))

            assertTrue("syncRuns" in api.calls)
            assertTrue("logout" in api.calls)
            assertNull(tokenStore.read())
            // 기기에 두고 로그아웃한 것과 같이 행을 지우지 않는다.
            databases.open(USER_A)
            assertEquals(pending, outboxCount())
        }

    @Test
    fun `UPLOAD_FIRST에서 서버 일시 장애면 로그아웃하지 않는다`() =
        runTest {
            signIn()
            finishedRun()
            api.syncStatus = 503

            assertTrue(auth.logout(UnsyncedPolicy.UPLOAD_FIRST).errorOrNull() is DomainError.Unavailable)

            assertNotNull(tokenStore.read())
            assertEquals(USER_A, databases.currentUserId())
            assertFalse("logout" in api.calls)
        }

    @Test
    fun `로그아웃 훅은 서버 session과 토큰을 지우기 전에 그 계정으로 불린다`() =
        runTest {
            signIn()

            assertEquals(DomainResult.Success(Unit), auth.logout(UnsyncedPolicy.KEEP_LOCAL))

            assertEquals(listOf("$USER_A token=true serverLogout=false"), logoutHookCalls)
            assertTrue("logout" in api.calls)
            assertNull(tokenStore.read())
        }

    @Test
    fun `로그아웃 훅이 실패해도 로그아웃한다`() =
        runTest {
            signIn()
            failLogoutHook = true

            assertEquals(DomainResult.Success(Unit), auth.logout(UnsyncedPolicy.KEEP_LOCAL))

            assertEquals(1, logoutHookCalls.size)
            assertTrue("logout" in api.calls)
            assertNull(tokenStore.read())
            assertNull(auth.observeSession().first())
        }

    @Test
    fun `KEEP_LOCAL로 보관한 DB·outbox는 같은 계정으로 다시 로그인해야 열린다`() =
        runTest {
            signIn()
            finishedRun()
            val pending = outboxCount()
            assertTrue(pending > 0)

            assertEquals(DomainResult.Success(Unit), auth.logout(UnsyncedPolicy.KEEP_LOCAL))
            assertFalse("syncRuns" in api.calls)
            assertNull(databases.current.value)
            assertTrue(dbFileExists(USER_A))

            // 다른 계정에는 A의 기록·outbox가 보이지 않는다.
            signIn(USER_B, HINT_B)
            assertEquals(USER_B, databases.currentUserId())
            assertEquals(0, outboxCount())
            assertNull(runs.observe(RepositoryFixtures.WATCH_RUN_ID).first())
            auth.logout(UnsyncedPolicy.KEEP_LOCAL)

            signIn(USER_A, HINT_A)
            assertEquals(USER_A, databases.currentUserId())
            assertEquals(pending, outboxCount())
            assertNotNull(runs.observe(RepositoryFixtures.WATCH_RUN_ID).first())
        }

    @Test
    fun `삭제 확정 시 로컬 기록·outbox를 지우고 그 계정 작업을 취소한다`() =
        runTest {
            signIn()
            finishedRun()
            assertTrue(outboxCount() > 0)
            pendingHeartRate.add(USER_A, RepositoryFixtures.WATCH_RUN_ID)
            pendingHeartRate.add(USER_B, RepositoryFixtures.WATCH_RUN_ID)

            val challenge = auth.requestDeletion().getOrNull()!!
            val receipt = auth.confirmDeletion(challenge.confirmationToken).getOrNull()!!

            assertEquals(Duration.ofDays(30), Duration.between(receipt.deletionRequestedAt, receipt.purgeAt))
            assertTrue(USER_A in scheduler.cancelled)
            assertNull(tokenStore.read())
            assertNull(databases.current.value)
            assertFalse(dbFileExists(USER_A))
            assertNull(auth.observeSession().first())
            assertEquals(1, credentialClears)
            // 기기 기록을 지운 뒤 다른 spec의 정리 훅을 지운 계정 id로 부른다(013 T047).
            assertEquals(listOf<Id?>(USER_A), deletionHookCalls)
            // 013 심박 보충 대기 ID는 지운 계정 것만 비운다.
            assertTrue(pendingHeartRate.ids(USER_A).isEmpty())
            assertEquals(setOf(RepositoryFixtures.WATCH_RUN_ID), pendingHeartRate.ids(USER_B))
            // 탈퇴를 마친 순간에만 완료 안내를 띄우고, 띄운 뒤에는 내린다.
            assertTrue(auth.accountDeletedNotice.value)
            auth.onAccountDeletedNoticeShown()
            assertFalse(auth.accountDeletedNotice.value)

            databases.open(USER_A)
            assertEquals(0, outboxCount())
            assertNull(runs.observe(RepositoryFixtures.WATCH_RUN_ID).first())
        }

    @Test
    fun `삭제 확인 토큰이 틀리면 로컬 기록을 지우지 않는다`() =
        runTest {
            signIn()
            finishedRun()
            auth.requestDeletion()

            assertTrue(auth.confirmDeletion("wrong-token").errorOrNull() is DomainError.Validation)

            assertNotNull(tokenStore.read())
            assertTrue(outboxCount() > 0)
            assertTrue(scheduler.cancelled.isEmpty())
            assertEquals(0, credentialClears)
            assertTrue(deletionHookCalls.isEmpty())
            assertFalse(auth.accountDeletedNotice.value)
        }

    @Test
    fun `기록 초기화는 서버가 지운 뒤 로컬 기록·작업을 지우고 같은 세션으로 빈 DB를 다시 연다`() =
        runTest {
            signIn()
            finishedRun()
            assertTrue(outboxCount() > 0)
            pendingHeartRate.add(USER_A, RepositoryFixtures.WATCH_RUN_ID)

            val challenge = auth.requestDataReset().getOrNull()!!
            val receipt = auth.confirmDataReset(challenge.confirmationToken).getOrNull()!!

            assertEquals(RESET_AT, receipt.resetAt)
            assertTrue("resetData" in api.calls)
            assertTrue(USER_A in scheduler.cancelled)
            // 세션은 그대로이고 같은 계정의 빈 DB가 열려 있다.
            assertEquals(Session(USER_A, HINT_A), auth.observeSession().first())
            // DB를 지우고 다시 여는 동안에도 화면 게이트는 로그인 상태다. 가입 화면으로 보내지 않는다.
            assertEquals(listOf<Session?>(Session(USER_A, HINT_A)), gateSessionsDuringWipe)
            assertEquals(Session(USER_A, HINT_A), auth.observeOpenedSession().first())
            assertEquals(USER_A, databases.currentUserId())
            assertEquals(0, outboxCount())
            assertNull(runs.observe(RepositoryFixtures.WATCH_RUN_ID).first())
            assertEquals(0, credentialClears)
            assertEquals(listOf<Id?>(USER_A), deletionHookCalls)
            assertTrue(pendingHeartRate.ids(USER_A).isEmpty())
            assertFalse(resetMarkers.isResetPending(USER_A))
            assertEquals(RESET_AT, resetMarkers.knownResetAt(USER_A))
            // 기록 초기화는 탈퇴가 아니라 탈퇴 완료 안내를 띄우지 않는다.
            assertFalse(auth.accountDeletedNotice.value)
            // 초기 복원을 다시 돌려 서버 상태를 받았다.
            assertFalse(restore.needsRestore(USER_A))
        }

    @Test
    fun `기록 초기화 뒤 다시 받은 기기 프로필에 신체 정보·현재 체중·프로필 사진이 남고 목표 값은 비어 있다`() =
        runTest {
            val avatarUrl = "/api/v1/me/avatar?v=0123456789abcdef"
            api.avatarUrls[USER_A.value] = avatarUrl
            api.profileFieldsByUser[USER_A.value] =
                ScriptedApi.DEFAULT_FIELDS.copy(
                    experience = "NEW",
                    weeklyFrequency = 3,
                    currentWeightKg = 61.5,
                    birthYear = 1995,
                    heightCm = 172.5,
                    sex = "FEMALE",
                )
            signIn()
            val before = databases.require().userProfileDao().get(USER_A.toString())
            assertEquals("NEW", before?.experience?.name)

            val challenge = auth.requestDataReset().getOrNull()!!
            auth.confirmDataReset(challenge.confirmationToken).getOrNull()!!

            val profile = databases.require().userProfileDao().get(USER_A.toString())!!
            assertNull(profile.experience)
            assertNull(profile.weeklyFrequency)
            assertEquals(61.5, profile.currentWeightKg!!, 0.0)
            assertEquals(1995, profile.birthYear)
            assertEquals(172.5, profile.heightCm!!, 0.0)
            assertEquals("FEMALE", profile.sex?.name)
            assertEquals(avatarUrl, auth.observeCurrentUser().first()?.avatarUrl)
        }

    @Test
    fun `기록 초기화 뒤 DB를 다시 열지 못하면 게이트 세션을 끊고 다음 앱 시작에서 다시 연다`() =
        runTest {
            signIn()
            val challenge = auth.requestDataReset().getOrNull()!!
            failOpen = true

            assertTrue(runCatching { auth.confirmDataReset(challenge.confirmationToken) }.isFailure)

            // 닫힌 DB를 읽는 화면을 두지 않는다. 토큰은 남아 있다.
            assertNull(databases.currentUserId())
            assertNull(auth.observeOpenedSession().first())
            assertEquals(Session(USER_A, HINT_A), auth.observeSession().first())

            failOpen = false
            auth.resumeSession()
            assertEquals(Session(USER_A, HINT_A), auth.observeOpenedSession().first())
        }

    @Test
    fun `기록 초기화를 서버가 거절하면 아무것도 지우지 않는다`() =
        runTest {
            signIn()
            finishedRun()
            auth.requestDataReset()

            assertTrue(auth.confirmDataReset("wrong-token").errorOrNull() is DomainError.Validation)

            assertTrue(outboxCount() > 0)
            assertTrue(scheduler.cancelled.isEmpty())
            assertTrue(deletionHookCalls.isEmpty())
            assertFalse(resetMarkers.isResetPending(USER_A))
            assertNull(resetMarkers.knownResetAt(USER_A))
        }

    @Test
    fun `오프라인이면 기록 초기화 첫 확인이 실패하고 로컬 기록은 그대로다`() =
        runTest {
            signIn()
            finishedRun()
            api.offline = true

            assertEquals(DomainError.Offline, auth.requestDataReset().errorOrNull())

            api.offline = false
            assertTrue(outboxCount() > 0)
            assertTrue(scheduler.cancelled.isEmpty())
        }

    @Test
    fun `화면 게이트 세션은 토큰 계정의 DB가 열렸을 때만 내보낸다`() =
        runTest {
            signIn()
            // 앱 프로세스가 죽은 상태에서 푸시를 받은 상황. 토큰은 남아 있고 계정 DB는 아직 열리지 않았다.
            databases.lock()

            assertEquals(Session(USER_A, HINT_A), auth.observeSession().first())
            // DB를 열기 전(앱 시작·로그인 중)에는 화면 게이트가 세션을 내보내지 않는다. 닫힌 DB를 읽고 끝나는 화면이 없게 한다.
            assertNull(auth.observeOpenedSession().first())
            // 토큰 계정과 다른 계정 DB가 열려 있어도 내보내지 않는다.
            databases.open(USER_B)
            assertNull(auth.observeOpenedSession().first())
            databases.lock()

            auth.resumeSession()

            assertEquals(Session(USER_A, HINT_A), auth.observeSession().first())
            assertEquals(Session(USER_A, HINT_A), auth.observeOpenedSession().first())
        }

    @Test
    fun `초기화 응답을 받지 못한 채 앱을 다시 열면 기기 DB부터 지우고 서버 상태를 다시 받는다`() =
        runTest {
            signIn()
            finishedRun()
            val challenge = auth.requestDataReset().getOrNull()!!
            api.offline = true

            assertEquals(DomainError.Offline, auth.confirmDataReset(challenge.confirmationToken).errorOrNull())
            // 서버가 지웠는지 알 수 없어 표시를 남기고 이번에는 지우지 않는다.
            assertTrue(resetMarkers.isResetPending(USER_A))
            assertTrue(outboxCount() > 0)

            api.offline = false
            databases.lock()
            auth.resumeSession()

            assertFalse(resetMarkers.isResetPending(USER_A))
            assertEquals(USER_A, databases.currentUserId())
            assertEquals(0, outboxCount())
            assertNull(runs.observe(RepositoryFixtures.WATCH_RUN_ID).first())
        }

    @Test
    fun `서버가 초기화를 커밋했는데 응답을 놓치면 다시 열 때 기기 DB를 지우고 서버 초기화 시각을 받아 새 변경을 보낸다`(): Unit =
        runBlocking {
            signIn()
            finishedRun()
            val challenge = auth.requestDataReset().getOrNull()!!
            api.loseResetResponse = true

            assertEquals(DomainError.Offline, auth.confirmDataReset(challenge.confirmationToken).errorOrNull())
            assertTrue(resetMarkers.isResetPending(USER_A))

            // 앱을 다시 연다. 복원이 끝날 때까지는 초기화 시각을 몰라 헤더를 보내지 않는다.
            databases.lock()
            auth.resumeSession()
            assertFalse(resetMarkers.isResetPending(USER_A))
            assertEquals(0, outboxCount())
            withTimeout(5_000) { auth.restoreStatus.first { it == RestoreStatus.Done } }
            withTimeout(5_000) {
                while (resetMarkers.isResetAtUnknown(USER_A)) delay(10)
            }
            assertEquals(RESET_AT, resetMarkers.knownResetAt(USER_A))

            // 온보딩 뒤 새로 만든 기록은 서버가 받아 준다(헤더가 서버 값과 같다).
            finishedRun(RunFixtures.runId(9))
            val pending = outboxCount()
            assertTrue(pending > 0)
            auth.logout(UnsyncedPolicy.UPLOAD_FIRST)
            assertTrue("syncRuns" in api.calls)
        }

    @Test
    fun `다른 기기에서 초기화했으면 로그인할 때 잠가 둔 DB·outbox를 지운다`() =
        runTest {
            signIn()
            finishedRun()
            assertEquals(DomainResult.Success(Unit), auth.logout(UnsyncedPolicy.KEEP_LOCAL))
            assertTrue(dbFileExists(USER_A))

            api.dataResetAt = RESET_AT
            signIn()

            assertEquals(USER_A, databases.currentUserId())
            assertEquals(0, outboxCount())
            assertNull(runs.observe(RepositoryFixtures.WATCH_RUN_ID).first())
            assertEquals(RESET_AT, resetMarkers.knownResetAt(USER_A))

            // 같은 초기화 시각으로 다시 로그인하면 그 뒤에 쌓은 기록은 지우지 않는다.
            finishedRun()
            auth.logout(UnsyncedPolicy.KEEP_LOCAL)
            signIn()
            assertTrue(outboxCount() > 0)
        }

    @Test
    fun `초기 복원은 프로필·동의·기반 상태와 run 전체 페이지를 Room에 받고 cursor를 남긴다`() =
        runTest {
            api.runsByUser[USER_A.value] = listOf(completedRun(1), inProgressRun(2), completedRun(3))

            signIn()

            val db = databases.require()
            assertEquals("러너01", db.userDao().get(USER_A.toString())?.nickname)
            assertEquals(3L, db.userProfileDao().get(USER_A.toString())?.revision)
            assertEquals(listOf(ConsentKind.AI_FEEDBACK), db.consentRecordDao().listAll(USER_A.toString()).map { it.kind })
            assertEquals(2L, db.syncCursorDao().get(USER_A.toString(), SyncCursorEntity.STREAM_FOUNDATION)?.revision)
            // 페이지 크기 2라 두 번 받는다.
            assertEquals(listOf(null, "2"), api.runCursors)
            assertEquals("3", db.syncCursorDao().get(USER_A.toString(), SyncCursorEntity.STREAM_RUNS)?.cursor)
            listOf(1, 2, 3).forEach { assertNotNull(runs.observe(RunFixtures.runId(it)).first()) }
            assertEquals(0, outboxCount())
        }

    @Test
    fun `초기 복원은 기반 상태의 journeys를 stage와 함께 Room에 받는다`() =
        runTest {
            val (journey, stage) = journeyFixture(USER_A)
            api.foundation = FoundationStateDto(2, RunFixtures.START, stage.toDto(), journeys = listOf(journey.toDto()))

            signIn()

            val db = databases.require()
            assertEquals(listOf(journey), db.journeyDao().listJourneys(USER_A.toString()).map { it.toDomain() })
            assertEquals(
                journey.id,
                db
                    .stageDao()
                    .getStage(USER_A.toString())
                    ?.toDomain()
                    ?.journeyId,
            )
        }

    @Test
    fun `초기 복원으로 처음 저장한 완료 run마다 RunCompleted(SYNC_RESTORE)를 한 번 낸다`() =
        runTest {
            api.runsByUser[USER_A.value] = listOf(completedRun(1), inProgressRun(2), completedRun(3))
            val events = mutableListOf<RunCompleted>()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { runs.completedEvents.toList(events) }

            signIn()

            assertEquals(
                listOf(
                    RunCompleted(RunFixtures.runId(1), CompletionOrigin.SYNC_RESTORE),
                    RunCompleted(RunFixtures.runId(3), CompletionOrigin.SYNC_RESTORE),
                ),
                events,
            )

            // cursor를 지우고 처음부터 다시 받아도 이미 완료로 저장한 run은 다시 내지 않는다.
            databases.require().syncCursorDao().delete(USER_A.toString(), SyncCursorEntity.STREAM_RUNS)
            assertTrue(restore.restore(USER_A, HINT_A) is DomainResult.Success)
            assertEquals(2, events.size)

            // 진행 중이던 run이 다른 기기에서 끝났으면 그때 처음 완료로 저장하므로 한 번 낸다.
            databases.require().syncCursorDao().delete(USER_A.toString(), SyncCursorEntity.STREAM_RUNS)
            api.runsByUser[USER_A.value] = listOf(completedRun(1), completedRun(2), completedRun(3))
            restore.restore(USER_A, HINT_A)
            assertEquals(RunCompleted(RunFixtures.runId(2), CompletionOrigin.SYNC_RESTORE), events.last())
            assertEquals(3, events.size)
        }

    @Test
    fun `초기 복원은 서버가 만료로 표시한 미종료 run을 저장하지 않고 남은 로컬 run도 지운다`() =
        runTest {
            api.runsByUser[USER_A.value] = listOf(completedRun(1), inProgressRun(2))
            signIn()
            assertNotNull(runs.observe(RunFixtures.runId(2)).first())

            // 다른 기기에서 버린 짧은 기록이라 서버가 24시간 뒤 만료로 표시했다(T179).
            val expiredAt = RunFixtures.START.plus(Duration.ofHours(25))
            api.runsByUser[USER_A.value] =
                listOf(
                    completedRun(1).copy(expiredAt = expiredAt),
                    inProgressRun(2).copy(expiredAt = expiredAt),
                    inProgressRun(3).copy(expiredAt = expiredAt),
                )
            databases.require().syncCursorDao().delete(USER_A.toString(), SyncCursorEntity.STREAM_RUNS)
            assertTrue(restore.restore(USER_A, HINT_A) is DomainResult.Success)

            assertNull(runs.observe(RunFixtures.runId(2)).first())
            assertNull(runs.observe(RunFixtures.runId(3)).first())
            // 종료된 run은 expiredAt이 와도 둔다.
            assertNotNull(runs.observe(RunFixtures.runId(1)).first())
        }

    @Test
    fun `초기 복원은 보낼 outbox 행이 남은 run을 서버가 만료로 표시해도 지우지 않는다`() =
        runTest {
            signIn()
            api.syncOffline = true
            finishedRun()
            val pending = outboxCount()
            val local = runs.observe(RepositoryFixtures.WATCH_RUN_ID).first()!!
            api.runsByUser[USER_A.value] =
                listOf(
                    local
                        .toServerDto()
                        .copy(tracking = null, report = null, expiredAt = RunFixtures.START.plus(Duration.ofHours(25))),
                )
            databases.require().syncCursorDao().delete(USER_A.toString(), SyncCursorEntity.STREAM_RUNS)

            assertTrue(restore.restore(USER_A, HINT_A) is DomainResult.Success)

            assertEquals(
                local.tracking.endedAt,
                runs
                    .observe(RepositoryFixtures.WATCH_RUN_ID)
                    .first()
                    ?.tracking
                    ?.endedAt,
            )
            assertEquals(pending, outboxCount())
        }

    @Test
    fun `run 복원이 2쪽에서 끊기면 완료로 보지 않고 다음 복원이 저장한 cursor부터 이어 받는다`() =
        runTest {
            api.runsByUser[USER_A.value] = listOf(completedRun(1), completedRun(2), completedRun(3))
            api.failRunsAt = "2"

            // 복원이 끊겨도 로그인은 끝난다.
            assertTrue(signIn() is DomainResult.Success)
            assertNotNull(runs.observe(RunFixtures.runId(2)).first())
            assertNull(runs.observe(RunFixtures.runId(3)).first())
            assertTrue(restore.needsRestore(USER_A))

            api.failRunsAt = null
            api.runCursors.clear()
            assertTrue(restore.restore(USER_A, HINT_A) is DomainResult.Success)

            assertEquals(listOf<String?>("2"), api.runCursors)
            assertNotNull(runs.observe(RunFixtures.runId(3)).first())
            assertFalse(restore.needsRestore(USER_A))
        }

    @Test
    fun `앱을 다시 열 때 세션 확인은 초기 복원 네트워크 호출을 기다리지 않는다`(): Unit =
        runBlocking {
            api.runsByUser[USER_A.value] = listOf(completedRun(1), completedRun(2), completedRun(3))
            api.failRunsAt = "2"
            signIn()
            // 앱 프로세스를 다시 띄운 상황. 토큰만 남아 있다.
            databases.lock()
            api.failRunsAt = null
            val gate = CompletableDeferred<Unit>()
            api.runsGate = gate

            val session = withTimeout(5_000) { auth.resumeSession() }

            assertEquals(Session(USER_A, HINT_A), session)
            assertEquals(USER_A, databases.currentUserId())
            withTimeout(5_000) { auth.restoreStatus.first { it == RestoreStatus.Running } }
            assertNull(runs.observe(RunFixtures.runId(3)).first())

            gate.complete(Unit)

            assertEquals(RestoreStatus.Done, withTimeout(5_000) { auth.restoreStatus.first { it != RestoreStatus.Running } })
            assertNotNull(runs.observe(RunFixtures.runId(3)).first())
            assertFalse(restore.needsRestore(USER_A))
        }

    @Test
    fun `화면 없이 깨어난 receiver는 토큰 계정 DB를 열고 화면이 나중에 같은 DB를 이어 쓴다`() =
        runTest {
            signIn()
            // 재부팅 뒤 receiver만 뜬 프로세스. 토큰만 남아 있다(S15P31E104-431).
            databases.lock()

            assertTrue(auth.openStoredAccount())

            assertEquals(USER_A, databases.currentUserId())
            // 나중에 화면이 resumeSession을 불러도 같은 DB를 그대로 쓴다.
            val opened = databases.currentOrNull()
            auth.resumeSession()
            assertTrue(opened === databases.currentOrNull())
        }

    @Test
    fun `로그아웃했거나 초기화 응답을 기다리는 계정이면 receiver가 계정 DB를 열지 않는다`() =
        runTest {
            signIn()
            assertEquals(DomainResult.Success(Unit), auth.logout(UnsyncedPolicy.KEEP_LOCAL))

            assertFalse(auth.openStoredAccount())
            assertNull(databases.current.value)

            signIn()
            val challenge = auth.requestDataReset().getOrNull()!!
            api.offline = true
            auth.confirmDataReset(challenge.confirmationToken)
            assertTrue(resetMarkers.isResetPending(USER_A))
            databases.lock()

            assertFalse(auth.openStoredAccount())
            assertNull(databases.current.value)
        }

    @Test
    fun `지금 계정의 users 행은 로그인 전에는 null이고 로그인하면 그 계정 값이다`() =
        runTest {
            assertNull(auth.observeCurrentUser().first())

            signIn()

            val user = auth.observeCurrentUser().first { it != null }!!
            assertEquals(USER_A, user.id)
            assertEquals(
                databases
                    .require()
                    .userDao()
                    .get(USER_A.toString())
                    ?.nickname,
                user.nickname,
            )
        }

    @Test
    fun `네트워크가 없으면 로그인 전에 Offline으로 끝나고 계정 DB를 열지 않는다`() =
        runTest {
            api.offline = true

            assertEquals(DomainError.Offline, auth.requestGoogleCredential().errorOrNull())
            assertNull(databases.current.value)
            assertNull(tokenStore.read())
        }

    @Test
    fun `Google 계정이 없으면 GOOGLE_NO_ACCOUNT, 닫으면 GOOGLE_CANCELLED로 구분한다`() =
        runTest {
            nextIdToken = GoogleIdTokenResult.NoAccount
            assertEquals(
                DomainError.Conflict(AuthRepositoryImpl.GOOGLE_NO_ACCOUNT),
                auth.requestGoogleCredential().errorOrNull(),
            )

            nextIdToken = GoogleIdTokenResult.Cancelled
            assertEquals(
                DomainError.Conflict(AuthRepositoryImpl.GOOGLE_CANCELLED),
                auth.requestGoogleCredential().errorOrNull(),
            )
            assertNull(tokenStore.read())
        }

    private fun signupInput(aiAgreed: Boolean) =
        SignupInput(
            nickname = "  러너01 ",
            birthDate = LocalDate.of(1995, 3, 1),
            consents =
                listOf(
                    SignupConsent(ConsentKind.AI_FEEDBACK, "v1", aiAgreed),
                    SignupConsent(ConsentKind.TRAINING, "v1", false),
                ),
        )

    private fun completedRun(n: Int): RunDto = RunFixtures.fullRun(RunFixtures.runId(n)).toServerDto()

    private fun inProgressRun(n: Int): RunDto = RunFixtures.freshAssessmentRun(RunFixtures.runId(n)).toServerDto()

    private fun RunRecord.toServerDto(): RunDto =
        RunDto(
            id = id.value,
            userId = userId.value,
            contractVersion = NetworkJson.CONTRACT_VERSION,
            start = toStartDto(),
            tracking = tracking.toDto(),
            report = report?.toDto(),
            judgement = judgement.toDto(),
            sectionRevisions = SectionRevisionsDto(1, 2, if (report != null) 1 else 0, 1),
            revision = 5,
            updatedAt = RunFixtures.START,
        )

    private class RecordingScheduler : SyncScheduler {
        val cancelled = mutableListOf<Id>()

        override fun enqueue(
            userId: Id,
            delay: Duration,
        ) = Unit

        override fun cancel(userId: Id) {
            cancelled += userId
        }
    }

    /** 인증·복원·run 전송만 흉내 내는 서버 대역. 쓰지 않는 endpoint는 부르면 실패한다. */
    private class ScriptedApi : FoundationApi {
        val calls = mutableListOf<String>()
        val runCursors = mutableListOf<String?>()
        val runsByUser = mutableMapOf<UUID, List<RunDto>>()
        var userId: UUID = USER_A.value
        var accountHint: String? = HINT_A
        var signupRequired = false
        var offline = false
        var syncOffline = false

        // 값이 있으면 run 전송에 이 HTTP 상태로 거절한다(422 거절 확정, 503 일시 장애).
        var syncStatus: Int? = null

        // 이 cursor로 run 페이지를 달라고 하면 네트워크 오류를 낸다.
        var failRunsAt: String? = null

        // 값이 있으면 run 페이지 응답을 이 값이 끝날 때까지 미룬다.
        var runsGate: CompletableDeferred<Unit>? = null
        var lastSignIn: GoogleSignInDto? = null
        private var deletionToken: String? = null
        private var resetToken: String? = null
        var dataResetAt: Instant? = null

        // 서버는 초기화를 커밋했지만 응답이 오지 않는 상황.
        var loseResetResponse = false

        // GET /me/foundation 응답. 기본은 빈 기반 상태다.
        var foundation = FoundationStateDto(2, RunFixtures.START, null)

        private fun <T> call(
            name: String,
            block: () -> Response<T>,
        ): Response<T> {
            calls += name
            if (offline) throw IOException("offline")
            return block()
        }

        override suspend fun createAuthChallenge(): Response<AuthChallengeDto> =
            call(
                "createAuthChallenge",
            ) { Response.success(201, AuthChallengeDto(CHALLENGE_ID, "nonce-1", RunFixtures.START.plusSeconds(300))) }

        override suspend fun signInGoogle(body: GoogleSignInDto): Response<TokenPairDto> =
            call("signInGoogle") {
                lastSignIn = body
                if (signupRequired && body.signup == null) {
                    error(409, AuthRepositoryImpl.SIGNUP_REQUIRED)
                } else {
                    Response.success(TokenPairDto("access-$userId", "refresh-$userId", "Bearer", 900, userId, accountHint, dataResetAt))
                }
            }

        override suspend fun refreshSession(body: RefreshRequestDto): Response<TokenPairDto> = unsupported()

        override suspend fun logout(): Response<Unit> = call("logout") { Response.success(204, Unit) }

        override suspend fun createDeletionChallenge(): Response<DeletionChallengeDto> =
            call("createDeletionChallenge") {
                val token = "delete-${UUID.randomUUID()}"
                deletionToken = token
                Response.success(201, DeletionChallengeDto(token, RunFixtures.START.plusSeconds(300)))
            }

        override suspend fun deleteAccount(confirmationToken: String): Response<DeletionReceiptDto> =
            call("deleteAccount") {
                if (confirmationToken != deletionToken) {
                    error(422, "DELETION_CONFIRMATION_INVALID")
                } else {
                    Response.success(202, DeletionReceiptDto(RunFixtures.START, RunFixtures.START.plus(Duration.ofDays(30))))
                }
            }

        override suspend fun createDataResetChallenge(): Response<DeletionChallengeDto> =
            call("createDataResetChallenge") {
                val token = "reset-${UUID.randomUUID()}"
                resetToken = token
                Response.success(201, DeletionChallengeDto(token, RunFixtures.START.plusSeconds(300)))
            }

        override suspend fun resetData(confirmationToken: String): Response<DataResetReceiptDto> =
            call("resetData") {
                if (confirmationToken != resetToken) {
                    error(422, "DATA_RESET_CONFIRMATION_INVALID")
                } else {
                    runsByUser.remove(userId)
                    // 서버 AccountResetService처럼 신체 정보·현재 체중과 사진은 남기고 나머지 프로필 값은 기본값으로 되돌린다.
                    val kept = fieldsOf(userId)
                    profileFieldsByUser[userId] =
                        DEFAULT_FIELDS.copy(
                            currentWeightKg = kept.currentWeightKg,
                            birthYear = kept.birthYear,
                            heightCm = kept.heightCm,
                            sex = kept.sex,
                        )
                    dataResetAt = RESET_AT
                    if (loseResetResponse) throw IOException("response lost")
                    Response.success(DataResetReceiptDto(RESET_AT))
                }
            }

        override suspend fun getProfile(): Response<ProfileViewDto> =
            call("getProfile") {
                Response.success(
                    ProfileViewDto(
                        UserDto(userId, "GOOGLE", "러너01", RunFixtures.START, null, "ACTIVE", dataResetAt, avatarUrls[userId]),
                        ProfileDto(userId, fieldsOf(userId), revision = 3, updatedAt = RunFixtures.START),
                    ),
                )
            }

        override suspend fun patchProfile(body: ProfilePatchDto): Response<ProfileViewDto> = unsupported()

        override suspend fun getConsentDocuments(): Response<List<ConsentDocumentDto>> =
            call("getConsentDocuments") {
                Response.success(listOf(ConsentDocumentDto("AI_FEEDBACK", "v1", RunFixtures.START, true, "AI 피드백 동의")))
            }

        override suspend fun getNicknameAvailability(nickname: String): Response<NicknameAvailabilityDto> =
            call("getNicknameAvailability") { Response.success(NicknameAvailabilityDto(available = true)) }

        override suspend fun putAvatar(jpeg: RequestBody): Response<AvatarSavedDto> = throw UnsupportedOperationException("putAvatar")

        override suspend fun deleteAvatar(): Response<Unit> = throw UnsupportedOperationException("deleteAvatar")

        override suspend fun getAvatar(url: String): Response<ResponseBody> = throw UnsupportedOperationException("getAvatar")

        override suspend fun getConsents(): Response<ConsentViewDto> =
            call("getConsents") {
                val record = ConsentRecordDto(CONSENT_ID, "AI_FEEDBACK", "v1", RunFixtures.START, null, null, RunFixtures.START)
                Response.success(ConsentViewDto(listOf(record), listOf(EffectiveConsentDto("AI_FEEDBACK", "GRANTED", CONSENT_ID))))
            }

        override suspend fun recordConsent(body: ConsentCreateDto): Response<ConsentRecordDto> = unsupported()

        override suspend fun withdrawConsent(
            consentId: UUID,
            body: ConsentWithdrawDto,
        ): Response<ConsentRecordDto> = unsupported()

        override suspend fun syncRuns(body: RunBatchDto): Response<BatchResultDto> =
            call("syncRuns") {
                if (syncOffline) throw IOException("offline")
                syncStatus?.let { return@call error(it, "SYNC_FAILED") }
                Response.success(
                    BatchResultDto(
                        body.items.map {
                            BatchItemResultDto(it.mutationId, it.runId, "APPLIED", 1, it.baseRevision + 1, RunFixtures.START, null)
                        },
                    ),
                )
            }

        override suspend fun listRuns(
            cursor: String?,
            limit: Int?,
        ): Response<RunPageDto> {
            runsGate?.await()
            return call("listRuns") {
                runCursors += cursor
                if (cursor != null && cursor == failRunsAt) throw IOException("offline")
                val all = runsByUser[userId].orEmpty()
                val from = cursor?.toInt() ?: 0
                val page = all.drop(from).take(PAGE_SIZE)
                val next = from + page.size
                Response.success(RunPageDto(page, next.toString(), hasMore = next < all.size))
            }
        }

        override suspend fun getFoundation(): Response<FoundationStateDto> = call("getFoundation") { Response.success(foundation) }

        override suspend fun syncFoundation(body: FoundationMutationDto): Response<FoundationStateDto> = unsupported()

        private fun <T> unsupported(): Response<T> = throw UnsupportedOperationException("테스트에서 쓰지 않는 endpoint")

        private fun <T> error(
            code: Int,
            errorCode: String,
        ): Response<T> {
            val body = ErrorDto(ErrorBodyDto(errorCode, errorCode, "trace"))
            val raw =
                okhttp3.Response
                    .Builder()
                    .code(code)
                    .message(errorCode)
                    .protocol(Protocol.HTTP_1_1)
                    .request(Request.Builder().url("http://test.learnrun/api/v1/").build())
                    .build()
            return Response.error(
                NetworkJson.json.encodeToString(ErrorDto.serializer(), body).toResponseBody("application/json".toMediaType()),
                raw,
            )
        }

        // GET /me/profile이 사용자마다 돌려주는 사진 주소와 프로필 값. 없으면 사진 없음·가입 직후 기본값이다.
        val avatarUrls = mutableMapOf<UUID, String>()
        val profileFieldsByUser = mutableMapOf<UUID, ProfileFieldsDto>()

        private fun fieldsOf(user: UUID): ProfileFieldsDto = profileFieldsByUser[user] ?: DEFAULT_FIELDS

        companion object {
            private const val PAGE_SIZE = 2

            val DEFAULT_FIELDS =
                ProfileFieldsDto(
                    nickname = "러너01",
                    experience = null,
                    axis = null,
                    targetDistanceMeters = null,
                    goal = null,
                    weeklyFrequency = null,
                    currentWeightKg = null,
                    birthYear = null,
                    defaultRunMode = "PHONE",
                    defaultPhonePosition = null,
                    notificationTime = null,
                    notificationDays = emptyList(),
                )
        }
    }

    private companion object {
        val USER_A: Id = RunFixtures.USER_ID
        val USER_B: Id = Id(UUID.fromString("44444444-4444-4444-8444-444444444444"))
        const val HINT_A = "0123456789abcdef"
        const val HINT_B = "fedcba9876543210"
        val CHALLENGE_ID: UUID = UUID.fromString("55555555-5555-4555-8555-555555555555")
        val CONSENT_ID: UUID = UUID.fromString("66666666-6666-4666-8666-666666666666")
        val RESET_AT: Instant = RunFixtures.START.plusSeconds(60)
    }
}
