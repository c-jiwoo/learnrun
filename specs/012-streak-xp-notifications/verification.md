# 012 검증 결과

quickstart.md 시나리오별 결과를 남긴다(T076·T077). 확인 일시는 KST다.

## 요약

- 확인 일시: 2026-10-23, 브랜치 `012-streak-xp-notifications/p7`(origin/dev `632a95ff` 위에 u4까지 merge)
- 자동 테스트: 각 task를 끝낼 때 그 task의 테스트와 영향받는 모듈 테스트를 돌려 통과했다. p7에서 돌린 전체 회귀(서버 `./gradlew test`, Android core:domain·core:data·feature·app)는 작업 PC 메모리 부족으로 중간에 멈췄다.
  - 멈추기 전 Android `core:data` 606개 중 11개가 실패했다. 004 `ClockTickerTest`·`ObserveTodayRunPlanTest`가 보낸 시각 변경 broadcast를 012 `RescheduleReceiver`(`@AndroidEntryPoint`)가 받아 예외를 낸 회귀였다. T081로 고친 뒤 두 클래스(12·30개)와 `ReminderAlarmRobolectricTest`(5개)는 통과했다.
  - 전체 회귀는 메모리가 넉넉할 때 다시 돌려야 한다.
- 실기기·debug 앱 확인: 10/23에는 기기와 debug 메뉴가 없어 하지 못했다. 그 뒤 T087("LR 알림 확인": 다음 알람 즉시 실행, 시각 지정, 다른 기기에서 저장)과 T088(테스트 공간 연속 기록 샘플 `STAGE_STREAK_*`)이 생겨 11/03·11/04에 Galaxy S24+로 일부 시나리오를 확인했다. T076은 Android 17 한 대로만 쟀고(Android 14·12는 아직), T077은 남은 행이 있어 끝내지 않았다.
- 2026-11-03에 실기기·debug 앱으로 일부 시나리오를 확인했다. 아래 "실기기 확인 — 2026-11-03" 절을 본다.
- 2026-11-04에 T088 연속 기록 샘플로 연속 기록 10~23과 알림 30·35를 이어서 봤다. "실기기 확인 — 2026-11-04" 절을 본다.
- 2026-11-04 오후에 Bug 수정(S15P31E104-431 재부팅 재예약, S15P31E104-430 목표 달성 카드)을 기기에서 다시 보고 T076 지연을 Android 17 한 대로 쟀다. "실기기 재확인 — 2026-11-04 오후"와 "T076 실기기 알람 지연" 절을 본다.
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
| 10 | 자동·기기 | `StreakCalculatorTest`, `StreakEvaluatorTest`, `StageDebugSessionTest`. 11/04 기기 확인 | 주마다 세 번째 기록 저장 즉시 1·2로 느는 중간 값은 기기에서 보지 않았다(샘플은 끝 상태만 넣는다) |
| 11 | 자동·기기 | `StreakCalculatorTest`, `StageDebugSessionTest`. 11/04 기기 확인 | |
| 11a | 자동·기기 | `StreakEvaluatorTest`(판정 확정 즉시 증가, 일요일 뒤 다시 늘지 않음), `StreakDisplayTest`, `StageDebugSessionTest`. 11/04 기기 확인 | 세 번째 run을 기기에서 직접 끝내는 순간(판정 확정 직후 결과 화면)은 보지 않았다 |
| 12 | 자동·기기 | `StreakDisplayTest`, `TotalXpDisplayTest`. 11/03 serverDebug(실제 계정 14/3)와 11/04 샘플(`STAGE_STREAK_4_WEEKS_THIS_WEEK_2`, 2/3) 기기 확인: 홈·011 숫자와 004 `stage_states.weekly_completed_runs`가 같다 | |
| 12a | 자동·기기 | `WeeklyGoalCardTest`(덮인 동안 기록 안 함, RESUMED 1초 뒤 기록, 기록 뒤 같은 방문 유지), `GoalCardStateTest`, `ReconsentGateCoveredTest`. 11/04 오전 기기 실패 → Bug S15P31E104-430 수정 뒤 11/04 오후 기기 통과(아래 "실기기 재확인 — 2026-11-04 오후") | |
| 13 | 자동·기기 | `StageDebugSessionTest`(`STAGE_STREAK_5TH_WEEK_DONE`). 11/04 기기 확인 | |
| 14 | 자동·기기(샘플) | `StreakCalculatorTest`(최고 기록을 줄이지 않음, 첫 사다리 적용 주 이전은 판정하지 않음), `StageDebugSessionTest`. 11/04 기기 확인 | 교체가 이미 끝난 상태를 넣은 샘플이다. 앱에서 재측정으로 교체하는 흐름 중에 본 것은 아니다 |
| 15 | 자동·기기 | `StreakCalculatorTest` 수요일 빈도 3→4. 11/04 기기 확인 | |
| 16 | 자동 | `StreakLateArrivalTest` | 기기 미확인: 샘플은 주입하는 순간 run이 모두 들어와 "3일 뒤 도착"을 만들 수 없다 |
| 17 | 자동 | `StreakLateArrivalTest` FINAL 유지 | 기기 미확인(16과 같은 이유) |
| 18 | 자동·기기 | `StreakLateArrivalTest` 일요일 23:50 시작, `StageDebugSessionTest`. 11/04 기기 확인 | |
| 19 | 자동·기기 | `StreakCalculatorTest` 3주 꺼 둔 뒤 순서대로 판정·두 주 건너뛰면 0, `StageDebugSessionTest`. 11/04 기기 확인 | |
| 20 | 자동·기기 | `StreakLateArrivalTest` 시간대 변경. 11/04 샘플 `STAGE_STREAK_4_WEEKS_THIS_WEEK_2`에서 서울→로스앤젤레스로 바꿔도 run 15개의 `start_belonging_week`가 그대로인 것을 기기에서 확인 | |
| 21 | 자동 | `StreakWeekMergeServiceIntegrationTest` | 기기 미확인: 두 기기·서버 병합이라 테스트 공간(전송 막힘)으로 볼 수 없다 |
| 22 | 자동 | `StreakWeekMergeServiceIntegrationTest` `RUNS_NOT_SYNCED` | 앱 `PENDING_SERVER` 재전송은 기기에서. 테스트 공간은 전송을 막아 샘플로 볼 수 없다 |
| 23 | 자동·기기 | `StreakLateArrivalTest` 서버에 아직 없는 run. 11/04 기기 확인(테스트 공간은 전송을 막아 모든 run이 미반영이다) | |

## 알림

