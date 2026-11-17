# 러닝 기록 출력 계약 1.1.0

006이 종료 때 확정하는 001 `RunRecord` tracking 영역의 의미와, 이를 읽는 004·008·009·011·012·003이 믿어도 되는 보장을 적는다. 필드 정의는 001 계약 1.1.0([data-model.md](../../001-foundation/data-model.md) 5절, [openapi.yaml](../../001-foundation/contracts/openapi.yaml) `Tracking`)을 따른다. 서버 엔드포인트는 추가하지 않는다. tracking 영역은 001 `POST /me/runs:sync`로 올라간다.

## 쓰기 시점

| 시점 | 호출 | 동기화 |
| --- | --- | --- |
| 시작 버튼 | `RunStartWriter`: `RunRepository.start`(start 영역, runId 발급)와 `RunPolicy.initialRecord`가 돌려준 보충값을 한 Room 트랜잭션으로 저장 | start mutation은 바로 outbox에 들어간다(001). |
| 10초 중간 저장·사건 | `RunRepository.appendTracking(runId, patch)` | 로컬 Room만 갱신. 진행 중 run의 tracking mutation은 보내지 않는다. |
| 종료 확정 | `RunRepository.finish(runId, TrackingResult)` | tracking 전체 snapshot 1건을 outbox에 넣고 `SyncCoordinator.requestSync(RUN_FINISHED)`. 저장이 실패하면 `run_sessions`를 FINISHING으로 남기고 재시도한다(FR-004). |
| 결과 확정 | 009 `FinalizeRunResultUseCase` | DEM 고도로 `GapCalculator`를 다시 불러 `gapSplits`를 한 번 덮어쓴다. 실패하면 006 값을 그대로 둔다. |
| 끝난 뒤 보충 | 013(심박 채우기), 008(`fatigueEvaluation`) | 같은 tracking 영역 revision으로 갱신. 위 `gapSplits` 외의 006 필드는 바꾸지 않는다. |

진행 중 run의 tracking을 보내지 않는 규칙은 001 계약 1.1.0의 `SyncCoordinator` 규칙(`endedAt == null`인 run의 tracking mutation 보류)을 따른다.

## 006만 쓰는 값

- `segments`: 멈춤(판정 제외)·신호 불량·앱 공백 구간은 006이 감지해 쓰고(맞바람 `HEADWIND`는 2026-11-16부터 새로 쓰지 않고 이전 기록 읽기용, FR-035), 008·009·003은 읽기만 한다. 서버나 다른 spec이 멈춘 구간을 다시 찾지 않는다.
- `completed`(FR-039): 006이 종료 확정 때 쓴다. 측정은 null을 쓴다.
- `maxContinuousDistanceMeters`(FR-038): 거리 버티기의 최장 연속 거리다. 이동이 확인된 거리만 중간 저장과 종료에 함께 쓴다. 멈춤·재개 판정 대기 중 거리는 보류하고, 멈춤으로 확정된 구간의 GPS 잡음은 포함하지 않는다. 재시작 후 마지막 저장 지점에서 닫을 때도 이 저장값으로 완료 여부를 판단하며 총 거리로 대체하지 않는다. 그 밖의 러닝은 null이다. 001 계약 1.6.0 필드를 사용한다.
- `gapSplits`: 006이 기기 고도(기압계 우선, 없으면 GNSS)로 계산한 잠정값이다. 확정값은 009가 쓴다(위 표). 어느 값인지는 009가 `report.gapSource`(`DEM` / `DEVICE` / `NONE`)에 남긴다.

## 읽는 쪽 보장

