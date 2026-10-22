package com.learnrun.core.domain.engagement

import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.run.JudgementStatus
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.stage.MeasurementEndReason
import com.learnrun.core.domain.model.stage.MeasurementResult
import com.learnrun.core.fixtures.SampleRunGenerator
import com.learnrun.core.fixtures.SampleScenario
import com.learnrun.core.fixtures.fake.FixedClock
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

// T013: research R2 표. 012는 완료 값(tracking.completed)·종류·승급 반영 여부·측정 종료 사유만 본다.
class XpRulesTest {
    private val clock = FixedClock(Instant.parse("2026-10-22T03:00:00Z"), ZoneId.of("Asia/Seoul"))
    private val owner = Id(UUID.fromString("11111111-1111-4111-8111-111111111111"))
    private val rules = XpRuleTable.DEFAULT

    private val base: RunRecord =
        SampleRunGenerator
            .generate(SampleScenario.MAINTENANCE, SEED, clock, owner)
            .runs
            .single { it.kind == RunKind.MAINTENANCE }

    @Test
    fun `US1 샘플 여섯 개 중 네 개만 적립되고 금액은 10 20 10 10이다`() {
        val samples =
            listOf(
                maintenance(completed = true),
                challenge(status = JudgementStatus.PASSED, promotion = true),
                challenge(status = JudgementStatus.FAILED, promotion = false),
                maintenance(completed = false),
                // 주간 목표를 채운 뒤 추가로 달린 기록. 인정 여부와 관계없이 완료면 준다(FR-001).
                maintenance(completed = true, recognized = false),
                maintenance(completed = false, recognized = false),
            )

        val awards = samples.map { XpRules.award(it, null, rules) }

        assertEquals(listOf(10, 20, 10, null, 10, null), awards.map { it?.amount })
    }

    @Test
    fun `기록 유지 완료는 MAINTENANCE_COMPLETE 10이고 소속 주와 규칙 버전을 복사한다`() {
        val run = maintenance(completed = true)

        val award = XpRules.award(run, null, rules)!!

        assertEquals(listOf(XpLine(XpReason.MAINTENANCE_COMPLETE, 10)), award.lines)
        assertEquals(run.id, award.runId)
        assertEquals(RunKind.MAINTENANCE, award.runKind)
        assertEquals(run.start.belongingWeek, award.belongingWeek)
        assertEquals("1.0.0", award.ruleVersion)
    }

    @Test
    fun `승급이 반영된 통과만 보너스를 받는다`() {
        val promoted = XpRules.award(challenge(JudgementStatus.PASSED, promotion = true), null, rules)!!
        // 교체 뒤 늦게 도착한 이전 사다리 통과처럼 승급이 없는 통과(FR-002).
        val latePass = XpRules.award(challenge(JudgementStatus.PASSED, promotion = false), null, rules)!!

        assertEquals(
            listOf(XpLine(XpReason.CHALLENGE_COMPLETE, 10), XpLine(XpReason.CHALLENGE_PASS_BONUS, 10)),
            promoted.lines,
        )
        assertEquals(listOf(XpLine(XpReason.CHALLENGE_COMPLETE, 10)), latePass.lines)
    }

    @Test
    fun `인정 여부가 거짓이어도 완료면 완료 XP를 준다`() {
        assertEquals(10, XpRules.award(maintenance(completed = true, recognized = false), null, rules)?.amount)
    }

    @Test
    fun `완료 값이 없거나 판정이 PENDING이면 적립하지 않는다`() {
        assertNull(XpRules.award(maintenance(completed = null), null, rules))
        assertNull(XpRules.award(pending(maintenance(completed = true)), null, rules))
    }

    @Test
    fun `완료한 인터벌은 INTERVAL_COMPLETE 10이다`() {
        val interval = maintenance(completed = true).copy(kind = RunKind.INTERVAL)

        assertEquals(listOf(XpLine(XpReason.INTERVAL_COMPLETE, 10)), XpRules.award(interval, null, rules)!!.lines)
    }

    @Test
    fun `측정은 유효 무효와 관계없이 끝까지 마치면 10이고 앱 종료와 권한 회수는 없다`() {
        val first = SampleRunGenerator.generate(SampleScenario.FIRST_VALID, SEED, clock, owner)
        val run = first.runs.single { it.kind == RunKind.ASSESSMENT }
        val valid = first.measurements.single()
        // INVALID_ASSESSMENT 표본은 앱 종료로 끝난 측정이라 XP가 없다. 끝까지 마친 무효 측정은 멈춤(STOP)으로 끝난 경우로 본다.
        val invalid = valid.copy(valid = false, perceivedExertion = null, invalidReason = "STOP", endReason = MeasurementEndReason.STOP)

        assertEquals(listOf(XpLine(XpReason.ASSESSMENT_COMPLETE, 10)), XpRules.award(run, valid, rules)!!.lines)
        assertEquals(10, XpRules.award(run, invalid, rules)?.amount)
        assertNull(XpRules.award(run, valid.ended(MeasurementEndReason.PERMISSION_REVOKED), rules))
        assertNull(XpRules.award(run, valid.ended(MeasurementEndReason.APP_EXIT), rules))
        val appExit = SampleRunGenerator.generate(SampleScenario.INVALID_ASSESSMENT, SEED, clock, owner)
        assertNull(XpRules.award(appExit.runs.single(), appExit.measurements.single(), rules))
        assertNull(XpRules.award(run, null, rules))
    }

    private fun maintenance(
        completed: Boolean?,
        recognized: Boolean? = true,
    ): RunRecord =
        base.copy(
            tracking = base.tracking.copy(completed = completed),
            judgement = base.judgement.copy(stageRunRecognized = recognized),
        )

    private fun challenge(
        status: JudgementStatus,
        promotion: Boolean,
    ): RunRecord =
        maintenance(completed = true).let {
            it.copy(kind = RunKind.CHALLENGE, judgement = it.judgement.copy(status = status, promotionApplied = promotion))
        }

    private fun pending(run: RunRecord): RunRecord =
        run.copy(judgement = run.judgement.copy(status = JudgementStatus.PENDING, finalizedAt = null, promotionApplied = false))

    private fun MeasurementResult.ended(reason: MeasurementEndReason) = copy(endReason = reason)

    private companion object {
        const val SEED = 12L
    }
}
