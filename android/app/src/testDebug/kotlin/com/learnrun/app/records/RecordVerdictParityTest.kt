package com.learnrun.app.records

import com.learnrun.core.data.records.RecordDetailAssembler
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.run.IntervalSource
import com.learnrun.core.domain.model.run.IntervalSummary
import com.learnrun.core.domain.model.run.IntervalVariant
import com.learnrun.core.domain.model.run.JudgementStatus
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.port.FeedbackView
import com.learnrun.core.domain.records.RecordVerdict
import com.learnrun.core.domain.report.slot.AiFeedbackSlot
import com.learnrun.core.fixtures.records.RecordsScenario
import com.learnrun.core.fixtures.records.RecordsScenarios
import com.learnrun.feature.report.ResultUiState
import com.learnrun.feature.report.ResultUiStateFactory
import com.learnrun.feature.report.Verdict
import com.learnrun.feature.report.navigation.ReportEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import java.util.UUID

/**
 * 011 기록 탭 판정([RecordVerdict])과 009 결과 화면 판정([Verdict])이 같은 저장 run에서 같은 값을 내는지 고정한다(011 FR-034, DEC-011-10).
 *
 * 기록 탭은 `RecordDetailAssembler`(목록 query와 같은 `RecordVerdictRule`)를, 결과 화면은 `ResultUiStateFactory.create`를 실제로 부른다.
 * 일부러 다른 경우는 `SHORT_RUN_EXCEPTION` 테스트로 따로 적는다.
 */
class RecordVerdictParityTest {
    private val base: RunRecord =
        RecordsScenarios
            .generate(RecordsScenario.DETAIL_EQUALS)
            .foundation.runs
            .last { it.report != null }
            .let { it.copy(tracking = it.tracking.copy(completed = true)) }

    private fun run(
        n: Long,
        kind: RunKind,
        status: JudgementStatus,
        passed: Boolean? = null,
        withReport: Boolean = true,
        intervalPassed: Boolean? = null,
    ): RunRecord =
        base.copy(
            id = Id(UUID(0, n)),
            kind = kind,
            report = if (withReport) base.report!!.copy(passed = passed) else null,
            judgement = base.judgement.copy(status = status),
            tracking = base.tracking.copy(intervalSummary = intervalPassed?.let(::interval)),
        )

    private fun records(run: RunRecord): RecordVerdict? =
        RecordDetailAssembler().assemble(run, null, null, FeedbackView.Waiting, null).verdict

    private fun result(
        run: RunRecord,
        held: Boolean = false,
    ): RecordVerdict? =
        when (
            val state =
                ResultUiStateFactory.create(
                    record = run,
                    detail = null,
                    held = held,
                    entry = ReportEntry.RECORDS,
                    answer = null,
                    fatigue = null,
                    aiFeedback = AiFeedbackSlot.HIDDEN,
                    xp = null,
                )
        ) {
            // 측정은 003 측정 결과로 가며 판정 배지를 그리지 않는다.
            is ResultUiState.Assessment -> {
                null
            }

            is ResultUiState.Ready -> {
                when (state.header.verdict) {
                    Verdict.PASSED -> RecordVerdict.PASSED
                    Verdict.FAILED -> RecordVerdict.FAILED
                    Verdict.PENDING -> RecordVerdict.PENDING
                    Verdict.NONE -> null
                }
            }

            else -> {
                error("unexpected result state $state")
            }
        }

    @Test fun `기록 탭과 결과 화면은 같은 run에서 같은 판정을 보인다`() {
        val cases =
            listOf(
                "기록 도전 PASSED" to run(1, RunKind.CHALLENGE, JudgementStatus.PASSED, passed = true),
                "기록 도전 FAILED" to run(2, RunKind.CHALLENGE, JudgementStatus.FAILED, passed = true),
                "기록 도전 PENDING" to run(3, RunKind.CHALLENGE, JudgementStatus.PENDING, passed = true),
                "기록 도전 NOT_APPLICABLE" to run(4, RunKind.CHALLENGE, JudgementStatus.NOT_APPLICABLE, passed = true),
                "기록 도전 report 없음" to run(5, RunKind.CHALLENGE, JudgementStatus.PASSED, withReport = false),
                "기록 유지 통과" to run(6, RunKind.MAINTENANCE, JudgementStatus.NOT_APPLICABLE, passed = true),
                "기록 유지 실패" to run(7, RunKind.MAINTENANCE, JudgementStatus.NOT_APPLICABLE, passed = false),
                "기록 유지 report 없음" to run(8, RunKind.MAINTENANCE, JudgementStatus.NOT_APPLICABLE, withReport = false),
                "인터벌 통과" to run(9, RunKind.INTERVAL, JudgementStatus.NOT_APPLICABLE, passed = false, intervalPassed = true),
                "인터벌 실패" to run(10, RunKind.INTERVAL, JudgementStatus.NOT_APPLICABLE, passed = true, intervalPassed = false),
                "측정" to run(11, RunKind.ASSESSMENT, JudgementStatus.NOT_APPLICABLE, passed = true),
            )
        cases.forEach { (name, run) -> assertEquals(name, result(run), records(run)) }
    }

    /**
     * 일부러 다른 경우: 결과 화면은 짧은 기록(hold 또는 "워치만" 알림 진입)이면 판정 대신 짧은 기록 질문을 보이고 판정을 비운다.
     * 기록 탭은 짧은 기록 질문을 다루지 않고 저장된 판정만 읽는다(011 FR-034). 짧은 기록은 보통 `report.passed`가 null이라
     * 두 화면이 같지만, hold 중에 passed 값이 있는 기록은 다르다.
     */
    @Test fun `SHORT_RUN_EXCEPTION hold 중인 짧은 기록은 결과 화면만 판정을 비운다`() {
        val short =
            run(12, RunKind.MAINTENANCE, JudgementStatus.NOT_APPLICABLE, passed = false).let {
                it.copy(tracking = it.tracking.copy(completed = false, distanceMeters = 10.0, movingMs = 5_000))
            }
        assertEquals(null, result(short, held = true))
        assertEquals(RecordVerdict.FAILED, records(short))
        assertNotEquals(result(short, held = true), records(short))
    }

    private fun interval(passed: Boolean) =
        IntervalSummary(
            variant = IntervalVariant.DEFAULT,
            source = IntervalSource.USER_SELECTED,
            stageTargetPace = base.start.targetPace ?: PaceRange(360.0, 420.0),
            maxHeartRate = null,
            maxHeartRateEstimated = null,
            plannedWorkSegments = 6,
            finishedWorkSegments = 6,
            completed = true,
            fastAverageRatio = if (passed) 0.9 else 0.4,
            recoveryAverageRatio = null,
            judgeable = true,
            passed = passed,
            adjustmentCount = 0,
            adjustments = emptyList(),
            finishSuggestedAt = null,
            ruleVersion = "interval-1.0.0",
        )
}
