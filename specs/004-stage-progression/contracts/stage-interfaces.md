# 004 Android 계약 2.0.0

005·009·011·012·013과 003이 쓰는 004의 공개 계약이다. 표현 규칙(`Flow`, `suspend` + `DomainResult`, 오류 종류, Clock·IdGenerator 주입)은 [001 android-interfaces](../../001-foundation/contracts/android-interfaces.md)를 따른다. 타입 필드는 [data-model.md](../data-model.md)에 있다. 아래 signature는 port 계약이며 구현 코드가 아니다.

2.0.0(2026-11-06 스테이지 규칙 개편): 사다리는 spec의 여정이 됐다(코드 식별자 `StageLadder` 유지). 단계 번호는 여정마다 1부터이고, 재측정 교체 예약(RESERVED)과 그 유지 판단(`LadderReplacementRule.checkReservation`)은 없앴다. 새로 더한 것은 여정 계산(`JourneyRules`), 결과 수준 안내(`ResultLevelRule`), 여정 중간 재측정 수준(`ReassessmentLevelRule`), 다음 목표 정하기(`StartNextJourney`)다.

## 1. 001 port의 004 구현

| 001 port | 004 구현 내용 |
| --- | --- |
| `StageRuleEngine.prepare(state, reservations, clock): StartDecision` | 저장된 프로필·여정·근거 기록을 받는 확장 입력으로 축·고정값·최종 목표 변경을 계산한다(spec FR-042). 주 전환·주간 빈도와 기존 만기 예약도 평가한다. 순수 함수이며 기존 세 인자 호출은 호환용으로 유지한다. |
| `StageRuleEngine.applyJudgement(state, run): StageDecision` | research §4 규칙. 결과에 run 판정 영역·StageState 변경·guide 추가를 담는다. |
| `StageRuleEngine.createInitialLadder(reservation: LadderReservation, choice: LadderChoice, weeklyFrequency: Int, clock: Clock, journeyGoal: Goal? = null): InitialLadder` | 첫 측정 결과의 "시작" 확정용. `JourneyRules.firstJourney`로 만든 첫 여정(`journeyIndex = 1`, 1단계 목표·목표 페이스, 도전 목표), 001 `Journey`, `WeeklyPlanner`로 계산한 적용 주 첫 guide를 돌려준다. `choice`는 2.0.0부터 항상 기본값이며 다른 값은 `Validation`이다. `journeyGoal`은 30단계로 최종 목표에 못 닿을 때 003 측정 결과 화면에서 사용자가 고른 중간 목표다. 004가 `firstJourney`의 범위 안인지 다시 검사하고, 중간 목표가 필요한데 비었거나 범위 밖이거나 닿는 여정에 최종 목표와 다른 값이 오면 `Validation`이다. 이 인자는 001 port(`createInitialLadder`·`selectLadder`) 개정이 필요하다. 처음 달려요 측정의 `longestContinuous` 인자는 2026-11-09에 없앴다(§5). 순수 함수. 저장은 001 `StageRepository.selectLadder`가 하고 004는 `selectLadder`를 구현하지 않는다(§5). |
| `StageRepository.prepareStart(StartRequest): RunStartSnapshot` | 001 `StageRepositoryImpl`(`android/core/data/.../repository/`)에 004가 규칙 연결을 더한다. 한 Room 트랜잭션에서 현재 프로필·기존 만기 예약 평가 → 목표 변경 여정 생성(필요할 때) → `RunSelection` 재해석 → snapshot 반환. 측정 출발은 stage 값을 비운 snapshot을 돌려준다. 006 `RunSessionController.start`가 부른다. 005가 "워치만"으로 넘길 때 `mode = WATCH`로 직접 부르던 경로는 2026-11-16 워치만 폐기(S15P31E104-622)로 없다. |
| `StageRepository.finalizeJudgement(runId, result)` | `JudgementApplier`가 호출. 최신 Room 값으로 재계산해 저장하며, 반환형은 `DomainResult<Unit>`이다. 이미 최종 상태이거나 아직 확정할 수 없으면 저장 없이 성공할 수 있다. 실제 확정 여부는 저장된 `judgement.status`로 확인한다. |

`StartRequest`의 004 관련 필드: `selection: RunSelection?`(측정이면 null), `preparedPlanVersion: Long`(아래 `TodayRunPlan.version`). 나머지 필드는 005 `PreRunStartRequestFactory`([prerun-handoff.md](../../005-pre-run-checkin/contracts/prerun-handoff.md))가 006 `RunStartRequest`로 채운다.

