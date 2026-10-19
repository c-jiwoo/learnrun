package com.learnrun.core.data.auth

import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.network.FoundationApi
import com.learnrun.core.data.network.apiCall
import com.learnrun.core.data.network.dto.ConsentDocumentDto
import com.learnrun.core.data.network.dto.GoogleSignInDto
import com.learnrun.core.data.network.dto.toDomain
import com.learnrun.core.data.network.dto.toDto
import com.learnrun.core.data.network.dto.toSession
import com.learnrun.core.data.sync.InitialRestore
import com.learnrun.core.data.sync.SyncCoordinatorImpl
import com.learnrun.core.data.sync.SyncScheduler
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.common.validationFailure
import com.learnrun.core.domain.model.User
import com.learnrun.core.domain.model.consent.ConsentKind
import com.learnrun.core.domain.port.AuthRepository
import com.learnrun.core.domain.port.DeletionChallenge
import com.learnrun.core.domain.port.DeletionReceipt
import com.learnrun.core.domain.port.GoogleCredential
import com.learnrun.core.domain.port.Session
import com.learnrun.core.domain.port.SignupInput
import com.learnrun.core.domain.port.SyncReason
import com.learnrun.core.domain.port.UnsyncedPolicy
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant
import java.util.UUID

/**
 * 계정 저장소(T094, data-model 16절).
 * - 로그인: challenge nonce로 받은 Google token을 서버에 보내고, 받은 토큰·accountHint를 [TokenStore]에 둔 뒤 그 계정 DB를 열고 초기 복원을 한다.
 * - 로그아웃: UPLOAD_FIRST는 outbox를 다 올린 뒤에만 로그아웃하고, KEEP_LOCAL은 DB 파일을 남긴 채 잠근다.
 *   잠근 DB·outbox는 같은 계정으로 다시 로그인해야 열린다.
 * - 삭제 확정: 서버가 받아 준 뒤 그 계정 작업을 취소하고 DB 파일(기록·outbox)을 지운다.
 */
class AuthRepositoryImpl(
    private val api: FoundationApi,
    private val tokenStore: TokenStore,
    private val databases: UserDatabaseProvider,
    private val sync: SyncCoordinatorImpl,
    private val scheduler: SyncScheduler,
    private val restore: InitialRestore,
    private val credentials: GoogleCredentialAdapter,
) : AuthRepository {
    private val mutex = Mutex()

    // 마지막으로 받은 Google token과 그 nonce를 발급한 challenge. 서버가 한 번 쓰면 버린다고 보고 로그인 시도마다 새로 받는다.
    @Volatile
    private var pending: PendingChallenge? = null

    override fun observeSession(): Flow<Session?> =
        tokenStore.tokens
            .map { tokens -> tokens?.let { Session(it.userId, it.accountHint) } }
            .distinctUntilChanged()

    /**
     * challenge를 받고 그 nonce로 Google ID token을 받는다. 화면은 로그인과 가입 확정 때마다 새로 부른다.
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
     * 앱을 다시 열 때 저장된 세션의 계정 DB를 연다. 복원을 시작한 적이 없으면 초기 복원을 한다.
     * 복원 실패는 세션을 끊지 않는다. 다음에 다시 열 때 이어 받는다.
     */
    suspend fun resumeSession(): Session? =
        mutex.withLock {
            val tokens = tokenStore.read()
            if (tokens == null) {
                databases.lock()
                return@withLock null
            }
            databases.open(tokens.userId)
            if (restore.needsRestore(tokens.userId)) restore.restore(tokens.userId, tokens.accountHint)
            sync.requestSync(SyncReason.APP_FOREGROUND)
            Session(tokens.userId, tokens.accountHint)
        }

    override suspend fun signIn(
        credential: GoogleCredential,
        signup: SignupInput?,
    ): DomainResult<Session> =
        mutex.withLock {
            val challenge =
                pending?.takeIf { it.idToken == credential.idToken }
                    ?: return@withLock validationFailure(ValidationCodes.REQUIRED, "challengeId")
            val signupDto =
                signup?.let { input ->
                    // SC-009: AI 피드백 동의가 없으면 서버에 보내지 않는다. 서버도 같은 이유로 422를 준다.
                    if (input.consents.none { it.kind == ConsentKind.AI_FEEDBACK && it.agreed }) {
                        return@withLock DomainResult.Failure(DomainError.ConsentRequired(ConsentKind.AI_FEEDBACK))
                    }
                    val nickname = User.normalizeNickname(input.nickname)
                    if (nickname.codePointCount(0, nickname.length) !in User.NICKNAME_LENGTH) {
                        return@withLock validationFailure(ValidationCodes.OUT_OF_RANGE, "nickname")
                    }
                    input.copy(nickname = nickname).toDto()
                }
            val result = apiCall { api.signInGoogle(GoogleSignInDto(challenge.challengeId, credential.idToken, signupDto)) }
            // 서버에 닿은 challenge는 다시 쓰지 않는다. 가입 확정 때는 화면이 새 credential을 받는다.
            pending = null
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
            databases.open(session.userId)
            // 복원이 실패해도 로그인은 끝낸다. run cursor가 없으면 다음에 앱을 열 때 resumeSession이 다시 받는다.
            restore.restore(session.userId, session.accountHint)
            // 같은 계정으로 다시 로그인했으면 보관해 둔 outbox를 이어서 보낸다.
            sync.requestSync(SyncReason.LOGIN)
            DomainResult.Success(session)
        }

    override suspend fun logout(policy: UnsyncedPolicy): DomainResult<Unit> =
        mutex.withLock {
            val opened = databases.current.value
            if (opened != null && policy == UnsyncedPolicy.UPLOAD_FIRST) {
                sync.syncFor(opened.userId)
                val left = opened.database.outboxDao().listAll()
                if (left.isNotEmpty()) {
                    val error = sync.observeStatus().first().lastError ?: DomainError.Unavailable()
                    return@withLock DomainResult.Failure(error)
                }
            }
            // 서버 session 폐기는 토큰을 지우기 전에 한 번 시도한다. 실패해도 기기에서는 로그아웃한다(openapi logout).
            if (tokenStore.read() != null) apiCall { api.logout() }
            opened?.let { scheduler.cancel(it.userId) }
            databases.lock()
            tokenStore.clear()
            DomainResult.Success(Unit)
        }

    override suspend fun requestDeletion(): DomainResult<DeletionChallenge> =
        when (val result = apiCall { api.createDeletionChallenge() }) {
            is DomainResult.Failure -> result
            is DomainResult.Success -> DomainResult.Success(result.value.toDomain())
        }

    override suspend fun confirmDeletion(token: String): DomainResult<DeletionReceipt> =
        mutex.withLock {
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
            tokenStore.clear()
            DomainResult.Success(receipt)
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
        // openapi signInGoogle: 신규 계정을 signup 없이 보내면 409.
        const val SIGNUP_REQUIRED = "SIGNUP_REQUIRED"
        const val CONSENT_REQUIRED = "CONSENT_REQUIRED"
        const val GOOGLE_CANCELLED = "GOOGLE_CANCELLED"
        const val GOOGLE_NO_ACCOUNT = "GOOGLE_NO_ACCOUNT"
    }
}
