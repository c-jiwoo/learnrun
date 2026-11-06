# 003 Android 계약

001 [android-interfaces.md](../../001-foundation/contracts/android-interfaces.md)의 의존 방향·`DomainResult`·Flow 규칙을 따른다. 아래는 공개 계약이며 구현 코드가 아니다. 값 객체 필드는 [data-model.md](../data-model.md) §5.

## 규칙 port (`core/domain/assessment`, 순수 Kotlin)

| 인터페이스 | 주요 signature | 사용하는 곳 |
| --- | --- | --- |
| `AssessmentPlanFactory` | `create(profile: UserProfile, stage: StageState?, clock): AssessmentPlan` | 005 측정 모드 시작 화면(안내 카드 내용·run 시작 값), 013 휴대폰+워치 측정 |
| `AssessmentStartMapper` | `toStartRequest(plan: AssessmentPlan, mode, phonePosition): StartRequest` | 005가 `kind=ASSESSMENT` run 시작 값을 만들 때. `goalSnapshot.goal`은 목표가 없으면 null(001 계약 1.1.0) |
| `AssessmentEndPolicy` | `evaluate(plan, live: AssessmentLiveState): EndDecision` | 006 추적 루프. 위치 갱신·1초 tick마다 호출. `End`를 받으면 006이 `cutoffAt` 기준으로 종료·저장하고 cue를 재생 |
| `MeasurementCalculator` | `compute(run: RunRecord, plan: AssessmentPlan): MeasurementComputation` | 003 결과 화면, 체감 강도 대기 복구. `Tracking.segments`의 `APP_GAP`을 읽는다(research R5). 저장 뒤 재열람(011 등)은 저장값을 읽고 다시 계산하지 않는다 |
| `ExpectedRecord` | `of(measuredDistanceMeters, measuredMs, targetDistanceMeters): Long` | 측정 기록의 VDOT로 환산한 목표 거리 예상 기록(초 단위 올림, 2026-11-06 변경). `MeasurementCalculator`의 `estimatedTargetTimeMs`와 `LadderRecommender`의 거리 고정 1단계 계산이 같이 쓴다. VDOT 식은 004와 같은 구현 하나만 둔다(research R8) |
| `LadderRecommender` | `recommend(m: MeasurementResult, computation: MeasurementComputation, target: ProfileStageTarget, rules: LadderRules): LadderRecommendation` | 003 첫 여정·새 여정 화면. FR-012(VDOT × 0.9 / ÷ 0.9), FR-013(걷기 기준 페이스 → 버티기 여정, 처음 달려요 경로). 체감 강도는 입력으로 받지 않는다 |
| `ReassessmentEvaluator` | `evaluate(m: MeasurementResult, computation: MeasurementComputation, stage: StageState, target: ProfileStageTarget, rules: LadderRules): ReassessmentOutcome` | 003 재측정 결과 화면(FR-019). 수준이 현재 여정 1단계 이상이면 `Level`, 낮으면 `ProposeNewJourney` |
| `ReservationPolicy` | `onNewSelection(existing: List<LadderReservation>, new): List<Transition>` | 003 저장소. 새 유효 측정의 추천 기록 생성과 앞선 `AWAITING_SELECTION` 닫기, 무효 측정 무시. `RESERVED`·`KEPT`는 쓰지 않는다(2026-11-06, data-model §3) |
| `InvalidStreakAdvisor` | `advise(history: List<MeasurementResult>): InvalidAdvice?` | 003 무효 결과 화면 |

## 003이 선언하고 004가 구현하는 규칙 (`core/domain/stage`)

| 인터페이스 | 주요 signature | 메모 |
| --- | --- | --- |
| `LadderRules` | `clamp(axis, goal: Goal): Goal`(상한 120분·42.195km, 거리 10m 내림·기록 1초 올림), `stageLevel(stage: StageState, value): Int?`(값이 넘는 가장 높은 단계, 1단계 미만이면 null), `nextStageGoal(...)`, `ruleVersion: String` | 003이 interface만 선언하고(`LadderRules.kt`) 004가 여정 규칙으로 구현한다. 004 FR-007 증가분 폐지로 `increment(axis)`는 지운다(2026-11-06). 축은 `DURATION`(시간 고정)·`DISTANCE`(거리 고정)만 받고 WEIGHT·RECORD는 받지 않는다. 정확한 signature는 004가 정하고 003은 따른다. 003은 수치를 복제하지 않고 테스트는 `FakeLadderRules`로 한다 |

## 003이 부르는 004 규칙

| 함수 | 쓰는 곳 |
| --- | --- |
| VDOT 환산(004의 여정 규칙과 같은 구현) | `ExpectedRecord`, `LadderRecommender`, `ReassessmentEvaluator` |
| `LadderRules.stageLevel` | `ReassessmentEvaluator`의 "지금은 ○단계 수준이에요" 계산 |

2026-11-06부터 교체 예약이 없으므로 `LadderReplacementRule.checkReservation`은 부르지 않는다. 답하기 전 제안이 지금 적용 중인 목표와 맞는지는 003 `PendingProposalRefresher`가 추천 기록의 축·고정값·목표 기록과 `ProfileStageTarget.of(profile)`을 비교해 판단한다.

## 저장 port

