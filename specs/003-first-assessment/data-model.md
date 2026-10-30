# 003 데이터 모델

공통 타입과 저장 원칙은 [001 data-model](../001-foundation/data-model.md)을 따른다. 003은 새 영속 엔티티를 만들지 않는다. 001의 `RunRecord`(§5·§6), `MeasurementResult`(§9), `LadderReservation`(§10), `StageState`(§4)를 어떤 규칙으로 채우는지와, 저장하지 않는 도메인 값 객체만 정의한다.

## 1. 측정 러닝 — RunRecord(001 §5·§6)

005가 `RunRepository.start`로 만들 때 003의 `AssessmentPlan`에서 아래 값을 채운다.

| 필드 | 값 |
| --- | --- |
| `kind` | `ASSESSMENT`(첫 측정·재측정 공통) |
| `goalSnapshot` | `kind=ASSESSMENT`, `goal`(research R3 표. 목표가 없으면 null, 001 계약 1.1.0), `assessmentConfiguration`, `safetyLimitMs`, `ladderId=null`, `stageNumber=null` |
| `mode` | `PHONE` 또는 `PHONE_WATCH`. `WATCH`는 거절(FR-007) |
| `axis`, `targetDistanceMeters` | 시작 시 프로필 값 복사. RECORD면 목표 거리 필수 |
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
| `configuration` | `experience=NEW`면 `WALK_RUN`, 그 외 `COMFORTABLE`(FR-001). 재측정도 시작 시점의 경험으로 정한다 |
| `sustainedMs` | 출발부터 종료 기준 시각까지 이동 시간. 20초 미만 멈춤과 20초 이하 앱 종료 공백(`Tracking.segments`의 `APP_GAP`)은 시간을 빼되 연속은 끊지 않는다(research R4·R5) |
| `distanceMeters` | 종료 기준 시각까지의 누적 거리 |
| `comfortablePaceSecPerKm` | research R7. 거리 0이면 null |
| `endReason` | `USER`(못 뛰겠어요) / `STOP`(20초 멈춤) / `GOAL` / `SAFETY_LIMIT` / `APP_EXIT` / `PERMISSION_REVOKED` |
| `valid`, `invalidReason` | research R6. 유효면 `invalidReason=null` |
| `perceivedExertion` | 유효면 1~5 필수, 무효면 null(FR-011) |
| `measuredAt` | run `endedAt` |
| `axis`, `goal` | 시작 시 확정한 값(FR-002). 목표가 없으면 `goal=null`. 이후 프로필이 바뀌어도 고치지 않는다 |
| `estimatedTargetTimeMs` | 001 계약 1.1.0. RECORD 축 유효 측정에서 측정 거리 < 목표 거리일 때 `ExpectedRecord`(편한 페이스 × 목표 거리, 초 단위 올림). 그 밖에는 null(research R7) |

한 run에 결과는 하나다(runId unique). 저장 후에는 수정하지 않는다. 모든 결과(무효 포함)는 011이 읽어 나의 기록에 남긴다.

## 3. 사다리 추천·교체 예약 — LadderReservation(001 §10)

| 필드 | 채우는 규칙 |
| --- | --- |
| `measurementId` | 기준 유효 측정 |
| `axis`, `goal` | 추천 계산에 쓴 축·목표. 첫 사다리 확정 전 즉시 변경이 있었으면 변경 후 값 |
| `recommendedFirstGoal`, `reason`, `recommendedPace` | `LadderRecommender` 결과(research R8). 체감 강도로 쉽게 잡았으면 `reason`에 그 사실 포함 |
| `choice` | `DEFAULT`(기본으로 시작·새로 짜기 기본) / `EASIER`(조금 쉽게) / `KEEP`(지금 스테이지 유지, 재측정만) |
| `selectedFirstGoal` | DEFAULT면 추천값, EASIER면 한 칸 더 쉽게 잡은 값, KEEP이면 현재 `StageState.maintenanceGoal` 복사 |
| `boundary` | 첫 측정 `INITIAL_SELECTION`, 재측정 `NEXT_STAGE_RUN` |
| `startStageNumber` | 첫 측정 1. 재측정은 004가 적용 시 확정(research R10) |
| `appliedLadderId`, `appliedAt`, `appliedWeek` | 적용 시 채움. 첫 측정은 003의 선택 트랜잭션, 재측정은 004 |

