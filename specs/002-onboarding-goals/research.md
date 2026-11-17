# 002 기술 결정

기준일: 2026-10-19. 공통 스택·동기화·시간 규칙은 [001 research](../001-foundation/research.md)를 따르고, 여기에는 002에만 해당하는 결정과 spec의 초안 값·미정 항목의 임시 기본값을 적는다.

## R1. 온보딩 진행 상태 저장

- **Decision**: 이 spec의 `OnboardingProgress`를 Room `onboarding_progress`에 단계마다 저장하고, 001 outbox로 서버 `onboarding_progress`에 반영한다(`PUT /me/onboarding`). 답한 값은 단계 저장 시 001 프로필에 함께 쓴다. 이어 가기는 Room 값으로 판단하고, 재설치·다른 기기에서는 `GET /me/onboarding`으로 복원한다.
- **Rationale**: Edge Case와 SC-006은 앱을 껐다 켰을 때 이어 가기다. Room만으로 충분하지만 재설치 뒤 온보딩을 처음부터 다시 보여 주면 001 FR-003(복원)과 어긋나고, SC-001·SC-003 집계에 서버 값이 필요하다.
- **Alternatives considered**: 프로필 필드가 채워졌는지로 단계를 추론하는 방식은 선택 단계(알림)를 건너뛴 것과 아직 안 본 것을 구분하지 못한다. 001 프로필에 `onboardingStep`을 추가하는 방식은 001 개정이 필요하고 002 전용 값이라 넣지 않았다.

## R2. 맞춤 질문 답 표현

> (2026-11-16 폐기, S15P31E104-622) 맞춤 질문을 없앴다. `continuousRunAnswerMinutes`·`runAnswerChoice`는 저장하지 않고 계약에 읽기용으로만 남는다. 아래는 당시 결정이다.

- **Decision**: 001 `continuousRunAnswerMinutes`에 구간의 하한(분)을 넣는다. 5분 미만 0, 5~10분 5, 10~20분 10, 20~30분 20, 30분 이상 30. "잘 모르겠어요"는 0으로 저장하고, 고른 선택지 원문은 `OnboardingProgress.runAnswerChoice`에 남긴다.
- **Rationale**: 001 계약이 Int 분이라 구간 하한이 가장 보수적이다. 003의 측정 구성은 러닝 경험만 쓰므로 하한 표현으로 충분하다. 선택지 원문은 FR-002 선택지 조정 시 재해석하기 위해 남긴다.
- **Alternatives considered**: 구간 중앙값은 30분 이상 구간에 값이 없다. enum 필드 추가는 001 개정이 필요하다.
- **미정 항목**: 맞춤 질문 답을 기본 추천에 어떻게 반영할지는 spec에 규칙이 없다(checklist의 clarify 후보 2). 임시로 FR-004·FR-015대로 러닝 경험만으로 추천하고, 답은 저장·전달만 한다.

## R3. 기본 추천 계산

- **Decision**: `DefaultRecommender`가 경험 → (축, 주간 빈도)를 돌려준다. NEW·PAST → (`DURATION`, 2), CURRENT → (`DISTANCE`, 3). 초안 값이며 `OnboardingRules`에 상수로 둔다. 추천값과 사용자가 그대로 뒀는지(`axisKeptDefault`, `weeklyFrequencyKeptDefault`)를 `OnboardingProgress`에 남겨 SC-003을 서버 SQL로 집계한다.
- **Rationale**: 추천이 화면과 서버 집계에서 같은 값이어야 한다. 별도 analytics 수단이 001에 없어 진행 상태에 붙였다.
- **Alternatives considered**: 클라이언트 이벤트 로그 수집은 001 범위 밖 인프라가 필요하다.
- 경험 단계를 다시 바꿔도 이미 고른 목표·주간 빈도는 덮어쓰지 않는다. 아직 그 단계를 저장하지 않았을 때만 새 추천으로 미리 고른다.

## R4. 비워 둘 수 있는 목표 값과 001 계약 1.1.0의 `Goal`

