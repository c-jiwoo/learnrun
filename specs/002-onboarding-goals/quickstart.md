# Quickstart: 002 온보딩 검증

준비물·서버 실행·variant 설치는 [001 quickstart](../001-foundation/quickstart.md) §1~2와 같다. 데이터 규칙은 [data-model.md](data-model.md), 계약은 [contracts/](contracts/)를 기준으로 한다. 단위 테스트는 `core/fixtures`의 fake port를 쓰고, 실제 011·012 저장소와 002의 연결은 아래 통합 테스트로 검증한다. OS 권한·알람·외부 서버는 테스트에서 대역을 쓴다.

## 1. 자동 테스트

```bash
cd android
# 범위·단위 검사, 기본 추천, 즉시/예약 분기, 다음 주 월요일 계산
./gradlew :core:domain:test --tests 'com.learnrun.core.domain.onboarding.*'

# 진행 상태 Room 저장·이어 가기·outbox
./gradlew :core:data:testFakeDebugUnitTest --tests '*Onboarding*' --tests '*WeightGoalSaveTest'

# 실제 002·012 저장소, Room, 앱 내비게이션과 알림 slot 연결(JVM·Robolectric)
./gradlew :app:testFakeDebugUnitTest --tests '*OnboardingExternalIntegrationTest' --tests '*OnboardingGateNavigationTest'
./gradlew :app:testServerDebugUnitTest --tests '*OnboardingExternalIntegrationTest' --tests '*OnboardingGateNavigationTest'

# 화면 흐름 (에뮬레이터 필요)
./gradlew :feature:onboarding:connectedDebugAndroidTest

cd ../server
# GoalInputPolicy, /me/onboarding, 예약 생성 검사 (Testcontainers)
./gradlew test --tests 'com.learnrun.onboarding.*'
```

`GoalInputValidator`(client)와 `GoalInputPolicy`(server)는 같은 표 fixture(`OnboardingFixtures.goalInputCases`)를 읽는다. 두 테스트가 모두 통과해야 규칙이 일치한다.

앱·서버 목표 입력 규칙이 같은지만 한 번에 확인할 때(SC-004, T084)는 레포 루트에서 다음을 돌린다. 표본별 결과와, 공용 표 `codes`가 앱 `GoalValidationCode`·서버 `GoalInputPolicy` 상수·계약 enum과 같은지 본다.

```bash
./android/gradlew -p android :core:domain:test --tests '*GoalInput*' && ./server/gradlew -p server test --tests 'com.learnrun.onboarding.GoalInput*'
```

## 2. 시나리오와 기대 결과

수동 확인은 `fakeDebug`에 새 계정으로 가입한 직후 상태에서 시작한다. 서버 반영이 필요한 항목은 `serverDebug`로 다시 확인한다.

### US1 경험·맞춤 질문

| # | 대상 | 절차 | 기대 결과 |
| --- | --- | --- | --- |
| 1-1 | AS1, FR-001 | 가입 완료 | "달려 본 적 있어요?"와 세 선택지, 하나만 선택 가능 |
| 1-2 | AS2, FR-002 | "지금도 달려요" → 다음 | 맞춤 질문과 다섯 선택지. "잘 모르겠어요" 없음 |
| 1-3 | AS3 | "처음 달려요" → "잘 모르겠어요" 저장 | 프로필 `continuousRunAnswerMinutes=0`, 진행 상태 `runAnswerChoice=UNKNOWN` |
| 1-4 | AS4, FR-003 | 두 답 저장 | 프로필 `experience`·답 저장, 목표 화면으로 이동 |
| 1-5 | AS5 | 답 없이 다음 | 넘어가지 않고 선택 요청 안내 |

### US2 목표 종류·값