출발 준비 결과의 목표는 `RunStartSnapshot.preparedGoalSnapshot: GoalSnapshot? = null`로 함께 전달한다. 화면을 연 뒤 스테이지가 바뀌어도 snapshot의 여정·스테이지·페이스와 실제 저장할 목표가 일치해야 한다. `RunRepository.start`는 이 값이 있으면 요청의 이전 `goalSnapshot`보다 우선하며, `RunRecord.goalSnapshot`으로 옮긴 뒤 snapshot에서는 비운다. 저장·동기화 DTO와 Room 스키마에는 필드를 추가하지 않는다. 워치 전달을 만드는 005도 준비 결과의 목표를 전달용 `goalSnapshot`에 반영한다. snapshot의 `journeyId`·`journeyKind`(001 1.6.0 RunStart)는 004가 채운다.

`StartRequest.selection` 기본값은 null이고 `preparedPlanVersion` 기본값은 0이다. 측정 외 출발에서 selection을 생략하면 요청 종류와 현재 스테이지로 해석한다. 버전 차이만으로 Current 선택을 거절하지 않고, 저장된 최신 여정에서 선택을 다시 검증한다.

(2026-11-16 폐기, S15P31E104-622: 워치만 러닝 방식을 없애 이 경로는 쓰지 않는다. 아래는 이전 설계다.) 워치만 경로: 005가 워치로 넘기기 직전 `prepareStart(mode = WATCH)`를 부른다. 휴대폰 run은 만들지 않지만 스테이지 러닝 출발과 같이 목표 변경 여정을 적용하고 새 여정 기준 snapshot을 돌려준다. 005는 이 snapshot의 스테이지·목표를 워치로 보내고(005 FR-016), 013은 그 값으로 시작 조건을 고정한다. 같은 draft로 다시 불러도 여정을 두 번 만들지 않는다.

`prepareStart` 오류:

| 오류 | 의미 | 호출 측 처리 |
| --- | --- | --- |
| `Validation(SELECTION_STALE)` | 화면을 연 뒤 승급·새 여정으로 고른 스테이지가 범위를 벗어났다 | 005가 최신 `TodayRunPlan`으로 다시 보여 주고 사용자가 다시 누른다 |
| `Validation(CHALLENGE_UNAVAILABLE)` | 여정 마지막 단계(다음 목표 대기)에서 도전을 골랐다 | 같은 처리 |
| `Validation(STAGE_NOT_READY)` | 스테이지 상태 없음(온보딩 전·첫 측정 전·첫 여정 미확정) | 005가 002·003으로 안내 |

선택 범위: `MAINTENANCE + Lower(n)`은 현재 여정 1단계 이상·현재 스테이지 미만에서 선택한 스테이지의 목표·페이스를 사용한다. 현재 스테이지 번호는 바꾸지 않는다. 범위를 벗어나거나 `Lower(current)`를 전달하면 `Validation(SELECTION_STALE)`을 반환하며, 현재 스테이지 선택은 `Current`로 전달한다. `CHALLENGE`는 낮은 스테이지 선택을 `Current`로 정규화하고 대상은 홈에서 고른 단계(없으면 바로 다음 단계)다.

### 주간 평가 입력과 저장 결과

주 전환과 새 여정 생성에는 저장된 입력이 필요하므로 `prepare(state, reservations, clock, weekly: WeeklyPreparationContext)` 오버로드를 제공한다. 기존 세 인자 호출도 유지한다. `WeeklyPreparationContext`에는 현재 프로필의 `weeklyFrequency`, 이번 주 `guide`, 마지막 평가 `cursor`와 선택적인 `transition: JourneyTransitionContext?`를 넘긴다. 이 입력에는 프로필·현재 여정·목표 변경 예약·근거 러닝·측정이 들어간다. `StageRuleCursor`는 `userId`, `lastEvaluatedAt`, `lastEvaluatedWeek`, `zoneId`를 가진 순수 값이다.

`StartDecision.weeklyGuide`·`cursor`·`newLadder`·`newJourney`·`effectiveProfile`은 저장할 변경분이며 변경이 없으면 null이다. `appliedGoalChanges`는 이번에 적용한 기존 만기 예약만 담는다. 저장소는 변경된 `stageState`·직전 `Journey` 종료·예약·교체 이력·outbox와 함께 한 트랜잭션에서 저장한다. `transitionFailure`(근거 부족 등)가 있으면 여정·설정·주간 변경을 저장하지 않는다.

