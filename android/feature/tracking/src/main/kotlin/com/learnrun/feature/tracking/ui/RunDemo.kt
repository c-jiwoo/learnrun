package com.learnrun.feature.tracking.ui

/**
 * 달리기 화면이 보이지만 006 snapshot에는 아직 없는 값. null로 넘기면 [RunDemo.extras]를 쓴다.
 *
 * @param streakSegment 지금 연속 구간 번호(1부터).
 * @param pausedForMs 멈춘 지 지난 시간.
 */
data class RunExtras(
    val streakSegment: Int,
    val pausedForMs: Long,
)

// 테스트용 값. 006 spec이 연속 구간·멈춘 시각을 snapshot에 만들면 지운다. 1km 구간 페이스는 017에서 실측 경로로 바꿨다.
object RunDemo {
    val extras =
        RunExtras(
            streakSegment = 1,
            pausedForMs = 42_000,
        )
}
