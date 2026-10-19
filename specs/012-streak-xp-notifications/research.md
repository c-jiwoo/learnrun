# 012 기술 결정

기준일: 2026-10-19. 001 research의 공통 결정(offline-first, outbox, 서버 메타데이터, 시작 조건 불변, `belongingWeek`)은 다시 정하지 않는다. 012에 필요한 계산 위치·알림 전달 방식만 정한다.

## R1. XP를 어디서 계산하는가

- **Decision**: 앱과 서버가 같은 규칙으로 계산하고 서버 값을 확정값으로 쓴다.
  - 앱: 004가 run 판정을 확정하는 로컬 트랜잭션 뒤 `XpAwardWriter`가 `xp_awards`에 `PROVISIONAL` 행을 만든다. 009 결과 화면의 "+N XP"는 이 행을 읽는다.
  - 서버: `POST /me/runs:sync`에서 run의 `judgement` 영역이 최종 상태로 반영되는 트랜잭션, 측정 run이면 `POST /me/foundation:sync`에서 `MeasurementResult`가 반영되는 트랜잭션 안에서 같은 규칙으로 `xp_awards`를 만든다. `(userId, runId)` unique라 몇 번 반영돼도 한 번만 생긴다.
  - 앱은 `GET /me/xp-awards?cursor` 증분 조회로 서버 행을 받아 같은 runId의 임시 행을 `CONFIRMED`로 바꾼다. 값이 다르면 서버 값을 쓰고 불일치 로그를 남긴다.
- **Rationale**: XP는 run 하나의 확정 데이터(종류, 001 계약 1.1.0 `Tracking.completed`, 판정, 승급 반영 여부)만으로 정해지는 순수 함수다. 서버가 같은 데이터를 갖고 있으므로 앱이 보낸 XP 값을 믿을 이유가 없고, 앱은 offline에서도 결과 화면에 바로 보여 줘야 한다(FR-005). 확정값을 서버가 만들면 여러 기기·재전송에도 FR-004가 DB 제약 하나로 지켜진다.
- **Alternatives considered**: 앱이 XP 행을 올리고 서버가 검증만 하는 방식은 검증 로직이 결국 서버 계산과 같아 이중 작업이다. 서버만 계산하는 방식은 offline 결과 화면에서 XP를 못 보여 준다.

XP 표는 `shared/engagement/xp-rules.json`(version `1.0.0`) 하나를 앱·서버 build가 읽는다. 표를 바꾸면 version을 올리고, 이미 만든 행은 다시 계산하지 않는다(FR-003). 서버와 앱은 001 `SampleRunGenerator`의 같은 fixture로 같은 결과가 나오는지 계약 테스트한다.

## R2. XP 지급 조건과 행 단위

- **Decision**: run 하나에 `XpAward` 행 하나를 만들고 내역(`lines`)에 완료 XP와 통과 보너스를 나눠 담는다. 지급 조건(초안 표 FR-002 그대로):

| run | 조건 | lines |
| --- | --- | --- |
| MAINTENANCE | `judgement` 최종(PENDING 아님) + `tracking.completed=true`(001 계약 1.1.0, 006 FR-039) | `MAINTENANCE_COMPLETE` 10 |
| CHALLENGE | 위와 같음 | `CHALLENGE_COMPLETE` 10, `status=PASSED && promotionApplied=true`면 `CHALLENGE_PASS_BONUS` 10 추가 |
| INTERVAL | 위와 같음(007 FR-012 완료를 007이 `tracking.completed`에 같은 값으로 채움) | `INTERVAL_COMPLETE` 10 |
| ASSESSMENT | `MeasurementResult` 존재 + `endReason ∉ {APP_EXIT, PERMISSION_REVOKED}` | `ASSESSMENT_COMPLETE` 10 (FIRST·REASSESSMENT 모두, 유효·무효 무관) |
| 그 외 | 완료 조건 미충족 | 행 없음 |

