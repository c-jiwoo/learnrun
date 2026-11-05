# 004 데이터 모델

공통 타입(`Id`, `Instant`, `LocalDate`, `ZoneId`, `Goal`, `PaceRange`, `Axis`, `StageAxis`)과 서버 메타데이터(`revision`, `updatedAt`, `changeSeq`)는 [001 data-model](../001-foundation/data-model.md)을 따른다. 아래 001 엔티티는 재정의하지 않고 004가 쓰는 규칙만 적는다.

| 001 엔티티 | 004의 역할 |
| --- | --- |
| §4 StageState | 유일한 작성자. 필드 의미는 아래 "StageState 갱신 규칙" |
| §6 RunStartSnapshot / Judgement | 시작 조건은 `prepareStart`에서 만들고(006·013이 저장), 판정 영역(`judgementStatus`, `finalizedAt`, `promotionApplied`, `stageRunRecognized`)을 채운다 |
| §3 GoalChangeReservation | 주간 빈도와 기존 AXIS·GOAL 예약의 effectiveOn 평가(PENDING → APPLIED) |
| §10 LadderReservation | 재측정 RESERVED → APPLIED(출발 트랜잭션), 축·목표 불일치 시 CANCELLED |
| §11 LadderReplacementHistory | 교체마다 한 행 추가(append-only) |

## 1. StageLadder (004 신규)

사용자별·축별 스테이지 목록의 머리 정보. 스테이지 목표는 저장하지 않고 `LadderCalculator`로 계산한다.

저장: Room `stage_ladders`, PostgreSQL `stage_ladders`. User 1:N. 생성 후 불변(최고 스테이지 번호 포함).

| 필드 | 타입 | 규칙 |
| --- | --- | --- |
| id | Id | UUIDv5(userId + 근거 id). research §2 |
| userId | Id | 소유자 |
| axis | StageAxis | 사다리 축. DURATION·DISTANCE·RECORD만 허용 |
| targetDistanceMeters | Meters? | RECORD면 필수(>0), 그 외 null. 모든 스테이지에서 유지 |
| source | `FIRST_ASSESSMENT` / `REASSESSMENT` / `GOAL_CHANGE` | 출발 목표 근거 |
| ladderReservationId | Id? | FIRST_ASSESSMENT·REASSESSMENT면 필수 |
| goalChangeReservationId | Id? | 기존 예약으로 만든 GOAL_CHANGE의 실제 예약 id. profileChangeId와 둘 중 하나만 사용 |
| profileChangeId | Id? | 즉시 프로필 변경으로 만든 GOAL_CHANGE의 근거 id. 이전 사다리 id와 새 프로필 목표로 결정적으로 생성. 대기 예약 id가 아님 |
| appliedProfileGoal | AppliedProfileGoal? | 적용한 프로필의 axis·goal(없을 수 있음)·targetDistanceMeters. 사다리 스테이지 목표와 구분한다. null은 이전 버전의 저장값으로, 참조 예약에서 근거를 복원 |
| basisRunId | Id? | GOAL_CHANGE에서 쓴 근거 기록(최근 통과 도전 또는 측정 run). 측정 근거면 measurementId도 함께 |
| basisMeasurementId | Id? | 근거가 측정이면 필수 |
| firstStageNumber | Int | ≥1. FIRST_ASSESSMENT는 1, 교체는 적용 당시 current + 1 |
| firstStageGoal | Goal | FR-010 범위 안. 축에 맞는 필드만(DURATION: durationMs, DISTANCE: distanceMeters, RECORD: distanceMeters + targetTimeMs). WEIGHT 사다리는 만들지 않음 |
| firstPaceRange | PaceRange | 0 < fast ≤ slow |
| maxStageNumber | Int | `firstStageNumber + 29`와 더 어려운 다음 목표가 없어지는 스테이지 중 먼저 오는 번호. 사다리 생성 시 계산해 저장 |
| ruleVersion | String | 생성 당시 `StageRuleConfig.ruleVersion` |
| createdAt, appliedAt | Instant, Instant | 생성 시각, 실제 적용 시각(첫 측정은 선택 확정, 재측정은 출발, 목표 변경은 다음 조회·출발 준비) |
| revision, updatedAt | Long, Instant | 서버 발급 |

검증:
- `GOAL_CHANGE`는 실제 `goalChangeReservationId` 또는 `profileChangeId` 중 하나와 근거 run을 가진다. 첫 측정·재측정에는 profileChangeId를 쓰지 않는다.
- `appliedProfileGoal`이 있으면 axis가 사다리와 같아야 한다. goal이 없는 설정도 스냅샷 자체는 보관해 미확인 상태와 구분한다.
- `firstStageGoal.axis == axis`. RECORD면 `firstStageGoal.distanceMeters == targetDistanceMeters`.
- source와 근거 id 조합이 맞지 않으면 422.
- 같은 id로 다른 내용을 보내면 409(내용 비교는 id·ruleVersion 제외 전 필드).

