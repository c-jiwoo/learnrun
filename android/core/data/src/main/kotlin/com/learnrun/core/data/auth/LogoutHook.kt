package com.learnrun.core.data.auth

import com.learnrun.core.domain.model.Id

/**
 * 로그아웃하기로 정한 뒤(미반영 기록 처리를 마친 뒤), 서버 session과 기기 토큰을 지우기 전에 불린다.
 * 다른 spec이 아직 인증된 요청으로 서버의 기기별 값을 정리할 때 끼워 넣는다(014 push 기기 삭제 T078).
 * [userId]는 로그아웃하는 계정이다. 훅이 실패해도 로그아웃은 계속한다.
 */
fun interface LogoutHook {
    suspend fun beforeLogout(userId: Id)
}