- **Rationale**: 완료 여부는 006 FR-039·007 FR-012 기준으로 006·007이 001 계약 1.1.0 `Tracking.completed`에 저장하고, 012는 이 값과 run 종류만 보며 다시 계산하지 않는다. 004의 `stageRunRecognized`는 쓰지 않는다. 인정 여부는 교체 뒤 늦게 도착한 이전 사다리 기록처럼 완료했어도 거짓일 수 있는데, FR-001은 인정 여부로 XP를 제한하지 말라고 하기 때문이다(004 FR-016 근처의 "늦게 도착한 이전 사다리 기록도 완료면 완료로 본다"와 맞춤). `judgement` 최종을 기다리는 이유는 통과 보너스를 같은 행에서 함께 정하기 위해서다. 통과 보너스는 FR-002대로 `promotionApplied`가 true일 때만 준다. 지연 도착한 이전 사다리 통과는 `PASSED`여도 `promotionApplied=false`라 보너스가 없다. 행을 run당 하나로 두면 US1 Independent Test의 "적립 기록 네 개"(유지 완료·도전 통과·도전 미통과·주간 초과 추가 완료)와 맞고 FR-004의 "한 번만 적립"이 행 유일성으로 바로 표현된다.
- **Alternatives considered**: 사유별 행(runId+reason unique)은 보너스가 완료보다 늦게 확정될 때 유리하지만, 001에서 `promotionApplied`는 판정 확정 트랜잭션에서 같이 정해지므로 늦게 붙을 일이 없다. 사유별 행이면 같은 테스트에서 행이 다섯 개가 되어 spec 문장과 어긋난다.

판정이 `PENDING`이거나 `tracking.completed`가 null·false(측정 제외)면 만들지 않는다. 기록 삭제(제공될 경우)·사다리 교체·목표 변경은 XP 행을 지우지 않는다. `xp_awards.runId`는 FK cascade를 걸지 않는 참조다. 계정 삭제 때만 함께 지운다.

## R3. 연속 기록을 어디서 계산하는가

- **Decision**: 앱이 계산하고 서버는 주별 결과를 단조 병합으로 보관한다.
  - 앱: `StreakEvaluator`가 앱 시작, run 판정 확정, 워치 기록 도착, 날짜 변경 시 `StreakCalculator`(순수 함수)를 돌려 `streak_weeks`와 `streak_state`를 갱신한다.
  - 서버: `POST /me/engagement/streak-weeks:sync`로 주별 결과를 받는다. 같은 주는 `success`를 OR, `completedCount`를 max로 합친다. `success=true`는 서버에 동기화된 그 주의 인정 run 수가 주간 빈도 이상일 때만 받는다. `bestStreak`는 max로 합친다.
  - 새 기기 복원: 서버의 주별 결과와 `bestStreak`를 받아 Room에 넣고 앱이 현재 연속 수를 다시 계산한다.
- **Rationale**: spec이 "기기에 있는 기록이 기준"(아직 서버에 없는 기록도 포함)이고 "앱을 다시 열 때 지난 주들을 순서대로 판정"하라고 한다. 이 두 조건은 서버 단독 계산으로는 지킬 수 없다. 주 결과를 실패→성공 한 방향으로만 바꾸고 최고 기록을 max로만 합치면 기기 순서와 관계없이 같은 결과로 수렴한다(FR-012). 동기화 순서는 001 `SyncCoordinator`대로 run → engagement이므로 서버 검증 시점에는 이 기기의 run이 이미 올라가 있다.
- **Alternatives considered**: 서버 단독 계산은 offline 주 종료와 워치 지연 도착을 처리하지 못한다. 앱 단독(서버 저장 없음)은 재설치·기기 변경 때 7일 지난 주의 판정 근거(도착 시각)를 잃고, 최고 연속 기록이 줄 수 있다.

서버 검증이 422(그 주 run이 아직 서버에 부족)를 돌려주면 앱은 그 주를 `PENDING_SERVER`로 두고 다음 run 동기화 뒤 다시 보낸다. 로컬 표시는 바꾸지 않는다.

## R4. 주 판정 규칙

- **Decision**:
  - 판정 대상 주: 004 FR-005의 첫 주(첫 사다리를 적용한 주, `LadderReservation.appliedWeek`의 최솟값)부터 지금 시간대 기준 지난주까지. 그 전 주는 판정하지 않는다.
  - 완료 수: 004 `WeeklyProgressReader`가 돌려주는 그 `belongingWeek`의 인정 run 목록 수. 측정은 004가 넣지 않는다.
  - 주간 빈도: 그 주 월요일에 적용된 값. 001 profile `weeklyFrequency`와 `APPLIED`된 `GoalChangeReservation(field=WEEKLY_FREQUENCY)`의 `effectiveOn`으로 구하고 주 행에 복사한다(FR-009).
  - 성공: 완료 수 ≥ 주간 빈도.
  - 주 상태: `OPEN`(이번 주, 진행만 표시) → `EVALUATED`(주가 끝남, 실패→성공만 가능) → `FINAL`(`closesAt` 경과, 바뀌지 않음). `closesAt` = 다음 주 월요일 0시 + 7일(spec 초안), 판정 시점 사용자 시간대 기준으로 계산해 행에 저장한다.
  - 현재 연속 수: 마지막으로 끝난 주부터 거꾸로 이어진 성공 주의 수. 마지막으로 끝난 주가 실패면 0. 진행 중인 이번 주는 끊지 않는다.
  - 최고 연속 수: 지금까지 계산한 현재 연속 수와 저장된 값 중 큰 값. 줄이지 않는다(FR-008, FR-024).
