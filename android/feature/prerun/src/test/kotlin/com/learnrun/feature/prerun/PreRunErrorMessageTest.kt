package com.learnrun.feature.prerun

import com.learnrun.core.domain.common.DomainError
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** S15P31E104-342: 매핑하지 않은 오류는 debug 빌드에서만 기본 문구 뒤에 오류 코드를 붙인다. */
class PreRunErrorMessageTest {
    private val fallback = "준비 정보를 확인하지 못했어요. 잠시 후 다시 시도해 주세요"

    @Test
    fun `release 빌드는 기본 문구만 보인다`() {
        assertEquals(fallback, preRunErrorMessage(DomainError.Validation("REQUIRED", "experience"), showCode = false))
    }

    @Test
    fun `debug 빌드는 기본 문구 뒤에 오류 종류와 코드를 붙인다`() {
        assertEquals(
            "$fallback (VALIDATION REQUIRED · experience)",
            preRunErrorMessage(DomainError.Validation("REQUIRED", "experience"), true),
        )
        assertEquals("$fallback (CONFLICT REVISION_CONFLICT)", preRunErrorMessage(DomainError.Conflict("REVISION_CONFLICT"), true))
        assertEquals("$fallback (UNAVAILABLE)", preRunErrorMessage(DomainError.Unavailable(), true))
        assertEquals("$fallback (UNAUTHENTICATED)", preRunErrorMessage(DomainError.Unauthenticated, true))
    }

    @Test
    fun `매핑한 오류는 debug 빌드에서도 문구를 바꾸지 않는다`() {
        assertEquals("연결을 확인한 뒤 다시 시도해 주세요", preRunErrorMessage(DomainError.Offline, true))
        assertEquals("통증 여부를 골라 주세요", preRunErrorMessage(DomainError.Validation("REQUIRED", "pain"), true))
    }
}
