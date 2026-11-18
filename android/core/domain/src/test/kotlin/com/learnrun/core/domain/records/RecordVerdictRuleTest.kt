package com.learnrun.core.domain.records

import com.learnrun.core.domain.model.run.JudgementStatus
import com.learnrun.core.domain.model.run.RunKind
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class RecordVerdictRuleTest {
    private fun verdict(
        kind: RunKind,
        status: JudgementStatus = JudgementStatus.NOT_APPLICABLE,
        reportPresent: Boolean = true,
        reportPassed: Boolean? = null,
    ) = RecordVerdictRule.verdict(kind, status, reportPresent, reportPassed)

    @Test fun `MAINTENANCE follows 009 report passed even though 004 status is NOT_APPLICABLE`() {
        assertEquals(RecordVerdict.FAILED, verdict(RunKind.MAINTENANCE, reportPassed = false))
        assertEquals(RecordVerdict.PASSED, verdict(RunKind.MAINTENANCE, reportPassed = true))
        assertNull(verdict(RunKind.MAINTENANCE, reportPassed = null))
    }

    @Test fun `CHALLENGE follows 004 judgement rather than report passed`() {
        assertEquals(RecordVerdict.PASSED, verdict(RunKind.CHALLENGE, JudgementStatus.PASSED, reportPassed = true))
        assertEquals(RecordVerdict.FAILED, verdict(RunKind.CHALLENGE, JudgementStatus.FAILED, reportPassed = true))
        assertEquals(RecordVerdict.PENDING, verdict(RunKind.CHALLENGE, JudgementStatus.PENDING, reportPassed = true))
        assertNull(verdict(RunKind.CHALLENGE, JudgementStatus.NOT_APPLICABLE, reportPassed = true))
    }

    @Test fun `missing report is pending for every non assessment kind`() {
        for (kind in listOf(RunKind.MAINTENANCE, RunKind.CHALLENGE)) {
            assertEquals(
                RecordVerdict.PENDING,
                verdict(kind, JudgementStatus.PASSED, reportPresent = false, reportPassed = true),
            )
        }
    }

    @Test fun `ASSESSMENT never shows a verdict`() {
        assertNull(verdict(RunKind.ASSESSMENT, reportPresent = false))
        assertNull(verdict(RunKind.ASSESSMENT, JudgementStatus.PASSED, reportPassed = true))
    }
}
