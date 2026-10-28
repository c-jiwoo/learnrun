package com.learnrun.core.data.auth

import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialUnknownException
import androidx.credentials.exceptions.NoCredentialException
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// 계정 없는 기기에서 'Google로 계속하기'가 조용히 끝나던 문제. 버튼 요청은 계정 추가까지 열 수 있는 옵션을 쓴다.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GoogleCredentialAdapterTest {
    @Test
    fun `버튼 요청은 서버 challenge nonce와 웹 클라이언트 ID를 그대로 싣는다`() {
        val option = signInWithGoogleOption(serverClientId = "web-client-id", nonce = "challenge-nonce")

        assertEquals("web-client-id", option.serverClientId)
        assertEquals("challenge-nonce", option.nonce)
    }

    @Test
    fun `사용자가 닫은 것만 취소로 본다`() {
        assertEquals(GoogleIdTokenResult.Cancelled, GetCredentialCancellationException().toGoogleIdTokenResult())
    }

    @Test
    fun `고를 계정이 없으면 계정 없음으로 알린다`() {
        assertEquals(GoogleIdTokenResult.NoAccount, NoCredentialException().toGoogleIdTokenResult())
    }

    @Test
    fun `그 밖의 실패는 실패로 본다`() {
        assertEquals(GoogleIdTokenResult.Failed, GetCredentialUnknownException().toGoogleIdTokenResult())
    }
}