- **Rationale**: FR-006~FR-012, FR-024와 004 FR-005·FR-027을 그대로 계산식으로 옮겼다. 다시 판정은 실패→성공만 허용하므로 XP·최고 기록이 깎일 일이 없다. 기록 도전 실패는 인정 여부에 영향이 없으므로 불이익이 없고(FR-010), 사다리 교체는 주 행을 건드리지 않는다.
- **Alternatives considered**: 주 행 없이 매번 run으로 다시 계산하는 방식은 7일 규칙과 "최고 기록 유지"를 지키려면 결국 상태가 필요하다.

## R5. 늦게 도착한 기록(워치 지연)

- **Decision**: Room 전용 `run_arrivals(runId, firstSeenAt)`에 run이 이 기기 Room에 처음 들어온 시각을 기록한다. 휴대폰에서 시작한 run은 시작 시각, 워치에서 넘어온 run은 휴대폰 수신 시각, 서버에서 복원된 run은 복원 시각이다. 주 판정은 `firstSeenAt < closesAt`인 run만 센다. `FINAL` 주는 run이 와도 다시 판정하지 않고 XP만 적립한다.
- **Rationale**: US2-7·FR-024의 "7일 안에 도착"은 휴대폰 도착 기준이다. 판정을 앱이 꺼져 있던 뒤에 처음 하는 경우에도 늦게 온 기록을 가려낼 수 있어야 같은 결과가 나온다.
- **Alternatives considered**: 서버 수신 시각은 offline 기간이 길면 정상 기록도 늦은 기록이 된다. 도착 시각을 서버까지 동기화하면 001 RunRecord 계약을 바꿔야 하는데, 서버의 주 병합(R3)이 이미 성공 결과를 보존하므로 이득이 없다.

## R6. 알림 종류별 전달 방식

| 알림·메시지 | 방식 | 이유 |
| --- | --- | --- |
| 하루 한 번 달리기 독려(+돌아보기) | 앱 로컬 `AlarmManager` 예약, 울린 순간 앱이 조건 확인 후 `NotificationManager` 표시 | 발송 조건(오늘 달렸는지, 이번 주 목표 달성, 스테이지 존재)이 아직 서버에 없는 offline 기록에 달려 있다. 네트워크 없이도 정해진 시각에 떠야 한다. |
| 알림 설정이 다른 기기에서 바뀜 | FCM data message `ENGAGEMENT_SETTINGS_CHANGED`(normal priority) | 이전 알림 기기의 예약을 바로 취소해야 하루 두 번을 막는다. |
| 계정 삭제 | FCM data message `ACCOUNT_DELETED`(high priority) + 각 기기의 다음 인증 실패 시 정리 | spec Edge Cases "계정을 삭제하면 예약된 알림을 모두 취소". |
| 친구 알림(014, MVP2) | FCM notification(014가 정함) | 012는 token 등록만 제공한다. |

- **Rationale**: 001 plan이 FCM을 012의 전송 수단으로 정했지만, 독려 알림은 서버가 판단할 수 없는 로컬 상태에 달려 있어 서버 push가 맞지 않는다. FCM은 기기 사이 상태를 맞추는 신호로만 쓴다.
- **Alternatives considered**: 서버가 정해진 시각에 FCM data message를 보내고 앱이 조건을 확인하는 방식은 네트워크·FCM 지연에 묶이고, 사용자에게 보이는 알림으로 이어지지 않는 high priority 메시지가 반복되면 FCM이 우선순위를 낮춘다. WorkManager는 실행 시각을 보장하지 않아(최소 지연만 보장) 5분 기준을 맞출 수 없다.

## R7. 정확한 알람 정책

