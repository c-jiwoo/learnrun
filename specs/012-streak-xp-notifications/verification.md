# 012 검증 결과

quickstart.md 시나리오별 결과를 남긴다(T076·T077). 확인 일시는 KST다.

## 요약

- 확인 일시: 2026-10-23, 브랜치 `012-streak-xp-notifications/p7`(origin/dev `632a95ff` 위에 u4까지 merge)
- 자동 테스트: 각 task를 끝낼 때 그 task의 테스트와 영향받는 모듈 테스트를 돌려 통과했다. p7에서 돌린 전체 회귀(서버 `./gradlew test`, Android core:domain·core:data·feature·app)는 작업 PC 메모리 부족으로 중간에 멈췄다.
  - 멈추기 전 Android `core:data` 606개 중 11개가 실패했다. 004 `ClockTickerTest`·`ObserveTodayRunPlanTest`가 보낸 시각 변경 broadcast를 012 `RescheduleReceiver`(`@AndroidEntryPoint`)가 받아 예외를 낸 회귀였다. T081로 고친 뒤 두 클래스(12·30개)와 `ReminderAlarmRobolectricTest`(5개)는 통과했다.
  - 전체 회귀는 메모리가 넉넉할 때 다시 돌려야 한다.
- 실기기·debug 앱 확인: 하지 않음. 이 작업 환경에 Android 기기·에뮬레이터가 없고, quickstart가 쓰는 debug 메뉴("다음 알람 즉시 실행", 고정 Clock, "다른 기기에서 저장")도 아직 없다. 그래서 T076은 하지 않았고 T077은 끝내지 않았다.
- 2026-11-03에 실기기·debug 앱으로 일부 시나리오를 확인했다. 아래 "실기기 확인 — 2026-11-03" 절을 본다.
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

## 실기기 확인 — 2026-11-03 (T077 일부)

- 기기: Galaxy S24+(SM-S926N) Android 17(API 37). 앱: dev `93090d033`의 serverDebug(운영 서버 learn-run.run, 실제 계정)·fakeDebug. 확인 일시 12:30~13:57 KST. 12·48과 샘플 주입(4·9)은 16:16~16:40에 dev `eac65ca6f`(S15P31E104-424 수정 포함) serverDebug로 이어서 봤다.
- 서버 행은 서버 DB를 직접 보지 않고, 동기화 뒤 앱 Room `xp_awards.source`가 `CONFIRMED`(서버가 돌려준 행)인지와 금액으로 봤다.
- 실제 달리기는 015 시뮬레이터 "본 앱에 반영 + 지금 계정 상태"(normal-run)로 만들었다. 알람은 T087 "LR 알림 확인" 메뉴로 실행했다.
- 자동 테스트(12:30~12:33): core:domain engagement 10클래스 66건, core:data server 5클래스 15건·fake 12클래스 32건, feature:engagement 5클래스 22건 통과. 서버 `XpRulesContractTest`는 이번에 돌리지 않았다.
- T077은 남은 시나리오가 있어 완료로 바꾸지 않는다.

### XP (serverDebug, 운영 서버)

