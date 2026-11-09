# 002 Android 계약

001 [android-interfaces.md](../../001-foundation/contracts/android-interfaces.md)의 의존 방향·`DomainResult`·Flow 규칙을 따른다. 아래는 002가 제공하거나 다른 spec에 요구하는 공개 계약이며 구현 코드가 아니다. 데이터 규칙은 [data-model.md](../data-model.md).

## 002가 제공하는 계약

| 인터페이스 (`core/domain/onboarding`) | 주요 signature | 사용하는 곳 |
| --- | --- | --- |
| `OnboardingRepository` | `observe(): Flow<OnboardingProgress>`, `observeCompleted(): Flow<Boolean>`, `saveStep(step, input): DomainResult<OnboardingProgress>`, `complete(): DomainResult<Unit>` | 002 화면, 003 측정 시작·005 시작 화면·004 홈(미완료면 온보딩으로 보냄, FR-024) |
| `GoalInputValidator` | `validate(axis, input: GoalInput, currentWeightKg): List<GoalViolation>`, `weightLossWarning(input): Boolean` | 002 온보딩·설정 화면. 서버 `GoalInputPolicy`와 같은 표 fixture로 검증. 목표 기록은 세계 기록 기준(FR-008, 2026-11-06)으로 본다. 세계 기록표·VDOT 보간은 004 `StageRuleConfig.worldRecords`·`JourneyRules.vdot`을 읽고 002에 수치를 두지 않는다(data-model §1.1) |
| `DefaultRecommender` | `recommend(experience): Recommendation(axis, weeklyFrequency)` | 002 목표·주간 빈도 화면 |
| `GoalChangePlanner` | `plan(current: UserProfile, stage: StageState?, pending: List<GoalChangeReservation>, edit: GoalEdit, clock): GoalChangePlan` | 002 설정 화면. 스테이지 전에는 `ImmediatePatch(patch, cancelIds)`, 스테이지 뒤에는 `Reserve(changes, cancelIds, effectiveOn, patch)`. 축·목표는 즉시 patch하고 주간 빈도만 예약하며, 이전 축·목표 예약은 취소한다 |
| `GoalSettingsRepository` | `apply(plan: GoalChangePlan, weight: ManualWeightInput?): DomainResult<Unit>`, `cancel(reservationId): DomainResult<Unit>` | 002 설정 화면. 구현(`core/data`)이 한 Room 트랜잭션에서 계획 적용과 체중 저장(011 `addManual(..., GOAL_CHANGE)`)을 한다 |
| `OnboardingRules` | 초안 값 상수(research R13) | 002 client, server 정책 생성 |

`GoalViolation.code`는 [onboarding-api.yaml](onboarding-api.yaml)의 `GoalValidationCode`와 같은 문자열이다. `GoalChangePlanner`는 저장하지 않고 계획만 만든다. 실제 저장은 `GoalSettingsRepositoryImpl`(`core/data`)이 001 `ProfileRepository.patch`·`reserveChange`·`cancelChange`를 한 Room 트랜잭션 안에서 호출해 한다. `OnboardingRepository.saveStep`도 `core/data` 구현 안에서 프로필 patch·진행 상태·outbox(WEIGHT면 011 `addManual(..., ONBOARDING)`)를 한 트랜잭션으로 쓴다. feature 모듈은 트랜잭션을 열지 않는다.

WEIGHT 입력·저장 분기는 US4 후속 기능의 계약이다. 러닝 스테이지와 연결하는 방식이 정해지기 전에는 목표 선택·변경 UI에 내놓지 않고, WEIGHT 프로필로 온보딩 완료 요청을 받으면 `GOAL_AXIS_UNAVAILABLE`로 거절한다.

## 내비게이션 계약

