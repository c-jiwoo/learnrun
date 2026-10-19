package com.learnrun.core.data.auth

import android.content.Context
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.ClearCredentialException
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenParsingException

/** Google ID token 획득 결과. token 값은 toString에 남기지 않는다. */
sealed interface GoogleIdTokenResult {
    class Obtained(
        val idToken: String,
    ) : GoogleIdTokenResult {
        override fun toString(): String = "Obtained(idToken=***)"
    }

    // 사용자가 계정 선택을 닫았다.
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

    /** 로그아웃·삭제 뒤 부른다. 자동 선택으로 이전 계정이 바로 골라지지 않게 한다. 실패해도 로그아웃은 끝난 것으로 본다. */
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
        val option =
            GetGoogleIdOption
                .Builder()
                // 처음 가입하는 사용자도 고를 수 있게 이전에 승인한 계정으로 좁히지 않는다.
                .setFilterByAuthorizedAccounts(false)
                .setServerClientId(serverClientId)
                .setNonce(nonce)
                .setAutoSelectEnabled(true)
                .build()
        val request = GetCredentialRequest.Builder().addCredentialOption(option).build()
        return try {
            val credential = CredentialManager.create(context).getCredential(context, request).credential
            if (credential is CustomCredential && credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                GoogleIdTokenResult.Obtained(GoogleIdTokenCredential.createFrom(credential.data).idToken)
            } else {
                GoogleIdTokenResult.Failed
            }
        } catch (_: GetCredentialCancellationException) {
            GoogleIdTokenResult.Cancelled
        } catch (_: NoCredentialException) {
            GoogleIdTokenResult.NoAccount
        } catch (_: GetCredentialException) {
            GoogleIdTokenResult.Failed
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
