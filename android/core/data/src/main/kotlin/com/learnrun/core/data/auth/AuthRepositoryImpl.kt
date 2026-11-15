package com.learnrun.core.data.auth

import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.db.mapper.toDomain
import com.learnrun.core.data.network.FoundationApi
import com.learnrun.core.data.network.apiCall
import com.learnrun.core.data.network.dto.ConsentDocumentDto
import com.learnrun.core.data.network.dto.GoogleSignInDto
import com.learnrun.core.data.network.dto.toDomain
import com.learnrun.core.data.network.dto.toDto
import com.learnrun.core.data.network.dto.toSession
import com.learnrun.core.data.repository.observeAccount
import com.learnrun.core.data.sync.InitialRestore
import com.learnrun.core.data.sync.SyncCoordinatorImpl
import com.learnrun.core.data.sync.SyncScheduler
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.SystemClock
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.common.validationFailure
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.NicknameViolation
import com.learnrun.core.domain.model.User
import com.learnrun.core.domain.model.consent.ConsentKind
import com.learnrun.core.domain.port.AuthRepository
import com.learnrun.core.domain.port.DataResetReceipt
import com.learnrun.core.domain.port.DeletionChallenge
import com.learnrun.core.domain.port.DeletionReceipt
import com.learnrun.core.domain.port.GoogleCredential
import com.learnrun.core.domain.port.Session
import com.learnrun.core.domain.port.SignupInput
import com.learnrun.core.domain.port.SyncReason
import com.learnrun.core.domain.port.UnsyncedPolicy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Duration
import java.time.Instant
import java.util.UUID
import java.util.logging.Logger

/** 초기 복원 진행 상태. 화면이 복원 중 표시를 할 때 쓴다. */
sealed interface RestoreStatus {
    data object Idle : RestoreStatus

    data object Running : RestoreStatus

    data object Done : RestoreStatus

    data class Failed(
        val error: DomainError,
    ) : RestoreStatus
}

/**
 * 계정 저장소(T094, data-model 16절).
 * - 로그인: challenge nonce로 받은 Google token을 서버에 보내고, 받은 토큰·accountHint를 [TokenStore]에 둔 뒤 그 계정 DB를 열고 초기 복원을 한다.
 * - 로그아웃: UPLOAD_FIRST는 outbox를 다 올린 뒤에만 로그아웃하고, KEEP_LOCAL은 DB 파일을 남긴 채 잠근다.
 *   잠근 DB·outbox는 같은 계정으로 다시 로그인해야 열린다.
 * - 삭제 확정: 서버가 받아 준 뒤 그 계정 작업을 취소하고 DB 파일(기록·outbox)을 지운다.
 * - 로그아웃·삭제가 끝나면 Credential Manager 상태를 지워 다음 로그인에서 다른 Google 계정을 고를 수 있게 한다.
 * - 기록 초기화(US7): 서버가 지운 뒤 그 계정 DB·작업을 지우고 세션은 그대로 둔 채 빈 DB로 초기 복원한다. 로그인 응답의 `dataResetAt`이
 *   기기에 기억한 값과 다르면 다른 기기에서 초기화한 것이라 잠가 둔 DB를 열기 전에 지운다([DataResetMarkers]).
 */