### LadderStep (값 타입, 저장 안 함)

`LadderCalculator.stepAt(ladder, n)`의 결과. `n ∈ [firstStageNumber, maxStageNumber]`이며 사다리당 스테이지 수는 1~30개다. 범위 밖 조회는 스테이지가 없다.

| 필드 | 타입 | 계산 |
| --- | --- | --- |
| stageNumber | Int | n |
| maintenanceGoal | Goal | 첫 목표 + (n − first) × 증가분, FR-010 범위로 자름 |
| challengeGoal | Goal? | `stepAt(n+1).maintenanceGoal`. n = maxStageNumber면 null |
| paceRange | PaceRange | RECORD: 중심 = 목표 기록 ÷ 목표 거리, 폭 = 시작 스테이지 폭. 그 외: firstPaceRange |
| isMaxStage | Boolean | n == maxStageNumber |

같은 사다리 안에서 `stepAt(n).challengeGoal == stepAt(n+1).maintenanceGoal`(FR-006).

## 2. WeeklyRunGuide (004 신규, spec "주간 러닝 안내")

저장: Room `weekly_run_guides` + `weekly_run_guide_runs`, PostgreSQL `weekly_run_guides`(run 목록은 uuid[] 열). PK `(userId, weekStart)`.

| 필드 | 타입 | 규칙 |
| --- | --- | --- |
| userId | Id | 소유자 |
| weekStart | LocalDate | 월요일. 첫 사다리 적용 주보다 이를 수 없다 |
| zoneId | ZoneId | guide를 처음 만들 때의 사용자 시간대(표시용, 경계 계산은 run의 belongingWeek로 함) |
| weeklyFrequency | Int | 1~7(2026-11-03, 002 FR-014 변경). 그 주 첫 평가 때 profile 값(목표 변경 예약 적용 후)을 고정. 이후 변경 금지 |
| axis | StageAxis | 그 주 첫 평가 때의 스테이지 축 |
| slotKinds | List<`MAINTENANCE`/`CHALLENGE`/`INTERVAL`> | 길이 = weeklyFrequency. FR-002·FR-022로 계산해 고정 |
| recognizedRunIds | Set<Id> | stageRunRecognized = true이고 belongingWeek = weekStart인 run. 추가만 가능 |
| completedRuns | Int | `recognizedRunIds.size`. 저장값은 캐시이며 서버가 다시 센다. N을 넘을 수 있다(FR-016) |
| lowerStageSuggestedAt | Instant? | FR-014 제안을 보여 준 시각. 주당 최대 한 번 |
| createdAt, revision, updatedAt | Instant, Long, Instant | 서버 발급 메타데이터 |

상태 전이: 행 생성(그 주 첫 평가) → `recognizedRunIds`에 runId 추가(판정 반영 때, 늦게 온 기록 포함) → 끝. 행 삭제·runId 제거는 없다. 서버 병합은 runId 합집합, `weeklyFrequency`·`slotKinds`·`axis`는 먼저 저장된 값을 유지한다.

다음 러닝의 기본 종류: `slotIndex = completedRuns + 1`. `slotIndex ≤ N`이면 `slotKinds[slotIndex−1]`, 넘으면 MAINTENANCE(research §10).

## 3. StageState 갱신 규칙 (001 §4)

| 이벤트 | 갱신 |
| --- | --- |
| 첫 사다리 적용(003 선택 확정) | 행 생성. current = 1, reachedAt = appliedAt, ladderId, firstStageNumber = 1, firstStageGoal, assessmentId, goals·targetPace = `stepAt(1)`, weeklyCompletedRuns = 0, belongingWeek = 적용 주 |
| 주 전환(월요일 평가) | weeklyCompletedRuns = 이번 주 guide의 completedRuns(보통 0), belongingWeek = 이번 주. current는 그대로(FR-005) |
| 판정 반영: 인정 | run의 belongingWeek가 이번 주면 weeklyCompletedRuns 갱신 |
| 판정 반영: 승급 | 조건(같은 ladderId, PASSED, challengeStageNumber > current)이면 current = challengeStageNumber, reachedAt = finalizedAt, goals·targetPace = `stepAt(current)`. 조건이 안 맞으면 변경 없음(FR-031) |
| 사다리 교체 | ladderId·firstStageNumber·firstStageGoal = 새 사다리, current = firstStageNumber, reachedAt = appliedAt, goals = `stepAt(current)`. 재측정이면 assessmentId 갱신. 재측정 교체는 스테이지 러닝 출발과 워치만 전달의 `prepareStart`에서 적용한다 |

