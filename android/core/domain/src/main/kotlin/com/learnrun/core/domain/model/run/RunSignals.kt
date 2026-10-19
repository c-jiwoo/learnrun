package com.learnrun.core.domain.model.run

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.common.enumCode
import com.learnrun.core.domain.common.validated
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PaceRange
import java.time.Instant

enum class FatigueSignalKind {
    FATIGUE,
    OVERLOAD,
    DRIFT,
}

/** 피로 신호(data-model 5절). 원인 코드는 008이 정하며 의료 진단이 아니다. */
data class FatigueSignal(
    val id: Id,
    val kind: FatigueSignalKind,
    val startedAt: Instant,
    val endedAt: Instant?,
    val causes: List<String>,
    val evidence: Map<String, Double>,
    val sensitive: Boolean,
    val spoken: Boolean,
    val ruleVersion: String,
) {
    fun validate(): DomainResult<FatigueSignal> =
        validated {
            notBefore(startedAt, endedAt, "endedAt")
            evidence.forEach { (key, value) -> number(value, "evidence.$key") }
        }
}

/** 음성 안내 기록. 코치 검사를 통과한 문구만 남는다. */
data class VoiceLog(
    val at: Instant,
    val phraseKey: String,
    val text: String,
    val triggerSignalId: Id?,
    val metronomeRequested: Boolean,
    val ruleVersion: String,
)

enum class RecommendationKind {
    MAINTENANCE,
    CHALLENGE,
    NONE,
}

/** 다음 달리기 추천과 실제 선택을 따로 남긴다. */
data class Recommendation(
    val kind: RecommendationKind,
    val reason: String?,
    val userChoice: String?,
    val chosenAt: Instant?,
)

enum class IntervalKind {
    WARMUP,
    FAST,
    RECOVERY,
    COOLDOWN,
}

/** 인터벌 구간 판정 제외 사유. 1.1.0에서 목록을 고정했다(007). */
enum class IntervalExcludedReason {
    PAUSED,
    SIGNAL_LOST,
    STOPPED_EXCLUDED,
    APP_GAP,
    UNFINISHED,
    ;

    companion object {
        fun parse(code: String): DomainResult<IntervalExcludedReason> = enumCode(code, "excludedReason")
    }
}

/** 인터벌 구간 하나(openapi Interval). 상세 값은 007이 정한다. */
data class Interval(
    val index: Int,
    val kind: IntervalKind,
    val plannedMs: Long,
    val targetPace: PaceRange?,
    val targetHeartRateMin: Int?,
    val targetHeartRateMax: Int?,
    val adjusted: Boolean,
    val originalTargetPace: PaceRange?,
    val startedAt: Instant?,
    val endedAt: Instant?,
    val movingMs: Long?,
    val averagePaceSecPerKm: Double?,
    val inRangeTimeRatio: Double?,
    val inHeartRateRangeRatio: Double?,
    val excluded: Boolean,
    val excludedReason: IntervalExcludedReason?,
) {
    fun validate(): DomainResult<Interval> =
        validated {
            atLeast(index, 0, "index")
            atLeast(plannedMs, 1, "plannedMs")
            targetPace?.let { nested("targetPace", it.validate()) }
            originalTargetPace?.let { nested("originalTargetPace", it.validate()) }
            atLeast(targetHeartRateMin, 1, "targetHeartRateMin")
            atLeast(targetHeartRateMax, 1, "targetHeartRateMax")
            if (targetHeartRateMin != null && targetHeartRateMax != null) {
                check(targetHeartRateMin <= targetHeartRateMax, "targetHeartRateMin", ValidationCodes.OUT_OF_RANGE)
            }
            notBefore(startedAt, endedAt, "endedAt")
            atLeast(movingMs, 0, "movingMs")
            number(averagePaceSecPerKm, "averagePaceSecPerKm", exclusiveMin = 0.0)
            number(inRangeTimeRatio, "inRangeTimeRatio", range = 0.0..1.0)
            number(inHeartRateRangeRatio, "inHeartRateRangeRatio", range = 0.0..1.0)
            if (!excluded) absent(excludedReason, "excludedReason")
        }
}
