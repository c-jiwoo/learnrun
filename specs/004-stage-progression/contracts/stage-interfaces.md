# 004 Android 계약 1.1.0

005·009·011·012·013과 003이 쓰는 004의 공개 계약이다. 표현 규칙(`Flow`, `suspend` + `DomainResult`, 오류 종류, Clock·IdGenerator 주입)은 [001 android-interfaces](../../001-foundation/contracts/android-interfaces.md)를 따른다. 타입 필드는 [data-model.md](../data-model.md)에 있다. 아래 signature는 port 계약이며 구현 코드가 아니다.

## 1. 001 port의 004 구현

| 001 port | 004 구현 내용 |
| --- | --- |
| `StageRuleEngine.prepare(state, reservations, clock): StartDecision` | 저장된 프로필·사다리·근거 기록을 받는 확장 입력으로 축·목표 변경과 재측정 예약 유지/취소를 계산한다. 주 전환·주간 빈도와 기존 만기 예약도 평가한다. 순수 함수이며 기존 세 인자 호출은 호환용으로 유지한다. |
| `StageRuleEngine.applyJudgement(state, run): StageDecision` | research §4 규칙. 결과에 run 판정 영역·StageState 변경·guide 추가를 담는다. |
| `StageRuleEngine.createInitialLadder(reservation: LadderReservation, choice: LadderChoice, weeklyFrequency: Int, clock: Clock): InitialLadder` | 첫 측정 선택용. `LadderCalculator.create(FIRST_ASSESSMENT, …, firstStageNumber = 1)`로 만든 새 사다리, 시작 스테이지 목표·목표 페이스, 도전 목표(최고 스테이지면 null), `WeeklyPlanner`로 계산한 적용 주 첫 guide를 돌려준다. 순수 함수. `weeklyFrequency`는 `selectLadder`가 저장된 사용자 프로필에서 읽어 전달한다. 저장은 001 `StageRepository.selectLadder`가 하고 004는 `selectLadder`를 구현하지 않는다(§5). |
| `StageRepository.prepareStart(StartRequest): RunStartSnapshot` | 001 `StageRepositoryImpl`(`android/core/data/.../repository/`)에 004가 규칙 연결을 더한다. 한 Room 트랜잭션에서 현재 프로필·기존 만기 예약 평가 → RESERVED 재측정 예약 적용(스테이지 러닝일 때) → `RunSelection` 재해석 → snapshot 반환. 측정 출발은 stage 값을 비운 snapshot을 돌려준다. 006 `RunSessionController.start`가 부르고, 005가 "워치만"으로 넘길 때도 `mode = WATCH`로 직접 부른다(아래). |
| `StageRepository.finalizeJudgement(runId, result)` | `JudgementApplier`가 호출. 최신 Room 값으로 재계산해 저장하며, 반환형은 `DomainResult<Unit>`이다. 이미 최종 상태이거나 아직 확정할 수 없으면 저장 없이 성공할 수 있다. 실제 확정 여부는 저장된 `judgement.status`로 확인한다. |

`StartRequest`의 004 관련 필드: `selection: RunSelection?`(측정이면 null), `preparedPlanVersion: Long`(아래 `TodayRunPlan.version`). 나머지 필드는 005 `PreRunStartRequestFactory`([prerun-handoff.md](../../005-pre-run-checkin/contracts/prerun-handoff.md))가 006 `RunStartRequest`로 채운다.


출발 준비 결과의 목표는 `RunStartSnapshot.preparedGoalSnapshot: GoalSnapshot? = null`로 함께 전달한다. 화면을 연 뒤 스테이지가 바뀌어도 snapshot의 스테이지·페이스와 실제 저장할 목표가 일치해야 한다. `RunRepository.start`는 이 값이 있으면 요청의 이전 `goalSnapshot`보다 우선하며, `RunRecord.goalSnapshot`으로 옮긴 뒤 snapshot에서는 비운다. 저장·동기화 DTO와 Room 스키마에는 필드를 추가하지 않는다. 워치 전달을 만드는 005도 준비 결과의 목표를 전달용 `goalSnapshot`에 반영한다.