| 인터페이스 | 주요 signature | 메모 |
| --- | --- | --- |
| `AssessmentRepository` | `observePending(): Flow<PendingAssessment?>`, `saveInvalid(runId): DomainResult<MeasurementResult>`, `saveValid(runId, perceivedExertion): DomainResult<LadderReservation?>`, `start(reservationId): DomainResult<Unit>`(첫 여정 "시작"·재측정 "새 여정 시작"), `dismiss(reservationId): DomainResult<Unit>`("지금 여정 계속"), `observeReassessmentOutcome(runId): Flow<ReassessmentOutcome?>`, `observeHistory(): Flow<List<MeasurementResult>>` | 001 `StageRepository.saveAssessment`·`selectLadder`와 `RunRepository`를 감싼다. `start`는 `StageState` 생성(첫 측정) 또는 지금 여정 종료와 새 여정 생성(재측정)까지 한 Room 트랜잭션. `saveValid`는 재측정 수준이 1단계 이상이면 추천 기록 없이 측정 결과만 저장한다(반환은 nullable). `PendingAssessment`는 체감 강도 대기 run 또는 `AWAITING_SELECTION` 예약 |

## UI 컴포넌트 (`feature/assessment`)

| 컴포넌트 | 넣는 화면 | 내용 |
| --- | --- | --- |
| `FirstAssessmentGuideCard(plan)` | 005 측정 모드 시작 화면 상단 | 측정 방식("걷고 달리기를 번갈아 해요" / "편한 속도로 쉬지 않고 달려요"), 종료 조건 4가지, 안전 상한(30분/90분), 목표가 없으면 "목표 도달 조건 없이 안전 상한까지 재요" 안내, 첫 측정이면 "첫 측정을 해야 스테이지가 만들어져요". 스테이지 순서·목표 페이스 범위는 넣지 않는다(005 FR-001) |
| `StageLockedContent(onStart)` | 004 홈(첫 유효 측정 전) | "첫 측정 후 내 수준과 목표에 맞게 스테이지를 구성합니다"와 측정 시작 버튼. 버튼은 005 측정 모드 시작 화면으로 이동(FR-016). 유효 측정 뒤 "시작" 전이면 "이어서 첫 여정 시작하기"로 003 첫 여정 화면 이동 |
| `AssessmentHud(state)` | 006 추적 화면(측정일 때) | 경과 시간·거리·현재 페이스·목표(또는 안전 상한)까지 남은 값, 걷기·달리기 구간, "더 이상 못 뛰겠어요" 버튼(FR-004·005) |
| `ReselectionNotice(onReselect)` | (2026-11-06 스테이지 규칙 개편으로 삭제) | 교체 예약이 없어져 쓰지 않는다 |
| `LongRestReassessPrompt(onReassess, onSkip)` | 004 다음 목표 정하기 화면(마지막 러닝에서 14일이 지났을 때 app 모듈이 넣음) | "오래 쉬었으니 실력을 다시 재 볼까요?"와 "실력 재기"·"그냥 정하기". 앱 안 안내만 하고 푸시는 없다(FR-018, FR-022) |

## 내비게이션

| destination | 진입 |
| --- | --- |
| `assessment/result/{runId}` | 006 측정 종료 직후, 또는 앱 재실행 시 체감 강도 대기 run이 있을 때 |
| `assessment/recommend/{reservationId}` | 첫 측정: 체감 강도 저장 직후, 또는 `AWAITING_SELECTION`이 남아 있을 때 004 홈에서. 재측정: 수준이 1단계보다 낮아 새 여정 제안이 생겼을 때 |
| `assessment/level/{runId}` | 재측정 수준이 1단계 이상일 때 "지금은 ○단계 수준이에요" 안내 |
| `assessment/reassess` | 001 설정 화면(`SettingsScreen.kt`) "목표·러닝" 그룹의 "실력 재기", 011 나의 기록. route는 `LearnRunNavHost.kt`에 등록하고 005 측정 모드 시작 화면으로 이어 간다 |

## 다른 spec과의 약속

- 006: 측정 run에서는 일반 러닝 완료·계속 러닝 규칙 대신 `EndDecision`을 따르고, 멈춤 감지 결과를 `stoppedSinceMs`로 채운다(2026-11-06 자동 일시정지 제거로 설정 조건은 삭제).
- 009: 측정 run의 report `perceivedExertion`은 `MeasurementResult`와 같은 값을 쓴다. 프로필 목표가 RECORD(거리 고정 + 목표 기록)이고 목표 거리에 닿은 측정은 009가 목표 거리 실측 기록을 보충한다. 003은 그 값으로 추천을 바꾸지 않는다.
- 004: 측정 run의 판정은 `NOT_APPLICABLE`. `LadderRules`와 VDOT 환산을 여정 규칙으로 구현한다. 스테이지 홈에 `StageLockedContent`를, 다음 목표 정하기 화면에 `LongRestReassessPrompt`를 넣을 slot을 둔다. 긴 휴식 뒤 실력 재기를 하지 않으면 마지막으로 깬 값에서 다음 여정을 만드는 일은 004가 한다.
- 005: 이 문서의 이름(`AssessmentPlanFactory.create`, `AssessmentPlan`, `AssessmentStartMapper`, `FirstAssessmentGuideCard(plan)`)을 그대로 쓰고, 안내 카드를 측정 모드 시작 화면에 붙이는 일은 005가 한다.
- 012: 측정 완료 XP는 `MeasurementResult`가 저장된 run 기준으로 012가 준다. 무효 측정의 XP 여부는 012가 정한다.