| # | 결과 | 확인 내용 |
| --- | --- | --- |
| 1 | 통과(일부) | 12:40 기록 유지 완료(그 주 11번째) → MAINTENANCE 10 `CONFIRMED`. 12:43 도전 미통과 → CHALLENGE_COMPLETE 10만. 12:45 도전 통과 → 10+보너스 10, 스테이지 4→5. 12:47 2분 50초에 중단한 기록 유지(짧은 기록 보관 후 전송) → XP 행 없음 |
| 2 | 통과 | 13:16 비행기 모드에서 기록 유지 완료 → Room `PROVISIONAL` 10, 홈 결과 카드 "+10 XP". 1초 기준은 재지 않았다 |
| 3 | 통과 | 12:45 도전 통과 lines `CHALLENGE_COMPLETE` 10 + `CHALLENGE_PASS_BONUS` 10 |
| 5 | 통과 | 도전 미통과 뒤 누적 XP 210→220, 감소 없음 |
| 6 | 통과 | 중단한 기록 유지 결과 카드 "판정 없이 보관했어요 / 목표 시간은 다 채우지 못했어요", XP 표시 없음 |
| 7 | 일부 | 13:17:30 비행기 모드 끔 → 13:17:37 같은 행이 `CONFIRMED` 10(금액 같음). 같은 run 여러 번 sync·두 번째 기기·서버 runId당 1행은 보지 않았다 |
| 8 | 일부 | 테스트 공간 샘플 `FIRST_VALID` → ASSESSMENT 10 `PROVISIONAL`, 주간 완료 수·연속 0. `INVALID_ASSESSMENT` 샘플은 endReason `APP_EXIT`라 `xp-rules.json` 제외 규칙대로 0이다. quickstart가 말하는 "무효(endReason USER) 10" 샘플은 없다 |
| 4 | 통과 | 16:37 테스트 공간 샘플 `STAGE_LATE_OLD_LADDER_PASS` → 이전 사다리(첫 측정)의 도전 run이 `PASSED`·`promotionApplied=false` → `CHALLENGE_COMPLETE` 10만, 보너스 없음. 스테이지 6 그대로 |
| 9 | 통과(일부) | 16:39 테스트 공간 샘플 `LADDER_REPLACED` → 교체 전 사다리의 측정·기록 유지 run XP 10·10이 교체 뒤에도 그대로 남고 누적 40(run 4개 각 10). 교체 순간 전후를 따로 재지는 않고 주입 뒤 결과만 봤다 |

### 연속 기록 (serverDebug, 운영 서버)

| # | 결과 | 확인 내용 |
| --- | --- | --- |
| 12 | 통과 | 16:16 홈 상단 XP 250·"1주 연속", 기록(011) 상단 XP 250·연속 1주·최고 1주·이번 주 14/3. Room `stage_states.weekly_completed_runs` 14, `streak_state` 현재 1·최고 1·완료 14, `xp_awards` 합계 250으로 화면과 같다 |

### 알림·알림 설정

| # | 결과 | 빌드 | 확인 내용 |
| --- | --- | --- | --- |
| 24 | 통과 | fakeDebug 테스트 공간(`FIRST_VALID`, 월·수·금 07:00) | 수 07:00 즉시 실행 → `SENT`(exact), `run_reminder` 알림 제목 "오늘은 기록 유지 러닝 날이에요", 본문 없음 |
| 29 | 통과 | serverDebug | 켠 상태에서 `pm revoke POST_NOTIFICATIONS` → "알림 권한이 꺼져 있어요 / 알림 권한 허용하기", 스위치 켜짐 유지, 예약 `NO_PERMISSION`. 기기는 API 33이 아니라 Android 17. `pm grant` 뒤 화면은 앱을 다시 앞으로 가져올 때 갱신됐다 |
| 30 | 보류 | fakeDebug | 알림을 누르면 "선택할 측정 결과를 불러오지 못했어요" 화면. 테스트 공간·미완료 첫 측정·고정 시계가 섞인 상태라 깨끗한 계정에서 다시 본다 |
| 32 | 통과(문구 다름) | serverDebug(이번 주 15/3) | "이번 주 목표를 채워 알림을 쉬어요 / 다음 알림: 화요일 오후 7:00"(다음 주). quickstart 문구는 "이번 주 목표를 채웠어요" |
| 34 | 다름 | fakeDebug(스테이지 없음) | 켜면 "스테이지가 정해지면 알려 드려요", 예약 `NO_STAGE`, 알람 자체를 걸지 않아 `reminder_logs` 없음. quickstart의 "07:00 `SKIPPED_NO_STAGE` 로그"와 다르다(알림 없음은 같다) |
| 36 | 통과 | fakeDebug 테스트 공간 | 금 07:00 예정을 08:01에 실행 → `MISSED_LATE`, 알림 없음 |
| 40 | 통과 | 두 빌드 | 첫 화면 꺼짐·요일 미선택·07:00 |
| 42 | 통과 | serverDebug | "매일" → 프로필 요일 [1..7]·19:00, 서버 저장(revision 증가·pending 없음) |
| 43 | **실패** | 두 빌드 | "다음 알림"은 보이지만 "이렇게 와요" 미리보기가 없다. 다음 알림 날짜가 속한 주의 주간 러닝 안내가 없으면 그날 달리기 종류가 null이라 미리보기가 null이다. Bug S15P31E104-425 |
| 43a | 통과 | serverDebug | 권한 없음에서 미리보기 없음 |
| 44 | 통과 | serverDebug | 화목토→월수금 뒤 `dumpsys alarm`의 리마인더 알람 1개(다음 주 월 19:00) |
| 45 | 통과 | serverDebug | 끄기 → 예약 `DISABLED`, 리마인더 알람 0개 |
| 46 | 통과(문구 다름) | fakeDebug | 요일 없이 켜기 → "켜려면 요일을 하루 이상 골라 주세요", 저장 안 됨 |
| 48 | 통과 | serverDebug | 16:18 알림 꺼진 상태에서 `pm revoke` → `pm grant POST_NOTIFICATIONS`(OS 알림 권한만 허용) 뒤 앱을 다시 열어도 "꺼져 있어요", `notification_settings.enabled=0`·예약 `DISABLED` 그대로 |