`StartRequest.selection` 기본값은 null이고 `preparedPlanVersion` 기본값은 0이다. 측정 외 출발에서 selection을 생략하면 요청 종류와 현재 스테이지로 해석한다. 버전 차이만으로 Current 선택을 거절하지 않고, 저장된 최신 사다리에서 선택을 다시 검증한다.

워치만 경로: 005가 워치로 넘기기 직전 `prepareStart(mode = WATCH)`를 부른다. 휴대폰 run은 만들지 않지만 스테이지 러닝 출발과 같이 RESERVED 재측정 교체를 적용하고(이력 추가, 예약 APPLIED) 새 사다리 기준 snapshot을 돌려준다. 005는 이 snapshot의 스테이지·목표를 워치로 보내고(005 FR-016), 013은 그 값으로 시작 조건을 고정한다. 같은 draft로 다시 불러도 교체를 두 번 적용하지 않는다.

`prepareStart` 오류:

| 오류 | 의미 | 호출 측 처리 |
| --- | --- | --- |
| `Validation(SELECTION_STALE)` | 화면을 연 뒤 승급·사다리 교체로 고른 스테이지가 범위를 벗어났다 | 005가 최신 `TodayRunPlan`으로 다시 보여 주고 사용자가 다시 누른다 |
| `Validation(CHALLENGE_UNAVAILABLE)` | 최고 스테이지에서 도전을 골랐다 | 같은 처리 |
| `Validation(STAGE_NOT_READY)` | 스테이지 상태 없음(온보딩 전·첫 측정 전·시작 강도 미저장) | 005가 002·003으로 안내 |


Phase 5 구현 범위: `MAINTENANCE + Lower(n)`은 현재 사다리 시작 스테이지 이상·현재 스테이지 미만에서 선택한 스테이지의 목표·페이스를 사용한다. 현재 스테이지 번호는 바꾸지 않는다. 범위를 벗어나거나 `Lower(current)`를 전달하면 `Validation(SELECTION_STALE)`을 반환하며, 현재 스테이지 선택은 `Current`로 전달한다. `CHALLENGE`는 낮은 스테이지 선택을 `Current`로 정규화해 현재 바로 다음 스테이지를 대상으로 한다.

`INTERVAL`의 명시적 `RunSelection`은 기록 유지와 같이 현재·낮은 스테이지의 목표를 해석하며, 출발 준비에서 사다리 교체 뒤 다시 검증한다. 명시적 선택 없이 007이 완성한 snapshot만 전달하는 기존 `prepareStart(INTERVAL)` 호출은 snapshot을 검증해 반환하고 스테이지 상태·선택 해석·주간 평가를 요구하지 않는다. 이 경우 호출자가 전달한 인터벌 목표와 스테이지 값은 유지하며 날짜·시간대·자동 일시정지 설정만 출발 시점에 맞춘다.

### 주간 평가 입력과 저장 결과

주 전환과 사다리 교체에는 저장된 입력이 필요하므로 `prepare(state, reservations, clock, weekly: WeeklyPreparationContext)` 오버로드를 제공한다. 기존 세 인자 호출도 유지한다. `WeeklyPreparationContext`에는 현재 프로필의 `weeklyFrequency`, 이번 주 `guide`, 마지막 평가 `cursor`와 선택적인 `replacement: ReplacementPreparationContext?`를 넘긴다. 교체 입력에는 프로필·현재 사다리·목표 변경 예약·근거 러닝·측정과 `applyReassessment`가 들어간다. 조회는 false, 스테이지 출발 준비는 true다. `StageRuleCursor`는 `userId`, `lastEvaluatedAt`, `lastEvaluatedWeek`, `zoneId`를 가진 순수 값이다.

`StartDecision.weeklyGuide`·`cursor`·`newLadder`·`effectiveProfile`은 저장할 변경분이며 변경이 없으면 null이다. `appliedGoalChanges`는 이번에 적용한 기존 만기 예약만 담는다. 저장소는 변경된 `stageState`·예약·교체 이력·outbox와 함께 한 트랜잭션에서 저장한다. `pendingReplacement`와 `reselectionRequired`는 조회용 값이다. `replacementFailure`가 있으면 교체·설정·주간 변경을 저장하지 않는다.