| # | 결과 | 근거 | 남은 확인 |
| --- | --- | --- | --- |
| 24 | 자동·기기 | `ReminderPlannerDecideTest`, `ReminderCopyRuleTest`, `ReminderAlarmRobolectricTest`. 11/03 "다음 알람 즉시 실행", 11/04 실제 시계 10:50 알람으로 `SENT`·제목 확인 | |
| 25 | 자동 | `ReminderPlannerDecideTest` 사유 순서 | |
| 26 | 자동 | `LookbackFinderTest` "한 달 전 같은 날짜 기록이 있으면 거리와 시간을 담는다", `ReminderCopyRuleTest`(본문 문구), `ReminderAlarmRobolectricTest` "알림은 005 시작 화면을 열고 돌아보기가 있어도 action이 없다" | 기기 미확인: 한 달 전 같은 날짜 기록을 만드는 샘플이 없다 |
| 27 | 자동 | `LookbackFinderTest` "없는 날짜는 돌아보기를 붙이지 않는다" | |
| 28 | 자동 | `LookbackFinderTest` "같은 날 두 번 달렸으면 거리와 시간을 더한다" | |
| 29 | 자동 | `ReminderPlannerNextTest` 권한 없음, `NotificationSettingsScreenTest` 권한 안내 | API 33 기기 거절 |
| 30 | 자동·기기 | `PreRunReminderEntryTest`, `ReminderAlarmRobolectricTest` "알림은 005 시작 화면을 열고 돌아보기가 있어도 action이 없다". 11/04 기기 확인(24 알림) | 26 돌아보기 알림을 누르는 경우는 기기에서 보지 않았다 |
| 31 | 자동 | `ReminderPlannerDecideTest` `SKIPPED_ALREADY_SENT`, `ReminderLogSyncIntegrationTest` 두 행 | |
| 32 | 자동 | `ReminderPlannerDecideTest`·`ReminderPlannerNextTest` WEEK_DONE, `NotificationSettingsScreenTest` 안내 | |
| 33 | 자동 | `ReminderPlannerNextTest` "목표를 채운 다음 주에는 다시 켜지 않아도 선택 요일에 온다" | |
| 34 | 자동 | `ReminderPlannerDecideTest` 사유 순서, `ReminderPlannerNextTest` 스테이지 없음 | |
| 35 | 자동·기기 | `ReminderAlarmRobolectricTest`(계정 DB가 닫힌 채 BOOT·알람 수신, 로그아웃 상태), `AuthRepositoryImplTest` `openStoredAccount`. 11/04 오전 기기 실패 → Bug S15P31E104-431 수정 뒤 11/04 오후 기기 통과(아래 "실기기 재확인 — 2026-11-04 오후") | 로그아웃 상태 재부팅은 기기에서 보지 않았다(자동 테스트만) |
| 36 | 자동 | `ReminderPlannerDecideTest` `MISSED_LATE`(60분 초과) | |
| 37 | 일부 | 11/04 Android 17 한 대 지연 분포("T076 실기기 알람 지연" 절) | Android 14·12 기기, 하룻밤 대기 |
| 38 | 자동 | `NotificationSettingsRepositoryTest`(다른 기기 저장을 받으면 다시 예약), `NotificationSettingsIntegrationTest`(마지막 저장 기기), `ReminderPlannerNextTest` `NOT_NOTIFICATION_DEVICE` | 두 기기 |
| 38a | 미확인 | | 두 기기 |
| 39 | 자동 | `EngagementSessionCleanupTest` "로그인 상태에서 토큰이 지워지면 한 번 정리한다"(이 기기 탈퇴와 다른 기기 401 모두 001이 토큰을 지우는 경로), `EngagementAccountPurgeIntegrationTest` "삭제 기한이 지나 users 행이 지워지면 012 표도 비고 다른 계정 행은 남는다" | 두 기기 |

## 알림 설정

| # | 결과 | 근거 | 남은 확인 |
| --- | --- | --- | --- |
| 40 | 자동 | `NotificationSettingsScreenTest` 첫 진입 | |
| 41 | 자동 | `RunReminderPromptTest` "건너뛰기는 저장도 권한 요청도 하지 않는다"·"꺼진 채로 다음을 누르면 저장 없이 넘긴다", 서버 `NotificationSettingsIntegrationTest` "저장한 적이 없으면 꺼짐 기본값이다" | 002 온보딩 graph 안에서 누르는 화면 확인(002 소유) |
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
- 26~28·33·35·37·38·38a·39·41·47·49, 연속 기록 10·11·11a·12a·13~23: 이번에 보지 않았다(연속 기록 10~23과 알림 35는 11/04 확인, 11/04 절). S15P31E104-424 수정 뒤 옛 001 샘플도 테스트 공간에 들어가지만, 판정을 그대로 저장하는 경로라 주간 안내 인정 기록이 없어 연속 기록·이번 주 완료 수에 잡히지 않는다(14 `LADDER_REPLACED` 주 포함 연속 기록은 이 샘플로 볼 수 없다). 연속 기록은 `STAGE_*` 샘플에 그 주 세 번째 run을 더하거나 다음 주 실제 기록으로 본다.
- 확인 뒤 serverDebug 계정의 알림 설정은 원래대로 꺼짐·시간 없음·요일 없음으로 되돌렸다.

### 이번에 찾은 것

- debug 시계를 과거로 고정한 채 알림을 켜면 AlarmManager에 이미 지난 시각이 걸려 바로 울린다. 테스트 공간에서 월 09:00에 켰더니 수 07:00 예정 알람이 그 자리에서 울려 월요일 날짜의 `SENT` 행이 생겼고, 이후 같은 지난 시각으로 다시 예약되며 약 5초마다 `REMINDER_FIRE`가 반복됐다(13:46:33~13:47:20, 테스트 세션 종료 뒤 멈춤). 실제 시계에서는 생기지 않는다. debug 전용 알려진 한계로 둔다(11/04 절).
- 샘플 주입에서 스테이지 준비가 필요한 샘플(`PERMISSION_REVOKED`, `LADDER_REPLACED`)이 serverDebug·fakeDebug 모두 "샘플 준비 실패: Unavailable"로 끝났다. 원인은 옛 001 샘플의 판정을 004 엔진으로 다시 계산하다 그 주 안내가 없어 실패한 것이었고, S15P31E104-424(dev 머지)로 고쳐 16:37~16:39에 4·9를 확인했다.
- fakeDebug 시뮬레이터로 첫 측정을 반영해도 결과 화면 체감 강도 질문에 답하기 전에는 스테이지가 생기지 않는다(정상 흐름으로 본다).

