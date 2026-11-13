package com.learnrun.core.domain.port

import com.learnrun.core.domain.common.DomainResult

/** 닉네임 중복 확인 결과(019 FR-003, 001 계약 1.8.0 `GET /nicknames/availability`). */
enum class NicknameAvailability {
    AVAILABLE,

    /** 다른 계정이 쓰고 있다(영문 대소문자 무시). */
    TAKEN,

    /** 서버 규칙(한글·영문·숫자 2~12자)에 맞지 않는다. */
    INVALID,
}

/**
 * 닉네임 중복 확인. 가입 전에도 부르므로 로그인 없이 동작한다. 저장 때는 서버가 다시 확인해 409 `NICKNAME_TAKEN`을 준다.
 * 네트워크 오류는 [DomainResult.Failure]로 돌려주고, 화면은 확인 결과 없이 입력을 계속 받는다.
 */
fun interface NicknameChecker {
    suspend fun check(nickname: String): DomainResult<NicknameAvailability>
}
