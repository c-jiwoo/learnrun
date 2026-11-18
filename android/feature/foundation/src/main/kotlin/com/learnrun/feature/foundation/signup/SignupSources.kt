package com.learnrun.feature.foundation.signup

import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.consent.ConsentKind
import com.learnrun.core.domain.port.GoogleCredential

// 가입 화면이 port 밖에서 받는 두 가지. app이 core:data 구현(Credential Manager·GET /consent-documents)으로 채운다.

/**
 * Google 계정 선택. 로그인할 때 받는다. 신규 계정(409 SIGNUP_REQUIRED)은 서버가 challenge를 소모하지 않아 가입 확정 때 같은 credential을
 * 다시 쓴다(019 FR-014). challenge가 만료됐거나(10분) 서버가 거절했을 때만 다시 받는다.
 */
fun interface GoogleCredentialRequester {
    suspend fun request(): CredentialRequestResult
}

sealed interface CredentialRequestResult {
    class Obtained(
        val credential: GoogleCredential,
    ) : CredentialRequestResult

    // 사용자가 계정 선택을 닫았다. 아무 안내 없이 그 단계에 머문다.
    data object Cancelled : CredentialRequestResult

    data object NoGoogleAccount : CredentialRequestResult

    data class Failed(
        val error: DomainError,
    ) : CredentialRequestResult
}

/** 가입 동의 단계가 보여 줄 현재 문구(openapi ConsentDocument). */
data class ConsentDocument(
    val kind: ConsentKind,
    val textVersion: String,
    val text: String,
    val requiredForSignup: Boolean,
)

fun interface ConsentDocumentSource {
    suspend fun load(): DomainResult<List<ConsentDocument>>
}