## 실기기 확인 — 2026-11-04 (T077 일부)

- 기기: Galaxy S24+(SM-S926N) Android 17(API 37). 앱: `012-streak-xp-notifications/p7` `1380365df`(origin/dev `39ec90b9d` + T088 연속 기록 샘플)의 fakeDebug. 확인 일시 10:17~10:58 KST.
- 연속 기록은 T088 테스트 공간 샘플(`STAGE_STREAK_*`)로 봤다. 주입 시각은 기준 월요일 2026-10-19 09:00 KST다. 화면은 홈 상단·011 상단, 값은 테스트 공간 Room(`streak_weeks`·`streak_state`·`runs`)을 같이 봤다. 샘플을 바꿀 때마다 앱을 강제 종료하고 다시 넣었다(아래 "이번에 찾은 것" 2번째).
- 샘플 run은 끝난 시각에 이 기기에 들어온 것으로 넣는다(`run_arrivals`). 그래서 지난 주들이 마감 전에 들어온 기록으로 판정된다.
- 알림 30·35는 테스트 공간을 끈 fakeDebug 계정(측정까지만 끝난 계정에서 시작 강도를 골라 스테이지 1을 만듦)과 실제 시계로 봤다. 확인 뒤 fakeDebug APK와 앱 데이터는 작업 전 백업으로 되돌렸다.
- 스크린샷: 작업 PC `/home/ssafy/learnrun-handover/device-backup-20261104/shots/`(레포에 넣지 않음).

### 연속 기록 (fakeDebug 테스트 공간)

| # | 결과 | 샘플 | 확인 내용 |
| --- | --- | --- | --- |
| 10 | 통과 | `STAGE_STREAK_BROKEN_3_3_2` | 9/28·10/5·10/12 주 3·3·2회 → 10/19(월) 홈 "0주 연속", 011 "0주·최고 2주·0/3". `streak_weeks` 성공·성공·실패(EVALUATED)·OPEN, `streak_state` 현재 0·최고 2 |
| 11 | 통과 | `STAGE_STREAK_4_WEEKS_THIS_WEEK_2` | 주 안: 홈 "4주 연속", 011 "4주·2/3", 현재 4·최고 4. "다음 월요일 0시"(10/26) 뒤 홈 "0주 연속", 011 "0주 · 최고 4주", 10/19 주 실패(EVALUATED) |
| 11a | 통과 | `STAGE_STREAK_5TH_WEEK_DONE` | 홈 "5주 연속", 현재 5·최고 5. 세 번째 run(도전 미통과) 결과 화면(기록 목록에서 열기)에는 XP 적립 내역만 있고 연속 기록 표시가 없다. 10/26(월)로 옮겨도 5 그대로, 6이 되지 않음. 세 번째 run을 기기에서 직접 끝낸 직후 화면은 보지 않았다 |
| 12 | 통과 | `STAGE_STREAK_4_WEEKS_THIS_WEEK_2` | 홈 "4주 연속"·XP 150, 011 "4주·2/3"·XP 150. 004 `stage_states.weekly_completed_runs` 2와 같다 |
| 12a | **실패** → 수정 뒤 통과 | `STAGE_STREAK_5TH_WEEK_DONE` | 목표 달성 카드가 화면에 보이지 않는데 `streak_state.goal_card_shown_week`는 그 주로 저장된다. 아래 "이번에 찾은 것" 1번째. Bug S15P31E104-430으로 고쳤고 같은 날 오후 기기에서 통과했다("실기기 재확인 — 2026-11-04 오후") |
| 13 | 통과 | `STAGE_STREAK_5TH_WEEK_DONE` | 이번 주 세 번째가 도전 `FAILED`·`stage_run_recognized=1`(목표 시간은 채움, 범위 비율 0.42) → 10/19 주 completed 3·success true, 011 기록 목록 "기록 도전 · 실패" |
| 14 | 통과(샘플) | `STAGE_STREAK_LADDER_REPLACED` | 10/5·10/12 주 3/3 뒤 10/19 주 재측정 교체(`ladder_replacement_history` 1행, 스테이지 6) → 홈 "2주 연속", 현재 2·최고 2, 이전 두 주 success 그대로. 교체가 끝난 상태를 넣은 샘플이라 교체 순간 전후는 보지 않았다 |
| 15 | 통과 | `STAGE_STREAK_4_WEEKS_THIS_WEEK_2` | T087 시각 지정으로 10/21(수) 10:00 → 설정 주간 빈도 3→4 저장("10월 26일(월)부터 적용"). 10/19 주 `streak_weeks`·`weekly_run_guides` 빈도 3 그대로. 10/26으로 옮기자 새 주 빈도 4, 011 "0/4" |
| 16·17 | 미확인 | | 샘플은 주입하는 순간 모든 run이 들어와 "3일·8일 뒤 도착"을 만들 수 없다. 자동 테스트 근거만 있다 |
| 18 | 통과 | `STAGE_STREAK_4_WEEKS_THIS_WEEK_2` | 10/18(일) 23:50 시작·10/19 00:12 종료 run의 `start_belonging_week` 10/12, 10/12 주 completed 3·success |
| 19 | 통과 | `STAGE_STREAK_GAP_3_WEEKS` | 9/14·9/21 3/3 뒤 9/28~10/12 기록 없음 → 빠진 세 주가 빈도 3 실패 주로 생기고 현재 0·최고 2, 011 "0주·0/3". 앱을 새 태스크로 다시 열어 판정을 다시 돌려도 `streak_weeks`(evaluated_at 포함)가 같다 |
| 20 | 통과 | `STAGE_STREAK_4_WEEKS_THIS_WEEK_2` | "로스앤젤레스"로 시간대만 바꿈(같은 순간, LA 10/18 일 17:00) → run 15개의 `start_belonging_week`가 하나도 바뀌지 않음. 이번 주가 LA 기준 10/12 주가 되어 011 "4주·3/3" |
| 21·22 | 미확인 | | 서버 병합·재전송이라 테스트 공간(전송 막힘)으로 볼 수 없다 |
| 23 | 통과 | `STAGE_STREAK_4_WEEKS_THIS_WEEK_2` | 테스트 공간은 전송을 막아 모든 run이 `sync_state=PENDING`인 채로 지난 주들이 success다(기기 기록 기준) |

### 알림

