# 012 검증 결과

quickstart.md 시나리오별 결과를 남긴다(T076·T077). 확인 일시는 KST다.

## 요약

- 확인 일시: 2026-10-23, 브랜치 `012-streak-xp-notifications/p7`(origin/dev `632a95ff` 위에 u4까지 merge)
- 자동 테스트: 각 task를 끝낼 때 그 task의 테스트와 영향받는 모듈 테스트를 돌려 통과했다. p7에서 돌린 전체 회귀(서버 `./gradlew test`, Android core:domain·core:data·feature·app)는 작업 PC 메모리 부족으로 중간에 멈췄다.
  - 멈추기 전 Android `core:data` 606개 중 11개가 실패했다. 004 `ClockTickerTest`·`ObserveTodayRunPlanTest`가 보낸 시각 변경 broadcast를 012 `RescheduleReceiver`(`@AndroidEntryPoint`)가 받아 예외를 낸 회귀였다. T081로 고친 뒤 두 클래스(12·30개)와 `ReminderAlarmRobolectricTest`(5개)는 통과했다.
  - 전체 회귀는 메모리가 넉넉할 때 다시 돌려야 한다.
- 실기기·debug 앱 확인: 하지 않음. 이 작업 환경에 Android 기기·에뮬레이터가 없고, quickstart가 쓰는 debug 메뉴("다음 알람 즉시 실행", 고정 Clock, "다른 기기에서 저장")도 아직 없다. 그래서 T076은 하지 않았고 T077은 끝내지 않았다.
- 결과 표기
  - **자동**: 같은 규칙을 단위·Robolectric·embedded PostgreSQL 테스트로 확인했다. 기기 화면·알람 타이밍은 보지 않았다.
  - **일부**: 규칙 일부만 자동 테스트로 봤다.
  - **미확인**: 실기기·debug 앱·사용자 검증이 있어야 하거나 이 경우만 보는 테스트가 없다.

## XP

| # | 결과 | 근거 | 남은 확인 |
| --- | --- | --- | --- |
| 1 | 자동 | `XpRulesTest`, `XpRulesContractCasesTest`(앱), `XpRulesContractTest`(서버, 같은 `shared/engagement/xp-rule-cases.json`), `XpAwardServiceIntegrationTest` | debug 앱 샘플 주입 |
| 2 | 자동 | `XpAwardLatencyTest`(판정 확정 1초 안 PROVISIONAL 행), `XpRepositoryXpSourceTest` | 결과 화면 표시 |
| 3 | 자동 | `XpRulesTest` 도전 통과 보너스 | |
| 4 | 자동 | `XpRulesTest` `promotionApplied=false` 보너스 없음 | |
| 5 | 자동 | `XpRulesTest`, `TotalXpDisplayTest` | |
| 6 | 자동 | `XpRulesTest` 미완료 0, `XpRepositoryXpSourceTest` 행 없음이면 표시 없음 | 결과 화면 표시 |
| 7 | 자동 | `XpAwardServiceIntegrationTest`(같은 run 여러 번 sync해도 1행), `XpAwardSyncPartTest`(PROVISIONAL→CONFIRMED) | 두 기기 |
| 8 | 자동 | `XpRulesTest` 측정 유효·무효·앱 종료·권한 회수 | 주간 완료 수·연속 기록 제외는 004 완료 수를 그대로 써서 012 테스트가 따로 없다 |
| 9 | 일부 | `XpAwardWriterTest`(같은 run 다시 불러도 행이 늘지 않음). 사다리 교체 샘플로 본 테스트는 없다 | debug 앱 `LADDER_REPLACED` |

## 연속 기록

| # | 결과 | 근거 | 남은 확인 |
| --- | --- | --- | --- |
| 10 | 자동 | `StreakCalculatorTest`, `StreakEvaluatorTest` | debug 고정 Clock |
| 11 | 자동 | `StreakCalculatorTest` | |
| 11a | 자동 | `StreakEvaluatorTest`(판정 확정 즉시 증가, 일요일 뒤 다시 늘지 않음), `StreakDisplayTest` | 결과 화면에 연속 표시가 없는지 화면 확인 |
| 12 | 자동 | `StreakDisplayTest`, `TotalXpDisplayTest` | 004 화면 숫자와 나란히 비교 |
| 12a | 자동 | `GoalCardStateTest`, `WeeklyGoalCardTest` | 홈 화면, 알림 켜짐 문구(T070 연결) |
| 13 | 미확인 | 012는 004 인정 완료 수를 그대로 읽어 도전 실패 샘플로 본 테스트가 없다 | debug 앱 |
| 14 | 일부 | `StreakCalculatorTest`(최고 기록을 줄이지 않음, 첫 사다리 적용 주 이전은 판정하지 않음) | debug 앱 `LADDER_REPLACED` |
| 15 | 자동 | `StreakCalculatorTest` 수요일 빈도 3→4 | |
| 16 | 자동 | `StreakLateArrivalTest` | |
| 17 | 자동 | `StreakLateArrivalTest` FINAL 유지 | |
| 18 | 자동 | `StreakLateArrivalTest` 일요일 23:50 시작 | |
| 19 | 자동 | `StreakCalculatorTest` 3주 꺼 둔 뒤 순서대로 판정·두 주 건너뛰면 0 | 앱 재실행 |
| 20 | 자동 | `StreakLateArrivalTest` 시간대 변경 | |
| 21 | 자동 | `StreakWeekMergeServiceIntegrationTest` | |
| 22 | 자동 | `StreakWeekMergeServiceIntegrationTest` `RUNS_NOT_SYNCED` | 앱 `PENDING_SERVER` 재전송은 기기에서 |
| 23 | 자동 | `StreakLateArrivalTest` 서버에 아직 없는 run | |