같은 주에 이미 평가했어도 프로필 축·목표와 재측정 예약은 다시 확인한다. 기존 guide의 빈도·배치·축·인정 기록은 유지하며, 입력이 같으면 사다리·이력·outbox를 중복 생성하지 않는다. 새 주 guide는 적용된 프로필 빈도와 새 스테이지 축으로 만든다. 조회와 출발은 공용 `StagePreparation`을 사용하고, 출발은 교체 뒤 선택·snapshot 검증까지 성공해야 저장한다.

### 판정 입력과 저장 결과

판정 시에는 `applyJudgement(state, run, context: JudgementContext)` 오버로드를 사용한다. `JudgementContext`에는 저장된 현재 사다리(`ladder`), 기록의 시작 당시 소속 주 안내(`guide`), 주입한 Clock의 판정 시각(`now`)을 전달한다. 기존 두 인자 호출은 호환용으로 남기며, 사다리·주간 안내·판정 시각이 없는 상태에서 판정을 임의로 확정하지 않는다.

`finalizeJudgement`의 `Success(Unit)`은 호출이 오류 없이 끝났다는 뜻이며 최종 판정을 보장하지 않는다. 진행 중인 기록, report가 없는 도전, 규칙 엔진이 아직 `PENDING`으로 돌려준 기록은 그대로 둔다. 호출자는 반환값만 보고 화면·동기화 상태를 완료로 바꾸지 않고 저장된 판정을 관찰한다. 과거 소속 주의 안내가 없으면 현재 프로필 빈도로 대신 만들거나 완료 인정을 버리고 확정하지 않는다. 해당 안내가 복원된 뒤 다시 판정한다.

`StageDecision.weeklyGuide: WeeklyRunGuide? = null`은 인정된 runId를 추가한 주간 안내다. null이면 해당 안내를 쓰지 않는다. 빈도·기본 배치·기존 인정 기록을 유지하며, 과거 주 기록을 현재 주로 옮기지 않는다. 승급 목표와 페이스는 저장된 사다리의 `LadderCalculator.stepAt` 결과를 사용한다.

`CompletionRule.isCompleted(start, tracking, intervals)`의 `start`는 기록의 불변 목표인 `GoalSnapshot`이다. `RunStartSnapshot`에는 기록 유지 목표 값이 없으므로 현재 프로필·현재 스테이지에서 목표를 다시 가져오지 않는다. `tracking.completed`가 있으면 그대로 사용하고, 없을 때만 축별 이전 기록 계산을 한다. 인터벌은 `tracking.completed`가 없을 때만 저장된 `intervalSummary.completed`를 읽는다(007 결과 계약). 둘 다 없으면 판정을 `PENDING`으로 보존하며 완료 근거가 들어오면 다시 판정한다. 명시된 `tracking.completed`의 `true`·`false`가 요약보다 우선한다. 구간의 종료 시각·달성률·통과 여부로 완료를 추정하거나 004가 tracking 값을 다시 쓰지 않는다. `finalizeJudgement`는 저장할 판정·StageState·guide만 검증한다. 과거 tracking·report 전체를 현재 입력 규칙으로 다시 검증하지 않으며, 새 기록 입력의 전체 검증은 그대로 유지한다. 판정 outbox에도 judgement 영역만 담는다.

## 2. 오늘의 러닝 조회 — 005·012·013

```text
ObserveTodayRunPlan(): Flow<TodayRunPlan>
ResolveRunSelection(plan: TodayRunPlan, selection: RunSelection): DomainResult<ResolvedRunTarget>
```

위치: 005·013이 feature/stage에 의존하지 않도록 `ObserveTodayRunPlan`(Room 관찰)은 `android/core/data/.../stage/usecase/`, `ResolveRunSelection`(순수 함수)은 `android/core/domain/.../stage/usecase/`에 둔다. 004 화면 전용 `MarkLowerStageSuggested`만 `feature/stage/usecase/`에 남는다.

`TodayRunPlan`

