# 004 Android 계약 1.0.0

005·009·011·012·013과 003이 쓰는 004의 공개 계약이다. 표현 규칙(`Flow`, `suspend` + `DomainResult`, 오류 종류, Clock·IdGenerator 주입)은 [001 android-interfaces](../../001-foundation/contracts/android-interfaces.md)를 따른다. 타입 필드는 [data-model.md](../data-model.md)에 있다. 아래 signature는 port 계약이며 구현 코드가 아니다.

## 1. 001 port의 004 구현

| 001 port | 004 구현 내용 |
| --- | --- |
| `StageRuleEngine.prepare(state, reservations, clock): StartDecision` | 월요일 평가(주 전환·목표 변경 예약·주간 빈도)와 재측정 예약 유지/취소를 계산한다. 순수 함수. |
| `StageRuleEngine.applyJudgement(state, run): StageDecision` | research §4 규칙. 결과에 run 판정 영역·StageState 변경·guide 추가를 담는다. |
| `StageRepository.prepareStart(StartRequest): RunStartSnapshot` | 한 Room 트랜잭션에서 월요일 평가 → RESERVED 재측정 예약 적용(스테이지 달리기일 때) → `RunSelection` 재해석 → snapshot 반환. 측정 출발은 stage 값을 비운 snapshot을 돌려준다. |
| `StageRepository.finalizeJudgement(runId, result)` | `JudgementApplier`가 호출. 이미 최종 상태면 아무것도 하지 않고 기존 값을 돌려준다. |

`StartRequest`의 004 관련 필드: `selection: RunSelection?`(측정이면 null), `preparedPlanVersion: Long`(아래 `TodayRunPlan.version`). 나머지 필드는 005 [prerun-handoff.md](../../005-pre-run-checkin/contracts/prerun-handoff.md)와 006이 채운다.

`prepareStart` 오류:

| 오류 | 의미 | 호출 측 처리 |
| --- | --- | --- |
| `Validation(SELECTION_STALE)` | 화면을 연 뒤 승급·사다리 교체로 고른 단계가 범위를 벗어났다 | 005가 최신 `TodayRunPlan`으로 다시 보여 주고 사용자가 다시 누른다 |
| `Validation(CHALLENGE_UNAVAILABLE)` | 최고 단계에서 도전을 골랐다 | 같은 처리 |
| `Validation(STAGE_NOT_READY)` | 스테이지 상태 없음(온보딩 전·첫 측정 전·시작 강도 미저장) | 005가 002·003으로 안내 |

## 2. 오늘의 달리기 조회 — 005·012·013

```text
ObserveTodayRunPlan(): Flow<TodayRunPlan>
ResolveRunSelection(plan: TodayRunPlan, selection: RunSelection): DomainResult<ResolvedRunTarget>
```

`TodayRunPlan`

| 필드 | 타입 | 설명 |
| --- | --- | --- |
| version | Long | 상태가 바뀔 때마다 증가. `prepareStart`에서 비교용 |
| readiness | `NEEDS_ONBOARDING` / `NEEDS_FIRST_ASSESSMENT` / `NEEDS_LADDER_SELECTION` / `READY` | READY가 아니면 아래 stage 필드는 null. 스테이지 화면 잠금(FR-004)과 005 FR-004 분기에 쓴다 |
| axis, currentStageNumber, ladderId | Axis?, Int?, Id? | 현재 상태 |
| weekStart, weeklyFrequency, completedRuns | LocalDate?, Int?, Int? | 완료 수/N. 005 "이번 주 몇 번째" = completedRuns + 1 |
| nextSlotIndex, defaultKind | Int?, RunSlotKind? | 다음 회차와 기본 종류(FR-002, FR-022) |
| defaultSelection | RunSelection? | 항상 `stage = Current`(FR-029) |
| selectableStages | IntRange? | `firstStageNumber..current`(FR-028) |
| challenge | `Available(targetStage, goal, paceRange)` / `MaxStageReached` | FR-019, FR-020, FR-010 |
| intervalStyle | `STANDARD` / `WALK_RUN` | INTERVAL을 고를 때 007에 넘길 값(FR-024) |
| pendingReplacement | `{newLadderStartStage, firstGoal, firstPaceRange}`? | RESERVED 재측정 예약 미리보기. 005 FR-001이 보여 주며 적용은 출발 때 |
| reselectionRequired | Boolean | FR-033으로 예약이 취소돼 재선택 안내가 필요함 |
| judgementPendingRunIds | List<Id> | "판정 중"인 기록(research §4). 비어 있지 않아도 선택은 허용(FR-031) |
| lowerStageSuggestion | Boolean | FR-014 제안을 이번 주에 아직 안 보였음. 보여 주면 `MarkLowerStageSuggested()` 호출 |