## 알림

| # | 결과 | 근거 | 남은 확인 |
| --- | --- | --- | --- |
| 24 | 자동 | `ReminderPlannerDecideTest`, `ReminderCopyRuleTest`, `ReminderAlarmRobolectricTest` | 실기기 07:00 표시 |
| 25 | 자동 | `ReminderPlannerDecideTest` 사유 순서 | |
| 26 | 자동 | `LookbackFinderTest`, `ReminderCopyRuleTest`, `ReminderAlarmRobolectricTest`(action button 없음) | |
| 27 | 자동 | `LookbackFinderTest` 없는 날짜 | |
| 28 | 자동 | `LookbackFinderTest` 합계 | |
| 29 | 자동 | `ReminderPlannerNextTest` 권한 없음, `NotificationSettingsScreenTest` 권한 안내 | API 33 기기 거절 |
| 30 | 자동 | `PreRunReminderEntryTest` | 알림 탭 |
| 31 | 자동 | `ReminderPlannerDecideTest` `SKIPPED_ALREADY_SENT`, `ReminderLogSyncIntegrationTest` 두 행 | |
| 32 | 자동 | `ReminderPlannerDecideTest`·`ReminderPlannerNextTest` WEEK_DONE, `NotificationSettingsScreenTest` 안내 | |
| 33 | 자동 | `ReminderPlannerNextTest` 다음 주 첫 선택 요일 | |
| 34 | 자동 | `ReminderPlannerDecideTest` 사유 순서, `ReminderPlannerNextTest` 스테이지 없음 | |
| 35 | 자동 | `ReminderAlarmRobolectricTest` 부팅 뒤 다음 선택 요일로 재예약 | 실기기 전원 끄기 |
| 36 | 자동 | `ReminderPlannerDecideTest` `MISSED_LATE`(60분 초과) | |
| 37 | 미확인 | | T076 실기기 지연 분포 |
| 38 | 자동 | `NotificationSettingsRepositoryTest`(다른 기기 저장을 받으면 다시 예약), `NotificationSettingsIntegrationTest`(마지막 저장 기기), `ReminderPlannerNextTest` `NOT_NOTIFICATION_DEVICE` | 두 기기 |
| 38a | 미확인 | | 두 기기 |
| 39 | 자동 | `EngagementSessionCleanupTest`(토큰이 지워지면 예약 취소·표시 알림 제거), `EngagementAccountPurgeIntegrationTest`(서버 표 정리) | 두 기기 |

## 알림 설정

| # | 결과 | 근거 | 남은 확인 |
| --- | --- | --- | --- |
| 40 | 자동 | `NotificationSettingsScreenTest` 첫 진입 | |
| 41 | 자동 | `RunReminderPromptTest` 건너뛰기·꺼진 채 다음 | 002 온보딩 graph 연결(002 소유) |
| 42 | 자동 | `RunReminderPromptTest` 매일, `NotificationSettingsRepositoryTest` 저장 | |
| 43 | 자동 | `ReminderPreviewBuilderTest`, `NotificationSettingsScreenTest` 다음 알림·미리보기 | |
| 43a | 자동 | `ReminderPreviewBuilderTest`, `NotificationSettingsScreenTest` | |
| 44 | 자동 | `ReminderAlarmRobolectricTest` PendingIntent 1개 | |
| 45 | 자동 | `NotificationSettingsRepositoryTest` 끄기, `ReminderPlannerNextTest` DISABLED | |
| 46 | 자동 | `NotificationSettingsRepositoryTest`, `NotificationSettingsScreenTest`, `RunReminderPromptTest`, `NotificationSettingsIntegrationTest` 422 | |
| 47 | 자동 | `NotificationSettingsIntegrationTest`, `NotificationSettingsRepositoryTest` 서버 값 받기 | 두 기기 |
| 48 | 자동 | `RunReminderPromptTest`(권한 결과와 무관하게 켬 저장은 "다음"에서만) | 실기기 |
| 49 | 미확인 | | 사용자 검증 5명 |

## 지표

`server/src/main/resources/engagement/metrics.sql`은 `EngagementMetricsSqlTest`로 현재 스키마에서 실행되는지만 확인했다. 값은 운영 데이터가 쌓인 뒤 본다.

## 확인하지 못한 테스트

- `StageHomeScreenTest`(004 홈 slot)는 androidTest라 기기가 없어 돌리지 못했다.
