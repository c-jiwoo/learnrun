# 003 데이터 모델

공통 타입과 저장 원칙은 [001 data-model](../001-foundation/data-model.md)을 따른다. 003은 새 영속 엔티티를 만들지 않는다. 001의 `RunRecord`(§5·§6), `MeasurementResult`(§9), `LadderReservation`(§10), `StageState`(§4)를 어떤 규칙으로 채우는지와, 저장하지 않는 도메인 값 객체만 정의한다.

## 1. 측정 러닝 — RunRecord(001 §5·§6)

005가 `RunRepository.start`로 만들 때 003의 `AssessmentPlan`에서 아래 값을 채운다.

| 필드 | 값 |
| --- | --- |
| `kind` | `ASSESSMENT`(첫 측정·재측정 공통) |
| `goalSnapshot` | `kind=ASSESSMENT`, `goal`(research R3 표. 목표가 없으면 null, 001 계약 1.1.0), `assessmentConfiguration`(새 측정은 `COMFORTABLE`), `safetyLimitMs`(경험과 관계없이 90분·경과 시간 기준, research R3, 2026-11-09 변경), `ladderId=null`, `stageNumber=null` |
| `mode` | `PHONE` 또는 `PHONE_WATCH`. `WATCH`는 거절(FR-007) |
| `axis`, `targetDistanceMeters` | 시작 시 프로필 값 복사. 프로필 목표가 RECORD면 목표 거리 필수 |
| `ladderId`, `currentStageNumber`, `selectedStageNumber`, `challengeStageNumber`, `challengeGoal`, `targetPace` | null |
| `checkIn` | null(측정은 체크인 생략) |
| `judgement` | 004가 `NOT_APPLICABLE`로 확정, 승급 없음 |
| `perceivedExertion`(report) | 유효 측정이면 `MeasurementResult.perceivedExertion`과 같은 값, 무효면 null |
| `trackingEndReason` | 006 값. 003의 `endReason`과 별도로 보존 |

## 2. 측정 결과 — MeasurementResult(001 §9)

`AssessmentRepository`가 001 `StageRepository.saveAssessment`로 저장한다. 무효는 종료 즉시, 유효는 체감 강도 선택 시 저장한다(research R11).

| 필드 | 채우는 규칙 |
| --- | --- |
| `type` | 측정 시작 시 `StageState`가 없으면 `FIRST`, 있으면 `REASSESSMENT` |
| `configuration` | 새 측정은 경험과 관계없이 `COMFORTABLE`(FR-001, research R2, 2026-11-09 변경). 처음 달려요도 다른 경험과 같은 구성·종료 조건이다. `WALK_RUN`은 2026-11-09 전 행에만 있고 새로 쓰지 않으며, 계산은 `COMFORTABLE`과 같다 |
| `sustainedMs` | 출발부터 종료 기준 시각까지 이동 시간. 20초 미만 멈춤과 20초 이하 앱 종료 공백(`Tracking.segments`의 `APP_GAP`)은 시간을 빼되 연속은 끊지 않는다(research R4·R5) |
| `distanceMeters` | 종료 기준 시각까지의 누적 거리 |
| `comfortablePaceSecPerKm` | research R7. 거리 0이면 null |
| `endReason` | `USER`(못 뛰겠어요) / `STOP`(20초 멈춤) / `GOAL` / `SAFETY_LIMIT` / `APP_EXIT` / `PERMISSION_REVOKED` |
| `valid`, `invalidReason` | research R6. 유효면 `invalidReason=null` |
| `perceivedExertion` | 유효면 1~5 필수, 무효면 null(FR-011) |
| `measuredAt` | run `endedAt` |
| `axis`, `goal` | 시작 시 확정한 값(FR-002). 목표가 없으면 `goal=null`. 이후 프로필이 바뀌어도 고치지 않는다 |
| `estimatedTargetTimeMs` | 001 계약 1.1.0. 프로필 목표가 RECORD(거리 고정 + 목표 기록)인 유효 측정에서 측정 거리 < 목표 거리일 때 `ExpectedRecord`(측정 기록의 VDOT로 환산한 목표 거리 예상 기록, 초 단위 올림, 2026-11-06 변경). 그 밖에는 null(research R7) |

한 run에 결과는 하나다(runId unique). 저장 후에는 수정하지 않는다. 모든 결과(무효 포함)는 011이 읽어 나의 기록에 남긴다.

