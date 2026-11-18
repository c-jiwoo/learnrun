package com.learnrun.core.data.auth

/**
 * 화면 없이 깨어난 백그라운드 처리(부팅·시각·시간대 변경·앱 업데이트 뒤 재예약, 알람 수신)가 마지막 로그인 계정 DB를 연다.
 * 계정 DB는 앱 화면의 [AuthRepositoryImpl.resumeSession]이 열기 때문에 receiver만 뜬 프로세스에서는 닫혀 있다(S15P31E104-431).
 */
fun interface StoredAccountOpener {
    /**
     * 저장된 토큰의 계정 DB를 열고, 열려 있으면 true다. 로그아웃·계정 삭제로 토큰이 없으면 아무것도 열지 않고 false다.
     * 초기 복원·동기화는 시작하지 않는다. 화면이 나중에 [AuthRepositoryImpl.resumeSession]을 부르면 같은 DB를 그대로 쓰고 복원을 이어 받는다.
     */
    suspend fun openStoredAccount(): Boolean
}
