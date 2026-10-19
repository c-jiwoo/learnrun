package com.learnrun.auth

import com.learnrun.consent.ConsentDocumentService
import com.learnrun.consent.ConsentKind
import com.learnrun.shared.error.ApiException
import com.learnrun.shared.error.BusinessRuleException
import com.learnrun.shared.error.ConflictException
import com.learnrun.shared.error.ValidationException
import org.springframework.http.HttpStatus
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.text.Normalizer
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.UUID

/** openapi GoogleSignIn. */
data class GoogleSignInRequest(
    val challengeId: UUID,
    val idToken: String,
    val signup: SignupRequest? = null,
) {
    override fun toString(): String = "GoogleSignInRequest(challengeId=$challengeId, idToken=***, signup=$signup)"
}

/** openapi Signup. birthDate는 나이 확인에만 쓰고 저장·로그하지 않는다(FR-005). */
data class SignupRequest(
    val nickname: String,
    val birthDate: LocalDate,
    val consents: List<SignupConsentRequest>,
) {
    override fun toString(): String = "SignupRequest(nickname=$nickname, birthDate=***, consents=$consents)"
}

data class SignupConsentRequest(
    val kind: ConsentKind,
    val textVersion: String,
    val agreed: Boolean,
)

/** 닉네임 규칙(data-model 1절, FR-002): 공백 정리·NFC 정규화 뒤 Unicode 문자 2~12자. */
object Nicknames {
    private val whitespace = Regex("\\s+")
    val LENGTH = 2..12

    fun normalize(raw: String): String {
        val normalized = Normalizer.normalize(raw.trim().replace(whitespace, " "), Normalizer.Form.NFC)
        if (normalized.codePointCount(0, normalized.length) !in LENGTH) {
            throw ValidationException("닉네임은 2~12자로 입력해 주세요.", mapOf("field" to "nickname"))
        }
        return normalized
    }
}

/**
 * Google 로그인과 신규 가입(openapi signInGoogle, research 4절).
 * challenge 소비·계정·프로필·동의·session 발급을 한 트랜잭션으로 처리해 실패하면 아무것도 남기지 않는다.
 */
@Service
class SignupService(
    private val jdbc: JdbcTemplate,
    private val google: GoogleIdTokenVerifier,
    private val challenges: AuthChallengeService,
    private val agePolicy: AgePolicy,
    private val consentDocuments: ConsentDocumentService,
    private val sessions: SessionService,
) {
    @Transactional
    fun signIn(request: GoogleSignInRequest): TokenPair {
        val identity = google.verify(request.idToken)
        challenges.consume(request.challengeId, identity.nonce)
        findAccount(identity.subject)?.let { return logIn(it) }
        val signup = request.signup ?: throw ConflictException(AuthErrorCodes.SIGNUP_REQUIRED, "가입 정보를 입력해 주세요.")
        val created = createAccount(identity.subject, signup)
        // 같은 subject 가입이 겹쳐 다른 요청이 먼저 만들었으면 그 계정으로 로그인한다. 커밋된 행을 다시 읽는다.
        return if (created != null) {
            sessions.issue(created)
        } else {
            logIn(checkNotNull(findAccount(identity.subject)) { "가입 충돌 뒤 계정을 찾지 못했다" })
        }
    }

    private fun findAccount(subject: String): Pair<UUID, String>? =
        jdbc
            .query(
                "SELECT id, status FROM users WHERE provider = 'GOOGLE' AND provider_subject = ?",
                { rs, _ -> rs.getObject("id", UUID::class.java) to rs.getString("status") },
                subject,
            ).firstOrNull()

    private fun logIn(account: Pair<UUID, String>): TokenPair {
        val (userId, status) = account
        // 삭제 대기 중에는 로그인도 재가입도 받지 않는다(data-model 1절).
        if (status != "ACTIVE") throw AccountDeletionPendingException()
        return sessions.issue(userId)
    }

    /**
     * 새 계정 id. 같은 subject 행이 이미 있으면(동시 가입) null이고 아무것도 만들지 않는다.
     * 유니크 위반 예외를 잡으면 PostgreSQL 트랜잭션이 깨지므로 `ON CONFLICT DO NOTHING`으로 받는다.
     */
    private fun createAccount(
        subject: String,
        signup: SignupRequest,
    ): UUID? {
        val nickname = Nicknames.normalize(signup.nickname)
        val age = agePolicy.verify(signup.birthDate)
        val agreed = checkConsents(signup.consents)
        val now = age.verifiedAt.atOffset(ZoneOffset.UTC)
        val userId = UUID.randomUUID()
        val inserted =
            jdbc.update(
                """
                INSERT INTO users (id, provider, provider_subject, nickname, created_at, status, age_verified_at, age_verified_on, account_hint)
                VALUES (?, 'GOOGLE', ?, ?, ?, 'ACTIVE', ?, ?, ?)
                ON CONFLICT ON CONSTRAINT users_provider_subject_key DO NOTHING
                """.trimIndent(),
                userId,
                subject,
                nickname,
                now,
                now,
                age.verifiedOn,
                newAccountHint(),
            )
        if (inserted == 0) return null
        jdbc.update("INSERT INTO user_profiles (user_id, updated_at) VALUES (?, ?)", userId, now)
        agreed.forEach { consent ->
            jdbc.update(
                """
                INSERT INTO consent_records (id, user_id, kind, text_version, agreed_at, server_received_at)
                VALUES (?, ?, ?, ?, ?, ?)
                """.trimIndent(),
                UUID.randomUUID(),
                userId,
                consent.kind.name,
                consent.textVersion,
                now,
                now,
            )
        }
        return userId
    }

    /** 종류별로 한 항목씩, 현재 문구 버전이어야 한다. AI_FEEDBACK 거절은 가입을 막는다(FR-013). */
    private fun checkConsents(consents: List<SignupConsentRequest>): List<SignupConsentRequest> {
        if (consents.map { it.kind }.sorted() != ConsentKind.entries.sorted()) {
            throw ValidationException("동의 항목을 종류별로 하나씩 보내 주세요.", mapOf("field" to "consents"))
        }
        val current = consentDocuments.current().associateBy { it.kind }
        consents.forEach { consent ->
            if (consent.agreed && current[consent.kind]?.textVersion != consent.textVersion) {
                throw ConflictException(AuthErrorCodes.CONSENT_VERSION_CHANGED, "동의 문구가 바뀌었어요. 새 문구를 확인해 주세요.")
            }
        }
        val required =
            current.values
                .filter { it.requiredForSignup }
                .map { it.kind }
                .toSet()
        if (consents.any { it.kind in required && !it.agreed }) {
            throw BusinessRuleException(AuthErrorCodes.CONSENT_REQUIRED, "AI 피드백 동의가 있어야 가입할 수 있어요.")
        }
        return consents.filter { it.agreed }
    }

    /**
     * 계정마다 무작위 값을 만들고 SHA-256 앞 16자(hex)만 저장한다. 원천 값은 저장하지 않는다(T132, V4 migration).
     * 로그인 응답은 이 열 값을 그대로 돌려줘 같은 계정은 늘 같은 값이다.
     */
    private fun newAccountHint(): String = Secrets.sha256Hex(Secrets.randomToken()).take(ACCOUNT_HINT_LENGTH)

    companion object {
        private const val ACCOUNT_HINT_LENGTH = 16
    }
}

class AccountDeletionPendingException :
    ApiException(HttpStatus.FORBIDDEN, AuthErrorCodes.ACCOUNT_DELETION_PENDING, "삭제를 요청한 계정이에요. 로그인할 수 없어요.")
