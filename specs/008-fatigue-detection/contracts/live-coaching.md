# 008 달리는 중 계약 1.0.0

006(기록·음성·메트로놈), 007(인터벌 조정), 009(기록 도전 추천 억제)가 008과 주고받는 값이다. 타입은 `core/domain/fatigue`에 둔 순수 Kotlin 공개 계약이며 아래 signature는 구현 코드가 아니다. 001 [android-interfaces.md](../../001-foundation/contracts/android-interfaces.md)의 의존 방향과 오류 표현을 따른다.

## 006 → 008: 입력

`FatigueSession.start(runId, context: FatigueContext)`, `onFrame(frame: LiveRunFrame)`, `onIntervalBoundary(interval: IntervalBoundary)`, `finish(): FatigueEvaluation`.

`LiveRunFrame`은 006이 5초마다 한 번 보낸다.

| 필드 | 타입 | 규칙 |
| --- | --- | --- |
| `at` | Instant | 프레임 시각. 단조 증가. |
| `movingMs`, `distanceMeters` | Long, Meters | 출발부터 누적. |
| `state` | `RUNNING` / `PAUSED_AUTO` / `PAUSED_MANUAL` / `STOPPED_EXCLUDED` | `STOPPED_EXCLUDED`는 자동 일시정지가 꺼졌을 때 006 FR-031이 찾은 멈춤. |
| `newRoutePoints` | List<RoutePoint> | 직전 프레임 이후 점. 001 타입. |
| `gapDistanceMeters?` | Meters | 직전 프레임 이후 GAP 환산 거리. 고도가 없으면 null. |
| `newCadenceSamples` | List<CadenceSample> | 001 타입. 권한 거절이면 항상 빈 목록. |
| `newHeartRateSamples` | List<HeartRateSample> | `WATCH_LIVE`만. 워치 없음이면 빈 목록. |
| `cadencePermission` | `GRANTED` / `DENIED` / `NOT_AVAILABLE` | |

`IntervalBoundary(index, kind: WARMUP/FAST/RECOVERY/COOLDOWN, startedAt, endedAt?)`는 007이 구간을 바꿀 때 006을 거쳐 전달한다.

## 008 → 006: 안내 요청

`FatigueSession.requests: Flow<CoachingRequest>`.

| 필드 | 타입 | 규칙 |
| --- | --- | --- |
| `requestId` | Id | 멱등 키. |
| `phraseKey`, `text` | String, String | `fatigue.cadence` / `fatigue.unstable` / `fatigue.overload` / `fatigue.walk` / `fatigue.stop`. 문구는 코치 규칙 원본 값. |
| `priority` | `STOP` > `OVERLOAD` > `FATIGUE` > `WALK` | 006 큐는 007 전환 안내 다음, 006 페이스 안내 앞에 둔다(007 FR-013). |
| `turnOnMetronome` | Boolean | `fatigue.cadence`만 true. 사용자가 이번 달리기에서 끈 경우 006은 켜지 않고 제안만 한다(006 FR-028). |
| `triggerSignalId` | Id | |
| `deadlineAt` | Instant | 신호 시각 + 10초. 이 시각까지 재생을 시작하지 못하면 006은 버리고 `Dropped`를 돌려준다. |

006은 `onSpoken(requestId, spokenAt)` 또는 `onDropped(requestId, reason)`로 결과를 돌려준다. 008은 `onSpoken`에서만 `VoiceLog`를 만들고, `onDropped`면 같은 원인을 다음 tick에 다시 평가한다. 90초 간격은 실제 발화 시각 기준이다.

"워치만" 기록은 `FatigueSession`을 만들지 않는다.

## 008 → 006 RN-04: 처음 1km 과강도

`FatigueSession.firstKmOverload: StateFlow<Boolean>`. 이동 거리 1000m 전에 `OVERLOAD` 신호가 열리면 true. 006은 "처음 1km는 참아요" 대신 "처음부터 너무 빨라요, 늦춰요"를 쓰고 로그는 006이 남긴다. 이 경우 008은 같은 신호로 `fatigue.overload`를 따로 말하지 않는다.

## 008 → 007·009: 신호 feed

`FatigueSignalFeed.observe(runId): StateFlow<SignalSnapshot>`.

| 필드 | 타입 | 쓰는 곳 |
| --- | --- | --- |
| `signals` | List<FatigueSignal> | 001 타입. 열린 신호 포함. |
| `latestEvent` | `Opened(signal)` / `Closed(signal)` / null | 007: `FATIGUE` 열림 → 다음 빠른 구간 목표 20초/km 완화(007 FR-024), `OVERLOAD` 열림 → 10초 안에 회복 구간 전환(007 FR-025). |
| `hasFatigueOrOverload` | Boolean | 009 RP-04: 달리기 중 한 번이라도 `FATIGUE`·`OVERLOAD`가 있었으면 true. 끝난 뒤에는 저장된 `fatigueSignals`로 같은 값을 계산한다. |

feed는 프로세스 안 상태이며 저장 원본은 001 `RunRecord.fatigueSignals`다. 달리기가 끝나면 feed를 닫는다.

## 변경 규칙

필드 추가는 minor, 필드 삭제·의미 변경은 major다. `phraseKey` 추가는 coach-rules 버전과 함께 올린다.
