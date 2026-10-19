# 002 Android 계약

001 [android-interfaces.md](../../001-foundation/contracts/android-interfaces.md)의 의존 방향·`DomainResult`·Flow 규칙을 따른다. 아래는 002가 제공하거나 다른 spec에 요구하는 공개 계약이며 구현 코드가 아니다. 데이터 규칙은 [data-model.md](../data-model.md).

## 002가 제공하는 계약

| 인터페이스 (`core/domain/onboarding`) | 주요 signature | 사용하는 곳 |
| --- | --- | --- |
| `OnboardingRepository` | `observe(): Flow<OnboardingProgress>`, `observeCompleted(): Flow<Boolean>`, `saveStep(step, input): DomainResult<OnboardingProgress>`, `complete(): DomainResult<Unit>` | 002 화면, 003 측정 시작·005 시작 화면·004 홈(미완료면 온보딩으로 보냄, FR-024) |
| `GoalInputValidator` | `validate(axis, input: GoalInput, currentWeightKg): List<GoalViolation>`, `weightLossWarning(input): Boolean` | 002 온보딩·설정 화면. 서버 `GoalInputPolicy`와 같은 표 fixture로 검증 |
| `DefaultRecommender` | `recommend(experience): Recommendation(axis, weeklyFrequency)` | 002 목표·주간 빈도 화면 |
| `GoalChangePlanner` | `plan(current: UserProfile, stage: StageState?, edit: GoalEdit, clock, zoneId): GoalChangePlan` | 002 설정 화면. 결과는 `ImmediatePatch(ProfilePatch)` 또는 `Reserve(List<GoalChangeInput>, cancelIds)` |
| `OnboardingRules` | 초안 값 상수(research R13) | 002 client, server 정책 생성 |

`GoalViolation.code`는 [onboarding-api.yaml](onboarding-api.yaml)의 `GoalValidationCode`와 같은 문자열이다. `GoalChangePlanner`는 저장하지 않고 계획만 만든다. 실제 저장은 001 `ProfileRepository.patch`·`reserveChange`·`cancelChange`가 한 Room 트랜잭션으로 한다.

## 내비게이션 계약

| 이벤트·destination | 의미 |
| --- | --- |
| `onboarding/{resume}` | 001 가입 완료 직후 진입. `lastSavedStep`의 다음 단계부터 보여 준다. |
| `OnboardingCompleted` | 완료 저장 뒤 한 번 발행. `app` nav graph가 001 권한 설명 → 001 배터리 안내 → 005 측정 모드 시작 화면(003 첫 측정 안내 카드) 순으로 보낸다. 002는 다음 화면을 직접 열지 않는다. |
| `settings/goal` | 001 설정 "목표·달리기" 그룹의 "목표·주간 빈도" 항목. 현재 값, 대기 중 예약과 적용일, "목표를 바꾸면 다음 주 월요일부터 적용돼요" 안내, 예약 취소를 보여 준다. |

## 002가 다른 spec에 요구하는 port

각 port의 구현 소유는 괄호 안 spec이다. 해당 spec 구현 전에는 `core/fixtures`의 fake로 002 시나리오를 모두 검증한다. port 정의 위치는 `core/domain`이고, 소유 spec plan이 다른 signature를 정하면 그쪽을 따르고 이 표를 맞춘다.

| port | 요구 signature | 의미 |
| --- | --- | --- |
| `ReminderSettingsPort` (012) | `setEnabled(enabled: Boolean): DomainResult<Unit>`, `observeEnabled(): Flow<Boolean>` | 온보딩 알림 단계에서 켤 때만 호출. 시간·요일은 001 프로필에 002가 직접 쓴다. |
| `WeightRecordPort` (011) | `addManual(weightKg, measuredAt): DomainResult<Id>` | 체중 입력 저장 시 출처 직접 입력 기록 추가(FR-010, US5 AS6). 프로필 저장과 같은 Room 트랜잭션에서 호출 가능해야 한다. |
| `HealthWeightReader` (013) | `latest(): WeightReading?` (`weightKg`, `measuredOn: LocalDate`) | 연결·권한이 없으면 null. 002는 30~200kg 밖이면 기본값으로 쓰지 않는다(FR-011). |

## 다른 spec이 읽는 값

- 003: 프로필 `experience`(측정 구성), `axis`·`targetDistanceMeters`·`goal`(종료 목표·추천 기준). 첫 사다리 확정 전 즉시 변경이 일어나면 `ProfileRepository.observe()`의 변경으로 감지해 제안을 다시 보여 준다.
- 004: 프로필 `axis`·`goal`·`weeklyFrequency`, 001 목표 변경 예약의 `effectiveOn`.
- 012: 프로필 `notificationTime`·`notificationDays`, `ReminderSettingsPort`의 켜짐 값.
