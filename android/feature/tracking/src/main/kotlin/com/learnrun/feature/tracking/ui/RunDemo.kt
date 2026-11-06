package com.learnrun.feature.tracking.ui

/**
 * 달리기 화면이 보이지만 006 snapshot에는 아직 없는 값. null로 넘기면 [RunDemo.extras]를 쓴다.
 *
 * @param streakSegment 지금 연속 구간 번호(1부터).
 * @param streakGoalMs 한 번에 이어 달려야 하는 목표 시간. 시간 축 남은 시간과 더해 이어 달린 시간을 구한다.
 * @param bestStreakMs 이번 달리기 최고 연속. null이면 지금 연속 구간 값을 쓴다.
 * @param pausedForMs 멈춘 지 지난 시간.
 */
data class RunExtras(
    val streakSegment: Int,
    val streakGoalMs: Long,
    val bestStreakMs: Long? = null,
    val pausedForMs: Long,
)

// 테스트용 값. 006 spec이 연속 구간·멈춘 시각을 snapshot에 만들면 지운다. 1km 구간 페이스는 017에서 실측 경로로 바꿨다.
object RunDemo {
    private const val MINUTE_MS = 60_000L

    val extras =
        RunExtras(
            streakSegment = 1,
            streakGoalMs = 22 * MINUTE_MS,
            pausedForMs = 42_000,
        )
}