## 3. 여정 추천 — LadderReservation(001 §10)

2026-11-06 스테이지 규칙 개편으로 시작 강도 선택(`DEFAULT`/`EASIER`), "지금 스테이지 유지"(`KEEP`), 재측정 교체 예약(`RESERVED`·`KEPT`)을 쓰지 않는다. 001의 추천 기록은 첫 측정의 첫 여정과, 재측정 수준이 현재 여정 1단계보다 낮을 때의 새 여정 제안에만 만든다. 001 필드 이름 정리는 001을 따른다.

| 필드 | 채우는 규칙 |
| --- | --- |
| `measurementId` | 기준 유효 측정 |
| `axis`, `goal` | 추천 계산에 쓴 스테이지 축(`DURATION`=시간 고정 / `DISTANCE`=거리 고정)과 고정값·목표 기록(002 `ProfileStageTarget`). 첫 여정 확정 전 즉시 변경이 있었으면 변경 후 값 |
| `recommendedFirstGoal`, `reason`, `recommendedPace` | 004 `JourneyRules.firstJourney`가 계산한 값에 `LadderRecommender`가 이유 한 줄을 붙인 결과(research R8). 003은 다시 계산하지 않는다. 여정 종류(늘리기 / 줄이기 / 버티기)는 004의 여정 규칙이 정한 001 필드에 함께 남긴다 |
| `choice` | 쓰지 않는다. "시작"을 누르면 `APPLIED`, 그 밖의 결과는 상태로만 구분한다 |
| `selectedFirstGoal` | `recommendedFirstGoal`과 같다 |
| `boundary` | 첫 측정·재측정 모두 선택 즉시 적용(`INITIAL_SELECTION`) |
| `startStageNumber` | 늘 1(단계 번호는 여정마다 1부터, FR-020) |
| `appliedLadderId`, `appliedAt`, `appliedWeek` | "시작"·"새 여정 시작" 트랜잭션에서 003이 채움 |

### 상태 전이

```text
첫 측정:  AWAITING_SELECTION ──"시작"──▶ APPLIED
          AWAITING_SELECTION ──축·목표 즉시 변경 / 새 유효 측정──▶ CANCELLED (같은 측정값으로 다시 제안)

재측정:   (수준 ≥ 현재 여정 1단계) 추천 기록을 만들지 않는다. 수준 안내만 한다
          AWAITING_SELECTION ──"새 여정 시작"──▶ APPLIED
          AWAITING_SELECTION ──"지금 여정 계속" / 축·목표 변경 / 새 유효 측정──▶ CANCELLED
```

- 무효 측정은 추천 기록을 만들거나 바꾸지 않는다.
- 사용자당 `AWAITING_SELECTION`은 최대 하나다.
- 축·목표 변경으로 `CANCELLED`된 재측정 제안은, 같은 측정값을 새 목표로 다시 판단해 여전히 1단계보다 낮을 때만 새 제안을 만든다.

## 4. 첫 스테이지 상태 — StageState(001 §4)

첫 여정의 "시작" 트랜잭션에서 001 `StageRepository.selectLadder`가 만든다. `currentStageNumber=1`, `firstStageNumber=1`, `firstStageGoal=maintenanceGoal=recommendedFirstGoal`, `challengeGoal`은 004의 여정 규칙으로 계산한 스테이지 2 목표, `targetPace=recommendedPace`, `axis`는 추천 기록의 스테이지 축, `assessmentId`는 측정 결과 id, `ladderId`는 새 UUID, `weeklyCompletedRuns=0`, `belongingWeek`는 선택 시각이 속한 월요일. 여정의 스테이지 목록 자체는 004 소유다. 첫 여정 화면에서 중간 목표를 골랐으면(spec FR-024) 003이 그 값을 `selectLadder`에 넘기고 004 `createInitialLadder`가 `StageLadder.journeyGoal`(`intermediateGoal=true`)로 저장한다. 고르지 않아도 되는 경우(30단계 안에 닿음)는 넘기지 않는다.

재측정의 "새 여정 시작"도 같은 방식으로 지금 여정을 끝내고 새 `ladderId`, `currentStageNumber=1`로 바꾼다. 이미 끝난 러닝·XP·연속 기록은 바꾸지 않는다(FR-020).