### 상태 전이

```text
첫 측정:  AWAITING_SELECTION ──선택(DEFAULT/EASIER)──▶ APPLIED
          AWAITING_SELECTION ──축·목표 즉시 변경 / 새 유효 측정──▶ CANCELLED

재측정:   AWAITING_SELECTION ──새로 짜기(DEFAULT/EASIER)──▶ RESERVED ──다음 스테이지 러닝 출발(004)──▶ APPLIED
          AWAITING_SELECTION ──지금 스테이지 유지──▶ KEPT
          AWAITING_SELECTION ──적용 중인 축·목표 변경 / 새 유효 측정──▶ CANCELLED
          RESERVED ──새 결과에서 다시 선택(새로 짜기·유지)──▶ CANCELLED
          RESERVED ──적용 시 축·목표 불일치(004 LadderReplacementRule.checkReservation)──▶ CANCELLED
```

- 무효 측정과 선택하지 않은 결과는 기존 `RESERVED`를 바꾸지 않는다.
- 사용자당 `RESERVED`는 최대 하나, `AWAITING_SELECTION`도 최대 하나다.
- `RESERVED` 동안 현재 `StageState`를 덮어쓰지 않는다.

## 4. 첫 스테이지 상태 — StageState(001 §4)

첫 측정 선택 트랜잭션에서 001 `StageRepository.selectLadder`가 만든다. `currentStageNumber=1`, `firstStageNumber=1`, `firstStageGoal=maintenanceGoal=selectedFirstGoal`, `challengeGoal`은 004 `LadderRules`로 계산한 스테이지 2 목표, `targetPace=recommendedPace`, `axis`는 예약의 축, `assessmentId`는 측정 결과 id, `ladderId`는 새 UUID, `weeklyCompletedRuns=0`, `belongingWeek`는 선택 시각이 속한 월요일. 사다리 스테이지 목록 자체는 004 소유다.

## 5. 저장하지 않는 값 객체 (`core/domain/assessment`)

| 이름 | 필드 | 쓰임 |
| --- | --- | --- |
| `AssessmentPlan` | `type`, `configuration`, `axis`, `endGoal: Goal?`, `safetyLimitMs`, `segments: List<Segment(kind RUN/WALK, startMs, endMs)>`, `voiceCues`, `rulesVersion` | 005 시작·006 추적 입력. run `goalSnapshot`의 원본 |
| `AssessmentLiveState` | `elapsedMs`, `movingMs`, `distanceMeters`, `stoppedSinceMs?`, `permissionRevoked`, `resumedGapMs?` | 006이 매 갱신마다 넘김 |
| `EndDecision` | `Continue(hud)` / `End(endReason, cutoffAt, cue?)` | `AssessmentEndPolicy` 결과 |
| `AssessmentHudState` | `elapsedMs`, `distanceMeters`, `currentPaceSecPerKm?`, `remainingToGoal`(거리 또는 시간) 또는 `remainingToSafetyLimitMs`, `segment` | FR-004 화면 표시 |
| `MeasurementComputation` | `sustainedMs`, `distanceMeters`, `comfortablePaceSecPerKm?`, `endReason`, `valid`, `invalidReason?`, `estimatedTargetTimeMs?` | `MeasurementCalculator` 결과. 같은 run이면 항상 같음 |
| `LadderRecommendation` | `firstGoal`, `reason`, `pace`, `easedByExertion: Boolean`, `easierGoal` | 제안 화면, 예약 저장 |
| `InvalidAdvice` | `streak`, `dominantReason`, `emphasis` | 무효 결과 화면(FR-021) |

## 6. Room·PostgreSQL 위치 요약

| 데이터 | Room | PostgreSQL |
| --- | --- | --- |
| 측정 run | `runs` 및 하위 표(001) | `runs`(001) |
| 측정 결과 | `measurement_results`(001) | `measurement_results`(001) |
| 사다리 추천·예약 | `ladder_reservations`(001) | `ladder_reservations`(001) |
| 첫 스테이지 | `stage_states`(001) | `stage_states`(001) |
| 체감 강도 대기 | 저장 안 함. `ASSESSMENT` run 중 결과 없는 것으로 판단 | 없음 |
| 측정 진행 중 상태 | 006 중간 저장 | 없음 |
