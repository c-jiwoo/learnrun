package com.learnrun.core.domain.model.run

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.validated
import java.time.Instant

enum class FatigueNotEvaluatedReason {
    TOO_SHORT,
    NO_PACE_DATA,
}

/** 민감 사유. 010 LLM 입력에 넘기지 않는다. */
enum class SensitiveReason {
    CHECKIN_PAIN,
    CHECKIN_FATIGUE,
    PREV_RPE_HIGH,
    PREV_STAGE_FAILED,
}

enum class HrLimitSource {
    BIRTH_YEAR,
    DEFAULT,
}

/** 1.1.0 피로 판정 요약(data-model 17절). 008이 쓴다. 심박 항목은 심박 기록이 있을 때만 채운다. */
data class FatigueEvaluation(
    val ruleVersion: String,
    val evaluated: Boolean,
    val notEvaluatedReason: FatigueNotEvaluatedReason?,
    val sensitive: Boolean,
    val sensitiveReasons: Set<SensitiveReason>,
    val cadenceAvailable: Boolean,
    val gapAvailable: Boolean,
    val hrLimitBpm: Int?,
    val hrLimitSource: HrLimitSource?,
    val decouplingPct: Double?,
    val driftDetected: Boolean?,
    val overloadTotalMs: Long?,
    val liveEvaluated: Boolean,
    val evaluatedAt: Instant,
) {
    fun withHeartRateFrom(other: FatigueEvaluation): FatigueEvaluation =
        copy(
            hrLimitBpm = other.hrLimitBpm,
            hrLimitSource = other.hrLimitSource,
            decouplingPct = other.decouplingPct,
            driftDetected = other.driftDetected,
            overloadTotalMs = other.overloadTotalMs,
        )

    fun validate(): DomainResult<FatigueEvaluation> =
        validated {
            if (evaluated) absent(notEvaluatedReason, "notEvaluatedReason") else required(notEvaluatedReason, "notEvaluatedReason")
            atLeast(hrLimitBpm, 1, "hrLimitBpm")
            number(decouplingPct, "decouplingPct")
            atLeast(overloadTotalMs, 0, "overloadTotalMs")
        }
}
