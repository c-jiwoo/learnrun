# 002 기술 결정

기준일: 2026-10-19. 공통 스택·동기화·시간 규칙은 [001 research](../001-foundation/research.md)를 따르고, 여기에는 002에만 해당하는 결정과 spec의 초안 값·미정 항목의 임시 기본값을 적는다.

## R1. 온보딩 진행 상태 저장

- **Decision**: 이 spec의 `OnboardingProgress`를 Room `onboarding_progress`에 단계마다 저장하고, 001 outbox로 서버 `onboarding_progress`에 반영한다(`PUT /me/onboarding`). 답한 값은 단계 저장 시 001 프로필에 함께 쓴다. 이어 가기는 Room 값으로 판단하고, 재설치·다른 기기에서는 `GET /me/onboarding`으로 복원한다.
- **Rationale**: Edge Case와 SC-006은 앱을 껐다 켰을 때 이어 가기다. Room만으로 충분하지만 재설치 뒤 온보딩을 처음부터 다시 보여 주면 001 FR-003(복원)과 어긋나고, SC-001·SC-003 집계에 서버 값이 필요하다.
- **Alternatives considered**: 프로필 필드가 채워졌는지로 단계를 추론하는 방식은 선택 단계(알림)를 건너뛴 것과 아직 안 본 것을 구분하지 못한다. 001 프로필에 `onboardingStep`을 추가하는 방식은 001 개정이 필요하고 002 전용 값이라 넣지 않았다.

## R2. 맞춤 질문 답 표현

- **Decision**: 001 `continuousRunAnswerMinutes`에 구간의 하한(분)을 넣는다. 5분 미만 0, 5~10분 5, 10~20분 10, 20~30분 20, 30분 이상 30. "잘 모르겠어요"는 0으로 저장하고, 고른 선택지 원문은 `OnboardingProgress.runAnswerChoice`에 남긴다.
- **Rationale**: 001 계약이 Int 분이라 구간 하한이 가장 보수적이다. 003의 측정 구성은 러닝 경험만 쓰므로 하한 표현으로 충분하다. 선택지 원문은 FR-002 선택지 조정 시 재해석하기 위해 남긴다.
- **Alternatives considered**: 구간 중앙값은 30분 이상 구간에 값이 없다. enum 필드 추가는 001 개정이 필요하다.
- **미정 항목**: 맞춤 질문 답을 기본 추천에 어떻게 반영할지는 spec에 규칙이 없다(checklist의 clarify 후보 2). 임시로 FR-004·FR-015대로 러닝 경험만으로 추천하고, 답은 저장·전달만 한다.

## R3. 기본 추천 계산

- **Decision**: `DefaultRecommender`가 경험 → (축, 주간 빈도)를 돌려준다. NEW·PAST → (`DURATION`, 2), CURRENT → (`DISTANCE`, 3). 초안 값이며 `OnboardingRules`에 상수로 둔다. 추천값과 사용자가 그대로 뒀는지(`axisKeptDefault`, `weeklyFrequencyKeptDefault`)를 `OnboardingProgress`에 남겨 SC-003을 서버 SQL로 집계한다.
- **Rationale**: 추천이 화면과 서버 집계에서 같은 값이어야 한다. 별도 analytics 수단이 001에 없어 진행 상태에 붙였다.
- **Alternatives considered**: 클라이언트 이벤트 로그 수집은 001 범위 밖 인프라가 필요하다.
- 경험 단계를 다시 바꿔도 이미 고른 목표·주간 빈도는 덮어쓰지 않는다. 아직 그 단계를 저장하지 않았을 때만 새 추천으로 미리 고른다.

## R4. 비워 둘 수 있는 목표 값과 001 `Goal` 계약

- **Decision**: 목표 값은 다음처럼 001 프로필에 담는다.

  | 축 | `targetDistanceMeters` | `goal` |
  | --- | --- | --- |
  | DURATION | null | 값이 있으면 `{DURATION, durationMs}`, 비우면 null |
  | DISTANCE | null | 값이 있으면 `{DISTANCE, distanceMeters}`, 비우면 null |
  | RECORD | 필수 | 목표 기록이 있으면 `{RECORD, distanceMeters, targetTimeMs}`, 비우면 null |
  | WEIGHT | null | 목표 체중·기간이 모두 있으면 `{WEIGHT, targetWeightKg, periodWeeks}`, 아니면 null |

  체중 줄이기에서 목표 체중과 기간 중 하나만 넣으면 임시로 "목표 체중과 기간은 함께 넣거나 함께 비워요"라고 안내하고 저장하지 않는다.
