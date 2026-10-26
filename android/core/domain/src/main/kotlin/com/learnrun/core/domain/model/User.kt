package com.learnrun.core.domain.model

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.common.validated
import java.text.Normalizer
import java.time.Instant

enum class AuthProvider {
    GOOGLE,
}

enum class UserStatus {
    ACTIVE,
    DELETION_PENDING,
}

/**
 * 현재 로그인 계정 캐시(data-model 1절).
 * providerSubject와 나이 확인 증거(ageVerifiedAt·ageVerifiedOn)는 서버만 보관하므로 앱 모델에 두지 않는다.
 */
data class User(
    val id: Id,
    val provider: AuthProvider,
    val nickname: String,
    val createdAt: Instant,
    val deletionRequestedAt: Instant?,
    val status: UserStatus,
    val purgeAt: Instant?,
    // 1.1.0. 지금은 읽는 곳이 없고 하위 호환을 위해 둔다(001 data-model 1절). 1.0.0 로그인 응답에는 없다.
    val accountHint: String?,
) {
    fun validate(): DomainResult<User> =
        validated {
            check(nickname == normalizeNickname(nickname), "nickname", ValidationCodes.INVALID_FORMAT)
            check(nickname.codePointCount(0, nickname.length) in NICKNAME_LENGTH, "nickname", ValidationCodes.OUT_OF_RANGE)
            if (accountHint != null) check(ACCOUNT_HINT.matches(accountHint), "accountHint", ValidationCodes.INVALID_FORMAT)
            if (status == UserStatus.DELETION_PENDING) {
                required(deletionRequestedAt, "deletionRequestedAt")
                required(purgeAt, "purgeAt")
            }
        }

    companion object {
        val NICKNAME_LENGTH = 2..12
        private val ACCOUNT_HINT = Regex("^[0-9a-f]{16}$")
        private val WHITESPACE = Regex("\\s+")

        /** FR-002: 앞뒤 공백을 지우고 연속 공백을 하나로 줄인 뒤 NFC로 정규화한다. */
        fun normalizeNickname(raw: String): String = Normalizer.normalize(raw.trim().replace(WHITESPACE, " "), Normalizer.Form.NFC)
    }
}
