# 012 데이터 모델

공통 타입과 RunRecord·RunStartSnapshot·Judgement·MeasurementResult·UserProfile·GoalChangeReservation·LadderReservation·PermissionState는 [001 data-model](../001-foundation/data-model.md)을 따른다. 여기서는 012가 소유하는 표만 정의한다. `?`는 null 허용이다.

## 1. XP 적립 기록 — XpAward

저장: 앱 Room `xp_awards`, PostgreSQL `xp_awards`. run 1:0..1. append-only(탈퇴 때만 제거).

| 필드 | 타입 | 규칙 |
| --- | --- | --- |
| id | Id | 서버 행이 확정 id. 앱 임시 행은 로컬 id를 쓰고 확정 때 서버 id로 바꾼다. |
| userId, runId | Id, Id | `(userId, runId)` unique. runId는 FK cascade 없는 참조(기록이 지워져도 XP 유지, FR-003). |
| runKind | `ASSESSMENT/MAINTENANCE/CHALLENGE` | run 시작 조건 복사. |
| lines | List<XpLine> | `{reason, amount:Int}`. 1~2개. reason은 `MAINTENANCE_COMPLETE`, `CHALLENGE_COMPLETE`, `CHALLENGE_PASS_BONUS`, `ASSESSMENT_COMPLETE`. 같은 reason 중복 금지. `CHALLENGE_PASS_BONUS`는 `CHALLENGE_COMPLETE`와 함께만. |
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
| weeklyFrequency | Int | 1~7(2026-11-03, 002 FR-014 변경). 그 주 월요일 적용 값(FR-009). 처음 쓴 뒤 바꾸지 않는다. 새 규칙에서도 필드·계약과 전송 값은 유지한다(2026-11-11). |
| completedCount | Int | ≥0. 004 인정 run 중 `firstSeenAt < closesAt`인 수. 줄지 않는다. |
| success | Boolean? | OPEN 주는 성공 전 null, 성공 조건을 채운 기록 저장 즉시 true(FR-007). 2026-11-09 이후 주는 완료 수 ≥ 1, 그 전 주는 완료 수 ≥ 그 주 주간 빈도(2026-11-11). 주가 끝나면 true/false. null→true, false→true만 가능. |
| state | `OPEN/EVALUATED/FINAL` | 아래 전이. |
| zoneId | ZoneId | 판정 시점 사용자 시간대. closesAt 계산 근거. |
| closesAt | Instant | 다음 주 월요일 0시(zoneId) + 7일. |
| evaluatedAt | Instant? | 처음 판정한 시각. |
| syncState | `PENDING/SYNCED/PENDING_SERVER` | Room 전용. PENDING_SERVER는 서버 검증 422 후 재전송 대기. |
| revision, updatedAt | Long, Instant | 서버 메타데이터. |

전이:

```text
OPEN(success=null) ──(해당 주 성공 조건 충족)──▶ OPEN(success=true)
   │                                          │
   └──(주 종료)──▶ EVALUATED(success=false)    └──(주 종료)──▶ EVALUATED(success=true)
                       └─ false → true (늦게 온 인정 run, closesAt 전)
EVALUATED ──(closesAt 경과)──▶ FINAL
```

- 성공 조건은 2026-11-09 이후 주는 완료 수 ≥ 1, 그 전 주는 완료 수 ≥ 그 주 주간 빈도다. 이번 변경으로 이전 주를 다시 판정하지 않으며 7일 재판정 창에서도 소속 주의 기준을 유지한다(2026-11-11).
- FINAL 이후 completedCount·success는 바뀌지 않는다. 늦은 run은 XP만 적립한다.
- 서버 병합: `success = old OR new`, `completedCount = max`, `state = max(OPEN<EVALUATED<FINAL)`, weeklyFrequency가 서버 계산과 다르면 422 `FREQUENCY_MISMATCH`. `success=true`인데 서버에 동기화된 그 주 인정 run 수가 2026-11-09 이후 주는 1보다 적거나, 그 전 주는 weeklyFrequency보다 적으면 422 `RUNS_NOT_SYNCED`(2026-11-11).

## 3. 연속 기록 상태 — StreakState

저장: 앱 Room `streak_state`(PK userId). 서버는 `bestStreak`만 `streak_best`(PK userId)에 보관한다.

| 필드 | 타입 | 규칙 |
| --- | --- | --- |
| userId | Id | |
| unit | `WEEK` | spec 초안. |
| currentStreak | Int | ≥0. 주 결과로 다시 계산하는 파생 값. 이번 주가 success=true면 이번 주를 포함한다(FR-007). |
| bestStreak | Int | ≥ currentStreak. max로만 갱신(FR-008). 이번 주 첫 인정 러닝으로 currentStreak가 늘면 바로 갱신(2026-11-11). 서버와 max 병합. |
| lastEvaluatedWeek | LocalDate? | 마지막으로 EVALUATED가 된 주. |
| lastSuccessWeek | LocalDate? | 마지막 성공 주. |
| thisWeekStart | LocalDate | 현재 시간대 기준 이번 주 월요일. |
| thisWeekCompleted, thisWeekFrequency | Int, Int | 004 완료 수와 이번 주 기준 빈도. 011 FR-009와 같은 값. 표시용 캐시. |
| goalCardShownWeek | LocalDate? | Room 전용. 홈 목표 달성 카드를 마지막으로 보여 준 주(FR-025, research R17). 같은 주면 다시 띄우지 않는다. |
| computedAt | Instant | |