| # | 대상 | 절차 | 기대 결과 |
| --- | --- | --- | --- |
| 2-1 | AS1, FR-004 | NEW·PAST·CURRENT 각각으로 목표 화면 진입 | 미리 골라진 축이 DURATION·DURATION·DISTANCE |
| 2-2 | AS2, FR-006 | DURATION에 5·12·125분 입력 | 5·125는 `DURATION_OUT_OF_RANGE`, 12는 `DURATION_STEP_MISMATCH`로 저장 안 됨. 30분은 저장, 비워도 저장(`goal=null`) |
| 2-3 | AS3, FR-007 | DISTANCE 프리셋 하프 선택 | `goal.distanceMeters=21097.5` |
| 2-4 | AS4, FR-005 | RECORD, 거리 5km, 목표 기록 비움 | `targetDistanceMeters=5000`, `goal={RECORD, distanceMeters=5000, targetTimeMs=null}`. 거리 없이 저장하면 `TARGET_DISTANCE_REQUIRED` |
| 2-5 | FR-008 | RECORD 하프·풀과 7.5km·1km에 각 거리 세계 기록 경계 바로 앞뒤의 목표 기록, 5km에 80:00 | 세계 기록보다 빠른 쪽과 80:00(1km당 15분보다 느림)은 `TARGET_TIME_OUT_OF_RANGE`, 경계 바로 뒤는 저장. 표준 거리는 004 `StageRuleConfig.worldRecords` 기록, 사이 거리는 VDOT 보간, 1500m 미만은 1500m 기록의 VDOT 환산값이 기준이다(경계 수치는 `goal-input-cases.json`). 목표 기록 힌트에 "1km당 2~15분"이 없음 |
| 2-6 | AS5, Edge | 직접 입력 0.3km, 50km, 5.3km | 앞의 둘은 범위, 5.3km는 단위 안내. 반올림 제안 없이 다시 입력 |
| 2-7 | AS6 | 저장 후 설정 "목표·주간 빈도" | 같은 축·값 표시 |
| 2-8 | AS7 | RECORD 5km에 목표 기록 12분 | `TARGET_TIME_OUT_OF_RANGE`, "세계 기록보다 빠른 기록은 받을 수 없어요" 안내, 저장 안 됨. 30분은 저장. 80분이면 1km당 15분 상한 안내 |
| 2-9 | AS8, FR-027, FR-028 | DURATION·DISTANCE를 값 없이 저장한 뒤 `ProfileStageTarget.of(profile)` 확인. RECORD 10km 60분·목표 기록 비움, WEIGHT 프로필도 확인 | 프로필 `goal`은 null 그대로. 스테이지 대상은 시간 고정 30분·거리 고정 5km. RECORD는 거리 고정 10km + 목표 기록 60분(비우면 null), WEIGHT는 시간 고정 30분. 결과 축은 DURATION·DISTANCE뿐 |

### US3 주간 빈도·알림

| # | 대상 | 절차 | 기대 결과 |
| --- | --- | --- | --- |
| 3-1 | AS1·2, FR-015 | NEW·PAST / CURRENT로 진입 | 기본값 2 / 3, 제목 "일주일에 몇 회 달릴까요?"만 있고 설명·범위 안내 없음(2026-11-16) |
| 3-2 | AS3, FR-014 | 2에서 −, 5에서 + | 값 유지, 버튼 비활성 |
| 3-3 | AS4, FR-016 | 4로 저장 | 프로필 `weeklyFrequency=4`, 알림 안내로 이동. 요일 자동 지정 없음 |
| 3-4 | AS5 | 012 `RunReminderPrompt`에서 건너뛰기 | `NotificationSettingsRepository.save` 호출 0회, `reminderOutcome=SKIPPED`, `completedAt` 기록. 다음 화면이 001 권한 설명 → 배터리 안내 → 005 측정 모드 시작 화면(첫 측정 안내 카드) 순서 |
| 3-5 | AS6, FR-025·026 | 012 `RunReminderPrompt`에서 시간 선택기 초깃값 확인 후 19:00, "매일" 선택해 켜기 | 초깃값 07:00. `NotificationSettingsRepository.save(enabled=true, 19:00, [1..7])` 한 번, `reminderOutcome=ENABLED`. 주간 빈도 3이어도 요일 제한 없음. 012 구현 전에는 fake slot으로 `onDone` 연결만 확인 |
| 3-6 | AS7 | 요일 미선택으로 켜기 | 최소 하루 선택 안내. 취소하면 꺼진 채 완료 |
| 3-7 | Edge, research R11 | "켜기"를 눌러 012가 요청한 OS 알림 권한 거절 | 온보딩 완료 가능. 권한 없음 안내는 001·012를 따른다 |

