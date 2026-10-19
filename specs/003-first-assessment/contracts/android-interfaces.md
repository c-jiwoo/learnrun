# 003 Android 계약

001 [android-interfaces.md](../../001-foundation/contracts/android-interfaces.md)의 의존 방향·`DomainResult`·Flow 규칙을 따른다. 아래는 공개 계약이며 구현 코드가 아니다. 값 객체 필드는 [data-model.md](../data-model.md) §5.

## 규칙 port (`core/domain/assessment`, 순수 Kotlin)

| 인터페이스 | 주요 signature | 사용하는 곳 |
| --- | --- | --- |
| `AssessmentPlanFactory` | `create(profile: UserProfile, stage: StageState?, clock): AssessmentPlan` | 005 측정 모드 시작 화면(안내 카드 내용·run 시작 값), 013 휴대폰+워치 측정 |
| `AssessmentEndPolicy` | `evaluate(plan, live: AssessmentLiveState): EndDecision` | 006 추적 루프. 위치 갱신·1초 tick마다 호출. `End`를 받으면 006이 `cutoffAt` 기준으로 종료·저장하고 cue를 재생 |
| `MeasurementCalculator` | `compute(run: RunRecord, plan: AssessmentPlan): MeasurementComputation` | 003 결과 화면, 체감 강도 대기 복구. 저장 뒤 재열람(011 등)은 저장값을 읽고 다시 계산하지 않는다 |
| `LadderRecommender` | `recommend(m: MeasurementResult, axis, goal: Goal?, targetDistanceMeters: Meters?, rules: LadderRules): LadderRecommendation` | 003 제안 화면 |
| `ReservationPolicy` | `isStillApplicable(reservation, effectiveProfile): Boolean`, `onNewSelection(existing: List<LadderReservation>, new): List<Transition>` | 004 `StageRuleEngine.prepare`가 `RESERVED` 적용 직전에 호출. false면 `CANCELLED`·재선택 안내 |
| `InvalidStreakAdvisor` | `advise(history: List<MeasurementResult>): InvalidAdvice?` | 003 무효 결과 화면 |

`LadderRules`(증가분·축별 범위·2단계 목표 계산)는 004가 `core/domain/stage`에 둔다. 003은 읽기만 하고 수치를 복제하지 않는다.

## 저장 port

| 인터페이스 | 주요 signature | 메모 |
| --- | --- | --- |
| `AssessmentRepository` | `observePending(): Flow<PendingAssessment?>`, `saveInvalid(runId): DomainResult<MeasurementResult>`, `saveValid(runId, perceivedExertion): DomainResult<LadderReservation>`, `choose(reservationId, choice): DomainResult<Unit>`, `observeHistory(): Flow<List<MeasurementResult>>` | 001 `StageRepository.saveAssessment`·`selectLadder`와 `RunRepository`를 감싼다. 첫 측정 `choose`는 `StageState` 생성까지 한 Room 트랜잭션. `PendingAssessment`는 체감 강도 대기 run 또는 `AWAITING_SELECTION` 예약 |

## UI 컴포넌트 (`feature/assessment`)

| 컴포넌트 | 넣는 화면 | 내용 |
| --- | --- | --- |
| `FirstAssessmentGuideCard(plan)` | 005 측정 모드 시작 화면 상단 | 측정 방식("걷고 달리기를 번갈아 해요" / "편한 속도로 쉬지 않고 달려요"), 종료 조건 4가지, 안전 상한(30분/90분), 목표가 없으면 "목표 도달 조건 없이 안전 상한까지 재요" 안내, 첫 측정이면 "첫 측정을 해야 스테이지가 만들어져요". 스테이지 순서·목표 페이스 범위는 넣지 않는다(005 FR-001) |
| `StageLockedContent(onStart)` | 004 홈(첫 유효 측정 전) | "첫 측정 후 내 수준과 목표에 맞게 스테이지를 구성합니다"와 측정 시작 버튼. 버튼은 005 측정 모드 시작 화면으로 이동(FR-016). 유효 측정 뒤 선택 전이면 "이어서 시작 강도 고르기"로 003 제안 화면 이동 |
| `AssessmentHud(state)` | 006 추적 화면(측정일 때) | 경과 시간·거리·현재 페이스·목표(또는 안전 상한)까지 남은 값, 걷기·달리기 구간, "더 이상 못 뛰겠어요" 버튼(FR-004·005) |

## 내비게이션

| destination | 진입 |
| --- | --- |
| `assessment/result/{runId}` | 006 측정 종료 직후, 또는 앱 재실행 시 체감 강도 대기 run이 있을 때 |
| `assessment/recommend/{reservationId}` | 체감 강도 저장 직후, 또는 `AWAITING_SELECTION`이 남아 있을 때 004 홈에서 |
| `assessment/reassess` | 001 설정 "목표·달리기" 그룹의 "실력 재기", 011 나의 기록. 005 측정 모드 시작 화면으로 이어 간다 |

## 다른 spec과의 약속

- 006: 측정 run에서는 일반 달리기 완료·계속 달리기 규칙 대신 `EndDecision`을 따르고, 자동 일시정지 설정과 무관하게 `stoppedSinceMs`를 채운다.
- 009: 측정 run의 report `perceivedExertion`은 `MeasurementResult`와 같은 값을 쓴다. RECORD 축에서 목표 거리에 닿은 측정은 009가 목표 거리 실측 기록을 보충한다. 003은 그 값으로 추천을 바꾸지 않는다.
- 004: 측정 run의 판정은 `NOT_APPLICABLE`. `RESERVED` 적용 시 `ReservationPolicy.isStillApplicable`을 먼저 확인하고 시작 단계 번호를 확정한다.
- 012: 측정 완료 XP는 `MeasurementResult`가 저장된 run 기준으로 012가 준다. 무효 측정의 XP 여부는 012가 정한다.