| 이벤트·destination | 의미 |
| --- | --- |
| `onboarding/{resume}` | 001 가입 완료 직후 진입. `lastSavedStep`의 다음 단계부터 보여 준다. |
| 알림 단계 slot | `OnboardingNavGraph(reminderContent: @Composable (onDone, onSkip) -> Unit)`. 001 `LearnRunNavHost.kt`가 012 `RunReminderPrompt(onDone, onSkip)`을 넘긴다. feature 모듈끼리 직접 참조하지 않는다. |
| `OnboardingCompleted` | 완료 저장 뒤 한 번 발행. `LearnRunNavHost.kt`가 001 권한 설명 → 001 배터리 안내 → 005 측정 모드 시작 화면(003 첫 측정 안내 카드) 순으로 보낸다. 002는 다음 화면을 직접 열지 않는다. |
| `settings/goal` | 001 설정 화면(`SettingsScreen.kt`) "목표·러닝" 그룹의 "목표·주간 빈도" 항목. route는 `LearnRunNavHost.kt`에 등록한다. 현재 값, 대기 중인 주간 빈도 예약과 적용일, 스테이지가 있을 때 "주간 빈도는 다음 주 월요일부터 적용돼요" 안내, 예약 취소를 보여 준다. |

## 002가 쓰는 다른 spec의 계약

signature의 원본은 괄호 안 spec이다. 그 spec 구현 전에는 `core/fixtures`의 fake로 002 시나리오를 모두 검증하고, 원본이 바뀌면 이 표를 맞춘다.

| 계약 | signature | 002에서의 쓰임 |
| --- | --- | --- |
| `WeightRecordRepository` (011) | `addManual(input: ManualWeightInput, entryPoint: WeightEntryPoint): DomainResult<WeightRecord>` | 체중 입력 저장(FR-010, US5 AS6). 온보딩은 `ONBOARDING`, 설정 목표 변경은 `GOAL_CHANGE`. 011이 한 트랜잭션에서 체중 기록과 프로필 `currentWeightKg`를 쓰므로 002는 `currentWeightKg`를 직접 patch하지 않는다. |
| `RunReminderPrompt(onDone, onSkip)` (012, `feature/engagement`) | Compose 컴포넌트 | 온보딩 마지막 단계. 시간 초깃값·요일·"매일"·검사·`NotificationSettingsRepository.save`·켤 때 OS 알림 권한 요청을 012가 한다. 002는 `onDone`/`onSkip`으로 `reminderOutcome`만 남긴다. |
| `NotificationSettingsRepository` (012) | `save(enabled, time, days)` | 002가 직접 호출하지 않는다. `RunReminderPrompt`가 호출한다. |
| `HealthWeightReader` (013) | `latest(): WeightReading?` (`weightKg`, `measuredOn: LocalDate`) | 연결·권한이 없으면 null. 002는 30~200kg 밖이면 기본값으로 쓰지 않는다(FR-011). 정의 위치는 `core/domain`이고 013이 signature를 정하면 그쪽을 따른다. |
| `MeasurementResult.estimatedTargetTimeMs` (001 계약 1.1.0, 003이 채움) | 읽기 | 설정에서 RECORD 목표 기록을 비울 때 추천값(spec Edge Case, research R9). 003이 VDOT로 계산한 예상 기록이다(FR-029, 2026-11-06 변경). |
| `ProfileStageTarget` (`core/domain/stage`, 003·004가 읽음) | `of(profile: UserProfile): ProfileStageTarget?`. 2026-11-06부터 축은 DURATION·DISTANCE 둘이고 고정값과 목표 기록(선택)을 함께 준다 | 002 FR-027·028의 목표 종류 → 스테이지 축 변환. 빈 값은 30분·5km, WEIGHT는 시간 고정 30분. 규칙 표는 [data-model.md](../data-model.md) §1.1 |

## 다른 spec이 읽는 값

- 003: 프로필 `experience`(측정 구성), `axis`·`targetDistanceMeters`·`goal`(종료 목표, `ProfileStageTarget`으로 바꾼 1단계 계산 기준). 첫 여정 확정 전 즉시 변경이 일어나면 `ProfileRepository.observe()`의 변경으로 감지해 첫 여정을 다시 보여 준다(FR-019).
- 004: 프로필 `axis`·`goal`·`weeklyFrequency`(`ProfileStageTarget`으로 읽음), 001 목표 변경 예약(주간 빈도)의 `effectiveOn`. 축·목표 값은 바로 바뀌므로 `ProfileRepository.observe()`로 감지하고, 여정 도중이면 004의 여정 규칙대로 새 여정을 만든다(FR-018).
- 012: 온보딩에서 012가 직접 저장한 알림 설정을 그대로 쓴다.