- **Decision**:
  - `SCHEDULE_EXACT_ALARM`을 선언하고 `AlarmManager.canScheduleExactAlarms()`가 true면 `setExactAndAllowWhileIdle(RTC_WAKEUP)`, false면 `setAndAllowWhileIdle(RTC_WAKEUP)`(부정확)로 예약한다.
  - `USE_EXACT_ALARM`은 선언하지 않는다.
  - 알림 설정 화면에 "정시에 받기"(선택) 안내를 두고 `ACTION_REQUEST_SCHEDULE_EXACT_ALARM` 설정 화면으로 보낸다. 거절해도 알림은 켜진 상태로 부정확 예약을 쓴다.
  - 늦게 울린 알람: 예정 시각보다 60분(초안) 넘게 늦게 울리면 보내지 않고 `MISSED_LATE`로 기록한다.
  - 권한 상태 변경 broadcast(`ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED`)와 앱 복귀 때 다시 예약한다.
- **Rationale**: Android 14부터 새로 설치한 앱(target 13+)은 `SCHEDULE_EXACT_ALARM`이 기본 거부라 정확한 알람을 전제로 할 수 없다. `USE_EXACT_ALARM`은 Play 정책상 알람·캘린더 앱용이다. Android 12+ 부정확 알람은 보통 예정 시각 1시간 안에 울린다고 문서화돼 있어 60분 한도를 넘는 경우는 기기가 꺼져 있었거나 강한 배터리 제한이 걸린 경우로 본다(spec: 꺼져 있었으면 늦게 보내지 않음).
- **Alternatives considered**: `setWindow`는 Android 12+에서 최소 10분 창이 적용돼 5분을 못 맞추고 Doze에서 미뤄진다. `setAlarmClock`은 상태 표시줄에 알람 아이콘이 떠 사용자에게 알람 앱처럼 보인다.

**확인 필요(후속)**: 사용자 선택 시각 리마인더 용도의 `SCHEDULE_EXACT_ALARM` 선언이 Play 정책 심사에서 문제가 없는지. 임시 기본값은 위 결정(선언 + 사용자 선택 허용 + 부정확 대체)이다. 문제가 되면 선언을 빼고 부정확 예약만 쓰며, 그때는 모든 기기가 SC-003의 "그 밖의 기기"(60분 안) 기준으로 측정된다.

## R8. 알림 권한(Android 13+)

- **Decision**: 사용자가 "켜기"를 누르는 순간 API 33 이상이면 012가 `POST_NOTIFICATIONS`를 요청한다. 온보딩 마지막 단계도 002가 012 `RunReminderPrompt`를 넣은 것이라 요청 코드는 두 경우 모두 012에 있고, 002는 권한을 요청하지 않는다(002 R11은 이 결정을 따른다). OS 권한 허용만으로 켜지 않는다(FR-020). 사용자가 켰는데 권한이 없거나 `run_reminder` 채널이 꺼져 있으면 설정은 켜짐으로 저장하되 예약하지 않고, 설정 화면에 "알림 권한이 꺼져 있어 보내지 못해요"와 OS 설정 링크를 보여 준다(FR-017). 권한 상태는 001 `PermissionStateProvider`를 읽는다. API 32 이하는 `notificationApplicable=false`이며 `areNotificationsEnabled()`만 본다.
- **Rationale**: 사용자의 의도(켜짐)와 OS 상태를 분리해 두면 권한을 나중에 허용했을 때 다시 설정하지 않아도 된다.
- **Alternatives considered**: 권한 거절 시 설정을 꺼짐으로 되돌리는 방식은 사용자의 시간·요일 선택을 잃는다.

채널: `run_reminder`(이름 "달리기 알림", importance DEFAULT)를 앱 시작 때 만든다. 001 권한 흐름의 알림 단계는 이미 결정된 상태면 건너뛴다.

## R9. 계정당 하루 한 번 — 알림 기기 지정

- **Decision**: 알림 설정에 `notificationDeviceId`를 둔다. 설정을 저장한 기기가 알림 기기가 되고, 그 기기만 예약한다. 다른 기기는 `ENGAGEMENT_SETTINGS_CHANGED`를 받거나 설정을 동기화하면 예약을 취소한다. 다른 기기의 설정 화면에는 "다른 기기에서 알림을 받고 있어요 · 이 기기로 받기"를 보여 준다. 알림 기기가 바뀌는 날에는 서버의 `lastSentOn`을 보고 이미 보냈으면 그날은 보내지 않는다.
- **Rationale**: 여러 기기가 각자 마지막 발송 날짜를 들고 있으면 offline에서 하루 두 번을 막을 수 없다(SC-003).
- **Alternatives considered**: 서버 lock으로 기기 간 조정하는 방식은 알람이 울린 순간 네트워크를 요구한다.

