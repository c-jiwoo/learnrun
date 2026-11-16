# 006 데이터 모델

001 [data-model.md](../001-foundation/data-model.md)의 `RunRecord`(5절)와 `RunStartSnapshot`(6절)을 그대로 쓴다. 여기서는 006이 만드는 로컬 상태, 001 필드에 쓰는 규칙, 001 계약에 더해야 할 필드만 적는다. 타입 표기(`Id`, `Instant`, `DurationMs`, `Meters`, `Pace`, `PaceRange`)는 001을 따른다.

## 1. 진행 중 러닝 — RunSession

저장: Room `run_sessions`(로컬 전용, 동기화 안 함). PK/FK `runId` → `runs.id`. 휴대폰에 `state ∈ {PREPARING, RUNNING, PAUSED, FINISHING}`인 행은 최대 1개다. 종료 처리가 끝나면 행을 지운다.

| 필드 | 타입 | 규칙 |
| --- | --- | --- |
| runId | Id | 001 `RunRepository.start`가 발급한 값. 이어 달리기·재전송에서도 같은 값(FR-037). |
| policy | `STAGE` / `ASSESSMENT` | `runs.kind`에서 정한다. ASSESSMENT는 003 `RunPolicy`를 붙인다. |
| mode | RunMode | `PHONE` 또는 `PHONE_WATCH`. `WATCH`(워치만)는 2026-11-16 폐기돼(S15P31E104-622) 이전 기록 읽기용으로만 남는다. |
| state, pauseKind | 아래 상태, `MANUAL`? | PAUSED일 때만 pauseKind 필수(2026-11-06 자동 일시정지 제거로 `AUTO`는 없다). 종료 저장이 실패하면 FINISHING으로 남아 다음 실행 때 다시 확정한다. |
| startedAt, startElapsedNanos, bootCount | Instant, Long, Int | 시각 변환 기준(research 3절). |
| lastCheckpointAt, lastCheckpointElapsedNanos | Instant, Long | 10초마다 갱신. 복구 공백 계산에 쓴다. |
| elapsedMs, movingMs | DurationMs | 0 ≤ moving ≤ elapsed. 일시정지와 `APP_GAP`은 moving에서 뺀다. `STOPPED_EXCLUDED`는 elapsed에만 남고 moving에서는 뺀다(FR-031, `RunEngine`의 `movingMs`는 멈춘 동안 늘지 않음). 판정에서도 빠진다. |
| distanceMeters | Meters | 채택 점 거리 합. 신호 불량 구간은 메우지 않는다. |
| currentContinuousMs, maxContinuousMovingMs | DurationMs, DurationMs? | 시간 축 스테이지 러닝만 값이 있다(FR-038). |
| currentContinuousDistanceMeters, maxContinuousDistanceMeters | Meters? | 거리 버티기 여정의 현재·최장 연속 거리. 이동이 확인된 거리만 저장하며 멈춤·재개 판정 대기 중 거리는 저장하지 않는다. 일시정지·멈춤·일반 러닝 앱 공백에서 현재 구간을 끝내며 최장은 보존한다. 001이 만든 Room 24 컬럼을 사용한다. |
| durationGoalAchieved, goalCompletedAt | Boolean?, Instant? | 한 번 true·값이 들어가면 바뀌지 않는다. |
| nextSplitIndex, lastPointSeq, lastCadenceSeq | Int | 다음 저장 위치. seq는 0부터, 중복 금지. |
| stepCounterBase | Double? | 시작 시 `TYPE_STEP_COUNTER` 값. 센서·권한이 없으면 null. |
| cadenceSource | `PHONE` / `WATCH`? | 한 러닝에서 바뀌지 않는다(FR-012). 케이던스를 못 재면 null. |
| paceCoachState | JSON | 확정 상태, phraseKey별 마지막 실제 발화 시각, 공통 안내 간격, 처음 1km 발화 여부, 음소거, 느림 안내 여부, 열린 피로 신호 id를 보존한다(`tracking-4`, S15P31E104-544). 미재생 요청과 흔들림 창은 저장하지 않고 복구 뒤 유효한 페이스를 새로 확인한다. tracking-3의 느림 안내는 개별 시각이 없으면 마지막 페이스 안내 시각을 보수적으로 이관한다. JSON 내부 상태만 확장하며 DB·API 저장 필드는 추가하지 않는다. |
| metronome | `{enabled, targetSpm, targetSource: RECENT/DEFAULT, userTurnedOff}` | targetSpm 120~220. userTurnedOff는 이번 러닝에서 사용자가 직접 끈 적이 있으면 true(FR-028). |
| policyState | JSON? | `RunPolicy`가 소유. |
| warnings | `{batteryLow:Boolean, pauseLong:Boolean, noCadence:Boolean}` | 한 번만 알리는 안내의 발화 여부. |
| ruleVersion | String | `tracking-1`처럼 `TrackingRuleConfig` 버전. |