같은 주에 이미 평가했어도 프로필 축·고정값·최종 목표는 다시 확인한다. 기존 guide의 빈도·배치·축·인정 기록은 유지하며, 입력이 같으면 여정·이력·outbox를 중복 생성하지 않는다. 새 주 guide는 적용된 프로필 빈도와 현재 여정 축으로 만든다. 조회와 출발은 공용 `StagePreparation`을 사용하고, 출발은 선택·snapshot 검증까지 성공해야 저장한다.

### 판정 입력과 저장 결과

판정 시에는 `applyJudgement(state, run, context: JudgementContext)` 오버로드를 사용한다. `JudgementContext`에는 저장된 현재 여정(`ladder`), 기록의 시작 당시 소속 주 안내(`guide`), 주입한 Clock의 판정 시각(`now`)을 전달한다. 기존 두 인자 호출은 호환용으로 남기며, 여정·주간 안내·판정 시각이 없는 상태에서 판정을 임의로 확정하지 않는다.

`finalizeJudgement`의 `Success(Unit)`은 호출이 오류 없이 끝났다는 뜻이며 최종 판정을 보장하지 않는다. 진행 중인 기록, report가 없는 도전, 규칙 엔진이 아직 `PENDING`으로 돌려준 기록은 그대로 둔다. 호출자는 반환값만 보고 화면·동기화 상태를 완료로 바꾸지 않고 저장된 판정을 관찰한다. 과거 소속 주의 안내가 없으면 현재 프로필 빈도로 대신 만들거나 완료 인정을 버리고 확정하지 않는다. 해당 안내가 복원된 뒤 다시 판정한다.

`StageDecision.weeklyGuide: WeeklyRunGuide? = null`은 인정된 runId를 추가한 주간 안내다. null이면 해당 안내를 쓰지 않는다. 빈도·기본 배치·기존 인정 기록을 유지하며, 과거 주 기록을 현재 주로 옮기지 않는다. 승급 목표와 페이스는 저장된 여정의 `LadderCalculator.stepAt` 결과를 사용한다.

`CompletionRule.isCompleted(start, tracking)`의 `start`는 기록의 불변 목표인 `GoalSnapshot`과 시작 당시 `journeyKind`다. `RunStartSnapshot`에는 기록 유지 목표 값이 없으므로 현재 프로필·현재 스테이지에서 목표를 다시 가져오지 않는다. `tracking.completed`가 있으면 그대로 사용하고, 없을 때만 축·여정 종류별 이전 기록 계산을 한다. 완료 근거가 없으면 판정을 `PENDING`으로 보존하며 완료 근거가 들어오면 다시 판정한다. 구간의 종료 시각·달성률·통과 여부로 완료를 추정하거나 004가 tracking 값을 다시 쓰지 않는다. `finalizeJudgement`는 저장할 판정·StageState·guide만 검증한다. 과거 tracking·report 전체를 현재 입력 규칙으로 다시 검증하지 않으며, 새 기록 입력의 전체 검증은 그대로 유지한다. 판정 outbox에도 judgement 영역만 담는다.

## 2. 오늘의 러닝 조회 — 005·012·013

```text
ObserveTodayRunPlan(): Flow<TodayRunPlan>
ResolveRunSelection(plan: TodayRunPlan, selection: RunSelection): DomainResult<ResolvedRunTarget>
```

위치: 005·013이 feature/stage에 의존하지 않도록 `ObserveTodayRunPlan`(Room 관찰)은 `android/core/data/.../stage/usecase/`, `ResolveRunSelection`(순수 함수)은 `android/core/domain/.../stage/usecase/`에 둔다. 004 화면 전용 `MarkLowerStageSuggested`와 `StartNextJourney`는 `feature/stage/usecase/`에 둔다.

`TodayRunPlan`