새 규칙 배포 전에 `StageState`가 있던 계정(배포 전 테스트 계정)은 마지막으로 적용한 유효 측정으로 위와 같이 첫 여정을 다시 만든다. 따로 옮기는 로직은 없다(FR-023).

## 5. 저장하지 않는 값 객체 (`core/domain/assessment`)

| 이름 | 필드 | 쓰임 |
| --- | --- | --- |
| `AssessmentPlan` | `type`, `configuration`, `axis`, `endGoal: Goal?`, `safetyLimitMs`, `segments: List<Segment(kind RUN/WALK, startMs, endMs)>`, `voiceCues`, `rulesVersion` | 005 시작·006 추적 입력. run `goalSnapshot`의 원본. 경험과 관계없이 `endGoal`은 프로필 목표, `safetyLimitMs`=90분(경과 시간 기준)이다. 2026-11-09부터 `segments`는 항상 빈 목록이고 구간 전환 `voiceCues`도 없다(research R2) |
| `AssessmentLiveState` | `elapsedMs`, `movingMs`, `distanceMeters`, `stoppedSinceMs?`, `permissionRevoked`, `resumedGapMs?` | 006이 매 갱신마다 넘김 |
| `EndDecision` | `Continue(hud)` / `End(endReason, cutoffAt, cue?)` | `AssessmentEndPolicy` 결과 |
| `AssessmentHudState` | `elapsedMs`, `distanceMeters`, `currentPaceSecPerKm?`, `remaining`(목표까지 남은 거리·시간, 목표가 없으면 안전 상한까지 남은 시간, 목표에 닿았지만 이동 10분 전이면 이동 10분까지 남은 시간 `MinimumMoving`) | FR-004 화면 표시. 걷기·달리기 구간(`segment`)은 2026-11-09에 지웠다 |
| `MeasurementComputation` | `sustainedMs`, `distanceMeters`, `comfortablePaceSecPerKm?`, `endReason`, `valid`, `invalidReason?`, `estimatedTargetTimeMs?` | `MeasurementCalculator` 결과. 같은 run이면 항상 같음. 가장 긴 달리기 구간(`longestRun*`)은 두지 않는다(2026-11-09, FR-013). 이전 `WALK_RUN` 측정도 같은 필드로 계산한다 |
| `LadderRecommendation` | `kind`(001 `JourneyKind`: EXTEND 늘리기 / REDUCE 줄이기 / HOLD 버티기), `fixedValue`, `finalTarget?`(범위로 자른 최종 목표. 추천 기록 `goal`에 고정값과 함께 남겨 004가 "시작" 때 같은 여정을 다시 푼다), `firstGoal`, `reason`, `pace`, `intermediateOptions: List<Goal>`, `defaultIntermediate: Goal?` | 004 `JourneyPreview`를 그대로 옮기고 `reason`만 003이 붙인다. 첫 여정·새 여정 화면, 추천 기록 저장. `intermediateOptions`는 30단계로 최종 목표에 못 닿을 때만 차 있고 기본 선택은 가장 큰 값이다(spec FR-024). 체감 강도 보정 값과 시작 강도별 값은 없다(2026-11-06) |
| `ReassessmentOutcome` | `Level(stageNumber)` / `ProposeNewJourney(recommendation: LadderRecommendation)` | 재측정 결과 화면(FR-019). 004 `ReassessmentLevelRule`의 `AtStage(n)` → `Level(n)`, `BelowFirstStage(preview)` → `ProposeNewJourney`(이유 한 줄을 붙인 값)로 옮긴다. 003은 수준을 다시 계산하지 않는다. `Level`은 "지금은 ○단계 수준이에요" 안내만 |
| `InvalidAdvice` | `streak`, `dominantReason`, `emphasis` | 무효 결과 화면(FR-021) |

## 6. Room·PostgreSQL 위치 요약

| 데이터 | Room | PostgreSQL |
| --- | --- | --- |
| 측정 run | `runs` 및 하위 표(001) | `runs`(001) |
| 측정 결과 | `measurement_results`(001) | `measurement_results`(001) |
| 여정 추천 | `ladder_reservations`(001) | `ladder_reservations`(001) |
| 첫 스테이지 | `stage_states`(001) | `stage_states`(001) |
| 체감 강도 대기 | 저장 안 함. `ASSESSMENT` run 중 결과 없는 것으로 판단 | 없음 |
| 측정 진행 중 상태 | 006 중간 저장 | 없음 |