| 필드 | 타입 | 설명 |
| --- | --- | --- |
| version | Long | 상태가 바뀔 때마다 증가. `prepareStart`에서 비교용 |
| readiness | `NEEDS_ONBOARDING` / `NEEDS_FIRST_ASSESSMENT` / `NEEDS_LADDER_SELECTION` / `READY` | READY가 아니면 아래 stage 필드는 null. 스테이지 화면 잠금(FR-004)과 005 FR-004 분기에 쓴다 |
| axis, currentStageNumber, ladderId | Axis?, Int?, Id? | 현재 상태 |
| weekStart, weeklyFrequency, completedRuns | LocalDate?, Int?, Int? | 완료 수/N. 005 "이번 주 몇 번째" = completedRuns + 1 |
| nextSlotIndex, defaultKind | Int?, RunSlotKind? | 다음 러닝과 기본 종류(FR-002, FR-022) |
| defaultSelection | RunSelection? | 항상 `stage = Current`(FR-029) |
| maintenance | ResolvedRunTarget? | 현재 스테이지 기록 유지 목표와 페이스. READY일 때 채우며 화면 표시와 선택 해석에 사용한다 |
| selectableStages | IntRange? | `firstStageNumber..current`(FR-028) |
| lowerStageTargets | Map<Int, ResolvedRunTarget> | 같은 Room 조회에서 저장된 사다리로 계산한 낮은 스테이지별 기록 유지 목표·페이스. 현재 스테이지는 포함하지 않으며 시작 스테이지에서는 비어 있다. 선택 해석에 필요한 로컬 조회 값으로, 저장·동기화 DTO에는 넣지 않는다 |
| challenge | `Available(targetStage, goal, paceRange)` / `MaxStageReached` | 사다리의 30번째 스테이지 또는 목표 수치 상한에 먼저 닿으면 MaxStageReached. 화면은 003 `assessment/reassess` 진입을 제공한다(FR-019, FR-020, FR-010) |
| intervalStyle | `STANDARD` / `WALK_RUN` | INTERVAL을 고를 때 007에 넘길 값(FR-024) |
| pendingReplacement | `{newLadderStartStage, firstGoal, firstPaceRange}`? | RESERVED 재측정 예약 미리보기. 005 FR-001이 보여 주며 적용은 출발 때 |
| reselectionRequired | Boolean | FR-033으로 예약이 취소돼 재선택 안내가 필요함 |
| judgementPendingRunIds | List<Id> | "판정 중"인 기록(research §4). 비어 있지 않아도 선택은 허용(FR-031) |
| lowerStageSuggestion | Boolean | FR-014 제안을 이번 주에 아직 안 보였음. 홈에서 실제로 보여 주면 `MarkLowerStageSuggested(plan)` 호출 |

`TodayRunPlanReader.observe(): Flow<TodayRunPlan>`은 feature 모듈이 읽는 core/domain port다. core/data의 `ObserveTodayRunPlan`이 이를 구현한다. feature 모듈은 core/data를 직접 참조하지 않는다.

조회는 먼저 현재 프로필과 사다리를 맞춘 뒤 같은 트랜잭션에서 새 사다리의 목표·낮은 스테이지 선택 범위를 계산한다. 유효한 재측정 예약은 선택된 첫 목표·페이스와 `current + 1` 시작 번호로 미리 보여 주며, 조회만으로 APPLIED로 바꾸지 않는다. 재선택 안내는 003과 같이 저장 순서상 마지막 `NEXT_STAGE_RUN` 예약이 선택 후 CANCELLED인지로 판단한다. 목표를 이전 값으로 되돌려도 취소된 선택은 복구하지 않는다. 새 재제안(AWAITING_SELECTION)이나 새 선택·KEEP가 생기면 안내가 해제된다.

`MarkLowerStageSuggested(plan: TodayRunPlan): DomainResult<Unit>`는 READY인 홈에서 안내를 실제로 표시한 뒤 호출한다. 계획 조회나 다른 화면 진입만으로 표시 이력을 남기지 않는다. 화면은 표시한 계획의 사다리·현재 스테이지·주를 넘긴다.

저장은 core/domain의 `LowerStageSuggestionMarker.markShown(ladderId: Id, currentStageNumber: Int, weekStart: LocalDate): DomainResult<Unit>` port를 통해 core/data가 맡는다. 트랜잭션에서 현재 계정의 상태와 해당 주 안내를 다시 읽고, 전달한 식별자와 FR-014 제안 조건이 여전히 맞을 때 `lowerStageSuggestedAt`을 최초 한 번만 저장한다. 오래된 콜백·이미 표시한 안내·자격이 없어진 상태는 변경 없이 성공 처리한다. 인증·저장 오류는 기존 `DomainResult` 규칙을 따른다.

