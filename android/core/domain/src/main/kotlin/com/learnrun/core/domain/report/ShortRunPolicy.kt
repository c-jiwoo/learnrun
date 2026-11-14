package com.learnrun.core.domain.report

import com.learnrun.core.domain.fatigue.FatigueRulesJson
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.Tracking
import com.learnrun.core.domain.model.run.TrackingEndReason

/** 짧은 기록 기준. 값의 원본은 [ReportRuleSet]의 `minDistanceMeters`·`minMovingMs`이고 기본값도 [ReportRuleSet.Default]다. */
data class ShortRunRules(
    val minDistanceMeters: Double = ReportRuleSet.Default.minDistanceMeters.toDouble(),
    val minMovingMs: Long = ReportRuleSet.Default.minMovingMs,
) {
    companion object {
        val DEFAULT = from(ReportRuleSet.Default)

        fun from(set: ReportRuleSet): ShortRunRules =
            ShortRunRules(minDistanceMeters = set.minDistanceMeters.toDouble(), minMovingMs = set.minMovingMs)
    }
}

/**
 * 짧은 기록 전송 보류 대상(FR-006, research 15절). 006 종료 저장이 이 값으로 001 `RunRepository.finish`의 `holdUpload`를 정한다.
 * 거리 또는 이동 시간이 기준 미만이면 보류한다. 기준과 같으면 짧은 기록이 아니다.
 * 004가 배치한 목표를 채운 기록(`completed == true`), 측정(003 유효 기준을 따름), 시작 실패는 보류하지 않는다.
 * "워치만" 기록은 006 종료 저장을 거치지 않아 이 판단을 하지 않는다(013이 정하기 전까지 임시).
 */
object ShortRunPolicy {
    fun shouldHold(
        kind: RunKind,
        tracking: Tracking,
        rules: ShortRunRules = ShortRunRules.DEFAULT,
    ): Boolean =
        when {
            tracking.inProgress -> false
            kind == RunKind.ASSESSMENT -> false
            tracking.trackingEndReason == TrackingEndReason.START_FAILED -> false
            tracking.completed == true -> false
            else -> isShort(tracking, rules)
        }

    /**
     * 저장하지 않을 기록(FR-006, 2026-11-06). 이동 시간이 워밍업(008 `warmupExcludeMs`, 3분)에 못 미치면 006 종료 저장 직후 로컬에서 지우고
     * 결과 화면 대신 홈으로 돌아간다. 측정·004 목표를 채운 기록·시작 실패는 [shouldHold]와 같은 이유로 예외다.
     * 거리만 짧은 기록(0.5km 미만, 이동 3분 이상)은 그대로 보류하고 결과 화면에서 저장 여부를 묻는다.
     */
    fun shouldDiscard(
        kind: RunKind,
        tracking: Tracking,
        belowMovingMs: Long = DISCARD_BELOW_MOVING_MS,
    ): Boolean =
        when {
            tracking.inProgress -> false
            tracking.trackingEndReason == TrackingEndReason.START_FAILED -> false
            tracking.completed == true -> false
            else -> discardsBeforeGoal(kind, tracking.movingMs, belowMovingMs)
        }

    /**
     * 목표 전에 지금 끝내면 [shouldDiscard]가 지우는지. 006 종료 확인 카드가 저장 여부 안내에 쓴다(S15P31E104-575).
     * 달리는 중에는 시작 실패·목표 달성 예외에 걸리지 않으므로 종목과 이동 시간만 본다.
     */
    fun discardsBeforeGoal(
        kind: RunKind,
        movingMs: Long,
        belowMovingMs: Long = DISCARD_BELOW_MOVING_MS,
    ): Boolean = kind != RunKind.ASSESSMENT && movingMs < belowMovingMs

    /** 워밍업과 같은 3분. 사용자 결정(2026-11-06)으로 008 워밍업 제외 시간을 그대로 쓴다. */
    val DISCARD_BELOW_MOVING_MS: Long = FatigueRulesJson.WARMUP_EXCLUDE_MS

    /** 거리·이동 시간만 본 짧은 기록 여부. 결과 화면의 "워치만" 짧은 기록 판단에도 쓴다. */
    fun isShort(
        tracking: Tracking,
        rules: ShortRunRules = ShortRunRules.DEFAULT,
    ): Boolean = tracking.distanceMeters < rules.minDistanceMeters || tracking.movingMs < rules.minMovingMs
}
