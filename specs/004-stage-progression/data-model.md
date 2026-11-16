# 004 데이터 모델

공통 타입(`Id`, `Instant`, `LocalDate`, `ZoneId`, `Goal`, `PaceRange`, `Axis`, `StageAxis`)과 서버 메타데이터(`revision`, `updatedAt`, `changeSeq`)는 [001 data-model](../001-foundation/data-model.md)을 따른다. 아래 001 엔티티는 재정의하지 않고 004가 쓰는 규칙만 적는다.

2026-11-06 스테이지 규칙 개편(`ruleVersion = "stage-2.0.0"`)으로 사다리는 spec의 **여정**이 됐다. 코드 식별자는 `StageLadder`를 그대로 쓴다. `stage-1.x` 사다리는 이전 기록 표시용으로만 남고 새로 만들지 않는다.

| 001 엔티티 | 004의 역할 |
| --- | --- |
| §4 StageState | 유일한 작성자. 필드 의미는 아래 "StageState 갱신 규칙" |
| §6 RunStartSnapshot / Judgement | 시작 조건은 `prepareStart`에서 만들고(006·013이 저장), 판정 영역(`judgementStatus`, `finalizedAt`, `promotionApplied`, `stageRunRecognized`)을 채운다 |
| §3 GoalChangeReservation | 주간 빈도와 기존 AXIS·GOAL 예약의 effectiveOn 평가(PENDING → APPLIED) |
| §10 LadderReservation | 첫 측정의 첫 여정 확정(AWAITING_SELECTION → APPLIED)과 여정 중간 재측정의 새 여정 수락에만 쓴다. RESERVED(다음 출발 때 적용) 상태는 새로 만들지 않는다(spec FR-032·FR-033 삭제) |
| §11 LadderReplacementHistory | 첫 여정 뒤 새 여정을 만들 때마다 한 행 추가(append-only). reason은 REASSESSMENT·GOAL_CHANGE·NEXT_JOURNEY |
| §4-1 Journey (1.6.0) | 유일한 작성자. 여정 머리(종류·축·고정값·여정 목표·단계 수·시작 근거·끝난 시각과 사유)를 만들고 끝낸다. 단계 계산 값은 아래 StageLadder에 두고 `Journey.ladderId`가 가리킨다 |

## 1. StageLadder = 여정 (004 신규)

여정 단계를 계산하는 값. 여정의 생애(진행 중·끝남, 끝난 사유)는 001 §4-1 `Journey`가 갖고, 여기에는 단계 계산에 필요한 값을 둔다. `Journey`와 1:1이며 `Journey.kind·axis·fixedGoal·finalGoal·stageCount`는 아래 `kind`·`axis`·고정값·`journeyGoal`·`maxStageNumber`와 같아야 한다. 단계 목표는 저장하지 않고 `LadderCalculator`로 계산한다.

저장: Room `stage_ladders`, PostgreSQL `stage_ladders`. User 1:N. 생성 후 불변(단계 수 포함). 사용자당 진행 중인 여정은 가장 늦게 적용된 하나다.