- **Decision**: 001 계약 1.1.0은 `Goal` 하위 필드를 선택으로 바꿨다(RECORD `distanceMeters` 필수·`targetTimeMs` 선택, WEIGHT `targetWeightKg`·`periodWeeks` 각각 선택). 목표 값은 다음처럼 001 프로필에 담는다.

  | 축 | `targetDistanceMeters` | `goal` |
  | --- | --- | --- |
  | DURATION | null | 값이 있으면 `{DURATION, durationMs}`, 비우면 null |
  | DISTANCE | null | 값이 있으면 `{DISTANCE, distanceMeters}`, 비우면 null |
  | RECORD | 필수 | `{RECORD, distanceMeters, targetTimeMs?}`. 목표 기록을 비우면 `targetTimeMs=null` |
  | WEIGHT | null | 목표 체중·기간 중 하나라도 있으면 `{WEIGHT, targetWeightKg?, periodWeeks?}`, 둘 다 비우면 null |

  목표 체중과 기간은 따로 비울 수 있다(FR-010). 스테이지가 생긴 뒤 RECORD로 바꿀 때도 목표 기록 없이 `GOAL` 예약에 목표 거리만 실을 수 있다.
- **Rationale**: spec FR-005·FR-010의 "비워 둘 수 있음"을 그대로 지킨다. 001 계약 1.1.0 전에 두었던 임시 동작(목표 체중·기간 묶음 강제, RECORD 변경 때 목표 기록 강제)은 없앴다.
- **Alternatives considered**: 목표 기록 0이나 sentinel 값은 001 data-model의 "0으로 대체하지 않는다" 원칙에 어긋난다. 002 전용 표로 목표 거리를 따로 보관하면 같은 값의 원본이 둘이 된다.

## R5. 즉시 적용과 예약의 경계

- **Decision (2026-10-21 개정)**: 축·목표 값·목표 거리는 `StageState` 유무와 관계없이 `ProfileRepository.patch`로 바로 바꾸고, 대기 중인 `AXIS`·`GOAL` 예약은 같은 트랜잭션에서 취소한다. 주간 빈도는 `StageState`가 없으면(첫 유효 측정 전, 또는 첫 사다리 미확정) 바로 바꾸고, 있으면 `reserveChange`로 `WEEKLY_FREQUENCY` 예약을 만든다. 서버 `PATCH /me/profile`의 `422 RESERVATION_REQUIRED`는 스테이지가 있는 사용자의 `weeklyFrequency`에만 남긴다(001 변경 필요).
- **이전 결정**: 스테이지가 있으면 축·목표 값도 다음 주 월요일 예약으로 저장했다. 사용자가 목표를 바꿔도 며칠 동안 반영되지 않아 바꿨다.
- **Rationale**: FR-019는 첫 사다리 확정 전 즉시 적용을 요구한다. 스테이지가 없으면 배치할 주간 계획도 없으므로 주간 빈도도 바로 바꿔도 FR-020의 "이번 주 배치는 그대로"를 깨지 않는다. 즉시 적용 뒤 003이 보관 중인 측정값으로 제안을 다시 보여 주는 것은 003 책임이다.
- **Alternatives considered**: 온보딩 완료 시각을 경계로 쓰면 첫 측정 전 변경이 예약으로 가서 FR-019와 어긋난다.
- **확정(2026-10-21 clarify)**: 스테이지 전 주간 빈도 즉시 적용을 spec FR-020과 US5 AS5에 반영했다. 같은 날 축·목표 값 즉시 적용을 FR-018에 반영했다.
- **다른 spec 영향**: 001은 직접 PATCH 잠금에서 축·목표·목표 거리를 빼야 하고, 스테이지 뒤 목표 변경의 유일한 경로가 `PATCH /me/profile`이 되므로 서버 범위 검사 연결(001 T156)이 필요하다. 004는 주 중간 축·목표 변경 때 스테이지 상태·사다리·이번 주 배치를 어떻게 맞출지 정한다. 003은 재측정 교체 예약 취소 판단(FR-022)의 기준이 예약이 아니라 프로필 변경이 된다.

## R6. 축 변경 예약 묶음 (2026-10-21 R5 개정으로 대체)

- **현재**: 축·목표 값은 예약하지 않으므로 이 절의 AXIS·GOAL 예약 묶음은 새로 쓰지 않는다. 개정 전에 만든 대기 예약을 정리할 때와 주간 빈도 예약(마지막 예약만 남김, 되돌리면 취소만)에만 아래 규칙이 남는다. 바로 적용은 patch라 목표 값을 비울 수도 있다(`goal=null`).

