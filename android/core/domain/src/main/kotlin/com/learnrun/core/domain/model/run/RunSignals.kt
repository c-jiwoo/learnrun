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

enum class LevelGuidanceKind {
    CAN_CLEAR_HIGHER,
    TRY_AGAIN,
}

/** 1.6.0 결과 수준 안내. 안내 계산은 004, 확정·저장은 009가 맡는다. */
data class LevelGuidance(
    val kind: LevelGuidanceKind,
    val stageNumber: Int?,
) {
    fun validate(): DomainResult<LevelGuidance> =
        validated {
            when (kind) {
                LevelGuidanceKind.CAN_CLEAR_HIGHER -> {
                    required(stageNumber, "stageNumber")
                    inRange(stageNumber, 1..30, "stageNumber")
                }

                LevelGuidanceKind.TRY_AGAIN -> {
                    absent(stageNumber, "stageNumber")
                }
            }
        }
}

/** 다음 달리기 추천과 실제 선택을 따로 남긴다. */
data class Recommendation(
    val kind: RecommendationKind,
    val reason: String?,
    val userChoice: String?,
    val chosenAt: Instant?,
    val levelGuidance: LevelGuidance? = null,
) {
    fun validate(): DomainResult<Recommendation> =
        validated {
            levelGuidance?.let {
                nested("levelGuidance", it.validate())
                check(kind == RecommendationKind.CHALLENGE, "kind", ValidationCodes.MISMATCH)
            }
        }
}
