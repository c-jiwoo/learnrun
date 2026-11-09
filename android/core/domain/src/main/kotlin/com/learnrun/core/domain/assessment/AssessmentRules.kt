package com.learnrun.core.domain.assessment

/**
 * 003 측정·추천의 초안 값(research R16). 값이 바뀌면 spec 개정 → 이 상수 → golden fixture 순서로 고친다.
 * 사다리 증가분·축별 범위는 004 값이라 여기 두지 않고 [com.learnrun.core.domain.stage.LadderRules]에서 읽는다.
 */
object AssessmentRules {
    // 규칙이 바뀌면 올린다. 측정 계획에 함께 남긴다.
    const val RULES_VERSION = "003-assessment-2"

    // FR-001: 처음 달려요는 달리기 1분·걷기 1분을 번갈아 한다.
    const val WALK_RUN_RUN_MS = 60_000L
    const val WALK_RUN_WALK_MS = 60_000L

    // FR-002: 안전 상한. 경과 시간 기준이다.
    const val SAFETY_LIMIT_NEW_MS = 30L * 60_000
    const val SAFETY_LIMIT_OTHER_MS = 90L * 60_000

    // FR-006: 멈춘 상태가 이만큼 이어지면 멈춘 시점에 끝낸다.
    const val STOP_END_MS = 20_000L

    // FR-009·research R5: 앱 종료 공백이 이 이하면 이어서 잰다. 넘으면 APP_EXIT.
    const val APP_GAP_CONTINUE_MS = 20_000L

    // FR-009 무효 기준. 2026-11-06 개편으로 이동 시간 기준을 3분에서 10분으로 올렸다.
    const val MIN_MOVING_MS = 10L * 60_000
    const val MIN_DISTANCE_METERS = 300.0
    const val POOR_GPS_RATIO = 0.5

    // research R6: 006이 신호 불량 수치를 정하기 전 임시 기준(005 GPS 잡힘 기준과 같다).
    const val POOR_GPS_ACCURACY_METERS = 20.0

    // FR-012: 1단계 목표 비율. 시간·거리는 측정값의 80%, 기록 줄이기는 예상 기록의 105%.
    const val RECOMMEND_RATIO = 0.8
    const val RECORD_MARGIN_RATIO = 1.05

    // FR-012: 체감 강도가 이 범위면 한 칸 쉽게 잡는다.
    val EASE_EXERTION: IntRange = 4..5
    val EXERTION_SCALE: IntRange = 1..5

    // FR-013: 목표 페이스 범위는 편한 페이스 ±15초/km.
    const val PACE_RANGE_SEC_PER_KM = 15.0

    // FR-021: 마지막 유효 측정 뒤 무효가 이만큼 이어지면 안내를 강조한다.
    const val INVALID_STREAK_EMPHASIS = 3

    // research R8: 표시·저장 단위. 시간은 분 내림, 거리는 10m 내림, 기록은 초 올림.
    const val DURATION_UNIT_MS = 60_000L
    const val DISTANCE_UNIT_METERS = 10.0
    const val RECORD_UNIT_MS = 1_000L
}