| 필드 | 타입 | 설명 |
| --- | --- | --- |
| version | Long | 상태가 바뀔 때마다 증가. `prepareStart`에서 비교용 |
| readiness | `NEEDS_ONBOARDING` / `NEEDS_FIRST_ASSESSMENT` / `NEEDS_LADDER_SELECTION` / `READY` | READY가 아니면 아래 stage 필드는 null. `NEEDS_LADDER_SELECTION`은 첫 여정 "시작" 미확정이다. 스테이지 화면 잠금(FR-004)과 005 FR-004 분기에 쓴다 |
| axis, currentStageNumber, ladderId | Axis?, Int?, Id? | 현재 상태 |
| journey | `JourneySummary`? | `{journeyId, journeyIndex, kind, fixedGoal, journeyGoal, intermediateGoal, stageCount}`. 여정 데이터로 유지한다. 홈 요약 카드의 여정 정보·여정 목표 줄과 전체 여정 지도의 여정 정보 부제에는 표시하지 않는다. `stageCount`에 따른 섬 수, 여정 종류별 목표 문구와 실제 목표값 표시는 유지한다(FR-004, 2026-11-10 변경) |
| weekStart, weeklyFrequency, completedRuns | LocalDate?, Int?, Int? | 완료 수/N. 005 "이번 주 몇 번째" = completedRuns + 1 |
| nextSlotIndex, defaultKind | Int?, RunSlotKind? | 다음 러닝과 기본 종류(FR-002). 다음 목표 대기 중 CHALLENGE 차례면 MAINTENANCE로 내리고 `challenge = AwaitingNextGoal`(FR-044) |
| defaultSelection | RunSelection? | 항상 `stage = Current`(FR-029) |
| maintenance | ResolvedRunTarget? | 현재 스테이지 기록 유지 목표와 페이스. READY일 때 채우며 화면 표시와 선택 해석에 사용한다 |
| selectableStages | IntRange? | `1..current`(FR-028) |
| lowerStageTargets | Map<Int, ResolvedRunTarget> | 같은 Room 조회에서 저장된 여정으로 계산한 낮은 스테이지별 기록 유지 목표·페이스. 현재 스테이지는 포함하지 않으며 1단계에서는 비어 있다. 선택 해석에 필요한 로컬 조회 값으로, 저장·동기화 DTO에는 넣지 않는다 |
| challenge | `Available(targetStage, goal, paceRange)` / `AwaitingNextGoal(longBreak: Boolean)` | 여정 마지막 단계를 깼으면 AwaitingNextGoal. 화면은 도전 자리에 "다음 목표 정하기"를 보여 주고, `longBreak`(마지막 러닝에서 14일 초과. 마지막 러닝은 완료한 기록 도전·기록 유지 러닝, 유효 측정·재측정 중 가장 늦게 끝난 것이고 중단한 러닝과 무효 측정은 뺀다)면 그 안에서 실력 측정을 먼저 안내한다(FR-019, FR-020, FR-039, FR-040) |
| judgementPendingRunIds | List<Id> | "판정 중"인 기록(research §4, 줄이기 도전만). 비어 있지 않아도 선택은 허용(FR-031) |
| lowerStageSuggestion | Boolean | FR-014 제안을 이번 주에 아직 안 보였음. 홈에서 실제로 보여 주면 `MarkLowerStageSuggested(plan)` 호출 |

2.0.0에서 지운 필드: `pendingReplacement`, `reselectionRequired`(재측정 교체 예약 폐지), `challenge.MaxStageReached`(→ `AwaitingNextGoal`).

`TodayRunPlanReader.observe(): Flow<TodayRunPlan>`은 feature 모듈이 읽는 core/domain port다. core/data의 `ObserveTodayRunPlan`이 이를 구현한다. feature 모듈은 core/data를 직접 참조하지 않는다.

조회는 먼저 현재 프로필과 여정을 맞춘 뒤(목표 변경이면 새 여정) 같은 트랜잭션에서 목표·낮은 스테이지 선택 범위를 계산한다.

`MarkLowerStageSuggested(plan: TodayRunPlan): DomainResult<Unit>`는 READY인 홈에서 안내를 실제로 표시한 뒤 호출한다. 계획 조회나 다른 화면 진입만으로 표시 이력을 남기지 않는다. 화면은 표시한 계획의 여정·현재 스테이지·주를 넘긴다.

저장은 core/domain의 `LowerStageSuggestionMarker.markShown(ladderId: Id, currentStageNumber: Int, weekStart: LocalDate): DomainResult<Unit>` port를 통해 core/data가 맡는다. 트랜잭션에서 현재 계정의 상태와 해당 주 안내를 다시 읽고, 전달한 식별자와 FR-014 제안 조건이 여전히 맞을 때 `lowerStageSuggestedAt`을 최초 한 번만 저장한다. 오래된 콜백·이미 표시한 안내·자격이 없어진 상태는 변경 없이 성공 처리한다. 인증·저장 오류는 기존 `DomainResult` 규칙을 따른다.

표시 이력은 로컬에 남아 재진입·앱 재시작 후 같은 주의 재노출을 막는다. 다음 주에는 새 주간 안내로 조건을 다시 판단한다. 서버 동기화는 Phase 9 T084에서 연결한다. 제안이나 표시 이력 저장은 현재 스테이지와 사용자의 러닝 선택을 바꾸지 않는다.

