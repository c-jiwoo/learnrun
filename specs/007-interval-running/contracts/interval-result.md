> 폐기(2026-11-05): 007 인터벌 러닝은 앱·워치·서버에서 제거한다. 아래 내용은 이전 설계 참고용이며 구현 기준으로 쓰지 않는다. 현재 기준은 [폐기 결정](../spec.md)을 따른다.

# 인터벌 결과 계약 1.1.0

007이 남기는 구간 결과와 인터벌 요약을 004·008·009·012·013이 어떻게 읽는지 정한다. 저장 형식은 001 `Interval`과 001 계약 1.1.0 필드 `tracking.intervalSummary`다([data-model.md](../data-model.md) 3·4절). 서버 엔드포인트는 추가하지 않고 001 `POST /me/runs:sync`의 tracking 영역으로 올라간다.

## 달리는 중 — 008이 읽는 구간 경계

008 FR-011은 같은 종류 구간끼리만 비교하므로 달리는 중 구간 경계가 필요하다.

| 경로 | 값 |
| --- | --- |
| 006 `RunSample.policyTag` | `"WARMUP:0"`, `"FAST:1"`~`"FAST:6"`, `"RECOVERY:1"`~, `"COOLDOWN:0"`, 인터벌이 끝난 뒤 `"AFTER"`. 매 샘플에 붙는다. |
| `IntervalSegmentsReader.current: StateFlow<ActiveSegment?>` | `{index, kind, startedAt, targetPace}`. 구간이 바뀔 때 갱신. 008은 이것을 구독한다. 006은 구간 경계를 따로 밀어 주지 않는다. 인터페이스는 `core/domain/interval`, 구현은 `feature/interval`(006 snapshot의 `IntervalView`로 갱신). |

끝난 뒤 판정(워치만은 인터벌이 없으므로 해당 없음)은 001 `intervals`의 `startedAt`·`endedAt`으로 같은 경계를 얻는다.

## 008 → 007 입력

008이 공개한 `SharedFlow<FatigueSignal>`(008 FR-026)을 006 엔진이 구독해 `IntervalPolicy.onExternalSignal`로 넘긴다. 007은 직접 구독하지 않고, 받은 신호에서 `kind ∈ {FATIGUE, OVERLOAD}`와 `id`, `startedAt`만 쓴다. 같은 id는 한 번만 반영한다. `DRIFT`는 무시한다. 신호 원인은 문구에 쓰지 않는다(FR-028).

## 종료 뒤 — 결과 소비

| 읽는 쪽 | 읽는 값 | 보장 |
| --- | --- | --- |
| 004 스테이지 | `tracking.completed`(= `intervalSummary.completed`) | 완료면 기록 유지 1회로 인정. `passed`는 승급에 쓰지 않는다(FR-019, 004 FR-025). 종료 뒤 바뀌지 않는다. |
| 009 결과 화면 | `intervals`, `intervalSummary` | 아래 "009 인터벌 섹션". `report.passed`에 `intervalSummary.passed`를 복사한다. `report.inRangeTimeRatio`는 null. |
| 009 그래프 띠 | `intervals[kind=FAST/RECOVERY].startedAt·endedAt` | 시작·끝이 null이 아닌 구간만 띠로 그린다(FR-023, 009 SC-007). |
| 012 XP·연속 | `tracking.completed`(001 계약 1.1.0, 006 FR-039) | 012가 직접 읽는다. 007은 완료 여부를 정확히 남기는 데까지 책임지고 따로 넘기지 않는다. |
| 011 기록 상세 | `intervalSummary.fastAverageRatio`, `passed` | 문구는 "달성률"로 쓴다. 009의 "목표보다 느려지지 않은 시간"과 섞지 않는다. |

### 009 인터벌 섹션 (FR-020~022)

`@Composable IntervalResultSection(intervals: List<Interval>, summary: IntervalSummary)` — 009가 FR-013의 인터벌 자리에 꽂는다. 섹션 내용은 007이 정하고 위치는 009가 정한다.

