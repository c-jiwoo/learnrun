package com.learnrun.core.data.auth

import android.content.Context
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.Credential
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.ClearCredentialException
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenParsingException

/** Google ID token 획득 결과. token 값은 toString에 남기지 않는다. */
sealed interface GoogleIdTokenResult {
    class Obtained(
        val idToken: String,
    ) : GoogleIdTokenResult {
        override fun toString(): String = "Obtained(idToken=***)"
    }

    // 사용자가 계정 선택·추가 화면을 닫았다.
    data object Cancelled : GoogleIdTokenResult

    // 기기에 고를 수 있는 Google 계정이 없다.
    data object NoAccount : GoogleIdTokenResult

    data object Failed : GoogleIdTokenResult
}

/**
 * Google ID token을 받는 플랫폼 adapter(T093). 서버가 준 challenge nonce를 token에 넣는다(research 2절).
 * 검증은 서버가 하므로 여기서는 token을 읽지 않는다. 테스트·fake flavor는 다른 구현으로 바꾼다.
 */
fun interface GoogleCredentialAdapter {
    suspend fun requestIdToken(nonce: String): GoogleIdTokenResult

    /** 로그아웃·삭제 뒤 부른다. Credential Manager에 남은 이전 계정 선택 상태를 지운다. 실패해도 로그아웃은 끝난 것으로 본다. */
    suspend fun clearCredentialState() = Unit
}

/**
 * Credential Manager 구현. 계정 선택 UI가 앱 task 위에 뜨도록 지금 보이는 Activity로 연다.
 * [serverClientId]는 서버가 audience로 검사하는 Google OAuth 웹 클라이언트 ID다.
 */
class CredentialManagerGoogleAdapter(
    private val activity: () -> Context?,
    private val serverClientId: String,
) : GoogleCredentialAdapter {
    override suspend fun requestIdToken(nonce: String): GoogleIdTokenResult {
        val context = activity() ?: return GoogleIdTokenResult.Failed
        if (serverClientId.isBlank()) return GoogleIdTokenResult.Failed
        val request = GetCredentialRequest.Builder().addCredentialOption(signInWithGoogleOption(serverClientId, nonce)).build()
        return try {
            idTokenOf(CredentialManager.create(context).getCredential(context, request).credential)
        } catch (e: GetCredentialException) {
            e.toGoogleIdTokenResult()
        } catch (_: GoogleIdTokenParsingException) {
            GoogleIdTokenResult.Failed
        }
    }

    override suspend fun clearCredentialState() {
        val context = activity() ?: return
        try {
            CredentialManager.create(context).clearCredentialState(ClearCredentialStateRequest())
        } catch (_: ClearCredentialException) {
            // 지우지 못해도 다음 로그인에서 계정 선택이 한 번 자동으로 될 뿐이다.
        }
    }
}

/**
 * 'Google로 계속하기' 버튼이 여는 요청. 버튼으로 시작한 로그인은 Google 안내대로 [GetSignInWithGoogleOption]을 쓴다.
 * 기기에 Google 계정이 없으면 Google 화면에서 바로 계정을 추가할 수 있다. `GetGoogleIdOption`은 계정이 없을 때
 * 기기에 따라 NoCredential 대신 취소로 끝나서 사용자 취소와 구분할 수 없었다.
 * nonce는 서버 challenge 검사에, [serverClientId]는 서버 audience 검사에 그대로 쓰인다.
 */
internal fun signInWithGoogleOption(
    serverClientId: String,
    nonce: String,
): GetSignInWithGoogleOption = GetSignInWithGoogleOption.Builder(serverClientId).setNonce(nonce).build()

internal fun idTokenOf(credential: Credential): GoogleIdTokenResult =
    if (credential is CustomCredential && credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
        GoogleIdTokenResult.Obtained(GoogleIdTokenCredential.createFrom(credential.data).idToken)
    } else {
        GoogleIdTokenResult.Failed
    }

/** 계정 선택·추가 화면을 사용자가 닫은 것만 [GoogleIdTokenResult.Cancelled]로 보고 조용히 끝낸다. */
internal fun GetCredentialException.toGoogleIdTokenResult(): GoogleIdTokenResult =
    when (this) {
        is GetCredentialCancellationException -> GoogleIdTokenResult.Cancelled
        is NoCredentialException -> GoogleIdTokenResult.NoAccount
        else -> GoogleIdTokenResult.Failed
    }