`TodayRunPlan`은 화면 상태용 값이며 `RunSelection`을 저장하지 않는다. 선택 유지(005의 30분 draft)는 005가 맡는다.

선택 규칙: 기록 유지는 현재 또는 낮은 스테이지를 고른다. 기록 도전은 홈에서 고른 N+M 대상을 넘겨받는다. `prepareStart`는 새 여정 적용 뒤 명시적인 `RunSelection`을 현재 여정으로 다시 검증한다. 013 watch는 넘겨받은 `ResolvedRunTarget`이 없거나 날짜가 다르면 `ResolveRunSelection`을 쓰지 않고 "현재 스테이지 기록 유지"만 허용한다(013 FR-036).

### 다음 목표 정하기 — 004 화면

```text
PreviewNextJourney(input: NextGoalInput): DomainResult<JourneyPreview>
StartNextJourney(preview: JourneyPreview): DomainResult<Unit>
```

`NextGoalInput`은 `{axis, fixedGoal, finalTarget?, measurementId?}`이고 기본값은 지금 고정값·최종 목표다(버티기 여정을 끝냈으면 프로필 고정값의 늘리기·줄이기). `JourneyPreview`는 종류·1단계·여정 목표·단계 수와 30단계로 못 닿을 때의 중간 목표 후보(`intermediateOptions`, 기본 선택 = 가장 큰 값)를 담는다. `StartNextJourney`는 "시작"을 누른 트랜잭션에서 001 `Journey` 종료·생성, `StageLadder`, StageState, 교체 이력(reason NEXT_JOURNEY), 프로필 변경(값을 바꿨을 때)을 함께 저장한다. 다음 목표 대기가 아니면 `Validation(NOT_AWAITING_NEXT_GOAL)`이다(FR-039).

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
| `nextDefaultKind(today)` | 다음 러닝 기본 종류 `RunKindOfDay` = MAINTENANCE / CHALLENGE(`WeeklyPlanner`, FR-002). 스테이지나 해당 주 guide가 없으면 null. 다음 목표 대기 중 기본 도전 러닝이 돌아오면 기록 유지를 반환한다(FR-044). 012 알림 문구용 |
| `observeWeeklyGuide(week)` | 주 안의 아무 날짜를 받아 그 주 guide를 낸다(`observe(weekStart)`와 같은 값). 011 이번 주 N/M용. guide 없는 주는 null |

011·012는 이 값을 다시 세지 않는다. 인터페이스는 `core/domain/stage/`, 구현은 `core/data/stage/`에 둔다.

## 3. 판정 결과 읽기 — 009·011·012

004는 001 RunRecord의 judgement 영역에 쓰고, 다른 spec은 Room의 run을 관찰한다. 별도 콜백은 없다.

| 소비자 | 읽는 값 | 의미 |
| --- | --- | --- |
| 009 결과 화면 | `judgementStatus = PENDING` && 줄이기(REDUCE) 도전 && 종료 | "판정 중" 표시(009 FR-036). 늘리기 도전에는 없다 |
| 009 report 확정 | `ResultLevelRule.evaluate(ladder, state, run): ResultLevelGuide` | 결과 수준 안내(spec FR-038). 009가 report 확정 마지막 단계에서 004 판정·승급이 반영된 뒤의 `state`로 호출하고 결과(`levelGuidance`·`levelBasis`)를 009 report에 저장한다. `CAN_CLEAR_HIGHER`·`TRY_AGAIN`이면 009의 다음 러닝 도전 추천 대신 문구를 보여 주고, `NONE`이면 기존 추천을 보여 준다. 009의 체감 강도·피로 억제에 걸리면 보여 주지 않는다 |
| 012 XP | 001 계약 1.1.0 `Tracking.completed`와 kind, `promotionApplied` | 완료 XP는 완료 여부로(인정·승급 반영과 별개, 새 여정 뒤 늦게 온 이전 여정 기록 포함, FR-016), 통과 보너스는 승급 반영된 통과만 |
| 011 기록 상세 | `journeyId`, `selectedStageNumber`, `challengeStageNumber`, `judgementStatus` | 여정 번호·스테이지·판정 표시 |

