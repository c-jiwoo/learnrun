package com.learnrun.core.domain.report

import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.Tracking
import com.learnrun.core.domain.model.run.TrackingEndReason

/** 짧은 기록 기준(research 13절 초안 값, `report-rules.json`의 `minDistanceMeters`·`minMovingMs`). P2 `ReportRuleSet`이 생기면 그 값으로 만든다. */
data class ShortRunRules(
    val minDistanceMeters: Double = 500.0,
    val minMovingMs: Long = 180_000,
) {
    companion object {
        val DEFAULT = ShortRunRules()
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

    /** 거리·이동 시간만 본 짧은 기록 여부. 결과 화면의 "워치만" 짧은 기록 판단에도 쓴다. */
    fun isShort(
        tracking: Tracking,
        rules: ShortRunRules = ShortRunRules.DEFAULT,
    ): Boolean = tracking.distanceMeters < rules.minDistanceMeters || tracking.movingMs < rules.minMovingMs
}
