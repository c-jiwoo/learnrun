package com.learnrun.core.fixtures

/** android-interfaces.md `샘플 기록 생성기` 표의 시나리오. [description]은 debug 주입 메뉴에 보인다. */
enum class SampleScenario(
    val description: String,
) {
    FIRST_VALID("첫 유효 측정(기록 줄이기 축) → 첫 stage 생성"),
    INVALID_ASSESSMENT("무효 측정 → stage 없음, 체감 null"),
    MAINTENANCE("유지 달리기 통과"),
    CHALLENGE_PASS("도전 통과, 승급 한 번 반영"),
    CHALLENGE_FAIL("도전 미완료, 승급 없음"),
    FATIGUE("피로 신호와 피로 판정 요약"),
    HIGH_HEART_RATE("고심박 신호와 안전 문구"),
    WATCH_ONLY("워치만 달리기, 신호 끊김 구간"),
    NO_CADENCE("동작 권한 거절, 케이던스 없음"),
    PERMISSION_REVOKED("달리는 중 위치 권한 회수, 앱 공백 구간"),
    NO_WEIGHT("체중 미입력, 기본 체중 65kg"),
    TARGET_DISTANCE_REACHED("목표 거리 완주, 실측 기록"),
    TARGET_DISTANCE_INCOMPLETE("목표 거리 미완주, 실측 없음"),
    WEEK_BOUNDARY("일요일 밤 시작해 월요일에 끝난 run"),
    TIMEZONE_CHANGED("다른 시간대에서 시작한 run"),
    LADDER_REPLACED("재측정으로 사다리 교체"),
    OFFLINE_PENDING("미반영 run과 진행 중 run"),
    DUPLICATE_MUTATION("같은 mutationId 재전송(같은 body·다른 body)"),
    SAME_TIME_DIFFERENT_IDS("시작 시각이 같은 run 두 개"),
    CONSENT_WITHDRAWN("AI 동의 철회 전후 run"),
    CONSENT_VERSION_CHANGED("동의 문구 버전 변경, 재동의 필요"),
    RECONSENTED("새 버전에 다시 동의"),
    STAGE_WEEK_3X_FRESH("주 3회·현재 5단계·완료 0/3, 유지/유지/도전"),
    STAGE_SECOND_RUN_CHALLENGE_PASS("두 번째 도전 통과 → 현재 6단계·2/3, 다음 도전은 7단계"),
    STAGE_RECORD_PENDING("기록 줄이기 도전 종료·판정 중, 다음 달리기 선택 가능"),
    STAGE_LATE_OLD_LADDER_PASS("이전 사다리의 늦은 통과 → 완료 인정·새 사다리 승급 없음"),
    STAGE_MAX_DURATION("120분 수치 상한 도달, 도전 목표 없음"),
    STAGE_MAX_LADDER("사다리의 30번째 단계 도달, 도전 목표 없음"),
    STAGE_LOWER_SELECTION("현재 6단계에서 5단계 유지 완료 → 현재 6단계 유지·다음 선택은 현재 단계"),
    STAGE_GOAL_CHANGE_IMMEDIATE("시간 축 6단계에서 거리 목표 변경 → 다음 조회에 7단계 3.1km, 이번 주 완료 수와 기존 기록 유지"),

    // 012 연속 기록 샘플(quickstart 10~23). 지난 주 run은 끝난 시각에 이 기기에 들어온 것으로 남긴다.
    STAGE_STREAK_BROKEN_3_3_2("연속 기록: 3주 전부터 3·3·2회, 이번 주 0회 → 연속 0주·최고 2주"),
    STAGE_STREAK_4_WEEKS_THIS_WEEK_2("연속 기록: 4주 연속 3/3(지난주 세 번째는 일 23:50 시작), 이번 주 2/3 → 연속 4주"),
    STAGE_STREAK_5TH_WEEK_DONE("연속 기록: 4주 연속 뒤 이번 주 3/3(세 번째는 도전 미통과·완료 인정) → 연속 5주, 목표 달성 카드"),
    STAGE_STREAK_GAP_3_WEEKS("연속 기록: 2주 연속 3/3 뒤 3주 동안 기록 없음 → 연속 0주·최고 2주"),
    STAGE_STREAK_LADDER_REPLACED("연속 기록: 2주 연속 3/3 뒤 이번 주 재측정으로 사다리 교체·2/3 → 연속 2주·최고 2주"),
}
