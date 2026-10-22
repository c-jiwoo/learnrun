package com.learnrun.core.domain.fatigue

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.common.validated

/**
 * 008 판정 기준 세트(research 12절). 원본은 `shared/rules/fatigue-rules.json`이고 빌드 때 [FatigueRulesJson]으로 생성한다.
 * 값을 바꾸면 JSON의 version을 올린다. 기록마다 [version]을 남긴다.
 */
data class FatigueRuleSet(
    val version: String,
    // 초반 기준·판정 가능 길이(research 3절)
    val warmupExcludeMs: Long,
    val baselineWindowMs: Long,
    // 초반 기준에 필요한 페이스 있는 1분 창 수. 모자라면 뒤 창을 더한다.
    val baselineMinWindows: Int,
    val minEvaluableMovingMs: Long,
    // 휴대폰 피로 조건(research 6절)
    val cadenceDropRatio: Double,
    val paceSlowdownRatio: Double,
    val instabilityRangeMultiplier: Double,
    val instabilityWindowMs: Long,
    val instabilityBaselineFloorSecPerKm: Double,
    // 지속·급변·종료(research 4·5절)
    val persistMs: Long,
    val sensitivePersistMs: Long,
    val noGapPersistMultiplier: Int,
    val spikeIgnoreMs: Long,
    val signalCloseMs: Long,
    val evaluationTickMs: Long,
    val cadenceMissingMs: Long,
    // 심박(research 7절)
    val hrLimitFactor: Double,
    val hrLimitDefaultBpm: Int,
    val overloadPersistMs: Long,
    val stopAdviceOverloadMs: Long,
    val hrGapMs: Long,
    val hrMinSamplesPerMinute: Int,
    val hrIrregularJumpBpm: Int,
    val hrIrregularJumpCount: Int,
    val hrUntrustedShare: Double,
    val driftSimilarPaceRatio: Double,
    val driftHrRiseRatio: Double,
    // 코칭(research 9·10절)
    val speechDeadlineMs: Long,
    val samePhraseIntervalMs: Long,
    val samePhraseMaxCount: Int,
    val walkAdviceAfterMs: Long,
    val walkAdviceDurationMs: Long,
    // 인터벌(research 8절)
    val intervalBaselineMs: Long,
    val intervalTransitionExcludeMs: Long,
    // 1Hz 샘플을 묶는 단위
    val frameMs: Long,
) {
    /** 빌드 때 검사(generateFatigueRules)와 같은 규칙. 테스트에서 값을 바꿔 만든 세트를 확인할 때 쓴다. */
    fun validate(): DomainResult<FatigueRuleSet> =
        validated {
            check(VERSION_FORMAT.matches(version), "version", ValidationCodes.INVALID_FORMAT)
            longs().forEach { (field, value) -> atLeast(value, 1, field) }
            ints().forEach { (field, value) -> atLeast(value, 1, field) }
            ratios().forEach { (field, value) -> number(value, field, exclusiveMin = 0.0, exclusiveMax = 1.0) }
            number(instabilityRangeMultiplier, "instabilityRangeMultiplier", exclusiveMin = 1.0)
            number(instabilityBaselineFloorSecPerKm, "instabilityBaselineFloorSecPerKm", exclusiveMin = 0.0)
            check(noGapPersistMultiplier > 1, "noGapPersistMultiplier", ValidationCodes.OUT_OF_RANGE)
        }

    private fun longs(): List<Pair<String, Long>> =
        listOf(
            "warmupExcludeMs" to warmupExcludeMs,
            "baselineWindowMs" to baselineWindowMs,
            "minEvaluableMovingMs" to minEvaluableMovingMs,
            "instabilityWindowMs" to instabilityWindowMs,
            "persistMs" to persistMs,
            "sensitivePersistMs" to sensitivePersistMs,
            "spikeIgnoreMs" to spikeIgnoreMs,
            "signalCloseMs" to signalCloseMs,
            "evaluationTickMs" to evaluationTickMs,
            "cadenceMissingMs" to cadenceMissingMs,
            "overloadPersistMs" to overloadPersistMs,
            "stopAdviceOverloadMs" to stopAdviceOverloadMs,
            "hrGapMs" to hrGapMs,
            "speechDeadlineMs" to speechDeadlineMs,
            "samePhraseIntervalMs" to samePhraseIntervalMs,
            "walkAdviceAfterMs" to walkAdviceAfterMs,
            "walkAdviceDurationMs" to walkAdviceDurationMs,
            "intervalBaselineMs" to intervalBaselineMs,
            "intervalTransitionExcludeMs" to intervalTransitionExcludeMs,
            "frameMs" to frameMs,
        )

    private fun ints(): List<Pair<String, Int>> =
        listOf(
            "baselineMinWindows" to baselineMinWindows,
            "hrLimitDefaultBpm" to hrLimitDefaultBpm,
            "hrMinSamplesPerMinute" to hrMinSamplesPerMinute,
            "hrIrregularJumpBpm" to hrIrregularJumpBpm,
            "hrIrregularJumpCount" to hrIrregularJumpCount,
            "samePhraseMaxCount" to samePhraseMaxCount,
        )

    private fun ratios(): List<Pair<String, Double>> =
        listOf(
            "cadenceDropRatio" to cadenceDropRatio,
            "paceSlowdownRatio" to paceSlowdownRatio,
            "hrLimitFactor" to hrLimitFactor,
            "hrUntrustedShare" to hrUntrustedShare,
            "driftSimilarPaceRatio" to driftSimilarPaceRatio,
            "driftHrRiseRatio" to driftHrRiseRatio,
        )

    companion object {
        private val VERSION_FORMAT = Regex("""fatigue-\d+\.\d+\.\d+""")

        /** `shared/rules/fatigue-rules.json` 값. */
        val DEFAULT =
            FatigueRuleSet(
                version = FatigueRulesJson.VERSION,
                warmupExcludeMs = FatigueRulesJson.WARMUP_EXCLUDE_MS,
                baselineWindowMs = FatigueRulesJson.BASELINE_WINDOW_MS,
                baselineMinWindows = FatigueRulesJson.BASELINE_MIN_WINDOWS,
                minEvaluableMovingMs = FatigueRulesJson.MIN_EVALUABLE_MOVING_MS,
                cadenceDropRatio = FatigueRulesJson.CADENCE_DROP_RATIO,
                paceSlowdownRatio = FatigueRulesJson.PACE_SLOWDOWN_RATIO,
                instabilityRangeMultiplier = FatigueRulesJson.INSTABILITY_RANGE_MULTIPLIER,
                instabilityWindowMs = FatigueRulesJson.INSTABILITY_WINDOW_MS,
                instabilityBaselineFloorSecPerKm = FatigueRulesJson.INSTABILITY_BASELINE_FLOOR_SEC_PER_KM,
                persistMs = FatigueRulesJson.PERSIST_MS,
                sensitivePersistMs = FatigueRulesJson.SENSITIVE_PERSIST_MS,
                noGapPersistMultiplier = FatigueRulesJson.NO_GAP_PERSIST_MULTIPLIER,
                spikeIgnoreMs = FatigueRulesJson.SPIKE_IGNORE_MS,
                signalCloseMs = FatigueRulesJson.SIGNAL_CLOSE_MS,
                evaluationTickMs = FatigueRulesJson.EVALUATION_TICK_MS,
                cadenceMissingMs = FatigueRulesJson.CADENCE_MISSING_MS,
                hrLimitFactor = FatigueRulesJson.HR_LIMIT_FACTOR,
                hrLimitDefaultBpm = FatigueRulesJson.HR_LIMIT_DEFAULT_BPM,
                overloadPersistMs = FatigueRulesJson.OVERLOAD_PERSIST_MS,
                stopAdviceOverloadMs = FatigueRulesJson.STOP_ADVICE_OVERLOAD_MS,
                hrGapMs = FatigueRulesJson.HR_GAP_MS,
                hrMinSamplesPerMinute = FatigueRulesJson.HR_MIN_SAMPLES_PER_MINUTE,
                hrIrregularJumpBpm = FatigueRulesJson.HR_IRREGULAR_JUMP_BPM,
                hrIrregularJumpCount = FatigueRulesJson.HR_IRREGULAR_JUMP_COUNT,
                hrUntrustedShare = FatigueRulesJson.HR_UNTRUSTED_SHARE,
                driftSimilarPaceRatio = FatigueRulesJson.DRIFT_SIMILAR_PACE_RATIO,
                driftHrRiseRatio = FatigueRulesJson.DRIFT_HR_RISE_RATIO,
                speechDeadlineMs = FatigueRulesJson.SPEECH_DEADLINE_MS,
                samePhraseIntervalMs = FatigueRulesJson.SAME_PHRASE_INTERVAL_MS,
                samePhraseMaxCount = FatigueRulesJson.SAME_PHRASE_MAX_COUNT,
                walkAdviceAfterMs = FatigueRulesJson.WALK_ADVICE_AFTER_MS,
                walkAdviceDurationMs = FatigueRulesJson.WALK_ADVICE_DURATION_MS,
                intervalBaselineMs = FatigueRulesJson.INTERVAL_BASELINE_MS,
                intervalTransitionExcludeMs = FatigueRulesJson.INTERVAL_TRANSITION_EXCLUDE_MS,
                frameMs = FatigueRulesJson.FRAME_MS,
            )
    }
}
