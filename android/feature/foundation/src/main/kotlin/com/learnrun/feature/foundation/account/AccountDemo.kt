package com.learnrun.feature.foundation.account

import java.time.LocalDate

/** 프로필 화면에 보이는 값 중 아직 저장소가 없는 것. null이면 [AccountDemo] 값을 쓴다. */
data class ProfileExtras(
    val zoneName: String,
    val stage: Int,
    val weightKg: Double?,
    val weightRecordedOn: LocalDate?,
    val accountEmail: String,
    val accountProvider: String,
)

// 테스트용 값. 011·013 spec(체중)과 001 계정 정보(로그인 계정 표시)가 실제 데이터를 만들면 지운다.
object AccountDemo {
    val profile =
        ProfileExtras(
            zoneName = "강변",
            stage = 5,
            weightKg = 62.5,
            weightRecordedOn = LocalDate.of(2026, 10, 18),
            accountEmail = "ji****@gmail.com",
            accountProvider = "Google",
        )

    /** 동의 관리 화면의 동의한 날. 동의 기록 시각을 화면 상태로 넘기기 전까지 쓴다. */
    val consentAgreedOn: LocalDate = LocalDate.of(2026, 9, 1)
}
