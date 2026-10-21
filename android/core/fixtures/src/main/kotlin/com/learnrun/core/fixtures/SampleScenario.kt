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
    INTERVAL("인터벌 구간·조정 내역·멈춤 제외 구간"),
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
}