### US4 체중 줄이기

체중 줄이기는 목표 화면·설정에서 고를 수 있다. 프로필은 WEIGHT 그대로 저장하고, 스테이지는 시간 고정 30분으로 진행한다(2026-10-29 결정, 2026-11-06 FR-028 변경, 003·004 `ProfileStageTarget`).

| # | 대상 | 절차 | 기대 결과 |
| --- | --- | --- | --- |
| 4-1 | AS1, FR-010 | WEIGHT 선택, 현재 70.0 저장(목표·기간 비움) | `goal=null`, fake `WeightRecordRepository.addManual(70.0, ONBOARDING)` 한 건. 프로필 `currentWeightKg`는 011 repository가 바꾸고 002는 patch하지 않음 |
| 4-2 | AS1 | 현재 체중 없이 저장, 29.9kg·70.05kg 입력 | `CURRENT_WEIGHT_REQUIRED`, `WEIGHT_OUT_OF_RANGE`, `WEIGHT_STEP_MISMATCH` |
| 4-3 | AS2, FR-011 | fake `HealthWeightReader`에 69.8kg(오늘) 주입 | 기본값 69.8과 날짜 표시, 수정 가능. 25kg 주입 시 기본값 없음(Edge) |
| 4-4 | AS3, FR-012 | 현재 70, 목표 72 | `TARGET_WEIGHT_NOT_LOWER`, 저장 안 됨 |
| 4-5 | AS4 | 현재 70, 목표 60, 기간 4주 | 주당 2.5kg → 경고 한 번, 저장 허용 |
| 4-6 | FR-010, research R4 | 목표 체중 65만 넣고 기간 비움 | 저장, `goal={WEIGHT, targetWeightKg=65, periodWeeks=null}`(001 계약 1.1.0) |
| 4-7 | AS5 | WEIGHT 프로필(현재 체중 70)로 온보딩 완료 후 첫 측정·사다리 선택. 현재 체중 없는 WEIGHT 프로필로 완료 시도 | 완료 성공, 측정은 DURATION·`goal` null(003 T090), 사다리는 시간 고정 30분(FR-028). 홈은 이어 달리기 스테이지 n. 현재 체중 없으면 앱이 `ONBOARDING_INCOMPLETE(currentWeightKg)`로 막음(서버는 체중 검사 없음, `GOAL_AXIS_UNAVAILABLE`도 내지 않음) |
| 4-8 | FR-013 | 체중 화면·경고 문구 검토 | 식단·섭취 칼로리 질문 없음, 의료·영양 진단 표현 없음 |

### US5 목표·주간 빈도 변경

`FIRST_VALID` fixture로 stage를 만든 뒤 fixed clock을 2026-10-21(수) 10:00 Asia/Seoul로 둔다.

