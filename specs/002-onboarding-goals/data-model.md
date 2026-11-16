# 002 데이터 모델

공통 타입(`Id`, `Instant`, `LocalDate`, `Axis`, `Goal` 등)과 저장 원칙은 [001 data-model](../001-foundation/data-model.md)을 따른다. 이 spec은 001 엔티티를 재정의하지 않고, 어떤 필드를 어떤 규칙으로 채우는지와 이 spec 고유의 `OnboardingProgress`만 정의한다.

## 1. 001 사용자 프로필에 채우는 값 — UserProfile(001 §2)

| 필드 | 이 spec의 입력 | 검증(FR) |
| --- | --- | --- |
| `experience` | 경험 화면 | `NEW/PAST/CURRENT` 중 하나, 필수(FR-001) |
| `continuousRunAnswerMinutes` | 맞춤 질문(2026-11-16 삭제, 쓰지 않음) | 0·5·10·20·30 중 하나. "잘 모르겠어요"는 0이고 NEW에서만 가능(FR-002, research R2) |
| `axis` | 목표 화면 | 필수. 기본값은 경험별 추천(FR-004). 프로필 목표 종류를 그대로 저장하고, 스테이지 축은 아래 §1.1 규칙으로 바꿔 쓴다(FR-009·027) |
| `targetDistanceMeters` | 목표 화면(RECORD) | RECORD면 필수, 그 외 null. 프리셋 1000·3000·5000·10000·21097.5·42195 또는 1000~42000의 500 배수(FR-007) |
| `goal` | 목표 화면 | 축별 표현은 research R4(001 계약 1.1.0의 선택 필드). DURATION `durationMs` 10~240분·5분 배수(FR-006, 2026-11-16 120분에서 올림). DISTANCE `distanceMeters`는 위 거리 규칙. RECORD는 `distanceMeters` 필수, `targetTimeMs`는 선택이며 있으면 그 거리의 세계 기록보다 느리고 목표 거리 km × 900초 이하(FR-008, 2026-11-06 변경). WEIGHT `targetWeightKg`(< `currentWeightKg`)와 `periodWeeks`(4~24)는 각각 선택(FR-010·012) |
| `currentWeightKg` | 체중 입력 | WEIGHT면 필수. 30.0~200.0, 소수 첫째 자리까지(FR-010). 002가 직접 patch하지 않고 011 `WeightRecordRepository.addManual`이 체중 기록과 함께 쓴다(§4) |
| `weeklyFrequency` | 주간 빈도 | 1~7 정수(2026-11-03 변경), 기본값 NEW·PAST 2, CURRENT 3(FR-014·015) |
| `notificationTime`, `notificationDays` | 012 알림 안내 | 002가 쓰지 않는다. 012 `NotificationSettingsRepository.save`가 켤 때 저장한다(FR-025·026, §4) |

### 1.1 프로필 목표 종류 → 스테이지 축 (`ProfileStageTarget`, 2026-11-06)

003·004가 스테이지 상태를 만들 때 프로필을 아래처럼 읽는다. 프로필 값은 바꾸지 않는다(FR-027·028).

| 프로필 `axis` | 스테이지 축 | 고정값 | 목표 기록 |
| --- | --- | --- | --- |
| DURATION | 시간 고정(`DURATION`) | `goal.durationMs`, 없으면 30분 | 없음. 최종 목표 거리는 비어 있으면 VDOT 추천값(FR-029) |
| DISTANCE | 거리 고정(`DISTANCE`) | `goal.distanceMeters`, 없으면 5km | 없음. 비어 있으면 VDOT 추천값(FR-029) |
| RECORD | 거리 고정(`DISTANCE`) | `targetDistanceMeters` | `goal.targetTimeMs`, 없으면 VDOT 추천값(FR-029) |
| WEIGHT(레거시) | 시간 고정(`DURATION`) | 30분 | 없음 |