표시 이력은 로컬에 남아 재진입·앱 재시작 후 같은 주의 재노출을 막는다. 다음 주에는 새 주간 안내로 조건을 다시 판단한다. 서버 동기화는 Phase 9 T084에서 연결한다. 제안이나 표시 이력 저장은 현재 스테이지와 사용자의 러닝 선택을 바꾸지 않는다.

`TodayRunPlan`은 화면 상태용 값이며 `RunSelection`을 저장하지 않는다. 선택 유지(005의 30분 draft)는 005가 맡는다.

선택 규칙: INTERVAL은 `kind = MAINTENANCE` 자리를 대체한다. 현재 또는 낮은 스테이지의 유지 목표·페이스를 쓰고, 처음 달려요 사용자는 `WALK_RUN`, 그 외는 `STANDARD`를 007에 넘긴다. 주간 기본 배치가 도전이어도 사용자가 기록 유지로 바꾸면 인터벌을 고를 수 있다. `prepareStart`에 명시적인 `RunSelection`이 있으면 현재 저장 사다리로 다시 해석한다. 선택 의도 없이 007이 완성한 snapshot만 넘기는 기존 호출은 snapshot 검증 경로를 유지하며, 004가 007 구간 구성을 다시 계산하지 않는다. CHALLENGE로 바꾸면 `stage`를 Current로 정규화하고 인터벌 정보를 버린다(FR-023). 013 watch는 넘겨받은 `ResolvedRunTarget`이 없거나 날짜가 다르면 `ResolveRunSelection`을 쓰지 않고 "현재 스테이지 기록 유지"만 허용한다(013 FR-036).

### 주간 진행 읽기 — 011·012

```text
WeeklyProgressReader.observeThisWeek(): Flow<WeeklyProgress?>
WeeklyProgressReader.completedRuns(week: LocalDate): List<RunRef>
WeeklyProgressReader.frequencyAt(week: LocalDate): Int?
WeeklyProgressReader.firstCountingWeek(): LocalDate?
NextRunKindReader.nextDefaultKind(today: LocalDate): RunKindOfDay?
WeeklyRunGuideRepository.observeWeeklyGuide(week: LocalDate): Flow<WeeklyRunGuide?>
```

| 이름 | 설명 |
| --- | --- |
| `WeeklyProgress` | `{weekStart, completedRuns, weeklyFrequency}`. 이번 주 완료 수·주간 목표(012 상단 "이번 주 {완료}/{빈도}"). 빈도를 넘으면 실제 수(예 4/3). guide가 없거나 로그아웃 상태면 null |
| `completedRuns(week)` | 그 주 guide에 들어간 인정 run 목록(`RunRef` = runId·startedAt. 관련 기록이 아직 없으면 startedAt만 null이고 runId는 목록에 남긴다). 측정은 들어가지 않는다. 늦게 온 기록이 추가되면 `observeThisWeek`가 다시 방출한다 |
| `frequencyAt(week)` | 그 주 첫 평가 때 고정한 N. guide가 없는 주나 로그아웃 상태는 null이며, 012는 이를 "기준 없음"으로 처리한다 |
| `firstCountingWeek()` | 첫 guide가 있는 주. 스테이지가 없으면 null |
| `nextDefaultKind(today)` | 다음 러닝 기본 종류 `RunKindOfDay` = MAINTENANCE / CHALLENGE / INTERVAL(`WeeklyPlanner`, FR-002·FR-022). 스테이지나 해당 주 guide가 없으면 null. 최고 스테이지에서 기본 도전 러닝이 돌아오면 기록 유지를 반환한다(FR-019). 012 알림 문구용 |
| `observeWeeklyGuide(week)` | 주 안의 아무 날짜를 받아 그 주 guide를 낸다(`observe(weekStart)`와 같은 값). 011 이번 주 N/M용. guide 없는 주는 null |

011·012는 이 값을 다시 세지 않는다. 인터페이스는 `core/domain/stage/`, 구현은 `core/data/stage/`에 둔다.