| 읽는 쪽 | 쓰는 값 | 보장 |
| --- | --- | --- |
| 004 스테이지 인정, 012 XP | `completed`, `durationGoalAchieved`, `maxContinuousMovingMs`, `trackingEndReason` | `completed`는 FR-039 축별 기준(측정은 null). 한 번 저장한 뒤 바뀌지 않는다. `LOCATION_OFF`·`APP_EXIT`로 끝나도 그때까지 기준을 채웠으면 true다. |
| 009 결과·그래프 | `routePoints`, `splits`, `gapSplits`, `pauses`, `segments`, `goalCompletedAt`, `cadenceValid` | 그래프 배경 띠 원본: 일시정지는 `pauses`, 멈춤(판정 제외)·신호 불량·앱 공백은 `segments`(맞바람 띠와 `HEADWIND` 저장은 2026-11-16 폐기). 범위 안 시간 비율은 `pauses`와 `STOPPED_EXCLUDED`·`SIGNAL_LOST`·`APP_GAP`을 뺀 시간으로 계산한다. `goalCompletedAt`이 있으면 그 시각까지만 판정한다. `cadenceValid=false`여도 통과 계산에 쓰지 않는다. `gapSplits`는 잠정값이라 009가 DEM으로 다시 계산할 수 있다. |
| 008 피로 판정 | 달리는 중 `RunSessionReader.samples`(`liveGap` 포함), 끝난 뒤 `cadenceSamples`, `pauses`, `segments`, `heartRateSamples` | 멈춘 구간은 006이 기록한 `STOPPED_EXCLUDED`를 그대로 쓴다. GAP는 006 샘플의 `liveGap`을 쓰고 계산식을 따로 두지 않는다(`core/domain/tracking/gap/GapCalculator`, `trackingRuleVersion`). |
| 003 측정 | `trackingEndReason`, `segments(SIGNAL_LOST, APP_GAP)`, `movingMs`, `distanceMeters`, `routePoints.accuracyMeters` | 위치 정확도 나쁜 구간 비율은 `SIGNAL_LOST` 길이 / 경과 시간으로 낸다. `APP_GAP`이 20초를 넘으면 측정은 그 앞에서 끝나 있다. 20초 이하 `APP_GAP`은 연속을 끊지 않지만 그 시간은 이동 시간에 들어가지 않는다. |
| 011·012 | `trackingEndReason` | `START_FAILED` run은 거리 0·이동 0이다. 목록·연속 기록·XP에서 뺀다. |
| 013 | runId, `mode=PHONE_WATCH`의 `heartRateSamples`·`cadenceSamples` | 끊긴 구간은 빈 채로 둔다. 013이 `WATCH_RETRY`·`HEALTH_CONNECT`로 채운다. 케이던스는 채우지 않는다(006 FR-012 출처 혼합 금지). |

## 001 계약 1.1.0에서 쓰는 필드

001 1.1.0에 들어간 선택 필드다. 정의 원본은 001 openapi.yaml이고, 아래는 006이 기대하는 형태를 확인용으로 적은 것이다.

```yaml
# components/schemas/Tracking.properties (선택 필드)
segments:
  type: array
  items: {$ref: '#/components/schemas/TrackSegment'}
cadenceValid: {type: [boolean, 'null']}
completed: {type: [boolean, 'null']}
goalCompletedAt: {type: [string, 'null'], format: date-time}
trackingRuleVersion: {type: [string, 'null']}

TrackSegment:
  type: object
  required: [seq, kind, startedAt, endedAt, headingDegrees, headwindMps, announced]
  properties:
    seq: {type: integer, minimum: 0}
    kind: {type: string, enum: [SIGNAL_LOST, STOPPED_EXCLUDED, HEADWIND, APP_GAP]} # HEADWIND는 2026-11-16부터 새로 쓰지 않음(이전 기록 읽기용)
    startedAt: {$ref: '#/components/schemas/Instant'}
    endedAt: {type: [string, 'null'], format: date-time}
    headingDegrees: {type: [number, 'null'], minimum: 0, exclusiveMaximum: 360}
    headwindMps: {type: [number, 'null'], minimum: 0}
    announced: {type: boolean}
```

같이 쓰는 001 1.1.0 규칙:

1. `trackingEndReason` 코드 목록: `USER`, `GOAL`, `SAFETY_LIMIT`, `STOP`, `APP_EXIT`, `PERMISSION_REVOKED`, `LOCATION_OFF`, `START_FAILED`.
2. `SyncCoordinator`는 `endedAt == null`인 run의 tracking mutation을 보내지 않는다. start mutation은 그대로 보낸다.
3. `RunStart.autoPause`: (2026-11-06 자동 일시정지 제거로 삭제. `run_sessions.autoPauseEnabled`도 지웠다)
4. 1.0.0 앱이 보낸 기록은 새 필드가 없으므로 null·빈 목록으로 읽는다.
