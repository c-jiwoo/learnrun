package com.learnrun.feature.interval.run

import com.learnrun.core.domain.interval.SegmentKind

/** 구간 띠 한 칸. [minutes]만큼 폭을 차지한다. */
data class IntervalStripSegment(
    val kind: SegmentKind,
    val minutes: Int,
)

// 테스트용 값. 007 spec이 IntervalView에 오늘 구간 목록을 실으면 지운다.
object IntervalDemo {
    private const val WARMUP_MINUTES = 5
    private const val FAST_MINUTES = 1
    private const val RECOVERY_MINUTES = 2
    private const val COOLDOWN_MINUTES = 3
    private const val ROUNDS = 6

    /** 워밍업 5분 → (빠르게 1분 + 천천히 2분) × 6 → 쿨다운 3분 = 26분. */
    val segments: List<IntervalStripSegment> =
        buildList {
            add(IntervalStripSegment(SegmentKind.WARMUP, WARMUP_MINUTES))
            repeat(ROUNDS) {
                add(IntervalStripSegment(SegmentKind.FAST, FAST_MINUTES))
                add(IntervalStripSegment(SegmentKind.RECOVERY, RECOVERY_MINUTES))
            }
            add(IntervalStripSegment(SegmentKind.COOLDOWN, COOLDOWN_MINUTES))
        }
}
