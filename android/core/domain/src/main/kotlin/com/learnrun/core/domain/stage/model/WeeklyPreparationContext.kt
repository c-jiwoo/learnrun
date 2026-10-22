package com.learnrun.core.domain.stage.model

/**
 * 저장소가 읽은 주간 평가 입력. [weeklyFrequency]는 저장된 프로필의 적용 빈도다.
 * [guide]는 Clock의 현재 시간대로 계산한 이번 주 조회 결과이며, 없을 때만 새로 만든다.
 * 기존 guide의 빈도·배치·인정 기록은 프로필 값으로 덮어쓰지 않는다.
 */
data class WeeklyPreparationContext(
    val weeklyFrequency: Int,
    val guide: WeeklyRunGuide? = null,
    val cursor: StageRuleCursor? = null,
    // 없으면 기존 주간 평가만 수행한다. cursor와 무관하게 설정·예약 변경부터 평가한다.
    val replacement: ReplacementPreparationContext? = null,
)