### 상태 전이

```text
PREPARING ──첫 위치 수신·FGS 시작──▶ RUNNING
PREPARING ──FGS 시작 실패──────────▶ FINISHING(START_FAILED)
RUNNING ──수동 일시정지──▶ PAUSED(MANUAL) ──재개──▶ RUNNING
RUNNING|PAUSED ──종료 길게 누르기──▶ FINISHING(USER)
PAUSED ──알림 뒤 30분 더 무반응(일시정지 총 60분)──▶ FINISHING(PAUSE_TIMEOUT, endedAt=일시정지 시작)
RUNNING ──003 목표·안전 상한·멈춤 20초──▶ FINISHING(GOAL|SAFETY_LIMIT|STOP)
RUNNING|PAUSED ──위치 서비스 꺼짐──▶ FINISHING(LOCATION_OFF)
RUNNING|PAUSED ──프로세스 종료──▶ (행이 남음) ──앱 실행──▶ 복구 판단
    복구 판단 ──이어 가기──▶ RUNNING (APP_GAP 구간 추가)
    복구 판단 ──안 이어 감·측정 공백 20초 초과·24시간──▶ FINISHING(APP_EXIT)
    복구 판단 ──위치 권한 없음──▶ FINISHING(PERMISSION_REVOKED)
FINISHING ──tracking 확정·outbox 추가──▶ (행 삭제) ──▶ 009 결과 화면
```

멈춤은 상태를 바꾸지 않고 `STOPPED_EXCLUDED` 구간만 연다(2026-11-06 자동 일시정지 제거). 신호 불량도 상태를 바꾸지 않는다. 화면에는 `RUNNING` 아래 보조 플래그(`stopped`, `signalLost`)로 보여 준다.

## 2. 기록 구간 — TrackSegment (001 계약 1.1.0)

저장: 001 1.1.0 Room `run_segments`(runId FK, `(runId, seq)` unique, 001이 만든다). 서버는 `tracking.segments` JSONB. 001 계약 1.1.0의 `Tracking.segments`이고 wire 형식은 [contracts/run-record-output.md](contracts/run-record-output.md). 이 구간을 쓰는 곳은 006 하나이고 008·009·003은 읽기만 한다.

| 필드 | 타입 | 규칙 |
| --- | --- | --- |
| seq | Int | 0부터, 시작 시각 순. |
| kind | `SIGNAL_LOST` / `STOPPED_EXCLUDED` / `HEADWIND` / `APP_GAP` | 신호 불량(FR-007), 멈춤(FR-031), 맞바람(FR-035, 2026-11-16부터 새로 쓰지 않음. 이전 기록 읽기용), 앱 종료 공백(FR-005). `APP_GAP`은 이동 시간·거리에 넣지 않는다. 일반 러닝에서는 연속 구간을 끊고, 측정에서 20초 이하면 연속을 끊지 않되 공백 시간은 연속 시간에 더하지 않는다. |
| startedAt, endedAt | Instant, Instant? | 시작 ≤ 끝. 종료 확정 때 열린 구간은 `endedAt`으로 닫는다. |
| headingDegrees, headwindMps | Double?, Double? | HEADWIND만(이전 기록 읽기용, 2026-11-16부터 새로 쓰지 않음). 방위 [0,360), 맞바람 성분 ≥ 0. |
| announced | Boolean | 이 구간에서 안내를 말했는지. 이전 기록의 HEADWIND는 3분 반복 금지로 false일 수 있다. |

