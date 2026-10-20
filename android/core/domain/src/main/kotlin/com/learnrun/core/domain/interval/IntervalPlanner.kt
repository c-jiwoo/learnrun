package com.learnrun.core.domain.interval

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.common.flatMap
import com.learnrun.core.domain.common.validated
import com.learnrun.core.domain.common.validationFailure
import com.learnrun.core.domain.model.Experience
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.IntervalVariant
import com.learnrun.core.domain.model.run.RunKind
import kotlin.math.roundToInt

/**
 * 시작 전 인터벌 구성을 만든다(contracts/interval-plan.md, research 3·4·5절).
 * 005 시작 화면 ViewModel이 종류 INTERVAL을 고르면 불러 `IntervalPlanSection`에 넘긴다. 같은 입력은 같은 구성을 낸다.
 */
object IntervalPlanner {
    /**
     * 이번에 고른 종류가 INTERVAL이 아니면 NOT_INTERVAL, 워치만이면 WATCH_ONLY_NOT_ALLOWED로 거절한다(FR-007).
     * 휴대폰+워치면 심박 기준이 있어야 하고, 아니면 없어야 한다.
     */
    fun build(
        input: IntervalPlanInput,
        config: IntervalRuleConfig = IntervalRuleConfig.DEFAULT,
    ): DomainResult<IntervalPlan> {
        if (input.selectedKind != RunKind.INTERVAL) return validationFailure(IntervalValidationCodes.NOT_INTERVAL, "selectedKind")
        if (input.mode == RunMode.WATCH) return validationFailure(IntervalValidationCodes.WATCH_ONLY_NOT_ALLOWED, "mode")
        return input.validate().flatMap { plan(it, config).validate() }
    }

    private fun plan(
        input: IntervalPlanInput,
        config: IntervalRuleConfig,
    ): IntervalPlan {
        val variant = if (input.experience == Experience.NEW) IntervalVariant.WALK_RUN else IntervalVariant.DEFAULT
        val fastPace = fastPace(variant, input.stageTargetPace, config)
        val fastHeartRate = input.heartRateBasis?.let { heartRateZone(it.maxHeartRate, config.fastHeartRateZone) }
        val recoveryHeartRate = input.heartRateBasis?.let { heartRateZone(it.maxHeartRate, config.recoveryHeartRateZone) }

        fun segment(
            index: Int,
            kind: SegmentKind,
        ): IntervalSegmentPlan {
            val heartRate =
                when (kind) {
                    SegmentKind.FAST -> fastHeartRate
                    SegmentKind.RECOVERY -> recoveryHeartRate
                    else -> null
                }
            return IntervalSegmentPlan(
                index = index,
                kind = kind,
                plannedMs = config.plannedMs(kind),
                targetPace = if (kind == SegmentKind.FAST) fastPace else null,
                targetHeartRateMin = heartRate?.first,
                targetHeartRateMax = heartRate?.last,
            )
        }

        val segments =
            buildList {
                add(segment(size, SegmentKind.WARMUP))
                repeat(config.repetitions) {
                    add(segment(size, SegmentKind.FAST))
                    add(segment(size, SegmentKind.RECOVERY))
                }
                add(segment(size, SegmentKind.COOLDOWN))
            }
        return IntervalPlan(
            variant = variant,
            source = input.source,
            stageTargetPace = input.stageTargetPace,
            heartRateBasis = input.heartRateBasis,
            segments = segments,
            ruleVersion = config.ruleVersion,
        )
    }

    // FR-003·004: 기본은 양쪽을 당기고 폭을 유지한다. 빠른 쪽은 하한에서 자른다. 걷기·달리기는 스테이지 범위 그대로다.
    private fun fastPace(
        variant: IntervalVariant,
        stage: PaceRange,
        config: IntervalRuleConfig,
    ): PaceRange {
        if (variant == IntervalVariant.WALK_RUN) return stage
        val offset = config.fastPaceOffsetSecPerKm.toDouble()
        val fast = maxOf(stage.fastSecPerKm - offset, config.fastPaceFloorSecPerKm.toDouble())
        val slow = maxOf(stage.slowSecPerKm - offset, fast)
        return PaceRange(fast, slow)
    }

    // FR-005: 최대 심박의 비율 구간을 bpm 정수로 만든다. 하한 올림·상한 내림. 부동소수 오차를 피하려고 퍼센트 정수로 계산한다.
    private fun heartRateZone(
        maxHeartRate: Int,
        zone: ClosedFloatingPointRange<Double>,
    ): IntRange {
        val lowPercent = (zone.start * PERCENT).roundToInt()
        val highPercent = (zone.endInclusive * PERCENT).roundToInt()
        val low = (maxHeartRate * lowPercent + PERCENT - 1) / PERCENT
        val high = maxHeartRate * highPercent / PERCENT
        return low..high
    }

    private fun IntervalRuleConfig.plannedMs(kind: SegmentKind): Long =
        when (kind) {
            SegmentKind.WARMUP -> warmupMs
            SegmentKind.FAST -> fastMs
            SegmentKind.RECOVERY -> recoveryMs
            SegmentKind.COOLDOWN -> cooldownMs
        }

    private fun IntervalPlanInput.validate(): DomainResult<IntervalPlanInput> =
        validated {
            atLeast(selectedStageNumber, 1, "selectedStageNumber")
            nested("stageTargetPace", stageTargetPace.validate())
            if (mode == RunMode.PHONE_WATCH) {
                required(heartRateBasis, "heartRateBasis")
            } else {
                absent(heartRateBasis, "heartRateBasis")
            }
            heartRateBasis?.let { nested("heartRateBasis", it.validate()) }
        }

    private const val PERCENT = 100
}