009는 `report`(늘리기의 고정 시간 안 거리 포함, spec FR-037)를 쓰고, 판정·승급은 004 `JudgementApplier`가 report를 관찰해 처리한다. 009가 부르는 004 함수는 `ResultLevelRule.evaluate` 하나이며, 이 함수는 `core/domain/stage/`의 순수 함수라 상태를 바꾸지 않는다. 수준 계산은 004가 하고 009는 체감 강도·피로 억제 조건으로 보여 줄지만 정한다. 004는 `report.passed`를 다시 계산하지 않는다(FR-011). 늘리기 유지·도전 모두 고정 시간 안 실제 거리 ≥ 그 러닝 목표 거리 조건을 쓰며 세부 판정은 009 FR-043을 따른다. 거리는 `Report.fixedTimeDistanceMeasurement.distanceMeters`다(2026-11-16 변경, 경사 보정 거리·0.99 여유 폐기). `ResultLevelRule`의 늘리기 수준 값도 이 실제 거리를 쓴다. 단계 목표 거리(사다리)는 깎지 않고 화면과 판정에서 같은 목표 거리를 쓴다.

## 4. 주간 러닝 안내 — 011·012

```text
WeeklyRunGuideRepository.observe(weekStart: LocalDate): Flow<WeeklyRunGuide?>
WeeklyRunGuideRepository.observeRange(from: LocalDate, to: LocalDate): Flow<List<WeeklyRunGuide>>
```

- 012 연속 기록은 `completedRuns ≥ weeklyFrequency`로 그 주 성공을 판정한다(012 FR-006). 늦게 온 기록은 같은 guide에 runId가 추가되며 Flow로 다시 방출된다(012 FR-024).
- 011 이번 주 진행은 `observeWeeklyGuide(오늘)`(§2)의 `completedRuns / weeklyFrequency`를 쓴다. 012는 §2의 `WeeklyProgressReader`로 같은 guide 값을 읽는다.
- guide가 없는 주(첫 여정 적용 전, 앱을 쓰지 않은 주)는 null이다. 012는 null 주를 "기준 없음"으로 처리한다.

## 5. 여정 생성 — 003

```text
LadderCalculator.create(
    source: LadderSource, axis: Axis, kind: JourneyKind, fixedGoal: Goal, finalTarget: Goal?,
    firstGoal: Goal, firstPace: PaceRange, intermediateGoal: Goal?, journeyIndex: Int,
    previous: StageLadder?, basis: LadderBasis, clock: Clock
): StageLadder
LadderCalculator.stepAt(ladder: StageLadder, n: Int): LadderStep?
```

003은 측정 결과 화면의 "시작" 확정 때 001 `StageRepository.selectLadder`를 호출한다. 001 `selectLadder`가 004 `createInitialLadder`(여정·도전 목표·첫 주 guide)를 불러 저장한다. `createInitialLadder`는 안에서 `JourneyRules.firstJourney`와 `create(FIRST_ASSESSMENT, …, journeyIndex = 1)`, `WeeklyPlanner`를 쓴다. 중간 목표를 골랐으면 그 값을 `journeyGoal`로 넘긴다. 003은 1단계 목표·여정 종류·단계 수·중간 목표 후보를 계산하지 않고 `firstJourney` 결과를 보여 주기만 한다(FR-008, FR-010).

### JourneyRules — 004가 계산하고 003은 보여 준다

이전 `LadderRules`를 대신한다. 인터페이스와 구현은 `core/domain/stage/`에 두고 `StageRuleConfig`(ruleVersion `stage-2.0.0`)로 계산한다. 계산은 모두 004 몫이다. 003은 측정 결과 화면에서 `firstJourney`를 불러 결과를 그대로 보여 주고, 수치나 계산을 복제하지 않는다. 003 테스트에서는 `FakeJourneyRules`를 쓴다.

```text
JourneyRules.vdot(distanceMeters: Double, durationMs: Long): Double
JourneyRules.firstJourney(measurement: MeasurementResult, target: ProfileStageTarget): JourneyPreview   // FR-008, FR-036
JourneyRules.nextJourney(previous: StageLadder, clearedRun: RunRecord, target: ProfileStageTarget): JourneyPreview   // FR-039
JourneyRules.goalChangeJourney(basis: RunRecord or MeasurementResult, hasDoneFixedValue: Boolean, target: ProfileStageTarget): JourneyPreview   // FR-042
JourneyRules.recommendedFinalTarget(vdot: Double, target: ProfileStageTarget): Goal   // 최종 목표를 비웠을 때의 추천값
JourneyRules.clampToLimits(goal: Goal): Goal?   // FR-010. 범위를 벗어나 더 어려운 값이 없으면 null
```