| # | 결과 | 확인 내용 |
| --- | --- | --- |
| 30 | 통과 | 10:41 수요일 10:50 알림 켬 → `dumpsys alarm` REMINDER_FIRE 10:50 exact 1개. 10:50:00 실제 시계로 울려 `reminder_logs` `SENT`(exact, 게시까지 0.1초), 제목 "오늘은 기록 유지 러닝 날이에요". 홈 화면에서 알림 창의 알림을 누르자 005 시작 화면(스테이지 1 · 12분, 7'00"~7'30"/km, "러닝 시작")이 열렸다. 다음 예약은 11/11(수) 10:50 |
| 35 | **실패** → 수정 뒤 통과(Bug S15P31E104-431, "실기기 재확인 — 2026-11-04 오후") | 30 뒤 예약(11/11 수 10:50, `dumpsys alarm` REMINDER_FIRE 1개)을 둔 채 10:52:34 `adb reboot`. 사용자가 잠금을 푼 뒤 10:54:01.876 BOOT_COMPLETED가 fake `RescheduleReceiver`로 전달됐다(`dumpsys activity broadcasts` DELIVERED, 136ms). 그런데 10:57·10:58 `dumpsys alarm`에 `com.learnrun.fake` 알람이 없었고 `reminder_schedule`에는 11/11 10:50이 그대로 남았다. `AlarmReminderScheduler.reschedule`은 `databases.current`가 null이면 `cancelAlarm()`만 하고 끝나는데, 계정 DB는 앱 화면의 `resumeSession`(FoundationDestinations)이 열어서 부팅 직후 receiver만 뜬 프로세스에서는 null이다. 앱을 열기 전까지 알림이 오지 않는다. Robolectric `ReminderAlarmRobolectricTest`는 DB를 연 상태라 이 경우를 보지 못한다. 근거: 작업 PC `/home/ssafy/learnrun-handover/device-backup-20261104/evidence/35-*.txt` |

### 이번에 찾은 것

- 12a 목표 달성 카드가 보이지 않는다(spec은 맞고 구현이 틀린 경우라 jira.md 기준 012 Epic 아래 Bug 이슈 후보다. 이번에 이슈는 만들지 않았다). → Bug S15P31E104-430(!416)으로 고쳤고 11/04 오후 기기 재확인에서 통과했다.
  - 조건: `STAGE_STREAK_5TH_WEEK_DONE` 주입(10/19 주 3/3, `streak_state.goal_card_shown_week` NULL·`this_week_completed` 3·빈도 3) → "앱에서 확인"으로 홈을 연다. 알림은 꺼짐.
  - 증상: 홈에 카드가 한 번도 보이지 않는데 DB `goal_card_shown_week`가 2026-10-19로 저장된다. 10:29 첫 확인은 재동의 화면(`ReconsentGate`)이 홈을 덮은 상태에서 이미 저장됐다(`12a-home-open.png`). `ReconsentGate`는 덮는 동안에도 아래 `content()`(홈)를 그린다. 동의 뒤 홈(`12a-home-goalcard.png`)에도 카드가 없다. 10:32 재동의가 없는 상태(같은 테스트 공간, 시간대를 LA로 옮겨 10/12 주를 다시 대기로 만든 뒤 서울로 되돌림)에서 앱을 열며 연속 캡처한 `12a-seq-1~6.png`에도 카드가 없고, 열기 전 `goal_card_shown_week` 10/12가 연 뒤 10/19로 바뀌었다. 같은 방식으로 LA에서 연 `12a-la-1.png`·`12a-la-2.png`도 같다. 크래시나 경고 logcat은 없었다.
  - 원인(코드): `WeeklyGoalCard`(feature/engagement/home/WeeklyGoalCard.kt)는 `if (!summary.goalCardPending) return` 뒤 `LaunchedEffect`에서 `onShown`을 불러 `markGoalCardShown`으로 그 주를 저장한다. 저장하면 `StreakSummary.goalCardPending`이 false가 돼 다음 재구성에서 카드가 바로 사라진다. `WeeklyGoalCardTest`·`GoalCardStateTest`는 고정된 요약으로만 그려 이 되먹임을 보지 않는다.
  - 스크린샷: 작업 PC `/home/ssafy/learnrun-handover/device-backup-20261104/shots/12a-*.png`
- 테스트 공간이 열린 채로 샘플을 다시 넣으면 앱이 죽을 수 있다. 10:27:33 `STAGE_STREAK_5TH_WEEK_DONE` 재주입 때 `FATAL EXCEPTION: DefaultDispatcher-worker-7 … java.lang.IllegalStateException: Database is closed at androidx.room.InvalidationTracker.createFlow … DistanceMilestoneDao_Impl.observeUnprocessed … RunCompletedSubscriber.kt:65`로 프로세스가 끝났다. 011 `RunCompletedSubscriber`가 계정 DB 전환 중에 닫힌 이전 테스트 공간 DB로 구독을 만든 것이다. 앱을 강제 종료하고 홈을 한 번 연 뒤 넣으면 생기지 않았다. debug 테스트 공간 전환 경로에서 봤지만 `databases.current` 전환은 탈퇴·초기화 재열기에도 쓰여 011 확인이 필요하다.
- 35 원인과 같은 이유로, 앱 프로세스가 없을 때 울린 `REMINDER_FIRE`도 `ReminderEnvironment`가 `databases.current`를 읽지 못해 알림을 보내지 못할 수 있다(코드로만 봤고 기기에서 확인하지 않음). 30은 앱 프로세스가 살아 있을 때 울렸다. T076에서 앱을 강제 종료하거나 최근 앱에서 지운 뒤 울리는 경우를 같이 봐야 한다. → 같은 Bug S15P31E104-431(!415)로 고쳤고, 11/04 오후 "35 프로세스 없음"(`am kill` 뒤 알람에 receiver 프로세스가 떠 `SENT`·알림 게시)에서 통과했다.
- 시계를 뒤로 옮기면(서울 → LA처럼 같은 순간이라도 이번 주가 앞 주가 되는 경우) 이미 EVALUATED였던 지난주 행이 다시 OPEN이 된다. 판정이 지금 시각으로 상태를 다시 정하기 때문이고 실제 시계에서는 시간이 뒤로 가지 않아 생기지 않는다.

### debug 전용 알려진 한계

- debug 시계를 과거로 고정한 채 알림을 켜면 AlarmManager에 이미 지난 시각이 걸려 바로 울리고, 같은 지난 시각으로 다시 예약되며 약 5초마다 `REMINDER_FIRE`가 반복된다(11/03 13:46:33~13:47:20, 테스트 세션 종료 뒤 멈춤). 실제 시계에서는 생기지 않는다. 운영 동작이 아니라 debug 고정 시계의 한계로 보고 Bug로 올리지 않는다. 고정 시계로 알림을 볼 때는 "다음 알람 즉시 실행"을 쓰고 알림을 켠 채 세션을 오래 두지 않는다.

## 실기기 재확인 — 2026-11-04 오후 (Bug 수정 뒤)

- 기기: Galaxy S24+(SM-S926N) Android 17(API 37). 사용자 PIN 잠금, `com.learnrun`·`com.learnrun.fake`는 배터리 최적화 예외(deviceidle whitelist).
- 빌드: dev + !415 + !416 합친 로컬 빌드(`82f60e6d7` = origin/dev `0eb003de6` + `fix/S15P31E104-431` `7e86fcc0f` + `fix/S15P31E104-430` `76ca16b8a`)의 fakeDebug. 이 합친 브랜치는 push하지 않았다. 두 MR은 이 확인 중에 dev에 머지됐다.
- 확인 일시: 11:54~12:46 KST. 끝난 뒤 fakeDebug APK와 앱 데이터는 작업 전 백업으로 되돌렸다(serverDebug `com.learnrun`은 건드리지 않음).
- 근거: 작업 PC `/home/ssafy/learnrun-handover/device-backup-20261104-b/evidence/`(`35-*`, `t076-*`), 스크린샷 `.../shots/12a-*.png`(레포에 넣지 않음).
- 알림은 테스트 공간을 쓰지 않은 fakeDebug 계정(측정까지만 끝난 상태에서 시작 강도 "적당해요" → 스테이지 1)과 실제 시계로 봤다. 요일은 수요일.

| # | 결과 | 확인 내용 |
| --- | --- | --- |
| 35 재부팅 | 통과 | 11:56 수 12:30 알림 켬 → `dumpsys alarm` REMINDER_FIRE 12:30 exact(`exactAllowReason=allow-listed`) 1개, `reminder_schedule` 12:30. 11:57:34 `adb reboot` → 11:58:10 부팅 완료·잠금 해제 → 11:58:23 `Start proc ... for broadcast {RescheduleReceiver}`(앱 화면은 열지 않음) → 11:59:03 `dumpsys alarm`에 REMINDER_FIRE 12:30 exact가 다시 있고 `reminder_schedule`도 12:30. 프로세스는 11:58:27 empty로 정리됐다. 시각이 아직 지나지 않아 같은 날 12:30으로 다시 걸렸다 |
| 35 프로세스 없음 | 통과 | 홈으로 보낸 뒤 `am kill`(pid 없음 확인) → 12:06:00.049 `Start proc ... for broadcast {ReminderAlarmReceiver}` → `reminder_logs` `SENT`(exact, 울림 +0.55초, 게시 +1.42초), `run_reminder` 알림이 알림 창에 뜸, 다음 예약 11/11(수) 12:06. 같은 조건 두 번째(12:10)·세 번째(12:14)도 receiver로 프로세스가 떠 `SKIPPED_ALREADY_SENT` 행이 생겼다(같은 날 두 번째부터라 알림은 없음) |
| 12a | 통과 | `STAGE_STREAK_5TH_WEEK_DONE` 주입(`goal_card_shown_week` NULL) → 12:00:55 "앱에서 확인". 재동의 화면("동의 문구가 바뀌었어요")이 홈을 덮은 동안 12:01:16까지 약 20초 `goal_card_shown_week` NULL 그대로. 12:01:24 "동의해요" → 홈에 카드 "이번 주 목표를 채웠어요 / 연속 5주가 됐어요 / 3/3"이 바로 보이고(`12a-h0.png`) 1.4초 안에 `goal_card_shown_week` 2026-10-19 저장, 저장 뒤 약 4초에도 카드가 남아 있었다(`12a-h4.png`). 기록 탭에 갔다가 홈으로 돌아오면 카드가 없다(`12a-back.png`). 확인 뒤 "세션 종료·복원" |

### 이번에 찾은 것

- fakeDebug에서 앱 프로세스가 새로 뜬 뒤 화면을 열면 알림 설정이 꺼짐·요일 없음·revision 0으로 돌아간다. `FakeEngagementApi`가 설정을 메모리에만 들고 있어 새 프로세스에서 서버 기본값(꺼짐)을 돌려주고, 앱이 그 값을 받기 때문이다. 재부팅 receiver는 동기화를 하지 않아(`openStoredAccount`) 이 영향 없이 재예약됐다. 운영 서버는 설정을 저장하므로 fake 빌드 한계로 보고 Bug로 올리지 않는다. fakeDebug로 알림을 여러 번 볼 때는 화면을 열 때마다 켬·요일을 다시 확인한다.

## T076 실기기 알람 지연

T076은 Android 14(허용·거부)와 Android 12 기기, 하룻밤 대기가 남아 체크박스를 바꾸지 않는다. 이번에는 Android 17 한 대로 실제 시계 지연만 쟀다.

- 기기·빌드·일시: 위 "실기기 재확인 — 2026-11-04 오후"와 같다(12:06~12:45 KST).
- 방법: 알림 설정 화면에서 알림 시각을 지금+2~6분으로 저장하고 실제로 기다렸다. debug "다음 알람 즉시 실행"은 지연이 0이라 쓰지 않았다. 지연은 `reminder_logs`의 `fired_at − scheduled_for`(울림), `posted_at − scheduled_for`(게시)다. 같은 날 첫 회만 `SENT`이고 나머지는 `SKIPPED_ALREADY_SENT`라 게시 지연은 첫 회만 있다.
- 화면을 끄면 5초 뒤 PIN 잠금이 걸려 다음 시각을 설정할 수 없어서, 대부분은 화면을 켠 채 `dumpsys deviceidle force-idle`(mState=IDLE 확인)로 deep idle을 만들었다. 화면을 실제로 끈 경우(mWakefulness=Dozing, 잠금 화면)는 마지막 1회만 했다.

| 조건 | 회수 | 울림 지연(초) | 게시 지연 | 기준 | 판정 |
| --- | --- | --- | --- | --- | --- |
| 정확한 알람 허용 + 프로세스 없음(`am kill`), 화면 켬 | 3 | 0.551, 0.561, 0.548 | 1.42초(첫 회 `SENT`) | exact ≤ 5분 | 통과 |
| 정확한 알람 허용 + force-idle, 화면 켬, 프로세스 살아 있음 | 3 | 0.057, 0.067, 0.074 | 없음(같은 날 두 번째부터) | exact ≤ 5분 | 통과 |
| 정확한 알람 거부(`appops SCHEDULE_EXACT_ALARM deny`) + whitelist 제외 + force-idle, 화면 켬 | 3 | 119.0, 102.8, 68.9 | 없음 | inexact ≤ 60분 | 통과 |
| 위와 같음, 화면 끔(잠금) | 1 | 85.5 | 없음 | inexact ≤ 60분 | 통과 |

- 거부 조건에서는 `reminder_schedule.exact`=0, `dumpsys alarm` 창(window) +1분~+2분 23초의 `setAndAllowWhileIdle`로 걸렸고 모두 창 안에서 울렸다. 이 기기에서는 거부해도 앱 프로세스가 죽지 않았다.
- 같은 날 `SENT`는 1건뿐이다(12:06). 나머지 9건은 `SKIPPED_ALREADY_SENT`.
- 하지 못한 것: Android 14·12 기기, 정확한 알람 허용 + 실제 화면 끔(잠금 때문), 하룻밤 대기, 각 조건 5회.
- 끝난 뒤 `appops ... default`, `cmd deviceidle whitelist +com.learnrun.fake`, `deviceidle unforce`로 되돌렸다. 자동 시간 설정은 바꾸지 않았다.

## 지표

`server/src/main/resources/engagement/metrics.sql`은 `EngagementMetricsSqlTest`로 현재 스키마에서 실행되는지만 확인했다. 값은 운영 데이터가 쌓인 뒤 본다.

## 확인하지 못한 테스트

- `StageHomeScreenTest`(004 홈 slot)는 androidTest라 기기가 없어 돌리지 못했다.

## 러닝 알림 요일 선택 동작 개선 (2026-11-13, S15P31E104-570)

- 범위: T092, 설정 화면의 요일·매일 선택과 켜짐 상태 연동. 요일 선택 시 켜고 마지막 요일 해제·스위치 끄기는 꺼짐과 미선택으로 표시한다. 저장된 시간·요일 쌍은 기존 profile 계약대로 보존하며 재선택 시 새 요일만 저장한다. DB·API와 온보딩의 최종 확인·건너뛰기 동작은 변경하지 않았다.
- 자동 켜짐도 기존 OS 알림 권한 요청으로 연결한다. 추가 요일 선택은 권한을 반복 요청하지 않는다. 저장 요청을 순서대로 처리하고 이전 저장 관찰값이 최신 선택을 덮어쓰지 않게 했다. 저장 실패는 마지막 관찰 상태로 복구하고 기존 실패 안내를 보인다.

| 검증 | 결과 |
| --- | --- |
| `NotificationSettingsViewModelTest` | 10개 통과: 자동 켜짐·꺼짐, 매일, 재진입·시간 보존, 새 요일만 적용, 권한 요청 신호, 연속 선택, 저장 실패, 외부 갱신 |
| `NotificationSettingsRouteTest` | 2개 통과: 실제 route에서 요일·매일 선택의 권한 요청 연결과 거절 안내 |
| `NotificationSettingsScreenTest` | 7개 통과: 기존 화면·미리보기·차단 안내와 새 꺼짐 문구 |
| `RunReminderPromptTest` | 6개 통과: 기존 온보딩 회귀 |
| `NotificationSettingsRepositoryTest` | 5개 통과: 기존 저장·동기화·시간/요일 보존 계약 |
| `ReminderAlarmRobolectricTest` | 8개 통과: 단일 예약·꺼짐 취소·재부팅·발송 경로 |
| 합계 | 38개, 실패·오류·생략 0개 |
| `feature:engagement:ktlintCheck`·`lintDebug` | 통과 |

최종 실행 명령(`android/`):

```powershell
.\gradlew.bat :feature:engagement:testDebugUnitTest --tests '*NotificationSettings*' --tests '*RunReminderPromptTest' :core:data:testFakeDebugUnitTest --tests '*NotificationSettingsRepositoryTest' --tests '*ReminderAlarmRobolectricTest' :feature:engagement:ktlintCheck :feature:engagement:lintDebug --offline --console=plain
```

Figma의 182:2 노드는 세션 생성·디자인 조회·스크린샷 도구가 모두 접근을 거부해 원본 대조를 하지 못했다. 기존 화면 배치와 공용 컴포넌트·토큰을 유지하고 동작·안내 문구만 변경했다.

SM-S926N에 수정이 포함된 `serverDebug` APK를 기존 앱 데이터 유지 방식으로 설치하고 실행을 확인했다. 설치 전 기존 앱과 서명·지도 키가 같은지 확인했다. 2026-11-13 15:20 실제 예약 시각에 receiver가 실행됐으며 `reminder_logs`에 `SKIPPED_RAN_TODAY`가 기록됐다. 오늘 시작한 러닝이 있어 발송을 생략한 것으로, 실제 알림 게시·수신 성공을 확인한 결과는 아니다. 발송 조건은 변경하지 않았다. 실제 OS 권한 팝업·다른 휴대폰 동기화는 확인하지 않았다. Jira는 dev 머지 전까지 진행 중으로 유지한다.

### MR !558 리뷰 반영

- 같은 시간을 다시 저장하면 StateFlow가 같은 관찰값을 방출하지 않아 다음 알림·미리보기가 비어 남는 문제를 수정했다. 성공한 요청과 마지막 관찰값의 설정이 일치할 때만 안내를 복원하므로, 관찰값이 늦게 오는 동안 최신 사용자 선택을 이전 값으로 덮지 않는다.
- 첫 관찰 전 저장 실패는 초기 화면 상태로 복구하고 실패 안내를 표시한다. 기존 관찰값이 있으면 해당 상태로 복구한다.
- 같은 값 저장의 안내 복원·첫 관찰 전 실패 회귀 테스트 2개를 추가하고, 관찰값이 오지 않은 저장 성공 뒤 사용자 선택이 유지되는지 기존 테스트에 검증을 추가했다.
- 최신 dev 병합 후 관련 테스트 27개(ViewModel 12·Route 2·화면 7·온보딩 6), `:feature:engagement:ktlintCheck`·`lintDebug`가 통과했다. 저장소·발송 코드는 변경하지 않아 앞선 저장소·알람 테스트 13개는 이번 리뷰 수정에서는 재실행하지 않았다.


### 2026-11-16 — S15P31E104-570 후속: 선택 요일 유지(T095)

- 알림을 꺼도 기존 시간·선택 요일을 유지하며 요일을 흐리게 표시한다. 스위치 또는 첫 요일 탭은 기존 설정 그대로 켜고, 매일은 모든 요일로 켠다. 마지막 요일 해제 시 끄되 재활성화에 쓸 마지막 설정은 남긴다.
- `:feature:engagement:testDebugUnitTest --tests '*NotificationSettings*' --tests '*RunReminderPromptTest'`: 32개 통과(ViewModel 15, 화면 8, route 3, 온보딩 6). 재진입·빠른 끄기/켜기·선택 요일 및 미선택 요일의 첫 탭·저장 실패 복구·권한 거절 안내를 검증했다.
- `:core:designsystem:ktlintFormat`, `:feature:engagement:ktlintFormat`, `:feature:engagement:lintDebug` 성공. `git diff --check` 통과.
- DB·API·알림 발송 정책은 바꾸지 않았다. Figma 원본은 MCP 접근 거부로 확인하지 못해 기존 공용 컴포넌트·토큰을 재사용했다. 실기기 설치·화면 확인은 아직 수행하지 않았다.


### 2026-11-16 — S15P31E104-570 후속: 저장 중 깜빡임 제거(T096)

- 원인: ViewModel이 저장 요청마다 `nextAt`·`preview`를 비워 다음 알림과 미리보기 카드가 제거됐다가 재예약 관찰값으로 복원됐다.
- 변경: 켜진 상태의 요일·시간 변경에서는 기존 안내를 유지하고 관찰된 새 값으로 교체한다. 알림을 끄면 즉시 숨긴다. 예약·저장·실패 복구 정책은 유지한다.
- 설정·온보딩 회귀 테스트 34개(ViewModel 17, 화면 8, route 3, 온보딩 6) 통과. 지연 저장 중 기존 안내 유지, 새 예정 교체, 끄기 즉시 숨김 테스트를 추가했다. `ktlintFormat`·`lintDebug`·`assembleServerDebug` 성공.
- SM-S926N(R5CWC3CX53H)에 동일 서명의 serverDebug APK를 `install -r`로 업데이트하고 앱 실행 성공을 확인했다(09:53 KST). 첫 설치 시각은 유지됐다. 실제 터치 시 깜빡임 개선 여부는 사용자 확인이 남아 있다.


### 2026-11-16 — S15P31E104-570 후속: 온오프 화면 안정화·설명 정리(T097)

- 최종 사용자 결정: 꺼짐 설명은 생략하고, 다음 예정은 전환 효과 없이 제자리에 표시한다. 온오프 때 배경을 바꾸지 않으며, 미리보기에도 새 전환 효과를 추가하지 않는다. 시계·스위치·요일의 상태 표시는 유지한다.
- 제목 아래에 실제 글꼴 기준 다음 예정 두 줄 분량의 공간을 확보한다. 공간 계산용 접두어는 그리거나 접근성에 노출하지 않는다. 권한·저장 실패·목표 달성 안내는 유지한다.
- 화면 상태를 켜짐 → 꺼짐 → 켜짐(예정 계산 중) → 예정 표시로 바꾸면서 시간·요일 카드의 세로 위치가 유지되는 회귀 테스트를 추가했다. 설정·온보딩 테스트 35개 통과. `ktlintFormat`·`lintDebug`·`assembleServerDebug` 성공, `git diff --check` 통과.
- 최종 APK를 SM-S926N(R5CWC3CX53H)에 동일 서명으로 업데이트했다(10:19:59 KST). 첫 설치 시각은 유지됐고 앱 실행 성공을 확인했다. 최종 전환의 체감 개선은 사용자 확인이 남아 있다.


### 2026-11-16 — S15P31E104-570 후속: 스위치 카드 상하 정렬(T098)

- 카드 높이를 유지하는 측정 영역과 실제 제목·안내 묶음을 분리하고, 실제 묶음을 세로 가운데에 배치했다. 안내가 없으면 제목만 가운데, 안내가 있으면 제목과 안내 묶음을 가운데에 둔다. 스위치도 같은 행에서 가운데 정렬한다.
- 설정·온보딩 회귀 테스트 35개 및 `ktlintFormat`·`lintDebug`·`assembleServerDebug` 통과. 온오프·예정 계산 전후 시간·요일 카드 위치 유지 테스트도 통과했다.
- 같은 서명의 serverDebug APK를 SM-S926N(R5CWC3CX53H)에 데이터 유지 방식으로 업데이트하고 앱 실행 성공을 확인했다(10:25:24 KST). 상하 여백의 시각적 최종 확인은 사용자가 진행한다.


### 2026-11-16 — S15P31E104-570 후속: 활성화 표시 시점 통일(T099)

- 원인: 선택 상태는 즉시 켜졌지만 예정·미리보기는 저장과 재예약 후 관찰돼 시계·요일과 표시 시점이 달랐다.
- 켜는 동안 `activationPending`으로 기존 꺼짐 화면을 유지한다. 저장·재예약이 끝나면 새 관찰 조회로 완성된 정보를 읽고 한 상태로 반영한다. 임의 지연·DB·서버 API 변경은 없다. 끌 때는 관련 표시를 즉시 함께 숨긴다. 권한 거절 등 발송 불가 사유는 해당 안내를 표시한다.
- 회귀 테스트 38개 통과(ViewModel 19, 화면 9, route 4, 온보딩 6). 중간 설정 관찰값 차단·완성된 예정과 미리보기 동시 노출·대기 중 끄기·권한 거절을 검증했다. `ktlintFormat`·`lintDebug`·`assembleServerDebug` 통과.
- SM-S926N(R5CWC3CX53H)에 같은 서명으로 데이터 유지 업데이트(10:35:20 KST), 앱 실행 성공과 첫 설치 시각 유지를 확인했다. 전환 타이밍의 실기기 체감 확인은 사용자가 진행한다.


### 2026-11-16 — S15P31E104-570 후속: 알림 시간 시트 완전 펼침(T100)

- 알림 시간 시트가 기본 부분 펼침으로 열려 확인 버튼이 아래로 가려졌다. 공용 시간 시트에 기존 `LearnRunModalSheet`의 `skipPartiallyExpanded` 옵션을 전달하고, 알림 설정·온보딩 알림 시간 호출에서만 true로 지정했다. 체중 기록 등 다른 호출은 기본값을 유지한다.
- 시간 입력 테스트 4개, 알림 설정 route 테스트 4개 통과. 두 모듈 `ktlintFormat`·engagement `lintDebug`·`assembleServerDebug` 성공.
- 동일 서명 APK를 SM-S926N(R5CWC3CX53H)에 데이터 유지 업데이트했다(10:52:35 KST). 알림 시간을 한 번 눌러 연 뒤 드래그 없이 확인 버튼 전체가 보이는 것을 화면과 UI 계층으로 확인했다(확인 글자 bounds `[499,2023][581,2088]`). 시간을 변경·저장하지 않았고 시트는 사용자 확인용으로 열어 두었다.


### 2026-11-16 — S15P31E104-570 후속: 휠 숫자에서 직접 입력(T101)

- 별도 휠/직접 입력 탭을 제거했다. 가운데 시·분을 누르면 선택 줄에 입력창과 숫자 키보드가 열린다. 기존 숫자를 전체 선택해 바로 바꿀 수 있고, 시 입력의 다음은 분으로 이동하며 완료는 휠 표시로 돌아간다. 하단 확인 전에는 설정을 저장하지 않는다.
- 시 1~12·분 00~59 범위, 두 자리 숫자 제한, 시 미입력 시 확인 잠금을 유지한다. 공용 시간 패널을 쓰는 설정·온보딩·체중 기록 시간 입력에도 적용된다. 다른 날짜·숫자 휠에는 직접 입력 클릭 동작을 지정하지 않아 기존 동작을 유지한다.
- 시간 입력 6개·공용 휠 10개·알림 설정 route 4개, 총 20개 테스트 통과. `ktlintFormat`, engagement `lintDebug`, `assembleServerDebug` 성공. Windows의 중간 JAR 잠금은 Gradle 데몬 재시작 후 해소했다.
- 같은 서명의 APK를 SM-S926N(R5CWC3CX53H)에 데이터 유지 업데이트했다. 실기기에서 가운데 분 숫자를 한 번 눌러 같은 자리에 입력창·숫자 키보드가 열리고, 키보드 위로 확인 버튼 전체가 보이는 것을 확인했다. 실기기 확인 중 알림 시간은 저장하지 않았다.
- Figma 파일 접근 거부 상태여서 기존 휠·테마 토큰을 재사용하고 사용자 요청에 따른 차이를 `docs/design/screens.md`에 반영했다.


### 2026-11-16 — S15P31E104-570 후속: 확인 버튼 하단 잘림(T102)

- 원인: T101에서 추가한 세로 스크롤의 끝이 버튼 면까지의 레이아웃 경계여서, 경계 밖에 그리는 키캡 lip·그림자가 잘렸다. 스크롤 안쪽 아래에 주요 키캡의 `shadowBlur + shadowOffsetY`만큼 여유를 추가했다. 입력·저장 동작은 바꾸지 않았다.
- `ktlintFormat`·`assembleServerDebug` 성공. 여백 수정이므로 추가 자동 테스트 없이 실기기 시각 검증을 진행했다.
- SM-S926N(R5CWC3CX53H)에 데이터 유지 업데이트했다. 최초로 연 휠 화면과 숫자 키보드를 연 화면 모두 확인 버튼 아래의 입체 부분과 그림자가 온전히 보이는 것을 확인했다. 에이전트는 알림 시간을 변경·저장하지 않았다.


### 최종 작업 추적 — S15P31E104-631

사용자 요청으로 T095~T102를 별도 이슈 `S15P31E104-631`(러닝 알림 설정 사용성 개선)로 묶었다. 담당자 최지우, 스토리 포인트 2, 활성 스프린트에 등록했다. 기존 T092와 완료 이슈 570은 유지한다. 작업 브랜치는 `fix/S15P31E104-631`이며 dev 머지 전까지 Jira 완료 처리를 보류한다.

최신 `origin/dev`(7253cb033) merge 후 최종 검증: 알림 설정·온보딩·시간 입력·공용 휠 회귀 54개, designsystem·engagement `ktlintCheck`, engagement `lintDebug`, `assembleServerDebug`가 모두 통과했다.


### 2026-11-16 — MR !623 리뷰 반영(T103, S15P31E104-631)

- 권장 3건 모두 반영했다. 시가 비거나 0인 채 분 터치·키보드 다음으로 넘어갈 때 마지막 유효한 시로 복구하고, 완료는 입력을 정리한 뒤 휠로 돌아간다. 편집 중 미완성 값은 기존처럼 확인을 잠근다.
- 활성화 대기 중 요일·매일 재탭은 기존 선택을 유지하며 무시한다. 꺼져 보이는 스위치를 재탭하면 켜기 요청을 취소해, 화면과 이벤트의 의미를 맞췄다. 활성화가 끝난 뒤의 연속 요일 변경은 기존 저장 순서를 유지한다.
- 활성화 저장 후 새로 조회한 값이 요청과 달라도 실제 조회값을 반영하고 `activationPending`을 해제한다. 일반 저장에서 오래된 수집값이 새 선택을 덮어쓰지 않는 기존 조건은 유지한다.
- 참고 사항 중 꺼진 요일 묶음의 접근성 상태 안내를 추가했다. 높이 확보용 실제 문구 측정은 유지했다. 글꼴 배율·줄바꿈·글꼴 내부 여백을 포함해 측정하므로 높이를 직접 계산하는 방식으로 바꿀 실익이 없다.
- 최신 dev(2f822fe68)를 merge한 뒤 관련 회귀 61개 통과: 시간 입력 9, 공용 휠 10, 설정 ViewModel 21, 화면 9, route 6, 온보딩 6. 새 회귀는 미완성 시 복구, 대기 중 재탭·취소, 정규화·다른 관찰값 반영을 검증한다.
- 두 모듈 `ktlintFormat`, engagement `lintDebug`, `assembleServerDebug` 성공. 이번 리뷰 수정은 자동 테스트와 빌드로 검증했으며 실기기 APK를 다시 설치하지 않았다.


### 2026-11-16 — MR !623 재리뷰 문서 정합성(T104)

- 968b90cd 기준 재리뷰의 권장 1건을 반영했다. Clarifications의 11월 13일 결정에 11월 16일 개정을 명시하고, 꺼짐 시 시간·요일 유지와 첫 탭 복원 규칙을 FR-023·시나리오와 맞췄다. 화면 대응표의 과거 미선택 표시 정책에도 대체 이력을 표시했다.
- 높이 측정 Column에 대한 참고 의견 2건은 같은 제안이다. 글꼴 배율·줄바꿈·내부 여백을 반영하는 실제 측정 방식과 기존 상하 정렬을 유지했다.
- 문서만 변경했다. 관련 문구·코드 동작 대조와 `git diff --check`를 확인했고 자동 테스트와 APK 빌드는 반복하지 않았다. 앞선 코드 수정의 회귀 61개·빌드 통과 결과는 그대로 유효하다.