같은 kind끼리는 겹치지 않는다. 다른 kind는 겹칠 수 있다(예: 이전 기록의 맞바람 중 신호 불량). 일시정지는 001 `pauses`에만 두고 여기에 중복 기록하지 않는다.

## 3. 안내 문구 종류 — VoiceCue

저장: 코드 상수 + core:domain `TrackingPhrases`(`PhraseSource`, 001 `CoachPhraseSources.ALL`에 등록)의 문구. `checkCoachPhrases`가 이 문구를 검사한다. `shared/coach/coach-rules.json`은 규칙 원본이라 문구를 넣지 않는다. 표를 만들지 않는다. 발화 결과만 001 `voiceLogs`에 남는다.

| phraseKey | 문구(요지) | 우선순위 | 최소 반복 | 만료 |
| --- | --- | --- | --- | --- |
| `tracking.location_lost` | 위치를 확인할 수 없어 기록을 멈췄어요 | 0 안전 | — | 10초 |
| `assessment.*` | 003 문구(시작·목표 도달·안전 상한) | 0 안전 | — | 10초 |
| `fatigue.*` | 008 상태 안내 | 2 | 008이 관리 | 008이 정함(신호 판정 뒤 10초) |
| `pace.first_km` / `pace.first_km_overload` | 초반에는 조금 천천히 달리세요 / 처음부터 너무 빨라요, 속도를 줄이세요 | 3 | 60초 | 7초, 상태가 바뀌면 버림 |
| `pace.fast` / `pace.in_range` / `pace.sway` | 속도를 조금 줄이세요 / 좋아요, 지금 속도를 유지하세요 / 일정한 속도로 달리세요 | 3 | 60초 | 7초, 상태가 바뀌면 버림 |
| `split.km` | N킬로 구간 페이스와 남은 시간(거리) | 3 | — | 없음, 재생 직전 다시 만듦 |
| `goal.completed` | 목표를 달성해서 러닝을 마칠게요 | 3 | 러닝당 1회 | 10초 |
| `cadence.unavailable` | 이번에는 케이던스를 기록할 수 없어요 | 4 | 러닝당 1회 | 10초 |
| `wind.headwind` | 지금은 맞바람이 불어요 | 4 | 3분 | 10초 |
| `battery.low` | 배터리 안내 | 4 | 러닝당 1회 | 10초 |
| `rest.warning` | 30초 넘게 멈추면 러닝을 마쳐요(버티기, FR-044) | 0 | 쉬는 구간마다 1회 | 10초, 다시 움직이면 버림 |
| `rest.timeout` | 오래 멈춰서 러닝을 마칠게요(버티기, FR-044) | 0 | 러닝당 1회 | 10초 |
| `goal.countdown.N` | 숫자만(FR-043 목표 10초, FR-044 자동 종료 5초) | 3(자동 종료는 0) | — | 1초, 지난 숫자는 버림 |
| `metronome.cadence_drop` | 발걸음이 느려졌어요, 박자에 맞춰 달리세요 | 2(008 소유) | 008이 관리 | 008이 정함(신호 판정 뒤 10초) |

느림(`SLOW`)은 게이지에만 보이고 문구가 없다. `goalCompletedAt`이 생긴 뒤에는 `pace.*`·`split.km`을 요청하지 않는다(spec FR-018·025, 2026-10-20 clarify).

## 4. 메트로놈 설정 — MetronomeSetting

`RunSession.metronome`에 들어 있다. 별도 표 없음. 목표 케이던스 계산 입력은 001 `runs`의 `cadenceSamples`·`cadenceValid`·`mode`이며 결과를 다시 쓰지 않는다. 기본 상태는 꺼짐이다.

## 5. 001 RunRecord에 쓰는 값