class AuthRepositoryImpl(
    private val api: FoundationApi,
    private val tokenStore: TokenStore,
    private val databases: UserDatabaseProvider,
    private val sync: SyncCoordinatorImpl,
    private val scheduler: SyncScheduler,
    private val restore: InitialRestore,
    private val credentials: GoogleCredentialAdapter,
    // 앱을 다시 열 때의 초기 복원을 돌리는 앱 수명 scope.
    private val scope: CoroutineScope,
    // 삭제 확정 뒤 계정 DB 밖 기기 저장값을 정리하는 다른 spec의 훅(013 T047).
    private val deletionHooks: List<AccountDeletionHook> = emptyList(),
    // 로그아웃 때 토큰을 지우기 전에 서버의 기기별 값을 정리하는 다른 spec의 훅(014 T078).
    private val logoutHooks: List<LogoutHook> = emptyList(),
    // 기록 초기화 진행 중 표시와 계정별 마지막 초기화 시각(US7).
    private val resetMarkers: DataResetMarkers = InMemoryDataResetMarkers(),
    // 보관한 challenge가 만료됐는지 볼 때 쓴다.
    private val clock: Clock = SystemClock,
) : AuthRepository,
    StoredAccountOpener {
    private val mutex = Mutex()
    private val restoreState = MutableStateFlow<RestoreStatus>(RestoreStatus.Idle)

    // 기록 초기화로 같은 계정 DB를 지우고 다시 여는 중이면 true다. 이 동안만 DB가 닫혀 있어도 화면 게이트 세션을 유지한다.
    private val reopening = MutableStateFlow(false)

    @Volatile
    private var restoreJob: Job? = null

    val restoreStatus: StateFlow<RestoreStatus> = restoreState.asStateFlow()

    // 탈퇴를 마쳤는데 화면이 아직 알리지 않았으면 true다. 탈퇴 화면은 세션이 사라지면서 닫히므로 app이 가입 화면에서 한 번 알린다.
    private val deletionNotice = MutableStateFlow(false)

    /** 탈퇴를 마친 순간에만 true가 된다. 화면은 안내를 띄우기 직전에 [onAccountDeletedNoticeShown]으로 내린다. */
    val accountDeletedNotice: StateFlow<Boolean> = deletionNotice.asStateFlow()

    fun onAccountDeletedNoticeShown() {
        deletionNotice.value = false
    }

    // 마지막으로 받은 Google token과 그 nonce를 발급한 challenge. 409 SIGNUP_REQUIRED면 서버 트랜잭션이 롤백돼 challenge가
    // 소모되지 않으므로 남겨 두고 가입 확정 때 다시 쓴다(019 FR-014). 그 밖의 응답을 받으면 버린다.
    @Volatile
    private var pending: PendingChallenge? = null

    /** 토큰 기준 세션. 계정 DB가 아직 안 열린 상태(앱이 꺼진 채 받은 푸시, FCM token 갱신)에서도 로그인 여부를 판단할 수 있다. */
    override fun observeSession(): Flow<Session?> =
        tokenStore.tokens
            .map { tokens -> tokens?.let { Session(it.userId, it.accountHint) } }
            .distinctUntilChanged()

    /**
     * 화면 진입 게이트용 세션. 토큰 계정의 DB가 열려 있을 때만 내보낸다. 다른 계정 DB가 열려 있거나 DB를 열기 전(앱 시작·로그인 중)에는 null이다.
     * 로그인 중 DB를 열기 전에 세션을 내보내면 이어 달리기 확인·재동의 게이트가 닫힌 DB를 읽고 끝난다.
     * 예외: 기록 초기화로 같은 계정 DB를 지우고 다시 여는 동안([reopening])은 세션을 유지한다. 가입 화면으로 보내면 다시 열려도 돌아오지 않는다(S15P31E104-415).
     */
    fun observeOpenedSession(): Flow<Session?> =
        kotlinx.coroutines.flow
            .combine(tokenStore.tokens, databases.current, reopening) { tokens, opened, reopen ->
                tokens
                    ?.takeIf { opened?.userId == it.userId || (opened == null && reopen) }
                    ?.let { Session(it.userId, it.accountHint) }
            }.distinctUntilChanged()

    /** 지금 열린 계정의 users 행(닉네임 등). 계정 DB가 닫혀 있거나 아직 행이 없으면 null이다. 설정 카드·프로필 화면이 읽는다. */
    fun observeCurrentUser(): Flow<User?> =
        databases
            .observeAccount(locked = flowOf(null)) { db, userId -> db.userDao().observe(userId.toString()).map { it?.toDomain() } }
            .distinctUntilChanged()

    /**
     * challenge를 받고 그 nonce로 Google ID token을 받는다. 화면은 로그인할 때 부르고, 가입 확정 때는 로그인에서 받은 credential을
     * 다시 쓴다. 보관한 challenge가 없거나 만료됐으면 [signIn]이 Validation(REQUIRED, [CHALLENGE_FIELD])를 주고, 그때만 다시 부른다.
     * 계정 선택을 닫으면 Conflict([GOOGLE_CANCELLED]), 기기에 Google 계정이 없으면 Conflict([GOOGLE_NO_ACCOUNT])다.
     */
    suspend fun requestGoogleCredential(): DomainResult<GoogleCredential> {
        val challenge =
            when (val result = apiCall { api.createAuthChallenge() }) {
                is DomainResult.Failure -> return result
                is DomainResult.Success -> result.value
            }
        return when (val token = credentials.requestIdToken(challenge.nonce)) {
            is GoogleIdTokenResult.Obtained -> {
                pending = PendingChallenge(token.idToken, challenge.challengeId, challenge.expiresAt)
                DomainResult.Success(GoogleCredential(token.idToken))
            }

            GoogleIdTokenResult.Cancelled -> {
                DomainResult.Failure(DomainError.Conflict(GOOGLE_CANCELLED))
            }

            GoogleIdTokenResult.NoAccount -> {
                DomainResult.Failure(DomainError.Conflict(GOOGLE_NO_ACCOUNT))
            }

            GoogleIdTokenResult.Failed -> {
                DomainResult.Failure(DomainError.Unavailable())
            }
        }
    }

    /** 가입 동의 단계가 보여 줄 현재 문구(`GET /consent-documents`). */
    suspend fun consentDocuments(): DomainResult<List<ConsentDocumentDto>> = apiCall { api.getConsentDocuments() }

    /**
     * 앱을 다시 열 때 저장된 세션의 계정 DB를 열고 바로 돌려준다. 네트워크를 기다리지 않는다.
     * 초기 복원을 끝내지 못한 계정이면 [scope]에서 이어 받고 진행은 [restoreStatus]로 알린다.
     * 복원 실패는 세션을 끊지 않는다. 다음에 다시 열 때 이어 받는다.
     */
    suspend fun resumeSession(): Session? =
        mutex.withLock {
            val tokens = tokenStore.read()
            if (tokens == null) {
                databases.lock()
                return@withLock null
            }
            // 초기화 응답을 받기 전에 앱이 꺼졌다. 지운 기록이 다시 올라가지 않게 기기 DB부터 지우고 서버 상태를 다시 받는다.
            if (resetMarkers.isResetPending(tokens.userId)) {
                wipeLocal(tokens.userId, runHooks = true)
                // 서버가 초기화했는지, 했다면 언제인지 모른다. 복원 뒤 서버 값을 받을 때까지 X-Data-Reset-At을 보내지 않는다.
                resetMarkers.markResetAtUnknown(tokens.userId)
            }
            databases.open(tokens.userId)
            restoreJob = scope.launch { resumeRestore(tokens.userId, tokens.accountHint) }
            Session(tokens.userId, tokens.accountHint)
        }

    /**
     * receiver가 화면 없이 계정 DB를 연다([StoredAccountOpener]). 로그인·로그아웃·삭제·초기화와 같은 [mutex]를 잡아,
     * 로그아웃이 DB를 잠근 뒤에 다시 열거나 화면의 [resumeSession]과 DB를 두 번 여는 일이 없게 한다.
     * 초기화 응답을 기다리는 계정은 열지 않는다. 지워야 할 기록이라 화면의 [resumeSession]이 먼저 지우고 다시 받는다.
     */
    override suspend fun openStoredAccount(): Boolean =
        mutex.withLock {
            val tokens = tokenStore.read() ?: return@withLock false
            if (resetMarkers.isResetPending(tokens.userId)) return@withLock false
            databases.open(tokens.userId)
            true
        }

    private suspend fun resumeRestore(
        userId: Id,
        accountHint: String?,
    ) {
        mutex.withLock {
            // 기다리는 사이 로그아웃·계정 전환이 있었으면 하지 않는다.
            if (databases.currentUserId() != userId) return
            if (restore.needsRestore(userId)) runRestore(userId, accountHint) else restoreState.value = RestoreStatus.Done
            if (resetMarkers.isResetAtUnknown(userId)) learnResetAt(userId)
        }
        sync.requestSync(SyncReason.APP_FOREGROUND)
    }

    /** 서버의 마지막 초기화 시각을 `GET /me/profile`로 받아 기억한다(FR-036). 못 받으면 모름 표시를 두고 다음 실행 때 다시 받는다. */
    private suspend fun learnResetAt(userId: Id) {
        when (val result = apiCall { api.getProfile() }) {
            is DomainResult.Success -> resetMarkers.rememberResetAt(userId, result.value.user.dataResetAt)
            is DomainResult.Failure -> Unit
        }
    }

    private suspend fun runRestore(
        userId: Id,
        accountHint: String?,
    ) {
        restoreState.value = RestoreStatus.Running
        try {
            restoreState.value =
                when (val result = restore.restore(userId, accountHint)) {
                    is DomainResult.Success -> RestoreStatus.Done
                    is DomainResult.Failure -> RestoreStatus.Failed(result.error)
                }
        } catch (e: CancellationException) {
            restoreState.value = RestoreStatus.Idle
            throw e
        }
    }

    // 로그인·로그아웃·삭제 전에 돌고 있는 복원을 멈춘다. 잠그거나 지울 DB에 쓰지 않게 한다.
    private suspend fun stopRestore() {
        restoreJob?.cancelAndJoin()
        restoreJob = null
    }

    override suspend fun signIn(
        credential: GoogleCredential,
        signup: SignupInput?,
    ): DomainResult<Session> {
        stopRestore()
        return mutex.withLock {
            val challenge =
                pending?.takeIf { it.idToken == credential.idToken }
                    ?: return@withLock validationFailure(ValidationCodes.REQUIRED, CHALLENGE_FIELD)
            // 만료 직전 challenge는 보내 봐야 401이다. 서버에 보내지 않고 화면이 새 credential을 받게 한다.
            if (!clock.now().isBefore(challenge.expiresAt.minus(CHALLENGE_MARGIN))) {
                pending = null
                return@withLock validationFailure(ValidationCodes.REQUIRED, CHALLENGE_FIELD)
            }
            val signupDto =
                signup?.let { input ->
                    // SC-009: AI 피드백 동의가 없으면 서버에 보내지 않는다. 서버도 같은 이유로 422를 준다.
                    if (input.consents.none { it.kind == ConsentKind.AI_FEEDBACK && it.agreed }) {
                        return@withLock DomainResult.Failure(DomainError.ConsentRequired(ConsentKind.AI_FEEDBACK))
                    }
                    val nickname = User.normalizeNickname(input.nickname)
                    when (User.nicknameViolation(nickname)) {
                        NicknameViolation.LENGTH -> return@withLock validationFailure(ValidationCodes.OUT_OF_RANGE, "nickname")
                        NicknameViolation.CHARSET -> return@withLock validationFailure(ValidationCodes.INVALID_FORMAT, "nickname")
                        null -> Unit
                    }
                    input.copy(nickname = nickname).toDto()
                }
            val result = apiCall { api.signInGoogle(GoogleSignInDto(challenge.challengeId, credential.idToken, signupDto)) }
            // 서버는 성공하면 challenge를 소모한다. 신규 계정(409 SIGNUP_REQUIRED)이면 롤백돼 그대로 남으므로 가입 확정 때 다시 쓴다.
            // 네트워크 오류·429·5xx도 서버가 challenge를 소모하지 않았다고 보고 남긴다. 재시도에서 계정 선택 창을 다시 띄우지 않는다.
            // 실제로는 소모됐다면 재시도가 401을 받고, 화면이 그때 credential을 새로 받는다.
            if (!result.keepsChallenge()) pending = null
            val pair =
                when (result) {
                    is DomainResult.Failure -> return@withLock DomainResult.Failure(signInError(result.error))
                    is DomainResult.Success -> result.value
                }
            val session =
                when (val decoded = pair.toSession()) {
                    is DomainResult.Failure -> return@withLock decoded
                    is DomainResult.Success -> decoded.value
                }
            // 인증이 필요한 복원 요청보다 먼저 토큰을 둔다.
            tokenStore.save(StoredTokens(pair.accessToken, pair.refreshToken, session.userId, session.accountHint))
            // 이전 계정의 탈퇴 안내를 아직 띄우지 못했으면 새 로그인 뒤에 띄우지 않는다.
            deletionNotice.value = false
            // 다른 기기에서 기록을 초기화했으면(FR-034) 잠가 둔 이 계정 DB·outbox는 초기화 전 기록이다. 열기 전에 지운다.
            val resetAt = pair.dataResetAt
            val staleAfterReset = resetAt != null && resetMarkers.knownResetAt(session.userId) != resetAt
            if (staleAfterReset || resetMarkers.isResetPending(session.userId)) wipeLocal(session.userId, runHooks = false)
            resetMarkers.rememberResetAt(session.userId, resetAt)
            databases.open(session.userId)
            // 복원이 실패해도 로그인은 끝낸다. 마지막 쪽까지 못 받았으면 다음에 앱을 열 때 resumeSession이 이어 받는다.
            runRestore(session.userId, session.accountHint)
            // 같은 계정으로 다시 로그인했으면 보관해 둔 outbox를 이어서 보낸다.
            sync.requestSync(SyncReason.LOGIN)
            DomainResult.Success(session)
        }
    }

    override suspend fun logout(policy: UnsyncedPolicy): DomainResult<Unit> {
        stopRestore()
        return mutex.withLock {
            val opened = databases.current.value
            if (opened != null && policy == UnsyncedPolicy.UPLOAD_FIRST) {
                sync.syncFor(opened.userId)
                if (opened.database.outboxDao().count() > 0) {
                    val error = sync.observeStatus().first().lastError ?: DomainError.Unavailable()
                    return@withLock DomainResult.Failure(error)
                }
            }
            // 서버 session 폐기는 토큰을 지우기 전에 한 번 시도한다. 실패해도 기기에서는 로그아웃한다(openapi logout).
            val tokens = tokenStore.read()
            if (tokens != null) {
                logoutHooks.forEach { hook ->
                    try {
                        hook.beforeLogout(tokens.userId)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        logger.warning("로그아웃 전 기기 값 정리 실패: ${e.javaClass.simpleName}")
                    }
                }
                apiCall { api.logout() }
            }
            opened?.let { scheduler.cancel(it.userId) }
            databases.lock()
            tokenStore.clear()
            restoreState.value = RestoreStatus.Idle
            credentials.clearCredentialState()
            DomainResult.Success(Unit)
        }
    }

    override suspend fun requestDeletion(): DomainResult<DeletionChallenge> =
        when (val result = apiCall { api.createDeletionChallenge() }) {
            is DomainResult.Failure -> result
            is DomainResult.Success -> DomainResult.Success(result.value.toDomain())
        }

    override suspend fun confirmDeletion(token: String): DomainResult<DeletionReceipt> {
        stopRestore()
        return mutex.withLock {
            val receipt =
                when (val result = apiCall { api.deleteAccount(token) }) {
                    is DomainResult.Failure -> return@withLock result
                    is DomainResult.Success -> result.value.toDomain()
                }
            // 서버가 삭제 대기로 바꾸고 session을 폐기했다. 기기에 남은 기록·outbox와 예약 작업도 지운다.
            val userId = databases.currentUserId() ?: tokenStore.read()?.userId
            userId?.let {
                scheduler.cancel(it)
                databases.delete(it)
            }
            runDeletionHooks(userId)
            tokenStore.clear()
            deletionNotice.value = true
            restoreState.value = RestoreStatus.Idle
            credentials.clearCredentialState()
            DomainResult.Success(receipt)
        }
    }

    override suspend fun requestDataReset(): DomainResult<DeletionChallenge> =
        when (val result = apiCall { api.createDataResetChallenge() }) {
            is DomainResult.Failure -> result
            is DomainResult.Success -> DomainResult.Success(result.value.toDomain())
        }

    /**
     * 기록 초기화 확정(US7). 서버가 지운 뒤에만 이 기기 기록을 지우고, 세션은 그대로 둔 채 빈 계정 DB를 다시 열어 초기 복원을 한다.
     * 보내기 전에 진행 중 표시를 남긴다. 응답을 받지 못하면(Offline) 서버가 지웠는지 알 수 없어 표시를 남겨 두고, 다음에 앱을 열 때 기기 DB를 지운다.
     * 서버가 거절했으면 표시를 지우고 아무것도 지우지 않는다.
     */
    override suspend fun confirmDataReset(token: String): DomainResult<DataResetReceipt> {
        stopRestore()
        return mutex.withLock {
            val tokens = tokenStore.read() ?: return@withLock DomainResult.Failure(DomainError.Unauthenticated)
            val userId = tokens.userId
            resetMarkers.beginReset(userId)
            val receipt =
                when (val result = apiCall { api.resetData(token) }) {
                    is DomainResult.Failure -> {
                        if (result.error != DomainError.Offline) resetMarkers.finishReset(userId)
                        return@withLock result
                    }

                    is DomainResult.Success -> {
                        result.value.toDomain()
                    }
                }
            // 기기 DB를 지운 뒤에 새 초기화 시각을 기억한다. 그 전에 도는 동기화는 이전 시각을 헤더로 보내 서버가 거절한다(FR-036).
            reopening.value = true
            try {
                wipeLocal(userId, runHooks = true)
                resetMarkers.rememberResetAt(userId, receipt.resetAt)
                databases.open(userId)
            } finally {
                // DB를 다시 열지 못했으면 세션 유지도 푼다. 닫힌 DB를 읽는 화면을 두지 않고 가입 화면으로 보낸다.
                // 토큰은 남아 있어 다음 앱 시작의 resumeSession이 같은 계정 DB를 다시 연다.
                reopening.value = false
            }
            // 복원이 실패해도 초기화는 끝났다. 다음에 앱을 열 때 resumeSession이 이어 받는다.
            runRestore(userId, tokens.accountHint)
            sync.requestSync(SyncReason.LOGIN)
            DomainResult.Success(receipt)
        }
    }

    /** 이 계정의 기기 기록(DB·outbox·cursor)과 예약 작업을 지우고 진행 중 표시를 지운다. 세션은 건드리지 않는다. */
    private suspend fun wipeLocal(
        userId: Id,
        runHooks: Boolean,
    ) {
        scheduler.cancel(userId)
        databases.delete(userId)
        if (runHooks) runDeletionHooks(userId)
        resetMarkers.finishReset(userId)
        restoreState.value = RestoreStatus.Idle
    }

    private suspend fun runDeletionHooks(userId: Id?) {
        deletionHooks.forEach { hook ->
            try {
                hook.onAccountDeleted(userId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.warning("계정 기록 정리 뒤 기기 저장값 정리 실패: ${e.javaClass.simpleName}")
            }
        }
    }

    private fun DomainResult<*>.keepsChallenge(): Boolean {
        val error = (this as? DomainResult.Failure)?.error ?: return false
        return (error is DomainError.Conflict && error.code == SIGNUP_REQUIRED) ||
            error == DomainError.Offline ||
            error is DomainError.Unavailable
    }

    private fun signInError(error: DomainError): DomainError {
        val consentMissing = error is DomainError.Validation && error.code == CONSENT_REQUIRED
        return if (consentMissing) DomainError.ConsentRequired(ConsentKind.AI_FEEDBACK) else error
    }

    private class PendingChallenge(
        val idToken: String,
        val challengeId: UUID,
        val expiresAt: Instant,
    ) {
        override fun toString(): String = "PendingChallenge(idToken=***, challengeId=$challengeId, expiresAt=$expiresAt)"
    }

    companion object {
        private val logger = Logger.getLogger(AuthRepositoryImpl::class.java.name)

        // openapi signInGoogle: 신규 계정을 signup 없이 보내면 409.
        const val SIGNUP_REQUIRED = "SIGNUP_REQUIRED"

        // 보관한 challenge가 없거나 만료됐을 때 Validation(REQUIRED, field)의 field. 화면은 이 값을 보고 credential을 새로 받는다.
        const val CHALLENGE_FIELD = "challengeId"

        // 요청이 서버에 닿는 동안 만료되지 않게 만료 30초 전부터는 쓰지 않는다. 서버 challenge TTL은 10분이다.
        private val CHALLENGE_MARGIN: Duration = Duration.ofSeconds(30)
        const val CONSENT_REQUIRED = "CONSENT_REQUIRED"
        const val GOOGLE_CANCELLED = "GOOGLE_CANCELLED"
        const val GOOGLE_NO_ACCOUNT = "GOOGLE_NO_ACCOUNT"
    }
}
