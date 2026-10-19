# 달리기 기록 출력 계약 1.0.0

006이 종료 때 확정하는 001 `RunRecord` tracking 영역의 의미와, 이를 읽는 004·008·009·011·012·003이 믿어도 되는 보장을 적는다. 필드 정의는 001 [data-model.md](../../001-foundation/data-model.md) 5절과 [openapi.yaml](../../001-foundation/contracts/openapi.yaml) `Tracking`을 따른다. 서버 엔드포인트는 추가하지 않는다. tracking 영역은 001 `POST /me/runs:sync`로 올라간다.

## 쓰기 시점

| 시점 | 호출 | 동기화 |
| --- | --- | --- |
| 시작 버튼 | `RunRepository.start` (start 영역, runId 발급) | start mutation은 바로 outbox에 들어간다(001). |
| 10초 중간 저장·사건 | `RunRepository.appendTracking(runId, patch)` | 로컬 Room만 갱신. 진행 중 run의 tracking mutation은 보내지 않는다. |
| 종료 확정 | `RunRepository.finish(runId, TrackingResult)` | tracking 전체 snapshot 1건을 outbox에 넣고 `SyncCoordinator.requestSync(RUN_FINISHED)`. |
| 끝난 뒤 보충 | 013(심박 채우기), 007(심박 달성률 재계산) | 같은 tracking 영역 revision으로 갱신. 006 필드는 바꾸지 않는다. |

진행 중 run의 tracking을 보내지 않으려면 001 `SyncCoordinator`가 `endedAt == null`인 run의 tracking mutation을 보류해야 한다. 001 계약에 이 규칙이 없어 보강을 요청한다(아래 "001 보강 요청").

## 읽는 쪽 보장

| 읽는 쪽 | 쓰는 값 | 보장 |
| --- | --- | --- |
| 004 스테이지 인정 | `completed`, `durationGoalAchieved`, `maxContinuousMovingMs`, `trackingEndReason` | `completed`는 FR-039 축별 기준(인터벌은 007, 측정은 null). 한 번 저장한 뒤 바뀌지 않는다. `LOCATION_OFF`·`APP_EXIT`로 끝나도 그때까지 기준을 채웠으면 true다. |
| 009 결과·그래프 | `routePoints`, `splits`, `gapSplits`, `pauses`, `segments`, `goalCompletedAt`, `cadenceValid` | 그래프 배경 띠 원본: 자동·수동 일시정지는 `pauses`, 멈춤(판정 제외)·맞바람·신호 불량·앱 공백은 `segments`. 범위 안 시간 비율은 `pauses`와 `STOPPED_EXCLUDED`·`SIGNAL_LOSS`·`APP_GAP`을 뺀 시간으로 계산한다. `goalCompletedAt`이 있으면 그 시각까지만 판정한다. `cadenceValid=false`여도 통과 계산에 쓰지 않는다. |
| 008 피로 판정 | `cadenceSamples`, `pauses`, `segments`, `heartRateSamples`, GAP 계산 | 멈춘 구간은 006이 기록한 `STOPPED_EXCLUDED`를 그대로 쓴다. GAP는 `core/domain` `GapCalculator`(Minetti, `trackingRuleVersion`)를 같이 쓴다. |
| 003 측정 | `trackingEndReason`, `segments(SIGNAL_LOSS, APP_GAP)`, `movingMs`, `distanceMeters`, `routePoints.accuracyMeters` | 위치 정확도 나쁜 구간 비율은 `SIGNAL_LOSS` 길이 / 경과 시간으로 낸다. `APP_GAP`이 20초를 넘으면 측정은 그 앞에서 끝나 있다. |
| 011·012 | `trackingEndReason` | `START_FAILED` run은 거리 0·이동 0이다. 목록·연속 기록·XP에서 뺀다. |
| 013 | runId, `mode=PHONE_WATCH`의 `heartRateSamples`·`cadenceSamples` | 끊긴 구간은 빈 채로 둔다. 013이 `WATCH_RETRY`·`HEALTH_CONNECT`로 채운다. 케이던스는 채우지 않는다(006 FR-012 출처 혼합 금지). |

## 001 보강 요청 (contract 1.1.0, minor)

001 `Tracking`은 `additionalProperties: false`라 아래 선택 필드를 001 OpenAPI·Room에 먼저 넣어야 한다. 기존 필드 의미는 바꾸지 않는다.

```yaml
# components/schemas/Tracking.properties 추가 (required에는 넣지 않음)
segments:
  type: array
  items: {$ref: '#/components/schemas/TrackSegment'}
cadenceValid: {type: [boolean, 'null']}
completed: {type: [boolean, 'null']}
goalCompletedAt: {type: [string, 'null'], format: date-time}
trackingRuleVersion: {type: [string, 'null']}
intervalSummary:            # 007 소유, 007 contracts/interval-result.md
  anyOf: [{$ref: '#/components/schemas/IntervalSummary'}, {type: 'null'}]

# components/schemas 추가
TrackSegment:
  type: object
  required: [seq, kind, startedAt, endedAt, headingDegrees, headwindMps, announced]
  properties:
    seq: {type: integer, minimum: 0}
    kind: {type: string, enum: [SIGNAL_LOSS, STOPPED_EXCLUDED, HEADWIND, APP_GAP]}
    startedAt: {$ref: '#/components/schemas/Instant'}
    endedAt: {type: [string, 'null'], format: date-time}
    headingDegrees: {type: [number, 'null'], minimum: 0, exclusiveMaximum: 360}
    headwindMps: {type: [number, 'null'], minimum: 0}
    announced: {type: boolean}
```

같이 요청하는 규칙 변경:

1. `trackingEndReason` 코드 목록을 001에 적는다: `USER`, `GOAL`, `SAFETY_LIMIT`, `STOP`, `APP_EXIT`, `PERMISSION_REVOKED`, `LOCATION_OFF`, `START_FAILED`.
2. `SyncCoordinator`는 `endedAt == null`인 run의 tracking mutation을 보내지 않는다. start mutation은 그대로 보낸다.
3. 1.0.0 앱이 보낸 기록은 새 필드가 없으므로 null·빈 목록으로 읽는다.