006은 001 `RunRepository.appendTracking`(10초 중간 저장)과 `finish`(종료 확정)로 tracking 영역만 쓴다. start 영역은 `RunRepository.start`가 만들고 이후 바꾸지 않는다(FR-037).

| 001 필드 | 006 규칙 |
| --- | --- |
| `endedAt` | FINISHING 진입 시각. APP_EXIT·PERMISSION_REVOKED는 마지막 저장 시각. |
| `elapsedMs`, `movingMs` | RunSession 값. |
| `maxContinuousMovingMs`, `durationGoalAchieved` | 시간 축 스테이지 러닝만. 그 외 null. |
| `distanceMeters`, `averagePaceSecPerKm` | 거리 0이거나 채택 점이 없으면 평균 페이스 null. |
| `routePoints` | 수신한 모든 점(정확도 나쁜 점 포함). 거리 계산에서 뺀 점도 `accuracyMeters`로 알 수 있다. 버린 점(시간 역전·속도 초과)은 저장하지 않는다. |
| `splits`, `gapSplits` | 1km + 마지막 잔여. `gapSplits`는 기기 고도로 계산한 잠정값이고 009가 DEM 고도로 같은 `GapCalculator`를 불러 덮어쓸 수 있다. GAP 계산 불가(고도 없음)면 `gapSplits=[]`. |
| `cadenceSamples`, `stepCount` | 5초 간격. 권한·센서 없음은 `[]`·null. 워치 끊김 구간과 무효 판정에서 빼는 구간(일시정지·멈춤·신호 불량)은 비운다. 이어 달리기 때 남은 표본만으로 무효 판정을 다시 세운다. |
| `pauses` | `MANUAL`만 쓴다(2026-11-06 자동 일시정지 제거, 저장돼 있던 `AUTO`는 001에서 `MANUAL`로 옮겼다). 열린 pause는 종료 때 닫는다. |
| `weather` | 005가 시작 때 넣은 값. 006은 읽기만 한다. |
| `heartRateSamples` | 휴대폰+워치에서 013 실시간 값(`WATCH_LIVE`). 휴대폰만은 null. |
| `voiceLogs` | 실제 재생한 발화만. 008 발화도 같은 큐를 거쳐 여기 남는다. |
| `completed` | FR-039 완료 여부. 006이 종료 확정 때 쓴다. 측정은 null. |
| `trackingEndReason` | 아래 코드 중 하나. |

`trackingEndReason` 코드: `USER`, `GOAL`, `SAFETY_LIMIT`, `STOP`(003 멈춤 20초), `APP_EXIT`, `PERMISSION_REVOKED`, `LOCATION_OFF`, `START_FAILED`. 003 `MeasurementResult.endReason`은 이 값에서 `LOCATION_OFF`→`PERMISSION_REVOKED`, `START_FAILED`→측정 없음으로 옮긴다(003 소유).

## 6. 001 계약 1.1.0에서 쓰는 필드

001 1.0.0 `Tracking`에 없어 1.1.0(minor)에서 선택 필드로 들어간 값이다. 상세 wire 형식은 [run-record-output.md](contracts/run-record-output.md).

| 필드 | 타입 | 이유 |
| --- | --- | --- |
| `segments` | List<TrackSegment> | 신호 불량·멈춤(판정 제외)·앱 공백(맞바람은 2026-11-16부터 저장하지 않음)을 008·009·003이 같은 구간으로 읽어야 한다(FR-007·FR-031·FR-035, 009 FR-024). |
| `cadenceValid` | Boolean? | FR-013 "케이던스 무효" 표시. 케이던스를 못 쟀으면 null. |
| `completed` | Boolean? | FR-039 완료 여부. 측정은 null(003 유효 기준 사용). |
| `goalCompletedAt` | Instant? | 목표를 채운 뒤 계속 달린 경우 판정 구간 끝(spec FR-025). |
| `trackingRuleVersion` | String | 필터·멈춤 감지·GAP 규칙 버전. 같은 샘플의 재계산 재현(003 FR-010)에 필요하다. |
