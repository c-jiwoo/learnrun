package com.learnrun.core.domain.engagement

import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.run.RunKind
import java.time.Instant
import java.time.LocalDate

/** XP 적립 사유(012 data-model 1절). 통과 보너스는 기록 도전 완료와 함께만 붙는다. */
enum class XpReason {
    MAINTENANCE_COMPLETE,
    CHALLENGE_COMPLETE,
    CHALLENGE_PASS_BONUS,
    INTERVAL_COMPLETE,
    ASSESSMENT_COMPLETE,
}

data class XpLine(
    val reason: XpReason,
    val amount: Int,
)

/** 앱 임시 행은 판정 확정 직후 만들고, 서버 행을 받으면 확정한다(research R1). */
enum class XpAwardSource {
    PROVISIONAL,
    CONFIRMED,
}

/**
 * run 하나의 XP 적립 기록(012 data-model 1절). run당 0..1행이고 append-only다. 기록을 지워도 남는다(FR-003).
 * [amount]는 [lines] 합이고 0 XP는 행을 만들지 않는다.
 */
data class XpAward(
    val id: Id,
    val userId: Id,
    val runId: Id,
    val runKind: RunKind,
    val lines: List<XpLine>,
    val amount: Int,
    val belongingWeek: LocalDate,
    val ruleVersion: String,
    val earnedAt: Instant,
    val source: XpAwardSource,
)

/** 규칙이 만든 행 초안. id·userId·source는 저장할 때 붙인다. */
data class XpAwardDraft(
    val runId: Id,
    val runKind: RunKind,
    val lines: List<XpLine>,
    val belongingWeek: LocalDate,
    val ruleVersion: String,
) {
    val amount: Int get() = lines.sumOf { it.amount }
}