## 3. 판정 결과 읽기 — 009·011·012

004는 001 RunRecord의 judgement 영역에 쓰고, 다른 spec은 Room의 run을 관찰한다. 별도 콜백은 없다.

| 소비자 | 읽는 값 | 의미 |
| --- | --- | --- |
| 009 결과 화면 | `judgementStatus = PENDING` && RECORD 도전 && 종료 | "판정 중" 표시(009 FR-036) |
| 012 XP | 001 계약 1.1.0 `Tracking.completed`와 kind, `promotionApplied` | 완료 XP는 완료 여부로(인정·승급 반영과 별개, 교체 뒤 늦게 온 이전 사다리 기록 포함, FR-016), 통과 보너스는 승급 반영된 통과만 |
| 011 기록 상세 | `selectedStageNumber`, `challengeStageNumber`, `judgementStatus` | 스테이지·판정 표시 |

009는 `report`를 쓰기만 하고 004를 호출하지 않는다. 004는 `report.passed`를 다시 계산하지 않는다(FR-011).

## 4. 주간 러닝 안내 — 011·012

```text
WeeklyRunGuideRepository.observe(weekStart: LocalDate): Flow<WeeklyRunGuide?>
WeeklyRunGuideRepository.observeRange(from: LocalDate, to: LocalDate): Flow<List<WeeklyRunGuide>>
```

- 012 연속 기록은 `completedRuns ≥ weeklyFrequency`로 그 주 성공을 판정한다(012 FR-006). 늦게 온 기록은 같은 guide에 runId가 추가되며 Flow로 다시 방출된다(012 FR-024).
- 011 이번 주 진행은 `observeWeeklyGuide(오늘)`(§2)의 `completedRuns / weeklyFrequency`를 쓴다. 012는 §2의 `WeeklyProgressReader`로 같은 guide 값을 읽는다.
- guide가 없는 주(첫 사다리 적용 전, 앱을 쓰지 않은 주)는 null이다. 012는 null 주를 "기준 없음"으로 처리한다.

## 5. 사다리 생성 — 003

```text
LadderCalculator.create(
    source: LadderSource, axis: Axis, targetDistanceMeters: Meters?,
    firstGoal: Goal, firstPace: PaceRange, firstStageNumber: Int, basis: LadderBasis, clock: Clock
): StageLadder
LadderCalculator.stepAt(ladder: StageLadder, n: Int): LadderStep?
```

003은 첫 측정 선택 확정 때 001 `StageRepository.selectLadder`를 호출한다. 001 `selectLadder`가 004 `createInitialLadder`(사다리·도전 목표·첫 주 guide)를 불러 저장한다. `createInitialLadder`는 안에서 `create(FIRST_ASSESSMENT, …, firstStageNumber = 1)`과 `WeeklyPlanner`를 쓴다. 재측정은 예약만 저장하고 사다리는 출발(또는 워치만 전달) 때 만든다. 003의 "쉽게" 조정 목표는 이미 FR-010 범위로 자른 값이어야 하며, 004는 그 값을 다시 계산하지 않는다(FR-008).

### LadderRules — 003 추천 계산

인터페이스는 003이 `core/domain/stage/LadderRules.kt`에 선언하고, 004 구현은 `core/domain/stage/DefaultLadderRules.kt`다. 증가분(FR-007), 축별 목표 범위 자르기(FR-010), 다음 목표 수치(수치 상한이면 null), `ruleVersion`을 내는 읽기 전용 규칙이다. `nextStageGoal`에는 사다리 번호가 없으므로 스테이지 30 제한은 판단하지 않는다. 사다리의 최고 스테이지와 도전 가능 여부는 `LadderCalculator.stepAt`이 판단한다. 004가 `StageRuleConfig`·`LadderCalculator`로 구현하고, 003 `LadderRecommender`가 이 구현을 받아 쓴다. 003은 수치를 복제하지 않고 테스트에서는 `FakeLadderRules`를 쓴다. 메서드 이름은 003 [android-interfaces](../../003-first-assessment/contracts/android-interfaces.md)의 표기를 따른다.

## 6. 재측정 예약 유지 판단(FR-033) — 003