- **Rationale**: 001 `Goal`은 RECORD에 거리·목표 시간을, WEIGHT에 목표 체중·기간을 한 묶음으로 요구한다. 온보딩에서는 RECORD 거리를 `targetDistanceMeters`로 따로 담을 수 있어 spec을 그대로 지킬 수 있다.
- **충돌**: (1) spec FR-010은 목표 체중·기간을 따로 비울 수 있다고 읽힌다. (2) 스테이지가 생긴 뒤 RECORD로 바꾸면서 목표 기록을 비우면 001 `GoalChange`에 목표 거리를 실을 자리가 없다(`newValue`가 `Goal`·`Axis`·Int뿐). **확인 필요(후속: 001)**: `Goal`의 RECORD `targetTimeMs`, WEIGHT `targetWeightKg`·`periodWeeks`를 각각 선택으로 바꾸는 001 minor 개정을 요청한다. 개정 전 임시 동작: 설정에서 RECORD로 바꿀 때는 목표 기록을 받되 003의 편한 페이스로 계산한 예상 기록을 미리 채워 준다(spec Edge Case의 추천값). 이 임시 동작은 개정이 들어오면 지운다.
- **Alternatives considered**: 목표 기록 0이나 sentinel 값은 001 data-model의 "0으로 대체하지 않는다" 원칙에 어긋난다. 002 전용 표로 목표 거리를 따로 보관하면 같은 값의 원본이 둘이 된다.

## R5. 즉시 적용과 예약의 경계

- **Decision**: 001 `StageState`가 없으면(첫 유효 측정 전, 또는 측정은 했지만 첫 사다리를 아직 확정하지 않음) 축·목표 값·목표 거리·주간 빈도를 `ProfileRepository.patch`로 바로 바꾼다. `StageState`가 있으면 `reserveChange`로 001 목표 변경 예약을 만든다. 서버 `PATCH /me/profile`의 `422 RESERVATION_REQUIRED`도 같은 기준(해당 사용자 `stage_states` 행 존재)으로 판단한다.
- **Rationale**: FR-019는 첫 사다리 확정 전 즉시 적용을 요구한다. 스테이지가 없으면 배치할 주간 계획도 없으므로 주간 빈도도 바로 바꿔도 FR-020의 "이번 주 배치는 그대로"를 깨지 않는다. 즉시 적용 뒤 003이 보관 중인 측정값으로 제안을 다시 보여 주는 것은 003 책임이다.
- **Alternatives considered**: 온보딩 완료 시각을 경계로 쓰면 첫 측정 전 변경이 예약으로 가서 FR-019와 어긋난다.
- **확인 필요(후속: 002 clarify)**: spec FR-020은 주간 빈도를 조건 없이 다음 주 월요일 적용으로 적었다. 스테이지 전에는 즉시 적용하는 임시 기본값을 쓴다.

## R6. 축 변경 예약 묶음

- **Decision**: 축을 바꾸면 `AXIS` 예약과 새 축의 `GOAL` 예약(목표 값이 없으면 생략, RECORD는 목표 거리 포함)을 같은 Room 트랜잭션·같은 `effectiveOn`으로 만든다. 대기 중 같은 항목을 다시 바꾸면 이전 예약을 `CANCELLED`로 바꾸고 새 예약을 만든다(마지막 예약만 남음). 현재 적용 중인 값으로 되돌리면 새 예약 없이 대기 예약만 취소한다. 예약 취소는 설정 화면에서 `cancelChange`로 한다.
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
- 달리는 거리 직접 입력은 1.0~42.0km의 0.5km 배수만 받는다. 21.0975km·42.195km는 프리셋으로만 들어온다. 5.3km처럼 단위를 넘는 값은 반올림하지 않고 다시 받는다.

## R9. 목표 기록 입력

- **Decision**: 분:초 입력, 분은 59를 넘을 수 있다(풀코스 최대 632분). 목표 거리 × 1km당 2분~15분 범위만 받는다(FR-008 초안). 저장은 `targetTimeMs`. 목표 기록을 비우면 화면에 003 측정 뒤 예상 기록을 추천으로 보여 줄 자리를 남긴다(측정 전에는 표시하지 않음).
- **Rationale**: 시:분:초 입력은 한 화면 입력을 늘린다. 1km당 범위는 거리에 비례해 계산한다.
- **Alternatives considered**: 페이스(분/km)로 입력받는 방식은 spec의 "목표 기록" 표현과 다르다.

## R10. 체중 입력과 외부 port