스테이지 축에는 `RECORD`를 쓰지 않는다. 세계 기록 기준은 남자 세계 기록표(트랙 1500·3000·5000·10000m, 도로 하프·마라톤, 성별 구분 없음)와, 그 사이 거리는 양쪽 표준 거리 기록의 VDOT를 log(거리)에 대해 선형 보간한 VDOT로 환산한 기록이다. 1500m보다 짧거나 마라톤보다 긴 거리는 가장 가까운 기록의 VDOT를 쓴다. 표는 004 `StageRuleConfig.worldRecords`에 하나만 두고, VDOT 환산식은 앱·서버 모두 004의 여정 규칙 구현을 쓴다(2026-11-06 결정).

축을 바꾸면 이전 축 전용 값은 지운다(예: RECORD → DURATION이면 `targetDistanceMeters=null`). 현재 체중은 축과 무관하게 유지한다.

검증은 클라이언트 `GoalInputValidator`와 서버 `GoalInputPolicy`가 같은 규칙으로 한다. 서버 위반 응답은 `422`, `details.code`는 [contracts/onboarding-api.yaml](contracts/onboarding-api.yaml)의 `GoalValidationCode`다.

## 2. 온보딩 진행 상태 — OnboardingProgress (002 고유)

저장: Room `onboarding_progress`, PostgreSQL `onboarding_progress`. PK/FK `userId`, User 1:1. 001 동기화 메타데이터(`revision`, `updatedAt`, `changeSeq`)를 붙인다. 탈퇴 시 001 정책대로 함께 삭제한다.

| 필드 | 타입 | 규칙 |
| --- | --- | --- |
| userId | Id | 소유자 |
| lastSavedStep | `EXPERIENCE/RUN_ANSWER/GOAL/WEEKLY_FREQUENCY/REMINDER/COMPLETED`? | 마지막으로 저장을 마친 단계. 시작 전 null |
| startedAt | Instant | 온보딩 첫 화면 진입 시각(SC-001) |
| lastSavedAt | Instant? | 마지막 단계 저장 시각 |
| completedAt | Instant? | `COMPLETED`일 때만 값이 있다 |
| runAnswerChoice | `UNDER_5/FROM_5_TO_10/FROM_10_TO_20/FROM_20_TO_30/OVER_30/UNKNOWN`? | 맞춤 질문 선택지 원문. `UNKNOWN`은 experience=NEW일 때만 |
| recommendedAxis, axisKeptDefault | Axis?, Boolean? | 목표 단계 저장 때 기록. 추천과 같은 축으로 저장하면 true(SC-003) |
| recommendedWeeklyFrequency, weeklyFrequencyKeptDefault | Int?, Boolean? | 주간 빈도 단계 저장 때 기록(SC-003) |
| reminderOutcome | `ENABLED/SKIPPED`? | 알림 단계 결과. 저장 실패·취소 후 완료는 SKIPPED |

### 상태 전이

```text
null → EXPERIENCE → RUN_ANSWER → GOAL → WEEKLY_FREQUENCY → REMINDER → COMPLETED
```

- 각 전이는 해당 단계 값의 프로필 반영과 같은 Room 트랜잭션에서 일어나고 outbox를 하나 추가한다.
- 뒤로 가서 앞 단계를 다시 저장해도 `lastSavedStep`은 줄이지 않는다. 바뀐 값만 프로필에 다시 쓴다.
- 재진입 화면 = `lastSavedStep`의 다음 단계. `COMPLETED`면 온보딩을 다시 보여 주지 않는다(SC-006).
- 경험을 다시 저장해 기존 맞춤 질문 답이 새 경험에서 허용되지 않으면(`UNKNOWN`은 NEW만) `runAnswerChoice`와 프로필 `continuousRunAnswerMinutes`를 함께 비운다. `lastSavedStep`은 줄이지 않고, 재진입 화면은 맞춤 질문이다.
- `COMPLETED`로 가려면 프로필에 `experience`, 축, `weeklyFrequency`가 있고(2026-11-16 맞춤 질문 삭제로 `continuousRunAnswerMinutes` 조건 제외), RECORD면 `targetDistanceMeters`가 있어야 한다(FR-024, SC-002). 서버도 같은 조건을 검사한다. WEIGHT면 앱이 `currentWeightKg`도 확인한다(없으면 `ONBOARDING_INCOMPLETE(currentWeightKg)`, 서버는 검사하지 않음). `GOAL_AXIS_UNAVAILABLE`은 이전 호환용으로만 남긴다(2026-10-29).
- `COMPLETED`는 되돌리지 않는다. 이후 변경은 설정 화면(§3)으로만 한다.

