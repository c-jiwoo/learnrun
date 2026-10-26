package com.learnrun.core.domain.engagement

import com.learnrun.core.domain.model.run.JudgementStatus
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.stage.MeasurementEndReason
import com.learnrun.core.domain.model.stage.MeasurementResult

/** XP 표(spec FR-002). 기본값은 shared/engagement/xp-rules.json에서 빌드 때 만든 [GeneratedXpRules]다. */
data class XpRuleTable(
    val version: String,
    val amounts: Map<XpReason, Int>,
    val assessmentExcludedEndReasons: Set<MeasurementEndReason>,
) {
    fun amountOf(reason: XpReason): Int = amounts.getValue(reason)

    companion object {
        /** xp-rules.json 값 그대로인 표. */
        val DEFAULT: XpRuleTable =
            XpRuleTable(
                version = GeneratedXpRules.VERSION,
                amounts = GeneratedXpRules.AMOUNTS.mapKeys { XpReason.valueOf(it.key) },
                assessmentExcludedEndReasons = GeneratedXpRules.ASSESSMENT_EXCLUDED_END_REASONS.map(MeasurementEndReason::valueOf).toSet(),
            )
    }
}

/**
 * run 하나의 XP(research R2). 완료 여부는 006·007이 저장한 `tracking.completed`와 종류로만 보고 다시 계산하지 않는다.
 * 004의 스테이지 인정 여부는 보지 않는다(FR-001). 같은 입력이면 같은 결과이고 서버도 같은 표로 같은 값을 만든다.
 */
object XpRules {
    /**
     * - 스테이지 달리기: 판정이 PENDING이 아니고 `tracking.completed == true`일 때 완료 XP. 기록 도전은 승급이 반영된 통과에만 보너스.
     * - 측정: [measurement]가 있고 종료 사유가 앱 종료·권한 회수가 아니면 측정 XP(유효·무효 무관). 판정은 보지 않는다.
     * - 그 밖에는 null(행을 만들지 않는다).
     */
    fun award(
        run: RunRecord,
        measurement: MeasurementResult?,
        rules: XpRuleTable = XpRuleTable.DEFAULT,
    ): XpAwardDraft? {
        val lines =
            if (run.kind == RunKind.ASSESSMENT) {
                assessmentLines(measurement, rules)
            } else {
                stageRunLines(run, rules)
            }
        if (lines.isEmpty()) return null
        return XpAwardDraft(run.id, run.kind, lines, run.start.belongingWeek, rules.version)
    }

    private fun stageRunLines(
        run: RunRecord,
        rules: XpRuleTable,
    ): List<XpLine> {
        if (run.judgement.status == JudgementStatus.PENDING || run.tracking.completed != true) return emptyList()
        return when (run.kind) {
            RunKind.MAINTENANCE -> {
                listOf(line(XpReason.MAINTENANCE_COMPLETE, rules))
            }

            RunKind.INTERVAL -> {
                listOf(line(XpReason.INTERVAL_COMPLETE, rules))
            }

            RunKind.CHALLENGE -> {
                val passed = run.judgement.status == JudgementStatus.PASSED && run.judgement.promotionApplied
                listOfNotNull(line(XpReason.CHALLENGE_COMPLETE, rules), if (passed) line(XpReason.CHALLENGE_PASS_BONUS, rules) else null)
            }

            RunKind.ASSESSMENT -> {
                emptyList()
            }
        }
    }

    private fun assessmentLines(
        measurement: MeasurementResult?,
        rules: XpRuleTable,
    ): List<XpLine> {
        if (measurement == null || measurement.endReason in rules.assessmentExcludedEndReasons) return emptyList()
        return listOf(line(XpReason.ASSESSMENT_COMPLETE, rules))
    }

    private fun line(
        reason: XpReason,
        rules: XpRuleTable,
    ) = XpLine(reason, rules.amountOf(reason))
}