| 필드 | 타입 | 규칙 |
| --- | --- | --- |
| id | Id | UUIDv5(userId + 근거 id). research §2 |
| userId | Id | 소유자 |
| journeyId | Id? | 001 `Journey.id`. `stage-1.x` 사다리는 null |
| journeyIndex | Int? | ≥1. 사용자별 1부터 1씩 증가. 홈 요약 카드와 전체 여정 지도 부제에는 표시하지 않는다(2026-11-10 변경). `stage-1.x` 사다리는 null. 001 `Journey`에 같은 필드를 두는 것은 001 개정 후보 |
| axis | StageAxis | DURATION(시간 고정)·DISTANCE(거리 고정)만 허용. RECORD는 `stage-1.x` 사다리 읽기 전용 |
| kind | `EXTEND` / `REDUCE` / `HOLD` | 늘리기(DURATION 기본) / 줄이기(DISTANCE 기본) / 버티기(spec FR-036) |
| fixedDurationMs | Long? | DURATION이면 필수, 1분~240분(2026-11-16 120분에서 올림, 서버 V57이 CHECK 제약을 넓힘). DISTANCE면 null |
| targetDistanceMeters | Meters? | DISTANCE의 고정 거리. 필수, 100m~42,195m. DURATION이면 null. `stage-1.x` RECORD 사다리의 목표 거리와 같은 자리다 |
| finalTargetDistanceMeters | Meters? | DURATION 최종 목표 거리. 비울 수 있다 |
| finalTargetRecordMs | Long? | DISTANCE 최종 목표 기록. 비울 수 있다 |
| journeyGoal | Goal | 마지막 단계 목표. HOLD = 고정값, EXTEND·REDUCE = 최종 목표 또는 중간 목표. 최종 목표가 비었으면 칸 규칙으로 만든 마지막 단계 값 |
| intermediateGoal | Boolean | journeyGoal이 사용자가 고른 중간 목표면 true(spec FR-010) |
| source | `FIRST_ASSESSMENT` / `NEXT_JOURNEY` / `GOAL_CHANGE` / `REASSESSMENT` / `LEGACY_RESET` | 생성 근거(spec FR-035). 001 `Journey.startBasis` 대응: FIRST_ASSESSMENT·REASSESSMENT·LEGACY_RESET = MEASUREMENT, NEXT_JOURNEY = PREVIOUS_JOURNEY(긴 휴식 뒤 다시 쟀으면 MEASUREMENT), GOAL_CHANGE = GOAL_CHANGE |
| previousLadderId | Id? | 직전 여정. FIRST_ASSESSMENT·LEGACY_RESET의 첫 여정은 null |
| ladderReservationId | Id? | FIRST_ASSESSMENT·REASSESSMENT면 필수 |
| goalChangeReservationId | Id? | 기존 예약으로 만든 GOAL_CHANGE의 실제 예약 id. profileChangeId와 둘 중 하나만 사용 |
| profileChangeId | Id? | 즉시 프로필 변경으로 만든 GOAL_CHANGE·NEXT_JOURNEY의 근거 id. 이전 여정 id와 새 프로필 목표로 결정적으로 생성 |
| appliedProfileGoal | AppliedProfileGoal? | 적용한 프로필의 axis·goal(없을 수 있음)·targetDistanceMeters. 여정 단계 목표와 구분한다 |
| basisRunId | Id? | 1단계 계산에 쓴 기록(마지막으로 깬 도전 또는 측정 run). 측정 근거면 measurementId도 함께 |
| basisMeasurementId | Id? | 근거가 측정이면 필수 |
| firstStageNumber | Int | `stage-2.0.0`부터 항상 1(spec FR-034) |
| firstStageGoal | Goal | FR-010 범위 안. DURATION: durationMs(+ EXTEND면 distanceMeters), DISTANCE: distanceMeters(+ REDUCE면 targetTimeMs). HOLD는 고정 축 값(쉬지 않고 채울 시간 또는 거리)만 |
| startVdot | Double? | 1단계 목표(반올림 뒤)의 VDOT. EXTEND·REDUCE 필수, HOLD는 null |
| firstGap | Double | 첫 칸 크기. HOLD = 비율(0 < r ≤ 0.10), EXTEND·REDUCE = VDOT 점수(0 < Δ ≤ 1.0). 단계가 하나면 0 |
| firstPaceRange | PaceRange | 0 < fast ≤ slow. 1단계 범위(spec FR-007) |
| maxStageNumber | Int | 1~30. 여정의 단계 수(firstStageNumber가 1이므로 마지막 단계 번호와 같다) |
| ruleVersion | String | 생성 당시 `StageRuleConfig.ruleVersion`. 새 여정은 `stage-2.0.0` 이상 |
| createdAt, appliedAt | Instant, Instant | 생성 시각, 실제 적용 시각(첫 측정·다음 목표는 "시작" 확정, 목표 변경은 다음 조회·출발 준비, 재측정은 수락, 기존 계정은 처리 시각) |
| revision, updatedAt | Long, Instant | 서버 발급 |