- 빠른·회복 구간을 순서대로 막대로 그린다. 값은 `inRangeTimeRatio`.
- `excluded=true` 구간은 막대 대신 "판정 제외"를 보이고 평균에서 뺀다.
- 휴대폰+워치 기록은 각 막대 옆에 `inHeartRateRangeRatio`를 보인다. null이고 013 보충이 진행 중이면 "심박 채우는 중", 끝내 못 채웠으면 빈칸.
- 빠른 평균, 회복 평균(참고), 통과 여부. `passed=null`이면 미완료 또는 "판정 제외 구간이 많아 통과를 판정하지 않았어요"를 보인다.
- 조정된 구간에는 조정 표시와 조정된 목표를 보인다.
- 점수·별은 없다.

## 013 → 007 심박 보충

013이 run의 심박을 채우면 `IntervalHeartRateRecalculator.recalculate(runId)`를 부르거나, 007이 `RunRepository.observe(runId)`에서 `heartRateSamples` 변화를 보고 스스로 부른다. 결과는 구간별 `inHeartRateRangeRatio`만 바뀐 tracking 갱신 1건이고, 001 심박 보충 묶음(`TrackingSupplement.HeartRate(heartRateSamples, intervals)`)으로 저장한다. 앱은 013 보충 알림(`HeartRateBackfillNotifications`)을 받아 `recalculate`를 부른다. `inRangeTimeRatio`, 평균, `completed`, `passed`는 바꾸지 않는다.

## 001 계약 1.1.0에서 쓰는 스키마

```yaml
# components/schemas — 원본은 001 openapi.yaml 1.1.0, Tracking.intervalSummary가 참조
IntervalSummary:
  type: object
  required: [variant, source, stageTargetPace, maxHeartRate, maxHeartRateEstimated, plannedWorkSegments, finishedWorkSegments, completed, fastAverageRatio, recoveryAverageRatio, judgeable, passed, adjustmentCount, adjustments, finishSuggestedAt, ruleVersion]
  properties:
    variant: {type: string, enum: [DEFAULT, WALK_RUN]}
    source: {type: string, enum: [PLACEMENT, USER_SELECTED]}
    stageTargetPace: {$ref: '#/components/schemas/PaceRange'}
    maxHeartRate: {type: [integer, 'null'], minimum: 1}
    maxHeartRateEstimated: {type: [boolean, 'null']}
    plannedWorkSegments: {type: integer, minimum: 1}
    finishedWorkSegments: {type: integer, minimum: 0}
    completed: {type: [boolean, 'null']}
    fastAverageRatio: {type: [number, 'null'], minimum: 0, maximum: 1}
    recoveryAverageRatio: {type: [number, 'null'], minimum: 0, maximum: 1}
    judgeable: {type: [boolean, 'null']}
    passed: {type: [boolean, 'null']}
    adjustmentCount: {type: integer, minimum: 0}
    adjustments:
      type: array
      items: {$ref: '#/components/schemas/IntervalAdjustment'}
    finishSuggestedAt: {type: [string, 'null'], format: date-time}
    ruleVersion: {type: string}
IntervalAdjustment:
  type: object
  required: [at, reason, signalId, segmentIndex, fromPace, toPace]
  properties:
    at: {$ref: '#/components/schemas/Instant'}
    reason: {type: string, enum: [FATIGUE, OVERLOAD]}
    signalId: {$ref: '#/components/schemas/Id'}
    segmentIndex: {type: integer, minimum: 0}
    fromPace: {anyOf: [{$ref: '#/components/schemas/PaceRange'}, {type: 'null'}]}
    toPace: {anyOf: [{$ref: '#/components/schemas/PaceRange'}, {type: 'null'}]}
```

001 `Interval.excludedReason`(1.1.0 코드 목록)에는 `PAUSED`, `SIGNAL_LOST`, `STOPPED_EXCLUDED`, `APP_GAP`, `UNFINISHED`를 쓴다. 여러 사유가 겹치면 이 순서의 첫 번째를 남긴다.