`currentStreak`는 이번 주 행이 success=true면 이번 주부터, 아니면 `lastEvaluatedWeek`부터 거꾸로 읽어 연속 success 수를 센다. 판정 대상 첫 주 이전에서 멈춘다.

## 4. 알림 설정 — NotificationSettings

저장: 앱 Room `notification_settings`, PostgreSQL `notification_settings`. PK userId. 시간·요일은 001 `user_profiles.notificationTime`, `notificationDays`에 있고 여기서는 복사하지 않는다.

| 필드 | 타입 | 규칙 |
| --- | --- | --- |
| userId | Id | |
| enabled | Boolean | 초기 false(FR-020). true면 profile `notificationTime` non-null, `notificationDays` 1개 이상 필수. |
| notificationDeviceId | Id? | 예약하는 기기. 마지막으로 설정을 저장한 기기(FR-026). enabled=true면 필수. 다른 기기는 동기화 때 이 값을 보고 예약을 지운다. |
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
| blockedReason | `DISABLED/NO_DAYS/NO_PERMISSION/NOT_NOTIFICATION_DEVICE/NO_STAGE/WEEK_DONE`? | 설정 화면 안내 문구 선택. `NOT_NOTIFICATION_DEVICE`는 예약을 지운 이유로만 쓰고 기기 선택 UI는 두지 않는다. |

PendingIntent requestCode는 계정당 하나로 고정해 중복 예약을 막는다.

## 6. 발송 기록 — ReminderLog

저장: 앱 Room `reminder_logs` + outbox, PostgreSQL `reminder_logs`(append-only). PK `(userId, deviceId, localDate, firedAt)`. 알람이 울릴 때마다 한 행이며 같은 날 여러 행이 있을 수 있다(두 번째 행은 보통 `SKIPPED_ALREADY_SENT`). 같은 PK를 다시 받으면 무시한다.

| 필드 | 타입 | 규칙 |
| --- | --- | --- |
| userId, deviceId, localDate | Id, Id, LocalDate | 알람이 울린 날짜(현재 시간대). |
| scheduledFor, firedAt, postedAt | Instant, Instant, Instant? | firedAt은 receiver가 실행된 시각이며 PK에 들어간다. postedAt은 SENT일 때만. |
| outcome | `SENT/SKIPPED_NOT_ACTIVE/SKIPPED_NOT_SELECTED_DAY/MISSED_LATE/SKIPPED_NO_PERMISSION/SKIPPED_NO_STAGE/SKIPPED_ALREADY_SENT/SKIPPED_RAN_TODAY/SKIPPED_WEEK_DONE` | research R10 순서의 첫 사유. |
| runKindShown | `MAINTENANCE/CHALLENGE`? | SENT일 때 문구의 종류. |
| lookbackIncluded | Boolean | 돌아보기를 붙였는지. |
| exact | Boolean | 정확한 알람 경로였는지(SC-003 구분). |

건강 수치·거리 값은 남기지 않는다.

## 7. 돌아보기 항목 — LookbackItem (파생, 저장 안 함)

`{baseDate:LocalDate, runIds:List<Id>, totalDistanceMeters:Meters, totalMovingMs:Long, text:String}`. 알람 처리와 설정 화면 미리보기에서만 만든다. baseDate가 기준 날짜(알람은 오늘, 미리보기는 다음 예정일)에서 한 달 뺀 날짜이고 일(day)이 같을 때만 존재한다. 기록 상세로 가는 경로는 없다(FR-018).

## 8. 도착 시각 — RunArrival (Room 전용)

`{runId:Id PK, firstSeenAt:Instant}`. run이 이 기기 Room에 처음 저장된 시각. 서버로 보내지 않는다. 주 판정의 7일 규칙에만 쓴다(research R5).

## 9. 알림 미리보기 — ReminderPreview (파생, 저장 안 함)

`{fireDate:LocalDate, fireTime:LocalTime, title:String, body:String?}`. 설정 화면 "이렇게 와요"(FR-021). `ReminderPlanner.next`의 다음 예정일, 004 `nextDefaultKind(fireDate)`, `LookbackFinder.find(fireDate)`로 만든다. body는 돌아보기가 있을 때만. 꺼짐·권한 없음·다음 예정 없음이면 만들지 않는다(research R18).

## 001·004와의 관계

- 읽기: RunRecord `start.kind`·`start.localDate`·`start.belongingWeek`·`distanceMeters`·`movingMs`·`tracking.completed`(001 계약 1.1.0), Judgement `status`·`promotionApplied`, MeasurementResult `endReason`, UserProfile `weeklyFrequency`·`notificationTime`·`notificationDays`, GoalChangeReservation(주간 빈도 이력), LadderReservation `appliedWeek`, StageState 존재 여부, PermissionState `notification`.
- 004 계산 결과(주간 완료 수·인정 run 목록·다음 기본 종류)는 004 port로 읽고 012가 다시 계산하지 않는다.
- 쓰기: 001 profile의 알림 시간·요일은 012 설정 저장 트랜잭션에서만 함께 쓴다. 그 밖의 001 엔티티는 쓰지 않는다.
- 탈퇴(001 FR-004): 012의 모든 표를 삭제 절차에 포함하고 알람을 정리한다. 012는 FCM token을 저장하지 않는다(research R13).

## 2026-11-05 기존 보상 보존

폐기된 INTERVAL 러닝의 종류는 MAINTENANCE로 옮기되 적립된 XP 금액·적립 시각·runId·중복 방지 키는 유지한다. 과거 INTERVAL_COMPLETE 사유는 MAINTENANCE_COMPLETE로 옮긴다. 새 적립 이벤트를 만들거나 기존 완료 수·XP를 재계산·차감하지 않는다.
