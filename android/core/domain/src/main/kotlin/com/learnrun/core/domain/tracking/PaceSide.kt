package com.learnrun.core.domain.tracking

import com.learnrun.core.domain.model.PaceRange
import kotlin.math.roundToLong

/**
 * 페이스가 목표 범위의 어느 쪽인지. 화면이 페이스와 범위를 초 단위로 반올림해 보이므로(7'43", 7'31"~8'01")
 * 판정도 같은 반올림 값으로 해서, 화면에 경계와 같은 값으로 보이면 범위 안이다(S15P31E104-574).
 */
fun paceSide(
    paceSecPerKm: Double,
    target: PaceRange,
): PaceState {
    // 값이 아니면(NaN·무한) 반올림이 0이 돼 빠름으로 판정되므로 예전 비교처럼 범위 안으로 둔다.
    if (!paceSecPerKm.isFinite()) return PaceState.IN_RANGE
    val pace = paceSecPerKm.roundToLong()
    return when {
        pace < target.fastSecPerKm.roundToLong() -> PaceState.FAST
        pace > target.slowSecPerKm.roundToLong() -> PaceState.SLOW
        else -> PaceState.IN_RANGE
    }
}

/**
 * 확정 상태가 [state]일 때 범위 끝까지 몇 초를 늦추거나 당겨야 하는지. 지금 페이스가 실제로 그쪽 경계 밖일 때만 값을 주고,
 * 확정 상태는 빠름인데 지금은 이미 범위 안이거나 느린 경우처럼 방향이 맞지 않으면 null이다(S15P31E104-574).
 */
fun paceGapSeconds(
    paceSecPerKm: Double,
    target: PaceRange,
    state: PaceState?,
): Long? {
    if (!paceSecPerKm.isFinite()) return null
    val pace = paceSecPerKm.roundToLong()
    return when (state) {
        PaceState.FAST -> (target.fastSecPerKm.roundToLong() - pace).takeIf { it > 0 }
        PaceState.SLOW -> (pace - target.slowSecPerKm.roundToLong()).takeIf { it > 0 }
        else -> null
    }
}
