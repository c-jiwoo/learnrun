package com.learnrun.auth

import com.learnrun.shared.error.BusinessRuleException
import com.learnrun.shared.error.ValidationException
import org.springframework.stereotype.Component
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.Period
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** 나이 확인 증거. 생년월일 원문은 담지 않는다(FR-005). */
data class AgeVerification(
    val verifiedAt: Instant,
    val verifiedOn: LocalDate,
)

/** 만 14세 미만 가입 차단(FR-005). 만 나이는 서버 날짜(Asia/Seoul) 기준이다(research 4절). */
@Component
class AgePolicy(
    private val clock: Clock,
) {
    fun verify(birthDate: LocalDate): AgeVerification {
        val now = clock.instant().truncatedTo(ChronoUnit.MILLIS)
        val today = now.atZone(ZONE).toLocalDate()
        if (birthDate.isAfter(today)) throw ValidationException("생년월일을 다시 확인해 주세요.", mapOf("field" to "birthDate"))
        if (Period.between(birthDate, today).years < MINIMUM_AGE) {
            throw BusinessRuleException(AuthErrorCodes.AGE_RESTRICTED, "만 14세 이상만 가입할 수 있어요.")
        }
        return AgeVerification(now, today)
    }

    companion object {
        const val MINIMUM_AGE = 14
        val ZONE: ZoneId = ZoneId.of("Asia/Seoul")
    }
}
