package com.learnrun.feature.prerun

import com.learnrun.core.domain.common.DomainError
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** S15P31E104-342: 매핑하지 않은 오류는 debug 빌드에서만 기본 문구 뒤에 오류 코드를 붙인다. 문구는 리소스 id로 확인한다. */
class PreRunErrorMessageTest {
    private val text: (Int) -> String = { "#$it" }
    private val fallback = text(R.string.prerun_error_fallback)

    private fun message(
        error: DomainError,
        showCode: Boolean,
    ) = preRunErrorMessage(error, showCode, text)

    @Test
    fun `release 빌드는 기본 문구만 보인다`() {
        assertEquals(fallback, message(DomainError.Validation("REQUIRED", "experience"), showCode = false))
    }

    @Test
    fun `debug 빌드는 기본 문구 뒤에 오류 종류와 코드를 붙인다`() {
        assertEquals(
            "$fallback (VALIDATION REQUIRED · experience)",
            message(DomainError.Validation("REQUIRED", "experience"), true),
        )
        assertEquals("$fallback (CONFLICT REVISION_CONFLICT)", message(DomainError.Conflict("REVISION_CONFLICT"), true))
        assertEquals("$fallback (UNAVAILABLE)", message(DomainError.Unavailable(), true))
        assertEquals("$fallback (UNAUTHENTICATED)", message(DomainError.Unauthenticated, true))
    }

    @Test
    fun `매핑한 오류는 debug 빌드에서도 문구를 바꾸지 않는다`() {
        assertEquals(text(R.string.prerun_error_offline), message(DomainError.Offline, true))
        assertEquals(text(R.string.prerun_error_pain), message(DomainError.Validation("REQUIRED", "pain"), true))
        // 2026-11-16: 시작 정책이 막은 러닝은 "지금은 이 러닝을 시작할 수 없어요"(리소스)로 보인다.
        assertEquals(text(R.string.prerun_error_not_allowed), message(DomainError.Validation("NOT_ALLOWED", "policy"), true))
    }
}