- **Decision**: 축을 바꾸면 `AXIS` 예약과 새 축의 `GOAL` 예약(목표 값이 없으면 생략, RECORD는 목표 거리 포함)을 같은 Room 트랜잭션·같은 `effectiveOn`으로 만든다. 대기 중 같은 항목을 다시 바꾸면 이전 예약을 `CANCELLED`로 바꾸고 새 예약을 만든다(마지막 예약만 남음). 현재 적용 중인 값으로 되돌리면 새 예약 없이 대기 예약만 취소한다. 예약 취소는 설정 화면에서 `cancelChange`로 한다.
- **제약(구현 중 확인)**: 001 GOAL 예약은 빈 목표를 담을 수 없다(`GoalValue.goal` non-null, 축별 값 필수). AXIS만 예약되면 월요일에 새 축과 옛 목표가 섞인 프로필이 001 검증(`goal.axis` MISMATCH)에 걸려 그날 예약 전체가 적용되지 않는다. 그래서 스테이지가 있으면 축을 바꾸거나 있던 목표 값을 비우는 변경은 목표 값 없이 저장하지 않는다(`GoalChangePlan.Rejected`). 축 예약과 새 축의 GOAL 예약은 하나만 취소해도 같은 문제가 생기므로 함께 취소한다.
- **Rationale**: 001 data-model §3의 전이 규칙과 spec Edge Case("마지막 예약만 남는다")를 그대로 따른다. 예약 적용(월요일)과 새 사다리 생성은 004 책임이다.
- **Alternatives considered**: 축과 목표를 한 예약으로 합치는 방식은 001 `GoalChange.field` 계약에 맞지 않는다.

## R7. 다음 주 월요일 계산

- **Decision**: 001 규칙대로 변경 시각을 그때의 기기 `zoneId`로 바꾼 날짜 기준 다음 월요일을 `effectiveOn`으로 저장한다. 오늘이 월요일이어도 다음 월요일이다. 이후 시간대가 바뀌어도 `effectiveOn`은 그대로다. `GoalChangePlanner`는 `Clock`·`ZoneId`를 주입받는다.
- **Rationale**: SC-005의 "정확히 다음 주 월요일"을 시간대 경계 fixture로 검증할 수 있다.
- **Alternatives considered**: UTC 기준 월요일은 한국 사용자의 일요일 밤 변경을 하루 밀리게 만든다.

## R8. 범위·단위 검사 위치와 오류 코드

- **Decision**: `GoalInputValidator`(client)와 `GoalInputPolicy`(server)가 같은 규칙을 갖는다. 서버는 `PATCH /me/profile`, `PUT /me/onboarding`, `POST /me/foundation:sync`의 목표 변경 예약 저장 전에 검사하고 위반 시 `422`와 `details.code`를 돌려준다. 코드 목록은 [contracts/onboarding-api.yaml](contracts/onboarding-api.yaml)의 `GoalValidationCode`다. 양쪽 구현은 같은 표 기반 fixture(`OnboardingFixtures.goalInputCases`)로 검증한다.
- **Rationale**: SC-004(범위 밖 저장 0건)는 클라이언트만으로 보장할 수 없다. 001 `ProfileFields`는 양수만 검사한다.
- **Alternatives considered**: 001 openapi의 스키마 범위를 직접 좁히는 방식은 001 개정이며, 초안 값이 바뀔 때마다 계약 major 변경이 생긴다. 업무 규칙(422)으로 둔다.
- 달리는 거리 직접 입력은 1.0~42.1km의 0.1km 배수만 받는다(2026-11-16 0.5km에서 변경). 21.0975km·42.195km는 프리셋으로만 들어온다. 5.25km처럼 단위를 넘는 값은 반올림하지 않고 다시 받는다.

## R9. 목표 기록 입력