- **Decision**: 현재 체중 30~200kg·0.1kg, 목표 체중 < 현재 체중, 기간 4~24주. 주당 감량 폭 `(현재 − 목표) / 기간 > 1.0kg`이면 한 번 경고하고 저장은 허용한다. 저장 시 001 프로필 `currentWeightKg`(즉시 적용 필드)와 011 체중 기록(출처 직접 입력)을 같은 Room 트랜잭션에 쓴다. 011 `WeightRecordPort`가 없으면 fake로 대신한다. Health Connect 최근 체중은 013 `HealthWeightReader.latest()`로 읽고, 범위 밖이거나 연결이 없으면 기본값으로 쓰지 않는다. 경고 문구는 의료·영양 진단으로 읽히지 않게 "무리한 목표일 수 있어요" 수준으로 둔다(FR-013).
- **Rationale**: 체중은 002·011·013이 함께 쓰지만 기록 원본은 011이 갖는다. port로 분리하면 013 없이 모든 시나리오를 검증할 수 있다.
- **Alternatives considered**: 002가 체중 기록 표를 직접 만들면 011과 원본이 갈린다.
- **확인 필요(후속: 013)**: 013이 Health Connect 체중을 프로필에 반영할 때도 30~200kg 범위를 지키는지. 서버 `GoalInputPolicy`는 프로필 `currentWeightKg`에 같은 범위를 적용하므로 013이 범위 밖 값을 쓰면 422가 난다.

## R11. 달리기 알림 단계

- **Decision**: 초기값은 꺼짐·요일 미선택, 시간 선택기 초깃값 07:00. "매일"은 요일 1~7 전체 선택. 켜려면 시간과 요일 하루 이상이 필요하다. 저장하면 시간·요일은 001 프로필(`notificationTime`, `notificationDays`), 켜짐은 012 `ReminderSettingsPort.setEnabled(true)`로 쓴다. 건너뛰거나 취소하면 아무것도 쓰지 않는다(012 기본값이 꺼짐). 이 단계에서 OS 알림 권한을 요청하지 않는다. 권한 요청은 온보딩 뒤 001 권한 흐름이 맡는다.
- **Rationale**: FR-025·FR-026과 012 FR-020·FR-022. 권한 화면은 온보딩 뒤에 온다.
- **Alternatives considered**: 이 단계에서 바로 알림 권한을 묻는 방식은 001 권한 설명 화면과 중복된다.

## R12. 온보딩 미완료 차단

- **Decision**: `OnboardingRepository.observeCompleted(): Flow<Boolean>`을 제공하고 004 홈·005 시작 화면·003 측정 시작이 이를 읽어 미완료면 온보딩의 이어 갈 화면으로 보낸다. 완료는 `OnboardingProgress.completedAt != null`이다. 완료 시 프로필의 경험·맞춤 질문 답·축·주간 빈도가 모두 있어야 한다(RECORD면 목표 거리, WEIGHT면 현재 체중 포함). 서버 `PUT /me/onboarding`도 이 조건을 검사한다.
- **Rationale**: FR-024, SC-002(결측 0건).
- **Alternatives considered**: 각 화면이 프로필 필드를 직접 검사하면 조건이 흩어진다.

## R13. 초안 값 모음

모두 `OnboardingRules` 한 곳에 상수로 두고, 서버 `GoalInputPolicy`도 같은 값을 쓴다. 바뀌면 spec 개정 → 상수 → fixture 순으로 고친다.

| 항목 | 임시 기본값 | 근거 |
| --- | --- | --- |
| 맞춤 질문 선택지 | 5분 미만 / 5~10 / 10~20 / 20~30 / 30분 이상, NEW에 "잘 모르겠어요"(=5분 미만) | FR-002 |
| 기본 축 | NEW·PAST → DURATION, CURRENT → DISTANCE | FR-004 |
| 이어 달리는 시간 | 10~120분, 5분 단위 | FR-006 |
| 거리 | 프리셋 1·3·5·10·21.0975·42.195km, 직접 1~42.195km·0.5km | FR-007 |
| 목표 기록 | 1km당 2~15분 | FR-008 |
| 체중 | 30~200kg·0.1kg, 기간 4~24주, 주당 감량 경고 1kg | FR-010·012 |
| 주간 빈도 | 2~5, NEW·PAST 2, CURRENT 3 | FR-014·015 |
| 알림 시간 초깃값 | 07:00 | FR-025 |
| 적용 시점 | 다음 주 월요일(사용자 시간대) | FR-018·020 |
| 화면 순서 | 경험 → 맞춤 질문 → 목표 → 주간 빈도 → 알림 | FR-023, clarify 후보 1. 확정 전까지 이 순서 |

## R14. 측정 지표 수집

- **Decision**: `OnboardingProgress`에 `startedAt`, `lastSavedAt`, `completedAt`, 추천값·유지 여부를 서버에 남겨 SC-001(완료 시간 3분)·SC-003(추천 유지율)을 SQL로 집계한다. SC-002는 완료 시 서버 검사, SC-004는 422 로그와 저장 데이터 검사, SC-005는 004·012 fixture 테스트, SC-006은 UI test로 확인한다.
- **Rationale**: 집계 전용 인프라 없이 원본 데이터로 계산할 수 있다.
- **Alternatives considered**: 별도 이벤트 수집은 001 범위 밖이다.