검증:
- `stage-2.0.0` 이상이면 `axis ∈ {DURATION, DISTANCE}`, `firstStageNumber == 1`, `journeyIndex`가 있고 `previousLadderId`의 journeyIndex + 1이다.
- `kind`: EXTEND는 DURATION, REDUCE는 DISTANCE에서만. HOLD는 두 축 모두.
- `firstStageGoal.axis == axis`. DISTANCE면 `firstStageGoal.distanceMeters == targetDistanceMeters`.
- GOAL_CHANGE는 실제 `goalChangeReservationId` 또는 `profileChangeId` 중 하나와 근거 run을 가진다. NEXT_JOURNEY는 profileChangeId와 직전 여정의 마지막 단계를 깬 run(긴 휴식 뒤 재측정이면 측정)을 가진다.
- `appliedProfileGoal`이 있으면 axis가 여정과 같아야 한다.
- `intermediateGoal = true`면 `journeyGoal`이 같은 1단계에서 30단계 안에 닿는 범위 안이어야 하고(첫 여정은 003 측정 결과 화면, 다음 여정은 다음 목표 정하기에서 사용자가 고른 값), 첫 칸·단계 수는 그 값으로 다시 푼 결과와 같아야 한다(spec FR-010).
- 목표 기록·목표 거리는 세계 기록 기준(research §17, 남자 세계 기록 6종목과 log(거리) 보간) 안이어야 한다.
- source와 근거 id 조합이 맞지 않으면 422.
- 같은 id로 다른 내용을 보내면 409(내용 비교는 id·ruleVersion 제외 전 필드).

### LadderStep (값 타입, 저장 안 함)

`LadderCalculator.stepAt(ladder, n)`의 결과. `n ∈ [1, maxStageNumber]`이며 범위 밖 조회는 단계가 없다. 칸 k(k단계 → k+1단계) 크기는 `firstGap × q^(k−1)`, `q = (1/3)^(1/29)`(research §13).

| 필드 | 타입 | 계산 |
| --- | --- | --- |
| stageNumber | Int | n |
| maintenanceGoal | Goal | n = 1이면 firstStageGoal, n = maxStageNumber면 journeyGoal. 그 사이는 구간 규칙으로 계산: HOLD = 이전 값 × (1 + 칸 비율), 칸은 15초·30m 이상, 시간 1초·거리 10m 단위 내림. EXTEND = `startVdot + Σ칸`의 고정 시간 안 거리(10m 내림). REDUCE = `startVdot + Σ칸`의 고정 거리 기록(1초 올림). FR-010 범위로 자름 |
| challengeGoal | Goal? | `stepAt(n+1).maintenanceGoal`. n = maxStageNumber면 null |
| paceRange | PaceRange | HOLD: firstPaceRange. EXTEND: 중심 = 고정 시간 ÷ 목표 거리. REDUCE: 중심 = 목표 기록 ÷ 고정 거리. 폭은 firstPaceRange와 같다 |
| isMaxStage | Boolean | n == maxStageNumber(여정 마지막 단계) |

같은 여정 안에서 `stepAt(n).challengeGoal == stepAt(n+1).maintenanceGoal`(FR-006). `stage-1.x` 사다리는 그 버전의 규칙으로 계산하며 새 규칙으로 다시 계산하지 않는다.

## 2. WeeklyRunGuide (004 신규, spec "주간 러닝 안내")

저장: Room `weekly_run_guides` + `weekly_run_guide_runs`, PostgreSQL `weekly_run_guides`(run 목록은 uuid[] 열). PK `(userId, weekStart)`.

| 필드 | 타입 | 규칙 |
| --- | --- | --- |
| userId | Id | 소유자 |
| weekStart | LocalDate | 월요일. 첫 여정 적용 주보다 이를 수 없다 |
| zoneId | ZoneId | guide를 처음 만들 때의 사용자 시간대(표시용, 경계 계산은 run의 belongingWeek로 함) |
| weeklyFrequency | Int | 1~7(2026-11-03, 002 FR-014 변경). 그 주 첫 평가 때 profile 값(목표 변경 예약 적용 후)을 고정. 이후 변경 금지 |
| axis | StageAxis | 그 주 첫 평가 때의 스테이지 축 |
| slotKinds | List<`MAINTENANCE`/`CHALLENGE`> | 길이 = weeklyFrequency. FR-002로 계산해 고정 |
| recognizedRunIds | Set<Id> | stageRunRecognized = true이고 belongingWeek = weekStart인 run. 추가만 가능 |
| completedRuns | Int | `recognizedRunIds.size`. 저장값은 캐시이며 서버가 다시 센다. N을 넘을 수 있다(FR-016) |
| lowerStageSuggestedAt | Instant? | FR-014 제안을 보여 준 시각. 주당 최대 한 번 |
| createdAt, revision, updatedAt | Instant, Long, Instant | 서버 발급 메타데이터 |

상태 전이: 행 생성(그 주 첫 평가) → `recognizedRunIds`에 runId 추가(판정 반영 때, 늦게 온 기록 포함) → 끝. 행 삭제·runId 제거는 없다. 서버 병합은 runId 합집합, `weeklyFrequency`·`slotKinds`·`axis`는 먼저 저장된 값을 유지한다.