- **Decision**: 분:초 입력, 분은 59를 넘을 수 있다(풀코스 최대 632분). 그 거리의 세계 기록보다 느리고 목표 거리 × 1km당 15분 이하만 받는다(FR-008, 2026-11-06 변경. 예전 하한 1km당 2분은 지웠다). 세계 기록은 남자 기록만, 표준 거리는 트랙 1500·3000·5000·10000m와 도로 하프·마라톤이고, 사이 거리는 log(거리)에 대해 VDOT를 선형 보간해 환산한 기록, 범위 밖은 가장 가까운 기록의 VDOT로 환산한 기록이다. 표는 004 `StageRuleConfig.worldRecords`, VDOT는 004 여정 규칙 구현(앱 `core/domain/stage`, 서버 `server/.../stage/rule/`)을 그대로 불러 002에 복제하지 않는다. 저장은 `targetTimeMs`. 목표 기록을 비우면 마지막 유효 측정의 001 계약 1.1.0 `MeasurementResult.estimatedTargetTimeMs`(003이 측정 때 계산해 저장)를 추천값으로 보여 준다. 측정 목표 거리와 입력한 목표 거리가 같을 때만 보여 주고, 측정 전이거나 값이 없으면 보여 주지 않는다. 추천값은 사용자가 고를 때만 목표 기록에 넣는다.
- **Rationale**: 시:분:초 입력은 한 화면 입력을 늘린다. 1km당 범위는 거리에 비례해 계산한다.
- **Alternatives considered**: 페이스(분/km)로 입력받는 방식은 spec의 "목표 기록" 표현과 다르다.

## R10. 체중 입력과 외부 port

- **Decision**: 현재 체중 30~200kg·0.1kg, 목표 체중 < 현재 체중, 기간 4~24주. 주당 감량 폭 `(현재 − 목표) / 기간 > 1.0kg`이면 한 번 경고하고 저장은 허용한다. 체중은 011 `WeightRecordRepository.addManual(input, entryPoint)`로 저장한다. 온보딩은 `ONBOARDING`, 설정의 목표 변경은 `GOAL_CHANGE`를 넘긴다. 011 repository가 `core/data`에서 한 트랜잭션으로 체중 기록과 프로필 `currentWeightKg`를 함께 쓰므로 002는 `currentWeightKg`를 직접 patch하지 않는다. 목표(`goal`)·진행 상태와 체중 저장을 묶어야 하는 트랜잭션은 002의 `core/data` repository(`OnboardingRepositoryImpl`, `GoalSettingsRepositoryImpl`) 안에서 열고, feature 모듈은 port만 호출한다. 011 구현 전에는 fake로 대신한다. Health Connect 최근 체중은 013 `HealthWeightReader.latest()`로 읽고, 범위 밖이거나 연결이 없으면 기본값으로 쓰지 않는다. 경고 문구는 의료·영양 진단으로 읽히지 않게 "무리한 목표일 수 있어요" 수준으로 둔다(FR-013).
- **Rationale**: 체중은 002·011·013이 함께 쓰지만 기록 원본은 011이 갖는다. 프로필 현재 체중을 바꾸는 곳도 011 하나로 둬야 체중 기록과 프로필 값이 어긋나지 않는다.
- **Alternatives considered**: 002가 체중 기록 port를 따로 두고 프로필을 직접 patch하면 011 `CurrentWeightPolicy`(같은 날 여러 기록 등)와 결과가 갈린다. 002가 체중 기록 표를 직접 만들면 011과 원본이 갈린다.
- **확인 필요(후속: 013)**: 013이 Health Connect 체중을 프로필에 반영할 때도 30~200kg 범위를 지키는지. 서버 `GoalInputPolicy`는 프로필 `currentWeightKg`에 같은 범위를 적용하므로 013이 범위 밖 값을 쓰면 422가 난다.

## R11. 러닝 알림 단계

- **Decision**: 온보딩 마지막 단계는 012 `RunReminderPrompt(onDone, onSkip)`을 그대로 넣는다. feature 모듈끼리 직접 참조하지 않으므로 `OnboardingNavGraph`는 알림 단계 composable slot만 열고, `app` 모듈 `LearnRunNavHost.kt`가 그 slot에 012 composable을 넘긴다. 시간 초깃값 07:00, 요일 미선택, "매일" 칩, 켤 때 시간·요일 하루 이상 검사, 저장(`NotificationSettingsRepository.save(enabled, time, days)`)은 모두 012가 한다. 002는 `onDone`이면 `reminderOutcome=ENABLED`, `onSkip`이면 `SKIPPED`로 진행 상태를 저장하고 온보딩을 완료한다. OS `POST_NOTIFICATIONS` 권한은 사용자가 "켜기"를 누를 때 012가 요청한다. 권한을 거절해도 온보딩 완료는 막지 않는다.
- **Rationale**: FR-025·FR-026과 012 FR-020·FR-022. 알림 화면과 저장의 원본을 012 하나로 두면 온보딩과 설정 > 알림이 같은 검사·저장을 쓴다.
- **Alternatives considered**: 002가 알림 화면을 따로 만들고 시간·요일은 프로필에, 켜짐은 012 port에 나눠 쓰는 방식은 012 `save`의 검사·예약(`reschedule`)을 건너뛰고 저장 경로가 둘이 된다. 이 단계에서 권한을 묻지 않고 001 권한 흐름에 미루는 방식은 012 `RunReminderPrompt` 동작과 맞지 않는다.

