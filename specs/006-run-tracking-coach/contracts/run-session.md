# RunSession 계약 1.3.0

1.3.0(2026-10-29): 006 달리기 화면이 `policyView`를 그리는 위치(정책 slot 배치)를 적는다. 인터페이스 타입은 바뀌지 않는다.

1.2.0(2026-10-22): 005 US3 GPS 인계를 위해 시작 성공에 해당 추적 구독의 OS 위치 요청 등록 완료 확인을 포함한다. 요청·응답 타입은 유지한다.

진행 중 달리기의 상태를 읽고 조작하는 `core/domain/tracking` 공개 인터페이스다. 007·008·013·003과 006 화면이 쓴다. 001 [android-interfaces.md](../../001-foundation/contracts/android-interfaces.md)의 표현 규칙(`Flow`, `suspend` + `DomainResult`, 주입한 `Clock`)을 따른다. 아래 signature는 계약이며 구현 코드가 아니다.

## 읽기 — RunSessionReader

| 멤버 | 타입 | 설명 |
| --- | --- | --- |
| `snapshot` | `StateFlow<RunSessionSnapshot?>` | 진행 중 달리기가 없으면 null. 1초마다, 그리고 상태가 바뀔 때 갱신한다. |
| `events` | `SharedFlow<RunEvent>` | 지난 이벤트를 다시 주지 않는다(replay 0). 놓치면 안 되는 값은 snapshot에도 있다. |
| `samples` | `SharedFlow<RunSample>` | 채택한 1Hz 샘플. 008 판정 입력(008이 이 Flow를 받아 5초 묶음으로 바꾸는 어댑터를 만든다). buffer 120. 느린 구독자 때문에 buffer가 차면 그동안 들어온 새 샘플을 버리고, 다시 넣을 수 있게 되면 버린 개수를 `RunEvent.SamplesDropped`로 낸다(SharedFlow는 어느 구독자가 밀렸는지 알려 주지 않아 오래된 것부터 버리면서 버린 수를 셀 수 없다). |

`RunSessionSnapshot`

| 필드 | 타입 | 비고 |
| --- | --- | --- |
| runId, kind, mode | Id, RunKind, RunMode | 001 값. |
| state | `PREPARING / RUNNING / PAUSED / FINISHING` | [data-model.md](../data-model.md) 1절 전이. |
| pauseKind | `AUTO / MANUAL`? | PAUSED일 때만. |
| stopped, signalLost | Boolean | 자동 일시정지 꺼짐 상태의 멈춤, 신호 불량. RUNNING 보조 플래그. |
| elapsedMs, movingMs, distanceMeters | Long, Long, Double | |
| currentPaceSecPerKm, averagePaceSecPerKm | Double?, Double? | 멈춤·신호 불량·거리 0이면 null. |
| paceState | `SLOW / IN_RANGE / FAST`? | 목표 페이스가 없으면 null. 10초 확정 전 값이 아니라 확정 상태다. |
| targetPace | PaceRange? | 지금 적용 중인 범위. 인터벌은 007이 구간마다 바꾼 값. |
| cadenceSpm, cadenceSource | Double?, `PHONE / WATCH`? | |
| heartRateBpm | Int? | 휴대폰+워치에서 최근 5초 안 값. |
| remaining | `Remaining.Time(ms) / Remaining.Distance(m) / null` | FR-002. 시간 축은 현재 연속 구간 기준, 달성 뒤 0. |
| goalCompleted | Boolean | FR-039 기준을 한 번이라도 채웠는지. |
| currentSplitIndex | Int | 0부터. |
| firstKilometer | Boolean | 거리 1km 전. |
| metronome | `{enabled, targetSpm}` | |
| policyView | PolicyView? | 정책별 화면 값. 007은 `IntervalView`(구간 종류·남은 시간·n/N·목표 범위). |

`RunEvent` 종류: `Started`, `Paused(kind)`, `Resumed`, `StoppedExcludedStarted/Ended`, `SignalLost/Recovered`, `SplitCompleted(index, paceSecPerKm, gapless)`, `PaceStateConfirmed(state)`, `GoalCompleted`, `HeadwindEntered/Left`, `LocationUnavailable`, `Finishing(reason)`, `Finished(runId)`, `SamplesDropped(count)`.

