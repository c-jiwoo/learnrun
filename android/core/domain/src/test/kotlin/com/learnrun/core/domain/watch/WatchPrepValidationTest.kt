package com.learnrun.core.domain.watch

import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.model.run.Tracking
import com.learnrun.core.fixtures.watch.WatchPrep
import com.learnrun.core.fixtures.watch.WatchScenarios
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration

/** 013 US6 T035: 준비 envelope와 전송 기록의 검증. 013은 ID·snapshot을 자체 생성하거나 고쳐 보내지 않는다. */
class WatchPrepValidationTest {
    private val sentAt = WatchScenarios.STARTED_AT.minusSeconds(60)

    private fun envelope(prep: WatchPrep = WatchScenarios.watchPrep()) =
        WatchPrepEnvelope(prep.request, prep.snapshot, sentAt)

    private fun failureCode(result: DomainResult<*>): Pair<String, String?> {
        val error = (result as DomainResult.Failure).error as DomainError.Validation
        return error.code to error.field
    }

    @Test
    fun `정상 준비값은 통과하고 그대로 둔다`() {
        val prep = WatchScenarios.watchPrep()

        val result = WatchPrepEnvelope.of(prep.request, prep.snapshot, sentAt)

        assertTrue(result is DomainResult.Success)
        assertEquals(prep.request, (result as DomainResult.Success).value.request)
        assertEquals(prep.snapshot, result.value.snapshot)
    }

    @Test
    fun `runId가 없으면 만들어 넣지 않고 REQUIRED로 거절한다`() {
        val prep = WatchScenarios.missingRunId()

        assertEquals(ValidationCodes.REQUIRED to "request.start.runId", failureCode(envelope(prep).validate()))
    }

    @Test
    fun `request와 snapshot의 runId가 다르면 MISMATCH로 거절한다`() {
        assertEquals(ValidationCodes.MISMATCH to "snapshot.runId", failureCode(envelope(WatchScenarios.mismatchedRunId()).validate()))
    }

    @Test
    fun `휴대폰+워치 방식이나 인터벌 종류는 WATCH 준비로 받지 않는다`() {
        assertEquals(ValidationCodes.NOT_ALLOWED to "request.start.mode", failureCode(envelope(WatchScenarios.phoneWatchPrep()).validate()))
        assertEquals(ValidationCodes.NOT_ALLOWED to "request.start.kind", failureCode(envelope(WatchScenarios.intervalPrep()).validate()))
    }

    @Test
    fun `시작일이 snapshot 날짜와 다르면 날짜를 다시 계산하지 않고 거절한다`() {
        val envelope = envelope()

        assertTrue(envelope.validateForStart(WatchScenarios.STARTED_AT.plusSeconds(3_600)) is DomainResult.Success)
        assertEquals(
            ValidationCodes.MISMATCH to "snapshot.localDate",
            failureCode(envelope.validateForStart(WatchScenarios.STARTED_AT.plus(Duration.ofDays(1)))),
        )
    }

    @Test
    fun `전송 기록은 끝난 tracking과 같은 날 시작만 받는다`() {
        val finished = Tracking.empty().copy(endedAt = WatchScenarios.STARTED_AT.plusSeconds(600), elapsedMs = 600_000, movingMs = 600_000)
        val record = WatchRunRecord(envelope(), WatchScenarios.STARTED_AT, finished)

        assertTrue(record.validate() is DomainResult.Success)
        assertEquals(WatchScenarios.RUN_ID, record.runId)
        assertEquals(
            ValidationCodes.REQUIRED to "tracking.endedAt",
            failureCode(record.copy(tracking = Tracking.empty()).validate()),
        )
        assertEquals(
            ValidationCodes.MISMATCH to "prep.snapshot.localDate",
            failureCode(record.copy(startedAt = WatchScenarios.STARTED_AT.plus(Duration.ofDays(1))).validate()),
        )
    }
}