## R10. 발송 조건과 문구

- **Decision**: 알람이 울리면 `ReminderPlanner.decide(...)`가 아래 순서로 판단하고 처음 걸린 사유를 `reminder_logs`에 남긴다.

| 순서 | 조건 | 걸리면 |
| --- | --- | --- |
| 1 | 로그인 계정 활성, 설정 켜짐, 이 기기가 알림 기기 | `SKIPPED_NOT_ACTIVE` |
| 2 | 오늘(현재 시간대 날짜)이 선택 요일 | `SKIPPED_NOT_SELECTED_DAY`(예약 오류. 알림 없이 다음 예약만) |
| 3 | 예정 시각 + 60분 이내 | `MISSED_LATE` |
| 4 | 알림 권한·채널 허용 | `SKIPPED_NO_PERMISSION` |
| 5 | 스테이지 있음(001 StageState non-null) | `SKIPPED_NO_STAGE` |
| 6 | 오늘 이미 보냄(`lastSentOn`) | `SKIPPED_ALREADY_SENT` |
| 7 | 오늘 시작한 run이 없음(종류·완료 무관, 진행 중 포함) | `SKIPPED_RAN_TODAY` |
| 8 | 이번 주 완료 수 < 이번 주 기준 주간 빈도 | `SKIPPED_WEEK_DONE` |
| – | 모두 통과 | 표시, `SENT` |

  - "오늘 달렸다"는 Room run의 `start.localDate`가 오늘인 run이 하나라도 있는 경우다(초안).
  - 문구: 제목 "오늘은 {기록 유지|기록 도전|인터벌} 달리기 날이에요"(004가 주는 다음 기본 종류), 본문은 돌아보기가 있을 때만 "한 달 전 오늘은 {거리}km를 {분}분 달렸어요". 문장마다 001 코치 규칙을 통과한 고정 템플릿이며 빌드 때 `CoachPhraseRuleChecker`로 검사한다.
  - 누르기: 알림 본문 → 005 달리기 시작 화면(`learnrun://prerun`). 돌아보기가 있으면 action button "그날 기록 보기" → 011 상세(`learnrun://records/{runId}`).
- **Rationale**: FR-013~FR-019. 알림은 위아래 영역을 따로 누를 수 없으므로 돌아보기 이동은 action button으로 나눈다. 진행 중이거나 짧게 끝낸 기록도 "오늘 달렸다"로 보아야 달리는 도중이나 직후에 독려 알림이 오지 않는다.
- **Alternatives considered**: 완료한 스테이지 달리기만 "달렸다"로 보면 측정을 한 날이나 중단한 날에 알림이 온다.

## R11. 돌아보기

- **Decision**: `LookbackFinder`는 오늘 날짜에서 한 달을 뺀 날짜를 구하되 일(day)이 오늘과 다르면(3/31 → 2/28처럼 보정된 경우) 돌아보기를 붙이지 않는다. 대상은 `start.localDate`가 그 날짜인 모든 run이며 거리와 이동 시간(`movingMs`)을 합한다. 여러 개면 합계로 문구를 만들고 "그날 기록 보기"는 가장 먼저 시작한 run 상세로 간다(초안).
- **Rationale**: spec Edge Cases(없는 날짜 건너뛰기, 두 번 달리면 합계). `java.time`의 `minusMonths`는 말일로 보정하므로 일 비교가 필요하다.
- **Alternatives considered**: 같은 요일 기준은 spec이 명시적으로 제외했다.

## R12. 알림 설정 저장과 동기화

- **Decision**: `PUT /me/notification-settings` 한 번으로 `enabled`, `notificationTime`, `notificationDays`, `notificationDeviceId`를 저장한다. 서버는 시간·요일을 001 `user_profiles`에, 켜짐·기기를 012 `notification_settings`에 한 트랜잭션으로 쓰고 profile revision도 올린다. 켜려면 시간과 요일 1개 이상이 필요하며 없으면 422 `DAYS_REQUIRED`(FR-021). 앱은 Room에 먼저 쓰고 outbox로 보낸다. 충돌은 001 profile과 같은 서버 수신 순서 last-write다. 저장 직후 앱은 기존 예약을 취소하고 새 설정으로 다시 예약한다(FR-023). 초기 시간 선택 값은 07:00(spec 초안)이고 저장 전 화면 기본값일 뿐 profile에 미리 쓰지 않는다.
- **Rationale**: 켜짐과 시간·요일이 다른 요청으로 나뉘면 한쪽만 반영되는 중간 상태가 생긴다. 저장 위치는 spec FR-022·002 FR-026이 정한 대로 나눈다.
- **Alternatives considered**: 001 `PATCH /me/profile`과 012 endpoint를 따로 부르는 방식은 부분 실패를 다뤄야 한다.

