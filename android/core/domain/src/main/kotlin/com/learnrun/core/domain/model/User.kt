package com.learnrun.core.domain.model

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.common.validated
import com.learnrun.core.domain.input.InputFilters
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
    // 001 1.8.0(019 FR-019). 본인 프로필 사진 주소(서버 origin 기준 경로). 사진이 없으면 null.
    val avatarUrl: String? = null,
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
        val NICKNAME_LENGTH = 2..InputFilters.NICKNAME_MAX_LENGTH

        /** 019 FR-002: 한글(완성형)·영문·숫자 2~12자. 서버 `Nicknames`, 계약 1.8.0 pattern과 같다. */
        val NICKNAME_PATTERN = Regex("^[가-힣A-Za-z0-9]{2,12}$")
        private val ACCOUNT_HINT = Regex("^[0-9a-f]{16}$")
        private val WHITESPACE = Regex("\\s+")

        /** FR-002: 앞뒤 공백을 지우고 연속 공백을 하나로 줄인 뒤 NFC로 정규화한다. */
        fun normalizeNickname(raw: String): String = Normalizer.normalize(raw.trim().replace(WHITESPACE, " "), Normalizer.Form.NFC)

        /**
         * 저장 전 닉네임 검사. [raw]를 [normalizeNickname]으로 맞춘 뒤 길이를 먼저 보고, 그다음 글자를 본다.
         * 입력 중에는 한글 조합 때문에 호환 자모(ㄱ, ㅏ)를 통과시키므로(InputFilters.nickname) 홑자모는 여기서 막는다.
         * 겹침(TAKEN)은 서버만 알 수 있어 여기서 보지 않는다. 받던 계정 정보([validate])에는 이 규칙을 걸지 않는다.
         */
        fun nicknameViolation(raw: String): NicknameViolation? {
            val nickname = normalizeNickname(raw)
            return when {
                nickname.codePointCount(0, nickname.length) !in NICKNAME_LENGTH -> NicknameViolation.LENGTH
                !NICKNAME_PATTERN.matches(nickname) -> NicknameViolation.CHARSET
                else -> null
            }
        }
    }
}

/** 닉네임 저장 전 검사 결과(019 FR-002). */
enum class NicknameViolation {
    /** 2~12자가 아니다. */
    LENGTH,

    /** 한글(완성형)·영문·숫자 밖의 글자(공백, 특수문자, 홑자모 등)가 있다. */
    CHARSET,
}
