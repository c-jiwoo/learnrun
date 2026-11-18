package com.learnrun.core.domain.port

import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.consent.ConsentKind
import kotlinx.coroutines.flow.Flow
import java.time.Instant
import java.time.LocalDate

/** 001 계정 port. Google 토큰 획득은 플랫폼 adapter, 검증은 서버가 한다. 토큰 값은 도메인 밖으로 꺼내지 않는다. */
interface AuthRepository {
    fun observeSession(): Flow<Session?>

    /** 신규 계정이면 [signup]이 필요하다. 없으면 Conflict(SIGNUP_REQUIRED)다. */
    suspend fun signIn(
        credential: GoogleCredential,
        signup: SignupInput?,
    ): DomainResult<Session>

    suspend fun logout(policy: UnsyncedPolicy): DomainResult<Unit>

    /** 삭제 첫 확인. UI 두 번째 확인 뒤 [confirmDeletion]을 부른다. */
    suspend fun requestDeletion(): DomainResult<DeletionChallenge>

    suspend fun confirmDeletion(token: String): DomainResult<DeletionReceipt>

    /** 기록 초기화 첫 확인(US7). 계정 삭제와 같은 일회성 확인 token을 받는다. UI 두 번째 확인 뒤 [confirmDataReset]을 부른다. */
    suspend fun requestDataReset(): DomainResult<DeletionChallenge> = DomainResult.Failure(DomainError.Unavailable())

    /**
     * 기록 초기화 확정(US7, FR-031~FR-033). 서버가 지운 뒤에만 이 기기의 계정 기록·outbox·예약 작업을 지우고 같은 세션으로 빈 계정 DB를 다시 연다.
     * 오프라인이나 서버 실패면 아무것도 지우지 않는다.
     */
    suspend fun confirmDataReset(token: String): DomainResult<DataResetReceipt> = DomainResult.Failure(DomainError.Unavailable())
}

data class Session(
    val userId: Id,
    // 1.1.0 TokenPair.accountHint. 1.0.0 응답에는 없다.
    val accountHint: String?,
)

class GoogleCredential(
    val idToken: String,
) {
    override fun toString(): String = "GoogleCredential(idToken=***)"
}

data class SignupConsent(
    val kind: ConsentKind,
    val textVersion: String,
    val agreed: Boolean,
)

/** 가입 입력. birthDate는 서버 나이 확인에만 쓰고 저장하지 않는다(FR-005). */
data class SignupInput(
    val nickname: String,
    val birthDate: LocalDate,
    val consents: List<SignupConsent>,
) {
    override fun toString(): String = "SignupInput(nickname=$nickname, birthDate=***, consents=$consents)"
}

/** 로그아웃 전 미반영 기록 처리. */
enum class UnsyncedPolicy {
    UPLOAD_FIRST,
    KEEP_LOCAL,
}

class DeletionChallenge(
    val confirmationToken: String,
    val expiresAt: Instant,
) {
    override fun toString(): String = "DeletionChallenge(confirmationToken=***, expiresAt=$expiresAt)"
}

data class DeletionReceipt(
    val deletionRequestedAt: Instant,
    val purgeAt: Instant,
)

data class DataResetReceipt(
    val resetAt: Instant,
)
