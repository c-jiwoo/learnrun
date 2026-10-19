# 012 데이터 모델

공통 타입과 RunRecord·RunStartSnapshot·Judgement·MeasurementResult·UserProfile·GoalChangeReservation·LadderReservation·PermissionState는 [001 data-model](../001-foundation/data-model.md)을 따른다. 여기서는 012가 소유하는 표만 정의한다. `?`는 null 허용이다.

## 1. XP 적립 기록 — XpAward

저장: 앱 Room `xp_awards`, PostgreSQL `xp_awards`. run 1:0..1. append-only(계정 삭제 때만 제거).

| 필드 | 타입 | 규칙 |
| --- | --- | --- |
| id | Id | 서버 행이 확정 id. 앱 임시 행은 로컬 id를 쓰고 확정 때 서버 id로 바꾼다. |
| userId, runId | Id, Id | `(userId, runId)` unique. runId는 FK cascade 없는 참조(기록이 지워져도 XP 유지, FR-003). |
| runKind | `ASSESSMENT/MAINTENANCE/CHALLENGE/INTERVAL` | run 시작 조건 복사. |
| lines | List<XpLine> | `{reason, amount:Int}`. 1~2개. reason은 `MAINTENANCE_COMPLETE`, `CHALLENGE_COMPLETE`, `CHALLENGE_PASS_BONUS`, `INTERVAL_COMPLETE`, `ASSESSMENT_COMPLETE`. 같은 reason 중복 금지. `CHALLENGE_PASS_BONUS`는 `CHALLENGE_COMPLETE`와 함께만. |
| amount | Int | lines 합. > 0. 0 XP는 행을 만들지 않는다. |
| belongingWeek | LocalDate | run 시작 조건의 소속 주 복사(011 주간 표시용). |
| ruleVersion | String | `xp-rules.json` version. 표가 바뀌어도 다시 계산하지 않는다. |
| earnedAt | Instant | 서버: 확정 트랜잭션 시각. 앱 임시: 로컬 판정 확정 시각. |
| source | `PROVISIONAL/CONFIRMED` | Room 전용. 서버 행 수신 시 CONFIRMED. |
| revision, updatedAt, changeSeq | Long, Instant, Long | 001 서버 메타데이터. |

전이: (없음) → `PROVISIONAL`(앱, 판정 확정 직후) → `CONFIRMED`(서버 행 수신). 서버 행이 먼저 오면 바로 CONFIRMED. 값이 다르면 서버 값으로 바꾼다. 확정 뒤에는 바뀌지 않는다.

생성 조건은 [research.md](research.md) R2 표를 따른다. 판정 `PENDING`, `tracking.completed != true`(001 계약 1.1.0, 측정 제외), 측정의 `endReason ∈ {APP_EXIT, PERMISSION_REVOKED}`이면 만들지 않는다. 004 `stageRunRecognized`는 조건에 쓰지 않는다.

누적 XP = 사용자의 `xp_awards.amount` 합. 별도 합계 열을 두지 않고 Room 조회 시 합산한다(FR-005, 011 상단).

## 2. 연속 기록 주 결과 — StreakWeek

저장: 앱 Room `streak_weeks`, PostgreSQL `streak_weeks`. PK `(userId, weekStart)`.

| 필드 | 타입 | 규칙 |
| --- | --- | --- |
| userId, weekStart | Id, LocalDate | weekStart는 월요일. 004 첫 판정 주 이상. |
| weeklyFrequency | Int | 2~5. 그 주 월요일 적용 값(FR-009). 처음 쓴 뒤 바꾸지 않는다. |
| completedCount | Int | ≥0. 004 인정 run 중 `firstSeenAt < closesAt`인 수. 줄지 않는다. |
| success | Boolean? | OPEN이면 null. `completedCount ≥ weeklyFrequency`. false→true만 가능. |
| state | `OPEN/EVALUATED/FINAL` | 아래 전이. |
| zoneId | ZoneId | 판정 시점 사용자 시간대. closesAt 계산 근거. |
| closesAt | Instant | 다음 주 월요일 0시(zoneId) + 7일. |
| evaluatedAt | Instant? | 처음 판정한 시각. |
| syncState | `PENDING/SYNCED/PENDING_SERVER` | Room 전용. PENDING_SERVER는 서버 검증 422 후 재전송 대기. |
| revision, updatedAt | Long, Instant | 서버 메타데이터. |