`TodayRunPlan`은 화면 상태용 값이며 `RunSelection`을 저장하지 않는다. 선택 유지(005의 30분 draft)는 005가 맡는다.

선택 규칙: INTERVAL은 `kind = MAINTENANCE` 자리를 대체한다. CHALLENGE로 바꾸면 `stage`를 Current로 정규화하고 인터벌 정보를 버린다(FR-023). 013 watch는 넘겨받은 `ResolvedRunTarget`이 없거나 날짜가 다르면 `ResolveRunSelection`을 쓰지 않고 "현재 단계 기록 유지"만 허용한다(013 FR-036).

## 3. 판정 결과 읽기 — 009·011·012

004는 001 RunRecord의 judgement 영역에 쓰고, 다른 spec은 Room의 run을 관찰한다. 별도 콜백은 없다.

| 소비자 | 읽는 값 | 의미 |
| --- | --- | --- |
| 009 결과 화면 | `judgementStatus = PENDING` && RECORD 도전 && 종료 | "판정 중" 표시(009 FR-036) |
| 012 XP | `stageRunRecognized`, `promotionApplied` | 완료 XP, 통과 보너스(승급 반영된 통과만) |
| 011 기록 상세 | `selectedStageNumber`, `challengeStageNumber`, `judgementStatus` | 단계·판정 표시 |

009는 `report`를 쓰기만 하고 004를 호출하지 않는다. 004는 `report.passed`를 다시 계산하지 않는다(FR-011).

## 4. 주간 달리기 안내 — 011·012

```text
WeeklyRunGuideRepository.observe(weekStart: LocalDate): Flow<WeeklyRunGuide?>
WeeklyRunGuideRepository.observeRange(from: LocalDate, to: LocalDate): Flow<List<WeeklyRunGuide>>
```

- 012 연속 기록은 `completedRuns ≥ weeklyFrequency`로 그 주 성공을 판정한다(012 FR-006). 늦게 온 기록은 같은 guide에 runId가 추가되며 Flow로 다시 방출된다(012 FR-024).
- 011 이번 주 진행은 `observe(현재 weekStart)`의 `completedRuns / weeklyFrequency`를 쓴다.
- guide가 없는 주(첫 사다리 적용 전, 앱을 쓰지 않은 주)는 null이다. 012는 null 주를 "기준 없음"으로 처리한다.

## 5. 사다리 생성 — 003

```text
LadderCalculator.create(
    source: LadderSource, axis: Axis, targetDistanceMeters: Meters?,
    firstGoal: Goal, firstPace: PaceRange, firstStageNumber: Int, basis: LadderBasis, clock: Clock
): StageLadder
LadderCalculator.stepAt(ladder: StageLadder, n: Int): LadderStep?
```

003은 첫 측정 선택 확정 때 001 `StageRepository.selectLadder`를 호출하고, 그 구현이 `create(FIRST_ASSESSMENT, …, firstStageNumber = 1)`로 사다리를 만든 뒤 StageState를 생성한다. 재측정은 예약만 저장하고 사다리는 출발 때 만든다. 003의 "쉽게" 조정 목표는 이미 FR-010 범위로 자른 값이어야 하며, 004는 그 값을 다시 계산하지 않는다(FR-008).

## 6. 샘플 시나리오 (core/fixtures 추가)

001 `SampleRunGenerator`에 아래 시나리오를 추가한다. RunRecord를 재정의하지 않고 001 시나리오를 조합한다.

| 시나리오 | 검증 대상 |
| --- | --- |
| `STAGE_WEEK_3X_FRESH` | 주 3회·5단계·완료 0 → 0/3, 유지/유지/도전 |
| `STAGE_SECOND_RUN_CHALLENGE_PASS` | 두 번째 도전 통과 → 6단계, 세 번째 기본 도전은 7단계 목표 |
| `STAGE_LOWER_SELECTION` | 현재 6, 5단계 유지 완료 → 현재 6 유지, 기록은 5단계 |
| `STAGE_RECORD_PENDING` | 기록 줄이기 도전 종료, report 없음 → 판정 중, 선택 허용 |
| `STAGE_LATE_OLD_LADDER_PASS` | 교체 뒤 이전 사다리 도전 통과 도착 → 새 사다리 변화 없음, promotionApplied=false |
| `STAGE_WEIGHT_INTERVAL` | 체중 줄이기 주 3회 → 인터벌/유지/도전, 인터벌 완료 → 유지 1회 인정 |
| `STAGE_MAX_DURATION` | 120분 도달 → 도전 불가, 최고 단계 안내 |
| `STAGE_GOAL_CHANGE_MONDAY` | 시간 축 6단계(최근 통과 22분·3.1km) → 거리 축 변경 → 다음 월요일 7단계 3.1km |