`RunSample` — 1초에 하나. 일시정지 중에도 나온다(`excluded=true`).

| 필드 | 타입 | 비고 |
| --- | --- | --- |
| at | Instant | `startedAt` + elapsedRealtime 차이(FR-011). |
| elapsedMs, movingMs | Long, Long | snapshot과 같은 계산. |
| distanceMeters | Double | 채택 거리 누적. |
| speedMps, paceSecPerKm | Double?, Double? | Doppler 5초 EMA. 멈춤·신호 불량이면 null. |
| liveGap | `LiveGap?` | `{gapPaceSecPerKm: Double, grade: Double, altitudeSource: BAROMETER / GNSS}`. `GapCalculator`로 최근 수평 30m 이상 창에서 계산, 경사 ±0.25 자름. 고도가 없거나 창이 30m 미만이면 null. 실시간 안내에는 쓰지 않고 008 판정 입력이다. |
| heartRateAt, heartRateTrusted, heartRateSource | Instant?, Boolean, HeartRateSource | 008용 실제 심박 측정 시각·신뢰 여부·출처. 화면에 마지막 값이 유지돼도 같은 측정 시각은 한 번만 센다. |
| cadenceSpm, cadenceSource | Double?, `PHONE / WATCH`? | 마지막 5초 계산값. |
| heartRateBpm | Int? | 휴대폰+워치에서 최근 5초 안 값. |
| altitudeMeters | Double? | 평활한 기기 고도. |
| excluded, excludedReason | Boolean, `PAUSED_MANUAL / PAUSED_AUTO / STOPPED_EXCLUDED / SIGNAL_LOST / null` | 판정에서 뺄 초인지와 그 이유. 같은 초에 여럿이면 앞 순서가 우선. |
| policyTag | String? | 정책이 붙이는 표시. 007은 `WARMUP:0`, `FAST:n`, `RECOVERY:n`, `COOLDOWN:0`, `AFTER`. STAGE·ASSESSMENT는 null. |
| paceState | `SLOW / IN_RANGE / FAST`? | 그 초의 확정 상태. |

## 명령 — RunSessionController

| signature | 설명 |
| --- | --- |
| `suspend fun start(request: RunStartRequest): DomainResult<Id>` | 005 시작 버튼(005 `PreRunStartRequestFactory`가 요청을 만든다)·003 측정 시작. 001 `StageRepository.prepareStart` → `RunRepository.start`와 `RunPolicy.initialRecord` 결과를 한 Room 트랜잭션으로 저장 → FGS 시작. 진행 중 run이 있으면 `Validation`. `PHONE_WATCH`이고 013 `WatchMeasurementStarter`가 주입돼 있으면 저장 전에 `confirm`을 불러 돌려받은 요청으로 시작한다. 013이 `PHONE`으로 바꿨으면 스냅샷 `watchStartFailed`를 켜 화면이 한 번 알린다(013 FR-012). 최대 10초 기다린다. 확인 뒤 시작이 실패하거나 취소되면 `abort`로 워치 측정을 멈춘다. 앱을 다시 띄운 뒤 PHONE_WATCH run을 이어 가면 `reattach`, 이어 가지 않고 닫으면 `abort`를 부른다. |
| `suspend fun pause()` / `resume()` | 수동 일시정지·재개. 알림 action도 같은 명령을 쓴다. |
| `suspend fun finish(reason: FinishReason = USER)` | 종료. 길게 누르기 판정은 화면 책임. 일시정지 방치 자동 종료(FR-032)는 엔진이 `PAUSE_TIMEOUT`으로 직접 부르고 `endedAt`을 일시정지 시작 시각으로 둔다. 001 `TrackingEndReason`에 맞는 값이 생기기 전까지 기록에는 `USER`로 남긴다. |
| `suspend fun setMetronome(enabled: Boolean)` | 사용자 조작. false면 `userTurnedOff=true`. |
| `suspend fun recover(decision: RecoveryDecision)` | 복구 화면 응답(`RESUME` / `FINISH`). |
| `fun observeRecovery(): Flow<RecoveryPrompt?>` | 앱 실행 때 복구할 세션이 있으면 값. 013의 "워치만" 결과 화면보다 먼저 보여 준다(013 FR-026). |