- 25·31: "다음 알람 즉시 실행"은 예약된 다음 알람만 부르므로 같은 날 두 번 울림·오늘 이미 달림을 만들 수 없다. 자동 테스트 근거만 있다.
- 26~28·33·35·37·38·38a·39·41·47·49, 연속 기록 10·11·11a·12a·13~23: 이번에 보지 않았다. S15P31E104-424 수정 뒤 옛 001 샘플도 테스트 공간에 들어가지만, 판정을 그대로 저장하는 경로라 주간 안내 인정 기록이 없어 연속 기록·이번 주 완료 수에 잡히지 않는다(14 `LADDER_REPLACED` 주 포함 연속 기록은 이 샘플로 볼 수 없다). 연속 기록은 `STAGE_*` 샘플에 그 주 세 번째 run을 더하거나 다음 주 실제 기록으로 본다.
- 확인 뒤 serverDebug 계정의 알림 설정은 원래대로 꺼짐·시간 없음·요일 없음으로 되돌렸다.

### 이번에 찾은 것

- debug 시계를 과거로 고정한 채 알림을 켜면 AlarmManager에 이미 지난 시각이 걸려 바로 울린다. 테스트 공간에서 월 09:00에 켰더니 수 07:00 예정 알람이 그 자리에서 울려 월요일 날짜의 `SENT` 행이 생겼고, 이후 같은 지난 시각으로 다시 예약되며 약 5초마다 `REMINDER_FIRE`가 반복됐다(13:46:33~13:47:20, 테스트 세션 종료 뒤 멈춤). 실제 시계에서는 생기지 않는다. debug 메뉴 개선 후보다.
- 샘플 주입에서 스테이지 준비가 필요한 샘플(`PERMISSION_REVOKED`, `LADDER_REPLACED`)이 serverDebug·fakeDebug 모두 "샘플 준비 실패: Unavailable"로 끝났다. 원인은 옛 001 샘플의 판정을 004 엔진으로 다시 계산하다 그 주 안내가 없어 실패한 것이었고, S15P31E104-424(dev 머지)로 고쳐 16:37~16:39에 4·9를 확인했다.
- fakeDebug 시뮬레이터로 첫 측정을 반영해도 결과 화면 체감 강도 질문에 답하기 전에는 스테이지가 생기지 않는다(정상 흐름으로 본다).

## 지표

`server/src/main/resources/engagement/metrics.sql`은 `EngagementMetricsSqlTest`로 현재 스키마에서 실행되는지만 확인했다. 값은 운영 데이터가 쌓인 뒤 본다.

## 확인하지 못한 테스트

- `StageHomeScreenTest`(004 홈 slot)는 androidTest라 기기가 없어 돌리지 못했다.