## 3. 목표·주간 빈도 변경 — 001 GoalChangeReservation(001 §3) 사용

이 spec은 새 엔티티를 만들지 않고 001 목표 변경 예약을 생성·취소한다(2026-10-21 research R5 개정: 축·목표 값은 예약하지 않는다).

| 조건 | 동작 |
| --- | --- |
| 축·목표 값·목표 거리 변경 | `StageState` 유무와 관계없이 프로필 즉시 수정(FR-018). 대기 중인 `AXIS`·`GOAL` 예약은 같은 트랜잭션에서 `CANCELLED` |
| 001 `StageState` 없음, 주간 빈도 변경 | 예약 없이 프로필 즉시 수정(FR-020, research R5) |
| `StageState` 있음, 주간 빈도 변경 | `WEEKLY_FREQUENCY` 예약 |
| 같은 항목 대기 예약이 있음 | 이전 예약 `PENDING → CANCELLED` 후 새 예약. 현재 값으로 되돌리면 취소만 |
| 사용자가 취소 | `PENDING → CANCELLED` |

`effectiveOn`은 변경 시점 `zoneId` 기준 다음 주 월요일이다. `PENDING → APPLIED` 전이와, 여정 도중 축·목표 값이 바뀌었을 때 지금 여정을 끝내고 새 여정을 만드는 일은 004의 여정 규칙이 맡는다(FR-018). 재측정 교체 예약은 없다(2026-11-06, FR-022). 이미 끝난 러닝·XP·연속 기록은 어떤 경우에도 바꾸지 않는다(FR-021).

## 4. 다른 spec 소유 엔티티에 쓰는 값

| 엔티티(소유) | 이 spec이 쓰는 값 | 경로 |
| --- | --- | --- |
| 알림 설정(012)과 프로필 알림 시간·요일 | 켜짐 여부·시간·요일 | 002는 쓰지 않는다. 온보딩 마지막 단계에 넣은 012 `RunReminderPrompt`가 `NotificationSettingsRepository.save(enabled, time, days)`로 저장한다. 건너뛰면 저장 없음. 002는 결과만 `reminderOutcome`에 남긴다 |
| 체중 기록(011)과 프로필 `currentWeightKg` | 측정 시각=저장 시각, 체중, 진입점 `ONBOARDING`(온보딩) / `GOAL_CHANGE`(설정 목표 변경) | `WeightRecordRepository.addManual(input, entryPoint)`. 011이 한 트랜잭션에서 체중 기록과 프로필 현재 체중을 쓴다. 002의 목표·진행 상태 저장과 묶을 때는 002 `core/data` repository 트랜잭션 안에서 호출한다 |
| Health Connect 체중(013) | 읽기만 | `HealthWeightReader.latest()`. 30~200kg 밖이면 무시 |

사용하는 port는 [contracts/android-interfaces.md](contracts/android-interfaces.md)에 있다.

## 5. Room·PostgreSQL 위치 요약

| 데이터 | Room | PostgreSQL |
| --- | --- | --- |
| 프로필 값 | `user_profiles`(001) | `user_profiles`(001) |
| 목표 변경 예약 | `goal_change_reservations`(001) | `goal_change_reservations`(001) |
| 온보딩 진행 상태 | `onboarding_progress` | `onboarding_progress`(`V21__onboarding_progress.sql`) |
| 화면 입력 중 임시 값 | ViewModel `SavedStateHandle` | 없음 |