`RunStartRequest`는 001 `StartRequest`에 `policy`와 `policyInput`(007은 `IntervalPlan`)을 더한 것이다. 시작 버튼 연결은 005가 맡고, 006은 이 명령만 제공한다. 워치 실시간 연결은 `mode=PHONE_WATCH`일 때 013이 `RunEvent.Started`를 보고 시작한다.

## 확장점 — RunPolicy

003(`ASSESSMENT`)과 007(`INTERVAL`)이 구현하고 Hilt `@IntoMap`(key = policy)으로 등록한다. `STAGE` 기본 정책은 006이 갖는다. 엔진은 1초마다, 그리고 이벤트마다 정책을 호출한다. 정책은 순수 함수로 짜고 시간은 인자로 받는다.

| signature | 설명 |
| --- | --- |
| `fun initialRecord(input: PolicyInput, start: RunStartSnapshot): RecordSupplement?` | 시작 때 한 번, run 생성과 같은 Room 트랜잭션에 넣을 기록 보충값. 007은 계획 `intervals`와 `intervalSummary` 구성 정보를 돌려준다. 기본 구현은 null. |
| `fun initialState(input: PolicyInput, start: RunStartSnapshot): PolicyState` | 시작 때 한 번. 직렬화해 `run_sessions.policyState`에 저장한다. |
| `fun onTick(state, tick: EngineTick): PolicyDecision` | `EngineTick` = 이동 시간·거리·일시정지 여부·멈춤 지속 시간(`MotionDetector`, 자동 일시정지 설정과 관계없이 채움)·최근 샘플. |
| `fun onEvent(state, event: RunEvent): PolicyDecision` | |
| `fun onExternalSignal(state, signal: FatigueSignal): PolicyDecision` | 008 신호(007만 사용). 엔진이 008이 공개한 `SharedFlow<FatigueSignal>`(001 타입)을 구독해 넘긴다. |
| `fun finalize(state, tracking: TrackingDraft, reason): PolicyResult` | 종료 때 tracking 보충값(007은 `intervals`·구간 결과, 003은 측정값)과 `completed`. |

`PolicyDecision`은 아래 값의 조합이다.

| 값 | 엔진 동작 |
| --- | --- |
| `targetPace: PaceRange?` | 페이스 상태 판정 기준을 바꾼다. null이면 페이스 안내를 끈다. |
| `paceCues: Set<PaceCue>` | 이번 구간에서 켤 페이스 안내(`FIRST_KM`, `FAST`, `IN_RANGE`, `SWAY`). 007 회복·워밍업·쿨다운은 빈 집합. |
| `voice: List<GuidanceRequest>` | [voice-guidance.md](voice-guidance.md) 큐로 보낸다. |
| `finish: FinishReason?` | 003 목표 도달·안전 상한·멈춤 20초. 확인 없이 종료한다. |
| `suggestFinish: Boolean` | 화면에 종료 제안 카드. 엔진은 종료하지 않는다(007 FR-026). |
| `view: PolicyView?` | 화면 표시값. |
| `wakeAtMovingMs: Long?` | 다음 1초 tick 전에 다시 불러야 할 이동 시간. 엔진은 `elapsedRealtime` 기준 coroutine 타이머로 그 시점에 `onTick`을 한 번 더 부른다. 007 구간 전환을 ±2초 안에 맞추는 데 쓴다. |
| `disableCues: Set<TrackingCue>` | 이번 달리기에서 끌 006 기본 안내(`GOAL_COMPLETED` 등). 007은 인터벌 중 `GOAL_COMPLETED`를 끈다. |
| `state: PolicyState` | 다음 상태. 엔진이 중간 저장한다. |

정책은 `RunSessionController`를 직접 부르지 않는다. 일시정지 동안 엔진은 `onTick`의 이동 시간을 늘리지 않으므로, 이동 시간 기준으로 동작하는 정책(007 구간 타이머)은 따로 멈출 필요가 없다.

## 화면 — 정책 slot 배치

006 `RunScreen`은 `policySlot: @Composable (PolicyView) -> Unit`을 받고, 앱(`RunPolicySlot`)이 정책별 화면 조각을 꽂는다. 006은 다른 feature 모듈을 참조하지 않는다. 목표 달성(`GOAL`)·종료 확인(`END`)·위치 끊김(`LOST`) 화면이면 아래 카드 대신 그 화면 카드를 그린다. 측정 달리기(`policyView`가 `AssessmentHudState`이고 `assessmentSlot`이 있음)는 `policySlot`을 쓰지 않고 `assessmentSlot`과 보조 지표 카드를 그린다.