최고 스테이지에서 `challengeGoal`은 null이다(001 계약 1.1.0, FR-010). current는 어떤 이벤트에서도 줄지 않는다. 사다리 교체는 번호가 current + 1이므로 역시 줄지 않는다.

## 4. 러닝별 선택 (값 타입, 저장 안 함)

### RunSelection

| 필드 | 타입 | 규칙 |
| --- | --- | --- |
| kind | `MAINTENANCE` / `CHALLENGE` / `INTERVAL` | CHALLENGE는 최고 스테이지면 선택 불가(FR-010) |
| stage | `Current` / `Lower(n)` | CHALLENGE는 항상 Current로 정규화. Lower(n)은 `firstStageNumber ≤ n < current`(FR-028) |

INTERVAL을 고른 상태에서 CHALLENGE로 바꾸면 인터벌 선택과 구성 정보를 버린다(FR-023). 기본 선택은 매번 `stage = Current`이며 낮은 스테이지를 이어 쓰지 않는다(FR-029).

### ResolvedRunTarget

`SelectionPolicy.resolve(state, ladder, selection, profile)` 결과. 005가 표시하고 006·013이 001 시작 조건으로 복사한다.

| 필드 | 타입 | 001 RunStart 대응 |
| --- | --- | --- |
| kind | `MAINTENANCE`/`CHALLENGE`/`INTERVAL` | kind |
| axis, targetDistanceMeters | Axis, Meters? | axis, targetDistanceMeters |
| ladderId | Id | ladderId, goalSnapshot.ladderId |
| currentStageNumber | Int | currentStageNumber |
| selectedStageNumber | Int | selectedStageNumber(CHALLENGE면 current) |
| challengeStageNumber, challengeGoal | Int?, Goal? | CHALLENGE만. 현재보다 높고 사다리 최고 스테이지 이하인 대상과 그 스테이지의 기록 유지 목표(2026-11-05, 이전에는 current + 1만) |
| goal | Goal | goalSnapshot.goal(MAINTENANCE·INTERVAL = 선택 스테이지 유지 목표, CHALLENGE = 도전 목표) |
| paceRange | PaceRange | targetPace(CHALLENGE면 대상 스테이지 범위) |
| intervalStyle | `STANDARD` / `WALK_RUN` / null | INTERVAL만. profile.experience = NEW면 WALK_RUN(FR-024). 구성은 007 |

## 5. 판정 영역 작성 규칙 (001 §6 Judgement)

| 필드 | 004 작성 규칙 |
| --- | --- |
| judgementStatus | research §4 표. 최종 상태는 되돌리지 않는다 |
| finalizedAt | 최종 상태로 바꾼 로컬 시각(Clock) |
| stageRunRecognized | 측정 false, 그 외 `CompletionRule` 결과. `CompletionRule`은 001 계약 1.1.0 `Tracking.completed`(006이 씀)를 읽고 값이 없을 때만 계산한다. 004는 `completed`를 쓰지 않는다 |
| promotionApplied | 이번 판정으로 StageState.current가 실제로 올랐을 때만 true. false → true 한 번 |

판정·StageState·guide 갱신과 outbox 추가는 한 Room 트랜잭션이다. 이미 최종 상태인 run은 다시 처리하지 않는다(멱등, FR-026). sync 순서는 사다리 → foundation(stage·예약·이력) → runs(judgement) → weekly guides다.

## 6. 004 로컬 전용 상태

| 표 | 필드 | 용도 |
| --- | --- | --- |
| Room `stage_rule_cursor` | `userId`, `lastEvaluatedAt: Instant`, `lastEvaluatedWeek: LocalDate`, `zoneId` | 월요일 평가 중복 방지. 서버에 올리지 않는다 |

## 7. 검증 규칙 요약 (FR 매핑)

| 규칙 | FR |
| --- | --- |
| 스테이지 번호 ≥ 1, 교체 시작 번호 = 적용 직전 current + 1 | FR-005, FR-034 |
| 목표 범위 1~120분 / 100m~42.195km / 최저 1초 | FR-010 |
| 낮은 스테이지 = 현재 사다리 시작 스테이지 이상 current 이하 | FR-028, FR-014 |
| 도전 대상 ∈ (current, 최고 스테이지], 주간 기본 배치는 current + 1, 최고 스테이지면 없음 | FR-019, FR-020 |
| 인터벌은 kind = MAINTENANCE 자리에서만, CHALLENGE와 동시 불가 | FR-023 |
| 측정 run은 guide·승급에서 제외 | FR-017 |
| 승급 조건: CHALLENGE + 완료 + report.passed + 같은 사다리 + 대상 > current | FR-011, FR-012, FR-021, FR-031 |
| 교체 뒤 늦게 온 이전 사다리 기록도 `Tracking.completed`는 그대로 둔다 | FR-016 |
| 주 경계 = 사용자 시간대 월요일 0시, 소속 주는 시작 시각 | FR-027 |