(2026-11-09 변경) `longestContinuous: ContinuousSegment?` 인자는 없앤다. 처음 달려요 측정(003 FR-001)도 쉬지 않고 달리므로 버티기 1단계는 모든 측정에서 `measurement`의 쉬지 않고 달린 시간·거리(`sustainedMs`·`distanceMeters`) × 0.9이고, 이전 `WALK_RUN` 측정도 같다(spec FR-036). 004는 run 구간을 읽지 않는다. 재측정 경로(`ReassessmentLevelRule`, 긴 휴식 뒤 `PreviewNextJourney(measurementId)`), 기존 계정 처리(FR-043)와 `createInitialLadder`·`acceptReassessmentJourney`도 이 값을 받지 않는다. 이전에는 처음 달려요(`WALK_RUN`) 측정에서 003이 다시 구한 가장 긴 달리기 구간을 이 인자로 받았다.

`JourneyRules.nextJourney`는 직전 여정 마지막 단계를 깬 run을 근거로 삼는다. 늘리기는 위 실제 거리(`distanceMeters`)를 같은 고정값의 1단계에 그대로 쓰고, 고정값이 다르면 이 거리와 고정 시간의 VDOT로 환산한다. 0.9는 적용하지 않는다.

`JourneyPreview`는 측정 결과 화면(003)과 다음 목표 정하기(004)가 함께 쓰는 미리보기 값이다. `kind`, 1단계 목표·페이스 범위, 여정 목표, 단계 수, 걷기 기준으로 버티기가 됐는지와 중간 목표 값을 담는다. 중간 목표 값은 30단계로 닿을 수 있는 최대값 `reachableGoal`, 후보 `intermediateOptions`(spec FR-010), 기본 선택 `defaultIntermediate`(후보 중 가장 큰 값)이고, 30단계로 닿으면 후보가 비어 있어 화면이 선택 UI를 보여 주지 않는다. 003 측정 결과 화면과 004 다음 목표 정하기는 같은 선택 UI(`core/designsystem` 공용 컴포넌트)를 쓴다.

`clampToLimits`와 단계 끝내기의 세계 기록 기준은 `WorldRecordLimit`(research §17)이 계산한다. 남자 세계 기록 6종목 표와 log(거리) 보간을 쓰며, 002 목표 입력 검사도 같은 구현을 읽는다.

```text
WorldRecordLimit.minRecordMs(distanceMeters: Double): Long        // 이 기록과 같거나 빠르면 범위 밖
WorldRecordLimit.maxDistanceMeters(durationMs: Long): Double      // 이 거리와 같거나 길면 범위 밖
```

## 6. 여정 중간 재측정 수준(FR-041) — 003·011

```text
ReassessmentLevelRule.evaluate(ladder: StageLadder, state: StageState, measurement: MeasurementResult): ReassessmentLevel
// AtStage(n) / BelowFirstStage(proposal: JourneyPreview)
```

스테이지 탭 달리기 선택 패널·설정 > 운동 목표의 "실력 측정" 결과에서 003이 부른다(2026-11-16 변경, 003 FR-018·FR-025). 수준과 새 여정 제안은 004가 계산하고 003·011은 결과를 그대로 보여 준다. `AtStage(n)`이면 "지금은 n단계 수준이에요"만 보여 주고 현재 스테이지는 바꾸지 않는다. `BelowFirstStage`이면 새 여정을 제안하고, 사용자가 받아들이면 003이 001 `LadderReservation`을 `APPLIED`로 바꾸며 004가 `source = REASSESSMENT` 여정을 같은 트랜잭션에서 만든다. 받아들이지 않으면 아무것도 저장하지 않는다. 다음 목표 대기 중의 재측정은 이 함수가 아니라 `PreviewNextJourney(measurementId = …)`로 처리한다(FR-040).

2.0.0에서 지운 계약: `LadderReplacementRule.checkReservation`(FR-033 삭제).

## 7. 화면 slot — app 모듈

feature/stage는 다른 feature 모듈을 참조하지 않는다. app 모듈 `LearnRunNavHost`가 아래처럼 연결한다.