달리는 중·멈춤 카드는 위에서부터 다음 순서로 쌓는다.

| 상태 | 기본(`policyView` 없음 또는 인터벌 아님) | 인터벌(`policyView`가 007 `IntervalView`) |
| --- | --- | --- |
| 달리는 중 | `policySlot`(값이 있으면) → 남은 시간·거리 카드 → 페이스 카드 → 보조 지표 6칸(평균 페이스·거리·케이던스 / 경과 시간·최고 연속·심박) | `policySlot`(구간 카드) → 페이스 카드 → 보조 지표(평균 페이스·거리·케이던스, 심박 값이 있으면 심박) 위에 다음 구간 한 줄 |
| 멈춤(`PAUSED`) | 멈춤 카드 → 멈춤 안내 → 멈춤 보조 지표(거리·평균 페이스·경과 시간). `policySlot`은 그리지 않는다 | 멈춤 카드를 쓰지 않고 `policySlot`(구간 카드) → 다음 구간 한 줄이 붙은 보조 지표. 페이스 카드만 뺀다 |

- 인터벌이면 `policySlot`이 남은 시간 카드 자리를 대신한다. 남은 시간·몇 번째/전체·목표 심박은 구간 카드가 보이고, 빠른 구간 목표 페이스 범위는 006 페이스 카드가 `targetPace`로 보인다.
- 지도 머리 말풍선은 멈춤·자동 멈춤·목표 달성·위치 끊김이 아니면 인터벌일 때 "구간 이름 n / N"(`IntervalView.label`·`index`·`total`)을, 아니면 지금 연속 시간을 보인다. 인터벌이면 음성 안내 말풍선을 지도 왼쪽 위에 둔다.

## 보장

- `start`는 해당 추적 구독의 `LocationUpdates.fixes(onRegistered)` 등록 완료를 확인한 뒤 엔진의 `Started`를 발행하고 FGS 시작 요청이 성공하면 runId를 반환한다. `onRegistered`는 실제 `requestLocationUpdates` Task 성공 후 구독별 한 번 호출하며, 다른 구독의 등록이나 첫 fix 수신으로 대신하지 않는다. `fixes()` 호출은 계속 지원한다.
- 위치 요청 등록 실패·신호 없이 구독 종료·시간 초과면 `Validation(LOCATION_REGISTRATION_FAILED, "location")`를 반환한다. 시간 초과는 5초(실기기 검증 후 조정할 초안 값)를 기다린 뒤에도 구독이 살아 있으면 5초를 한 번 더 기다려(최대 10초) 판단한다. 시작 run은 `START_FAILED`로 닫고, 저장 실패 시 기존 FINISHING 재시도 규칙을 따른다. 대기 중 호출 취소도 같은 정리 뒤 취소를 전파한다. FGS 시작 요청 실패는 기존 `FOREGROUND_START_FAILED`를 유지한다. FGS의 실제 승격 실패는 기존 서비스 오류 경로에서 처리한다.
- 005는 `start` 성공 또는 그보다 먼저 받는 `Started` 이후 준비 GPS를 해제할 수 있다. 사용자 일반 이탈은 기존 ON_STOP 해제를 유지한다. 실제 005 lifecycle 연결·구독 인계 검증은 005 T037·T042·T062에서 한다. 이 보완 작업은 005 US3 T067로 추적하며 완료된 006 태스크는 되돌리지 않는다.
- `snapshot`의 시간·거리는 중간 저장 값과 같은 계산에서 나온다. 복구 뒤에도 같은 runId로 이어진다.
- 상태 확정 뒤 `PaceStateConfirmed` 이벤트와 해당 음성 요청은 같은 tick에서 나온다.
- 프로세스가 죽으면 Flow는 사라진다. 구독자는 재구독 때 snapshot이 null이면 `observeRecovery`를 보고 판단한다.
- 008은 끝난 뒤(워치만 기록 포함) 같은 판정을 샘플 재생으로 해야 하므로 실시간 Flow에만 의존하지 않는다(008 소유).
