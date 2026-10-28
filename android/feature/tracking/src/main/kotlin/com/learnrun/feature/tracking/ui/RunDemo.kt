package com.learnrun.feature.tracking.ui

import com.learnrun.core.domain.interval.SegmentKind

/**
 * 달리기 화면이 보이지만 006 snapshot에는 아직 없는 값. null로 넘기면 [RunDemo.extras]를 쓴다.
 *
 * @param streakSegment 지금 연속 구간 번호(1부터).
 * @param streakGoalMs 한 번에 이어 달려야 하는 목표 시간. 시간 축 남은 시간과 더해 이어 달린 시간을 구한다.
 * @param bestStreakMs 이번 달리기 최고 연속. null이면 지금 연속 구간 값을 쓴다.
 * @param pausedForMs 멈춘 지 지난 시간.
 * @param kilometerPaces 펼친 지도에 띄울 1km 구간 페이스(초/km). 1km부터 차례로.
 * @param nextSegment 인터벌 다음 구간 한 줄.
 * @param nextSegmentLimit 다음 구간 페이스 상한.
 * @param segmentMinutes 인터벌 구간 종류별 길이(분).
 */
data class RunExtras(
    val streakSegment: Int,
    val streakGoalMs: Long,
    val bestStreakMs: Long? = null,
    val pausedForMs: Long,
    val kilometerPaces: List<Double>,
    val nextSegment: String,
    val nextSegmentLimit: String,
    val segmentMinutes: Map<SegmentKind, Int>,
)

// 테스트용 값. 006 spec이 연속 구간·멈춘 시각·1km 구간 페이스를 snapshot에 만들면 지운다.
// 인터벌 다음 구간·구간 길이는 007 spec이 IntervalView에 실으면 지운다.
object RunDemo {
    private const val MINUTE_MS = 60_000L

    val extras =
        RunExtras(
            streakSegment = 1,
            streakGoalMs = 22 * MINUTE_MS,
            pausedForMs = 42_000,
            kilometerPaces = listOf(469.0, 473.0),
            nextSegment = "천천히 2분 · 걸어도 괜찮아요",
            nextSegmentLimit = "상한 없음",
            segmentMinutes =
                mapOf(
                    SegmentKind.WARMUP to 5,
                    SegmentKind.FAST to 1,
                    SegmentKind.RECOVERY to 2,
                    SegmentKind.COOLDOWN to 3,
                ),
        )
}
