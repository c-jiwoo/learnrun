package com.learnrun.feature.foundation.signup

import java.time.LocalDate

// 테스트용 값. 001 spec 연령 확인 단계를 화면에 다시 붙이면 지운다.
internal object FirstRunDemo {
    /** 생년월일 단계를 건너뛸 때 가입 요청에 담는 날짜. 만 14세 이상이다. */
    val BIRTH_DATE: LocalDate = LocalDate.of(1995, 3, 1)
}
