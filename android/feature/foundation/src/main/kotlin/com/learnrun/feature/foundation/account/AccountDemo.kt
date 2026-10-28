package com.learnrun.feature.foundation.account

import java.time.LocalDate

// @Preview와 debug 화면 갤러리 전용 값. 실제 화면은 AccountViewModel이 받은 계정 값만 보여 준다.
object AccountDemo {
    val account =
        AccountSnapshot(
            nickname = "지현",
            stage = 5,
            weight = ProfileWeight(kg = 62.5, recordedOn = LocalDate.of(2026, 10, 18), fromHealthConnect = false),
        )

    /** 동의 관리 화면 갤러리의 동의한 날. */
    val consentAgreedOn: LocalDate = LocalDate.of(2026, 9, 1)
}