| # | 대상 | 절차 | 기대 결과 |
| --- | --- | --- | --- |
| 5-1 | AS1 | 설정 "목표·주간 빈도"(stage 있는 계정) | 현재 값과 "주간 빈도는 다음 주 월요일부터 적용돼요" |
| 5-2 | AS2, FR-018 | stage 있는 계정에서 축 DISTANCE → DURATION 저장 | 프로필 축·목표 바로 변경, `AXIS`·`GOAL` 예약 없음, 대기 중이던 `AXIS`·`GOAL` 예약은 `CANCELLED` |
| 5-3 | AS3, SC-005 | 5-2 뒤 004 처리(004 기준) | 끝낸 러닝 수·XP 감소 0. 사다리·이번 주 배치 처리는 004 quickstart를 따른다 |
| 5-4 | AS4, FR-020 | 주간 빈도 3 → 4 | `WEEKLY_FREQUENCY` 예약, 이번 주 배치 그대로 |
| 5-5 | AS5, FR-019 | stage 없는 계정(`INVALID_ASSESSMENT` fixture)에서 축 변경 | 예약 없이 프로필 즉시 수정, stage 화면 잠금 유지 |
| 5-6 | AS6 | 체중 없는 계정에서 WEIGHT로 변경. 시간 고정 30분 여정이 있는 계정과 거리 고정 5km 여정이 있는 계정에서 WEIGHT로 변경 | 체중 입력을 먼저 받음, `addManual(..., GOAL_CHANGE)` 한 건과 계획 적용이 한 트랜잭션. 설정 요약은 "체중 줄이기 · 목표 63kg"(목표 체중 없으면 "체중 줄이기"). WEIGHT는 시간 고정 30분으로 보므로 시간 고정 30분 여정은 그대로 두고, 거리 고정 5km 여정은 시간 고정 30분 새 여정으로 바뀐다(004 `JourneyTransitionRule`) |
| 5-7 | AS7, Edge | 주간 빈도 예약 후 다시 열어 취소 / 다른 값으로 재변경 | 취소 시 `CANCELLED`, 옛 주간 빈도 유지. 재변경 시 이전 예약 `CANCELLED` + 새 예약 하나 |
| 5-8 | R7 | 2026-10-26(월) 09:00에 변경 | `effectiveOn=2026-11-02` |
| 5-9 | 서버 | stage 있는 계정으로 `PATCH /me/profile {axis}` / `{weeklyFrequency}` 직접 호출 | 축은 200(범위 검사 통과 시), 주간 빈도는 422 `RESERVATION_REQUIRED`(001 변경 후) |
| 5-10 | Edge, research R9 | RECORD 5km 측정(`estimatedTargetTimeMs=31:30`)이 있는 계정에서 설정의 RECORD 5km 목표 기록 비움 | 목표 기록 자리에 31:30 추천 표시, 고르지 않으면 비운 채 저장. 측정 없는 계정이나 거리가 다르면 추천 없음 |

### 진행 상태·offline

| # | 대상 | 절차 | 기대 결과 |
| --- | --- | --- | --- |
| 6-1 | Edge, SC-006 | 목표 저장 직후 앱 강제 종료 → 재실행 | 주간 빈도 화면부터. 앞 단계 값 유지 |
| 6-2 | FR-024 | 온보딩 미완료로 004 홈·005 시작 진입 | "온보딩을 마쳐요"로 이어 갈 화면 이동 |
| 6-3 | Edge | 비행기 모드로 전체 온보딩 → 네트워크 복구 | Room에 먼저 저장, 복구 후 `GET /me/profile`·`GET /me/onboarding` 값 일치 |
| 6-4 | FR-001 복원 | 온보딩 완료 계정 재설치 후 로그인 | 온보딩 미표시, 001 권한 흐름 또는 홈으로 이동 |
| 6-5 | SC-002 | 필수 값 일부 비운 채 `PUT /me/onboarding {COMPLETED}` | 422 `ONBOARDING_INCOMPLETE` |

## 3. 지표 확인

```sql
-- SC-001: 온보딩에 들어온 사용자 중 3분 안에 마친 비율(분모는 진행 상태가 있는 사용자 전체).
-- 단계별 저장 시각이 없어 알림 단계까지 포함한 시간으로 잰다(실제보다 엄격하다).
SELECT avg((completed_at IS NOT NULL AND completed_at - started_at <= interval '3 minutes')::int)
FROM onboarding_progress;

-- SC-003: 추천 축·주간 빈도를 모두 그대로 둔 비율
SELECT avg((axis_kept_default AND weekly_frequency_kept_default)::int)
FROM onboarding_progress WHERE completed_at IS NOT NULL;
```