다음 러닝의 기본 종류: `slotIndex = completedRuns + 1`. `slotIndex ≤ N`이면 `slotKinds[slotIndex−1]`, 넘으면 MAINTENANCE(research §10). CHALLENGE 차례인데 도전 대상이 없으면(다음 목표 대기) 화면은 다음 목표 정하기를 안내하고 기록 유지로 시작한다(FR-044). slotKinds 저장값은 바꾸지 않는다.

## 3. StageState 갱신 규칙 (001 §4)

| 이벤트 | 갱신 |
| --- | --- |
| 첫 여정 적용(측정 결과 "시작" 확정) | 행 생성. 001 `Journey`도 만든다. current = 1, reachedAt = appliedAt, journeyId, journeyKind, ladderId, firstStageNumber = 1, firstStageGoal, assessmentId, goals·targetPace = `stepAt(1)`, weeklyCompletedRuns = 0, belongingWeek = 적용 주 |
| 주 전환(월요일 평가) | weeklyCompletedRuns = 이번 주 guide의 completedRuns(보통 0), belongingWeek = 이번 주. current는 그대로(FR-005) |
| 판정 반영: 인정 | run의 belongingWeek가 이번 주면 weeklyCompletedRuns 갱신 |
| 판정 반영: 승급 | 조건(같은 ladderId, PASSED, challengeStageNumber > current)이면 current = challengeStageNumber, reachedAt = finalizedAt, goals·targetPace = `stepAt(current)`. current가 maxStageNumber가 되면 challengeGoal = null(다음 목표 대기). 조건이 안 맞으면 변경 없음(FR-031) |
| 새 여정 적용 | 직전 001 `Journey`의 endedAt·endReason을 채우고 새 `Journey`를 만든다. journeyId·journeyKind·ladderId·firstStageGoal = 새 여정, firstStageNumber = 1, current = 1, reachedAt = appliedAt, goals = `stepAt(1)`. 측정 근거(REASSESSMENT, 긴 휴식 뒤 NEXT_JOURNEY)면 assessmentId 갱신. 적용 시점은 spec FR-035 경우별 |

다음 목표 대기는 저장 필드를 따로 두지 않고 `current == ladder.maxStageNumber`이고 더 늦게 적용된 여정이 없음으로 판단한다. 같은 여정 안에서 current는 어떤 이벤트에서도 줄지 않는다. 새 여정의 current = 1은 하락이 아니다(spec FR-034).

## 4. 러닝별 선택 (값 타입, 저장 안 함)

### RunSelection

| 필드 | 타입 | 규칙 |
| --- | --- | --- |
| kind | `MAINTENANCE` / `CHALLENGE` | CHALLENGE는 여정 마지막 단계면 선택 불가(FR-010) |
| stage | `Current` / `Lower(n)` | CHALLENGE는 항상 Current로 정규화. Lower(n)은 `1 ≤ n < current`(FR-028) |

기본 선택은 매번 `stage = Current`이며 낮은 스테이지를 이어 쓰지 않는다(FR-029).

### ResolvedRunTarget

`SelectionPolicy.resolve(state, ladder, selection, profile)` 결과. 005가 표시하고 006·013이 001 시작 조건으로 복사한다.

| 필드 | 타입 | 001 RunStart 대응 |
| --- | --- | --- |
| kind | `MAINTENANCE`/`CHALLENGE` | kind |
| axis, targetDistanceMeters | Axis, Meters? | axis, targetDistanceMeters(DISTANCE의 고정 거리) |
| journeyId, journeyKind | Id, JourneyKind | journeyId, journeyKind(001 1.6.0 RunStart). 완료·통과 기준과 목표 문구를 정한다 |
| ladderId | Id | ladderId, goalSnapshot.ladderId |
| currentStageNumber | Int | currentStageNumber |
| selectedStageNumber | Int | selectedStageNumber(CHALLENGE면 current) |
| challengeStageNumber, challengeGoal | Int?, Goal? | CHALLENGE만. 현재보다 높고 여정 마지막 단계 이하인 대상과 그 단계의 기록 유지 목표(2026-11-05) |
| goal | Goal | goalSnapshot.goal(MAINTENANCE = 선택 스테이지 유지 목표, CHALLENGE = 도전 목표) |
| paceRange | PaceRange | targetPace(CHALLENGE면 대상 스테이지 범위) |

