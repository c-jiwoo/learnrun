package com.learnrun.core.domain.prerun

import com.learnrun.core.domain.prerun.model.PreRunMode
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PreRunValidatorTest {
    @Test
    fun `스테이지는 통증 응답이 없으면 체크인을 완료할 수 없다`() {
        assertFalse(
            PreRunValidator.isCheckInComplete(
                mode = PreRunMode.STAGE,
                pain = null,
                fatigue = 3,
            ),
        )
    }

    @Test
    fun `스테이지는 피로도 응답이 없으면 체크인을 완료할 수 없다`() {
        assertFalse(
            PreRunValidator.isCheckInComplete(
                mode = PreRunMode.STAGE,
                pain = false,
                fatigue = null,
            ),
        )
    }

    @Test
    fun `통증이 있어도 부위 선택 없이 체크인을 완료할 수 있다`() {
        assertTrue(
            PreRunValidator.isCheckInComplete(
                mode = PreRunMode.STAGE,
                pain = true,
                fatigue = 3,
            ),
        )
    }

    @Test
    fun `통증 없음으로 바꾸면 선택했던 부위를 비운다`() {
        val normalized =
            PreRunValidator.normalizedPainAreas(
                pain = false,
                painAreas = setOf(PainArea.KNEE, PainArea.ANKLE),
            )

        assertEquals(emptySet<PainArea>(), normalized)
    }

    @Test
    fun `측정 모드는 체크인 필수 조건을 적용하지 않는다`() {
        assertTrue(
            PreRunValidator.isCheckInComplete(
                mode = PreRunMode.ASSESSMENT,
                pain = null,
                fatigue = null,
            ),
        )
    }
}