## R13. FCM token과 서버 설정

- **Decision**: 앱 설치 단위 `deviceId`(UUID, Room 보관, 001 PermissionState의 deviceId와 같은 값)로 `PUT /me/push-devices/{deviceId}`에 FCM token을 등록하고, token 갱신(`onNewToken`)·로그인 때 다시 보낸다. 로그아웃 때 `DELETE`한다. FCM이 `UNREGISTERED`를 돌려주면 서버가 행을 지운다. 서버는 Firebase Admin SDK HTTP v1을 쓰고 service account는 서버 secret으로만 둔다.
- **Rationale**: 014도 같은 token을 쓸 수 있도록 계정·기기 단위로 둔다.
- **Alternatives considered**: token을 profile 필드로 두면 다중 기기를 표현하지 못한다.

**확인 필요(후속)**: Firebase 프로젝트 생성·service account 발급 주체. 임시 기본값은 `push.provider=log`(전송하지 않고 로그만)이며, 이 동안 다른 기기의 예약 정리는 앱 시작 시 설정 동기화로만 이뤄진다.

## R14. 지표 수집

- **Decision**: `reminder_logs`(날짜, 예정 시각, 울린 시각, 결과 사유, 돌아보기 포함, 정확한 알람 여부)를 Room에 남기고 engagement sync로 서버에 append한다. 같은 날 알람이 두 번 울리면(재예약·부팅 등) 행도 두 개이며 PK에 `firedAt`이 들어간다. SC-003 지연 = 표시 시각 − 예정 시각이고, `exact=true`는 5분, `exact=false`는 60분 기준으로 나눠 본다. SC-004는 `SENT` 날짜의 run 비율과 알림 꺼진 사용자의 일별 run 비율을 비교한다. SC-005는 `streak_weeks`와 run으로 계산한다. SC-001·SC-002는 fixture 테스트, SC-006은 사용자 검증(001과 같은 방식)으로 잰다.
- **Rationale**: 알림 결과는 기기에서만 알 수 있으므로 로그를 올려야 서버에서 비율을 낼 수 있다. 건강 수치는 담지 않는다.
- **Alternatives considered**: 외부 analytics SDK는 이 지표 하나 때문에 제3자 전송을 늘린다.

## R15. 계정 삭제·로그아웃

- **Decision**: 삭제 확정 시 이 기기는 즉시 알람 취소·Room 정리(001 절차)를 하고, 서버는 세션을 폐기하기 전에 그 계정의 모든 push device로 `ACCOUNT_DELETED`를 보낸 뒤 `push_devices`를 지운다. 받은 기기는 알람을 취소한다. 메시지를 못 받은 기기도 다음 API 호출의 401/403에서 같은 정리를 하고, 알람이 그 전에 울리면 R10 1번 조건(로컬 계정 상태)에서 막는다. 로그아웃은 그 기기 예약만 취소하고 token을 지운다.
- **Rationale**: spec Edge Cases. FCM은 best-effort라 로컬 판단을 함께 둔다.
- **Alternatives considered**: 서버 응답만 기다리는 방식은 offline 기기의 알람을 막지 못한다.

## R16. 초안 값 정리

| 값 | 초안 | 출처·위치 |
| --- | --- | --- |
| XP 표(유지·도전·인터벌·측정 10, 통과 보너스 +10) | spec FR-002 | `xp-rules.json` 1.0.0 |
| 연속 기록 단위 | 주(월요일 0시) | spec Assumptions |
| 다시 판정 기간 | 주 종료 후 7일 | spec FR-024 |
| 알림 시간 선택 초깃값 | 07:00 | spec FR-020 |
| 늦게 울린 알람 허용 | 60분 | R7 |
| "오늘 달렸다" | 오늘 시작한 run 하나 이상(종류·완료 무관) | R10 |
| 돌아보기 이동 대상(여러 개) | 가장 먼저 시작한 run | R11 |
| 하루 한 번 | 알림 기기에서 설정 시각 한 번 | spec Assumptions, R9 |