## 5. 판정 영역 작성 규칙 (001 §6 Judgement)

| 필드 | 004 작성 규칙 |
| --- | --- |
| judgementStatus | research §4 표. 최종 상태는 되돌리지 않는다 |
| finalizedAt | 최종 상태로 바꾼 로컬 시각(Clock) |
| stageRunRecognized | 측정 false, 그 외 `CompletionRule` 결과. `CompletionRule`은 001 계약 1.1.0 `Tracking.completed`(006이 씀)를 읽고 값이 없을 때만 계산한다. 004는 `completed`를 쓰지 않는다 |
| promotionApplied | 이번 판정으로 StageState.current가 실제로 올랐을 때만 true. false → true 한 번 |

판정·StageState·guide 갱신과 outbox 추가는 한 Room 트랜잭션이다. 이미 최종 상태인 run은 다시 처리하지 않는다(멱등, FR-026). sync 순서는 여정 → foundation(stage·예약·이력) → runs(judgement) → weekly guides다.

### ResultLevelGuide (값 타입, 저장 안 함)

`ResultLevelRule.evaluate(ladder, state, run)` 결과(spec FR-038). 004는 저장하지 않는다. 009가 report 확정 마지막 단계에서 004 판정·승급 반영 뒤의 StageState로 호출해 `levelGuidance`·`levelBasis`로 009 report에 저장하고 결과 화면에 보여 준다.

| 필드 | 타입 | 규칙 |
| --- | --- | --- |
| kind | `CAN_CLEAR_HIGHER` / `TRY_AGAIN` / `NONE` | CAN_CLEAR_HIGHER: 009 FR-003 기준 통과이고 수준 > 현재(성공이면 새 현재). TRY_AGAIN: 도전 실패이고 수준 ≤ 현재. 그 외 NONE |
| levelStageNumber | Int? | CAN_CLEAR_HIGHER일 때 결과 값이 목표를 채우는 가장 높은 단계(최대 maxStageNumber) |
| basisValue | 시간 또는 거리 | HOLD = 최대 연속 이동 시간·거리, EXTEND = 판정 거리(`Report.fixedTimeDistanceMeasurement.gapDistanceMeters ?: distanceMeters`, 001 1.7.0 선택 필드·경사 보정 우선), REDUCE = 목표 거리 실측 기록 |

009의 체감 강도·피로 억제 조건에 걸리면 009가 표시하지 않는다.

## 6. 004 로컬 전용 상태

| 표 | 필드 | 용도 |
| --- | --- | --- |
| Room `stage_rule_cursor` | `userId`, `lastEvaluatedAt: Instant`, `lastEvaluatedWeek: LocalDate`, `zoneId` | 월요일 평가 중복 방지. 서버에 올리지 않는다 |

## 7. 검증 규칙 요약 (FR 매핑)

| 규칙 | FR |
| --- | --- |
| 단계 번호는 여정마다 1부터, 여정 번호는 사용자별 1부터 1씩 증가 | FR-005, FR-034, FR-035 |
| 여정 단계 수 1~30, 칸 상한·하한, 감쇠 비 q | FR-007, FR-010 |
| 고정 시간 ≤ 240분(2026-11-16 변경), 고정 거리 ≤ 42.195km, 목표 기록·목표 거리는 세계 기록 기준 안 | FR-010 |
| 낮은 스테이지 = 현재 여정 1단계 이상 current 이하 | FR-028, FR-014 |
| 도전 대상 ∈ (current, maxStageNumber], 주간 기본 배치는 current + 1, 마지막 단계면 없음 | FR-019, FR-020, FR-044 |
| 측정 run은 guide·승급에서 제외 | FR-017 |
| 승급 조건: CHALLENGE + 완료 + report.passed + 같은 여정 + 대상 > current | FR-011, FR-012, FR-021, FR-031 |
| 늘리기 유지·도전 통과는 판정 거리(`gapDistanceMeters ?: distanceMeters`) ≥ 그 러닝 목표 거리 × 0.99(초안)를 포함(009 FR-043이 판정, 004는 `report.passed`를 읽음). 사다리 목표 거리는 깎지 않음 | FR-037 |
| 새 여정 뒤 늦게 온 이전 여정 기록도 `Tracking.completed`는 그대로 둔다 | FR-016 |
| 주 경계 = 사용자 시간대 월요일 0시, 소속 주는 시작 시각 | FR-027 |