전이:

```text
OPEN ──(주 종료)──▶ EVALUATED(success=true|false) ──(closesAt 경과)──▶ FINAL
                       └─ success=false → true (늦게 온 인정 run, closesAt 전)
```

- FINAL 이후 completedCount·success는 바뀌지 않는다. 늦은 run은 XP만 적립한다.
- 서버 병합: `success = old OR new`, `completedCount = max`, `state = max(OPEN<EVALUATED<FINAL)`, weeklyFrequency가 서버 계산과 다르면 422 `FREQUENCY_MISMATCH`. `success=true`인데 서버에 동기화된 그 주 인정 run 수가 빈도보다 적으면 422 `RUNS_NOT_SYNCED`.

## 3. 연속 기록 상태 — StreakState

저장: 앱 Room `streak_state`(PK userId). 서버는 `bestStreak`만 `streak_best`(PK userId)에 보관한다.

| 필드 | 타입 | 규칙 |
| --- | --- | --- |
| userId | Id | |
| unit | `WEEK` | spec 초안. |
| currentStreak | Int | ≥0. 주 결과로 다시 계산하는 파생 값. |
| bestStreak | Int | ≥ currentStreak. max로만 갱신(FR-008). 서버와 max 병합. |
| lastEvaluatedWeek | LocalDate? | 마지막으로 EVALUATED가 된 주. |
| lastSuccessWeek | LocalDate? | 마지막 성공 주. |
| thisWeekStart | LocalDate | 현재 시간대 기준 이번 주 월요일. |
| thisWeekCompleted, thisWeekFrequency | Int, Int | 004 완료 수와 이번 주 기준 빈도. 011 FR-009와 같은 값. 표시용 캐시. |
| computedAt | Instant | |

`currentStreak`는 `streak_weeks`를 `lastEvaluatedWeek`부터 거꾸로 읽어 연속 success 수를 센다. 판정 대상 첫 주 이전에서 멈춘다.

## 4. 알림 설정 — NotificationSettings

저장: 앱 Room `notification_settings`, PostgreSQL `notification_settings`. PK userId. 시간·요일은 001 `user_profiles.notificationTime`, `notificationDays`에 있고 여기서는 복사하지 않는다.

| 필드 | 타입 | 규칙 |
| --- | --- | --- |
| userId | Id | |
| enabled | Boolean | 초기 false(FR-020). true면 profile `notificationTime` non-null, `notificationDays` 1개 이상 필수. |
| notificationDeviceId | Id? | 예약하는 기기. enabled=true면 필수. |
| lastSentOn | LocalDate? | 계정 기준 마지막 발송 날짜. reminder log의 SENT로 갱신, max만. |
| revision, updatedAt, changeSeq | Long, Instant, Long | 서버 메타데이터. 저장 요청은 profile revision과 함께 증가. |

전이: `꺼짐(요일 미선택) → 켜짐(시간·요일 지정)`, `켜짐 ↔ 꺼짐`(시간·요일 유지), `켜짐 → 켜짐`(시간·요일 변경 시 재예약, FR-023). 이번 주 목표 달성으로 발송을 생략해도 enabled는 그대로다(FR-015).

## 5. 예약 상태 — ReminderSchedule (Room 전용)

| 필드 | 타입 | 규칙 |
| --- | --- | --- |
| userId | Id | 현재 로그인 계정만 행이 있다. |
| scheduledFor | Instant? | 다음 알람 시각. 꺼짐·권한 없음·알림 기기 아님이면 null. |
| zoneId | ZoneId | 예약 계산에 쓴 시간대. 바뀌면 다시 예약. |
| exact | Boolean | 정확한 알람으로 예약했는지. |
| nextDisplayAt | Instant? | 설정 화면 "다음 알림" 표시용. 이번 주 목표 달성이면 다음 주 첫 선택 요일. |
| blockedReason | `DISABLED/NO_DAYS/NO_PERMISSION/NOT_NOTIFICATION_DEVICE/NO_STAGE/WEEK_DONE`? | 설정 화면 안내 문구 선택. |

