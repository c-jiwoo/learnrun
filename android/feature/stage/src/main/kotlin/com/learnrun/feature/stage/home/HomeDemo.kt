package com.learnrun.feature.stage.home

import androidx.compose.runtime.Immutable
import java.time.LocalDate

/** 홈 위 줄의 누적 경험치와 연속 주. */
@Immutable
data class HomeProgress(
    val xp: Int,
    val streakWeeks: Int,
)

// 테스트용 값. 012 spec이 실제 데이터를 만들면 지운다.
// 홈이 아직 받지 못하는 값(XP·연속 주·단계별 이번 주 깃발·보상 XP·통과 기준·지난 단계 통과일)을 한곳에 모았다.
// 화면 파라미터가 null이면 이 값을 쓴다. 판정 기준·통과일은 004·011이 홈으로 넘기면 함께 지운다.
internal object HomeDemo {
    val progress = HomeProgress(xp = 1_240, streakWeeks = 4)

    /** 단계별 이번 주 달린 횟수(깃발). 비어 있으면 깃발을 달지 않는다. */
    val weekFlags: Map<Int, Int> = emptyMap()

    /** 첫 측정을 마치면 받는 XP. */
    const val FIRST_MEASUREMENT_XP = 10

    /** 기록 유지·낮은 단계 회차를 끝까지 달리면 받는 XP. */
    const val MAINTENANCE_XP = "+10"

    /** 기록 도전 회차 XP 범위. */
    const val CHALLENGE_XP = "+10~20"

    /** 기록 도전 통과 기준: 페이스 범위 안에서 달린 시간 비율(%). */
    const val PASS_PERCENT = 70

    /** 지난 단계를 통과한 날. 단계마다 기록이 없어 모두 같은 날로 보여 준다. */
    val passedOn: LocalDate = LocalDate.of(2026, 10, 17)
}