```text
LadderReplacementRule.checkReservation(
    reservation: LadderReservation, effectiveAxis: Axis, effectiveGoal: Goal?, targetDistanceMeters: Meters?
): ReservationCheck   // Keep / Cancel(reason = AXIS_OR_GOAL_CHANGED)
```

FR-033 판단의 소유자는 004다. 적용할 축·목표 값이 추천 당시와 다르면 `Cancel`, 주간 빈도만 바뀌었으면 `Keep`이다. 004 `prepare`와 003이 같은 함수를 부른다. 예약 생성, "지금 스테이지 유지" 취소, 무효 측정·미선택 결과 무시는 003이 하고, 취소 뒤 재선택 안내 UI는 003 US3이 `TodayRunPlan.reselectionRequired`를 읽어 만든다.

## 7. 화면 slot — app 모듈

feature/stage는 다른 feature 모듈을 참조하지 않는다. app 모듈 `LearnRunNavHost`가 아래처럼 연결한다.

| 004 화면 | 받는 인자 | app 모듈이 넣는 것 |
| --- | --- | --- |
| `StageHomeScreen` | `lockedContent: @Composable () -> Unit`, `onStartRun: () -> Unit` | READY가 아닐 때 003 `StageLockedContent(onStart = { PreRunRoute.assessment(FIRST) 이동 })`, 출발은 005 `PreRunRoute.stage()` 이동 |
| `StageHomeScreen` 재선택 안내 | `reselectionContent: @Composable (() -> Unit)?` | `TodayRunPlan.reselectionRequired`이면 003 `ReselectionNotice` |
| `StageHomeScreen` 상단 보상 표시 | `topBarContent: @Composable (() -> Unit)?` | 012 `HomeEngagementBar`(누적 XP, "N주 연속", 012 FR-005·FR-011). null이면 그리지 않는다 |
| `StageHomeScreen` 하단 알림 카드 | `bottomCardContent: @Composable (() -> Unit)?` | 012 `WeeklyGoalCard`(이번 주 목표 달성 카드, 012 FR-025). 카드가 없을 때 012가 아무것도 그리지 않는다 |
| `RunSelectionPanel` | `plan: TodayRunPlan`, `selection: RunSelection`, `onSelectionChange`, `onReassess: () -> Unit` | 005 시작 화면의 선택 slot에 꽂고 최고 스테이지의 "실력 재기"는 003 `assessment/reassess`로 연결한다 |

## 8. 샘플 시나리오 (core/fixtures 추가)

001 `SampleRunGenerator`에 아래 시나리오를 추가한다. RunRecord를 재정의하지 않고 001 시나리오를 조합한다.

| 시나리오 | 검증 대상 |
| --- | --- |
| `STAGE_WEEK_3X_FRESH` | 주 3회·스테이지 5·완료 0 → 0/3, 유지/유지/도전 |
| `STAGE_SECOND_RUN_CHALLENGE_PASS` | 두 번째 도전 통과 → 스테이지 6, 세 번째 기본 도전은 스테이지 7 목표 |
| `STAGE_LOWER_SELECTION` | 현재 6, 스테이지 5 유지 완료 → 현재 6 유지, 기록은 스테이지 5 |
| `STAGE_RECORD_PENDING` | 기록 줄이기 도전 종료, report 없음 → 판정 중, 선택 허용 |
| `STAGE_LATE_OLD_LADDER_PASS` | 교체 뒤 이전 사다리 도전 통과 도착 → 새 사다리 변화 없음, promotionApplied=false |
| `STAGE_INTERVAL_SELECTED` | 주 3회 중 첫 기록 유지를 인터벌로 선택 → 완료 시 유지 1회 인정; 다른 러닝에 자동 배치 없음 |
| `STAGE_MAX_DURATION` | 120분 도달 → 도전 불가, 최고 스테이지 안내·실력 재기 진입 |
| `STAGE_MAX_LADDER` | 사다리의 30번째 스테이지 도달 → 도전 불가, 최고 스테이지 안내·실력 재기 진입 |
| `STAGE_GOAL_CHANGE_IMMEDIATE` | 시간 축 스테이지 6(최근 통과 22분·3.1km) → 거리 축 변경 → 다음 화면 조회·출발 준비에서 스테이지 7 3.1km |


