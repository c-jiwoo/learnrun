package com.learnrun.core.data.auth

/**
 * fake flavor용 Google 로그인. 실제 Google 계정 선택 없이 nonce를 붙인 가짜 token을 준다.
 * FakeFoundationApi는 token 서명을 검사하지 않으므로 fakeDebug로 가입·로그인·로그아웃·삭제를 돌릴 수 있다.
 */
class FakeGoogleCredentialAdapter(
    private val idToken: String = "fake-google-id-token",
) : GoogleCredentialAdapter {
    override suspend fun requestIdToken(nonce: String): GoogleIdTokenResult = GoogleIdTokenResult.Obtained("$idToken.$nonce")
}