PendingIntent requestCode는 계정당 하나로 고정해 중복 예약을 막는다.

## 6. 발송 기록 — ReminderLog

저장: 앱 Room `reminder_logs` + outbox, PostgreSQL `reminder_logs`(append-only). PK `(userId, deviceId, localDate, firedAt)`. 알람이 울릴 때마다 한 행이며 같은 날 여러 행이 있을 수 있다(두 번째 행은 보통 `SKIPPED_ALREADY_SENT`). 같은 PK를 다시 받으면 무시한다.

| 필드 | 타입 | 규칙 |
| --- | --- | --- |
| userId, deviceId, localDate | Id, Id, LocalDate | 알람이 울린 날짜(현재 시간대). |
| scheduledFor, firedAt, postedAt | Instant, Instant, Instant? | firedAt은 receiver가 실행된 시각이며 PK에 들어간다. postedAt은 SENT일 때만. |
| outcome | `SENT/SKIPPED_NOT_ACTIVE/SKIPPED_NOT_SELECTED_DAY/MISSED_LATE/SKIPPED_NO_PERMISSION/SKIPPED_NO_STAGE/SKIPPED_ALREADY_SENT/SKIPPED_RAN_TODAY/SKIPPED_WEEK_DONE` | research R10 순서의 첫 사유. |
| runKindShown | `MAINTENANCE/CHALLENGE/INTERVAL`? | SENT일 때 문구의 종류. |
| lookbackIncluded | Boolean | 돌아보기를 붙였는지. |
| exact | Boolean | 정확한 알람 경로였는지(SC-003 구분). |

건강 수치·거리 값은 남기지 않는다.

## 7. 돌아보기 항목 — LookbackItem (파생, 저장 안 함)

`{baseDate:LocalDate, runIds:List<Id>, totalDistanceMeters:Meters, totalMovingMs:Long, text:String, targetRunId:Id}`. 알람 처리 중에만 만든다. baseDate가 오늘에서 한 달 뺀 날짜이고 일(day)이 같을 때만 존재한다. targetRunId는 가장 먼저 시작한 run.

## 8. 도착 시각 — RunArrival (Room 전용)

`{runId:Id PK, firstSeenAt:Instant}`. run이 이 기기 Room에 처음 저장된 시각. 서버로 보내지 않는다. 주 판정의 7일 규칙에만 쓴다(research R5).

## 9. Push 기기 — PushDevice

저장: PostgreSQL `push_devices`. PK `(userId, deviceId)`.

| 필드 | 타입 | 규칙 |
| --- | --- | --- |
| userId, deviceId | Id, Id | deviceId는 앱 설치 단위 UUID. |
| platform | `ANDROID` | |
| fcmToken | String | 로그·응답에 원문을 남기지 않는다. 같은 token이 다른 계정에 있으면 그 행을 지운다. |
| appVersion | String | |
| registeredAt, lastSeenAt | Instant, Instant | |

로그아웃·`UNREGISTERED` 응답·계정 삭제 때 행을 지운다.

## 001·004와의 관계

- 읽기: RunRecord `start.kind`·`start.localDate`·`start.belongingWeek`·`distanceMeters`·`movingMs`·`tracking.completed`(001 계약 1.1.0), Judgement `status`·`promotionApplied`, MeasurementResult `endReason`, 로그인 응답 `accountHint`(001 계약 1.1.0), UserProfile `weeklyFrequency`·`notificationTime`·`notificationDays`, GoalChangeReservation(주간 빈도 이력), LadderReservation `appliedWeek`, StageState 존재 여부, PermissionState `notification`.
- 004 계산 결과(주간 완료 수·인정 run 목록·다음 기본 종류)는 004 port로 읽고 012가 다시 계산하지 않는다.
- 쓰기: 001 profile의 알림 시간·요일은 012 설정 저장 트랜잭션에서만 함께 쓴다. 그 밖의 001 엔티티는 쓰지 않는다.
- 계정 삭제(001 FR-004): 012의 모든 표를 삭제 절차에 포함하고 알람·token을 정리한다.
