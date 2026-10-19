package com.learnrun.feature.foundation.signup

import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.consent.ConsentKind
import com.learnrun.core.domain.port.GoogleCredential

// 가입 화면이 port 밖에서 받는 두 가지. app이 core:data 구현(Credential Manager·GET /consent-documents)으로 채운다.

/** Google 계정 선택. 로그인할 때와 가입을 확정할 때 매번 새로 받는다(challenge nonce가 한 번만 쓰인다). */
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