| 004 화면 | 받는 인자 | app 모듈이 넣는 것 |
| --- | --- | --- |
| `StageHomeScreen` | `lockedContent: @Composable () -> Unit`, `onStartRun: () -> Unit` | READY가 아닐 때 003 `StageLockedContent(onStart = { PreRunRoute.assessment(FIRST) 이동 })`, 출발은 005 `PreRunRoute.stage()` 이동 |
| `StageHomeScreen` 다음 목표 정하기 | `onSetNextGoal: () -> Unit`, `onReassess: () -> Unit` | `challenge = AwaitingNextGoal`이면 004 `NextGoalScreen`으로 이동. `longBreak`면 그 화면에서 003 `assessment/reassess`로 연결 |
| `StageHomeScreen` 상단 보상 표시 | `topBarContent: @Composable (() -> Unit)?` | 012 `HomeEngagementBar`(누적 XP, "N주 연속", 012 FR-005·FR-011). null이면 그리지 않는다 |
| `StageHomeScreen` 단계 시트 추가 내용 | `stageSheetContent: @Composable ((stage: Int) -> Unit)?` | 연 단계 번호를 받아 시트 설명 아래·출발 버튼 위에 그린다. 018은 1단계에 `PlacementSummaryCard`(첫 측정 배치 요약, 018 FR-047)를 넣는다. 그릴 것이 없으면 아무것도 그리지 않는다. 시트 높이 기준에는 넣지 않고 길면 시트 본문 안에서 스크롤한다 |
| `StageHomeScreen` 하단 알림 카드 | `bottomCardContent: @Composable (() -> Unit)?` | 012 `WeeklyGoalCard`(이번 주 목표 달성 카드, 012 FR-025). 카드가 없을 때 012가 아무것도 그리지 않는다 |
| `RunSelectionPanel` | `plan: TodayRunPlan`, `selection: RunSelection`, `onSelectionChange` | 005 시작 화면의 선택 slot에 꽂는다 |

## 8. 샘플 시나리오 (core/fixtures 추가)

001 `SampleRunGenerator`에 아래 시나리오를 추가한다. RunRecord를 재정의하지 않고 001 시나리오를 조합한다.

| 시나리오 | 검증 대상 |
| --- | --- |
| `STAGE_WEEK_3X_FRESH` | 주 3회·스테이지 5·완료 0 → 0/3, 유지/유지/도전 |
| `STAGE_SECOND_RUN_CHALLENGE_PASS` | 두 번째 도전 통과 → 스테이지 6, 세 번째 기본 도전은 스테이지 7 목표 |
| `STAGE_LOWER_SELECTION` | 현재 6, 스테이지 5 유지 완료 → 현재 6 유지, 기록은 스테이지 5 |
| `STAGE_FIRST_JOURNEY_EXTEND` | 3km/20분 측정, 30분 고정, 최종 목표 5km → 1단계 3.97km, 19단계 |
| `STAGE_FIRST_JOURNEY_REDUCE` | 4km/26분 측정, 10km 고정 → 1단계 75:59, 2단계 73:31 |
| `STAGE_FIRST_JOURNEY_HOLD` | 1.1km/10분 측정, 30분 고정 → 버티기 9분 → 30분, 2단계 9분 37초 |
| `STAGE_REDUCE_PENDING` | 줄이기 도전 종료, report 없음 → 판정 중, 선택 허용 |
| `STAGE_EXTEND_COMPLETE_NOT_PASSED` | 늘리기 30분 채움, 실제 거리 < 목표 거리 → 완료·실패, 판정 중 없음. 목표 4.10km·실제 4.05km면 실패(2026-11-16 변경) |
| `STAGE_RESULT_LEVEL_HIGHER` | 2단계 도전 통과, 고정 시간 안 실제 거리 4.25km → 현재 2, "3단계도 깰 수 있어요" |
| `STAGE_LATE_OLD_JOURNEY_PASS` | 새 여정 뒤 이전 여정 도전 통과 도착 → 새 여정 변화 없음, promotionApplied=false |
| `STAGE_JOURNEY_COMPLETE` | 여정 마지막 단계 통과 → 도전 불가, 다음 목표 정하기, 도전 차례는 기록 유지 |
| `STAGE_NEXT_JOURNEY` | 30분 여정 마지막 단계 5.08km로 통과 → 다음 목표 6km → 2번째 여정 1단계 5.08km |
| `STAGE_NEXT_GOAL_LONG_BREAK` | 다음 목표 대기, 마지막 완료 러닝이 20일 전(그 뒤 중단한 러닝 하나는 기준에서 뺌) → `longBreak = true`, 실력 측정 안내 |
| `STAGE_FIRST_JOURNEY_INTERMEDIATE` | 쉬지 않고 달린 시간 3분(걷기 기준보다 느린 측정), 30분 고정 → 버티기 1단계 2분 42초, 중간 목표 후보와 기본 선택(가장 큰 값) |
| `STAGE_GOAL_CHANGE_IMMEDIATE` | 시간 고정 30분 스테이지 6(최근 통과 4.35km) → 거리 고정 5km → 새 줄이기 여정 1단계 38:35 |