## R12. 온보딩 미완료 차단

- **Decision**: `OnboardingRepository.observeCompleted(): Flow<Boolean>`을 제공하고 004 홈·005 시작 화면·003 측정 시작이 이를 읽어 미완료면 온보딩의 이어 갈 화면으로 보낸다. 완료는 `OnboardingProgress.completedAt != null`이다. 현재 완료 시 프로필의 경험·맞춤 질문 답·축·주간 빈도가 모두 있어야 한다(RECORD면 목표 거리 포함). 서버 `PUT /me/onboarding`도 같은 조건을 검사한다. WEIGHT는 2026-10-29부터 완료할 수 있고, 앱만 현재 체중을 추가로 확인한다.
- **Rationale**: FR-024, SC-002(결측 0건).
- **Alternatives considered**: 각 화면이 프로필 필드를 직접 검사하면 조건이 흩어진다.

## R13. 초안 값 모음

모두 `OnboardingRules` 한 곳에 상수로 두고, 서버 `GoalInputPolicy`도 같은 값을 쓴다. 바뀌면 spec 개정 → 상수 → fixture 순으로 고친다.

| 항목 | 임시 기본값 | 근거 |
| --- | --- | --- |
| 맞춤 질문 선택지 | (2026-11-16 삭제) 5분 미만 / 5~10 / 10~20 / 20~30 / 30분 이상, NEW에 "잘 모르겠어요"(=5분 미만) | FR-002(삭제) |
| 기본 축 | NEW·PAST → DURATION, CURRENT → DISTANCE | FR-004 |
| 이어 달리는 시간 | 10~240분, 5분 단위(2026-11-16 120분에서 올림) | FR-006 |
| 거리 | 프리셋 1·3·5·10·21.0975·42.195km, 직접 1~42.195km·0.1km | FR-007 |
| 목표 기록 | 세계 기록(남자, 004 `StageRuleConfig.worldRecords`, 사이 거리 log 보간 VDOT)보다 느리고 1km당 15분 이하 | FR-008 |
| 체중 | (2026-10-30 철회, 쓰지 않음) 30~200kg·0.1kg, 기간 4~24주, 주당 감량 경고 1kg | FR-010·012(철회) |
| 주간 빈도 | 1~7(2026-11-03, 초안 2~5에서 넓힘), NEW·PAST 2, CURRENT 3 | FR-014·015 |
| 알림 시간 초깃값 | 07:00(012 `RunReminderPrompt`가 적용) | FR-025 |
| 적용 시점 | 축·목표 값은 바로, 주간 빈도는 다음 주 월요일(사용자 시간대, 스테이지 전이면 바로) | FR-018·020 |
| 화면 순서 | 경험 → 목표 → 주간 빈도 → 알림(2026-11-16 맞춤 질문 삭제) | FR-023 |

## R14. 측정 지표 수집

- **Decision**: `OnboardingProgress`에 `startedAt`, `lastSavedAt`, `completedAt`, 추천값·유지 여부를 서버에 남겨 SC-001(완료 시간 3분)·SC-003(추천 유지율)을 SQL로 집계한다. SC-002는 완료 시 서버 검사, SC-004는 422 로그와 저장 데이터 검사, SC-005는 004·012 fixture 테스트, SC-006은 UI test로 확인한다.
- **Rationale**: 집계 전용 인프라 없이 원본 데이터로 계산할 수 있다.
- **Alternatives considered**: 별도 이벤트 수집은 001 범위 밖이다.
