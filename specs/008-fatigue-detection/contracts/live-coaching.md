# 008 달리는 중 계약 2.2.0

006(진행 중 달리기·음성·메트로놈), 007(인터벌 구간·조정), 009(종료 처리·기록 도전 추천 억제)와 008이 주고받는 값이다. 008이 006·007 인터페이스에 맞춘다. 008 쪽 타입은 `core/domain/fatigue`에 둔 순수 Kotlin 공개 계약이며 아래 signature는 구현 코드가 아니다. 001 [android-interfaces.md](../../001-foundation/contracts/android-interfaces.md)의 의존 방향과 오류 표현을 따른다.

1.0.0에서 바뀐 점: 006이 008에 프레임·구간 경계를 밀어 주던 방식(`FatigueSession.onFrame`, `onIntervalBoundary`, `CoachOutputPort`)과 `firstKmOverload`를 없앴다. 008이 006·007 Flow를 구독하고, 음성은 006 `VoiceGuidance`로 요청한다.

## 006 → 008: 입력 (008이 구독)

| 006 인터페이스 | 008이 쓰는 값 |
| --- | --- |
| `RunSessionReader.events` | `Started` → 세션 시작, `Finished(runId)` → 세션 정리. `StoppedExcludedStarted/Ended`, `SignalLost/Recovered`, `Paused`/`Resumed`, `SamplesDropped`. |
| `RunSessionReader.snapshot` | `runId`, `kind`, `mode`, `state`, `pauseKind`, `stopped`, `signalLost`, `cadenceSource`. |
| `RunSessionReader.samples` | 1Hz `RunSample`. 006 [run-session.md](../../006-run-tracking-coach/contracts/run-session.md). `excluded`·`excludedReason`, `cadenceSpm`·`cadenceSource`, `heartRateBpm`, `policyTag`. 달리는 중 GAP은 샘플에 담긴 006 `liveGap`(기기 고도로 `GapCalculator`가 계산한 `gapPaceSecPerKm`)을 쓴다. |

`FatigueSession`은 위 값을 `LiveFrameAssembler`(008 Foundational)로 5초 `LiveRunFrame`으로 묶어 `FatigueEngine.step`에 넣는다. 006은 008을 위해 따로 프레임을 만들지 않는다.

2.2.0: 심박 보충 저장에 선택 인자 `driftSignals`를 추가한다. null이면 기존 신호를 유지하고, 빈 목록이면 DRIFT를 제거하며, 값이 있으면 DRIFT만 교체한다. 심박 요약과 같은 트랜잭션에서 반영한다. 앱 시작 때 DB 확인으로 알림 유실을 복구하고, 실패한 기록만 다시 시도하며, 실시간 심박은 측정 시각 기준으로 최대 30초 지연을 허용한다.

2.1.0: `RunSample`의 심박에 `heartRateAt`(실제 측정 시각), `heartRateTrusted`, `heartRateSource`를 함께 전달한다. 006 화면의 마지막 심박값이 유지돼도 008은 같은 측정을 중복 집계하지 않는다. 평균 심박에는 trusted인 WATCH_LIVE만 쓰고, 미신뢰 표본은 안전 안내 조건의 비율 계산에만 쓴다.

`LiveRunFrame`

| 필드 | 타입 | 규칙 |
| --- | --- | --- |
| `at` | Instant | 묶은 마지막 샘플 시각. 단조 증가. |
| `movingMs`, `distanceMeters` | Long, Meters | 출발부터 누적. 마지막 샘플 값. |
| `state` | `RUNNING` / `PAUSED` / `STOPPED_EXCLUDED` / `SIGNAL_LOST` | 샘플의 `excludedReason`(`PAUSED_MANUAL`·`PAUSED_AUTO`는 `PAUSED`)에서 얻는다. 5초 안에 여럿이면 판정에서 빼는 쪽을 따른다. 저장 기록 재생에서는 001 `pauses`와 `Tracking.segments`(`STOPPED_EXCLUDED`, `SIGNAL_LOST`, `APP_GAP`)로 같은 값을 만든다. |
| `routeDeltaMeters` | Meters | 이 프레임 동안 늘어난 거리. `excluded=true` 샘플은 넣지 않는다. |
| `gapDistanceMeters?` | Meters | 샘플마다 `liveGap.gapPaceSecPerKm`을 1초 동안의 GAP 거리(1000 ÷ gapPace)로 바꿔 더한 값. 기기 고도가 없어 `liveGap`이 null인 샘플이 있으면 null. |
| `cadence` | List<(at, spm)> | `cadenceSource`가 출발 때와 같은 값만. 권한 거절이면 빈 목록. |
| `heartRate` | List<(at, bpm, trusted)> | 새로 받은 실시간 측정(`WATCH_LIVE`). 미신뢰 값은 평균에서 제외한다. 워치 없음이면 빈 목록. |
| `dropped` | Boolean | `SamplesDropped`로 빠진 샘플이 있으면 true. 그 프레임은 1분 창에서 빼고 지속 시간을 늘리지 않는다. |

1분 창 페이스는 009 `MinutePaceSeries`(`core/domain/report`)를 그대로 쓴다. 008은 따로 1분 창 페이스를 계산하지 않고, 그 창 경계에 케이던스·심박 평균만 붙인다.

## 007 → 008: 인터벌 구간 (008이 구독)

`IntervalSegmentsReader.current: StateFlow<ActiveSegment?>`(007 [interval-result.md](../../007-interval-running/contracts/interval-result.md)). `{index, kind, startedAt, targetPace}`가 바뀌면 엔진의 구간 상태를 바꾼다. 006은 구간 경계를 전달하지 않는다. 저장 기록 재생은 001 `intervals`의 `startedAt`·`endedAt`을 쓴다.

## 008 → 006: 음성·메트로놈 요청

006 [voice-guidance.md](../../006-run-tracking-coach/contracts/voice-guidance.md)의 `VoiceGuidance.request(GuidanceRequest)`와 `MetronomeRequests.requestOn(FATIGUE, signalId)`를 그대로 부른다.

| `GuidanceRequest` 필드 | 008 값 |
| --- | --- |
| `phraseKey` | `fatigue.cadence` / `fatigue.unstable` / `fatigue.overload` / `fatigue.walk` / `fatigue.stop`. 문구는 008 `FatiguePhrases`(`PhraseSource`)에 두고 001 `CoachPhraseSources.ALL`에 등록하면 `checkCoachPhrases`가 검사한다. `shared/coach/coach-rules.json`은 규칙 원본이라 문구를 넣지 않는다. |
| `source` | `FATIGUE`. 006 큐에서 007 전환 안내 다음, 006 페이스 안내 앞이다. 008 안의 멈춤 → 과강도 → 피로 → 걷기 권유 순서는 008이 한 tick에 하나만 요청해서 지킨다. |
| `expiresAfterMs` | 신호 판정 시각 + 10초 − 요청 시각. 0 이하이면 요청하지 않는다. |
| `triggerSignalId` | 해당 `FatigueSignal.id`. |
| `metronomeRequested` | `fatigue.cadence`만 true. 이때 008은 먼저 `MetronomeRequests.requestOn(FATIGUE, signalId)`를 부른다. 결과가 `SuggestedOnly`(사용자가 끔)여도 같은 문구를 요청한다. |
| `dedupeKey` | `fatigue:{phraseKey}`. |

결과는 `VoiceGuidance.results`에서 ticket으로 맞춘다. 요청 만료 시간에 1초 여유를 더해도 결과가 없으면 `EXPIRED`로 처리해 다음 판정을 허용하며, 해당 ticket의 늦은 결과는 무시한다. 요청·메트로놈 예외는 취소를 제외하고 `TTS_UNAVAILABLE`과 같은 재시도 대기를 적용한다.

| 결과 | 008 동작 |
| --- | --- |
| `Spoken(ticket, at, text)` | 신호 `spoken=true`. 90초 간격과 3회 상한은 `at` 기준으로 센다. `VoiceLog`는 006이 남긴다(`Spoken`만 로그). |
| `Skipped(EXPIRED)` | 발화로 세지 않는다. 신호가 열려 있으면 다음 tick에 다시 평가한다. |
| `Skipped(STALE / IN_CALL / FOCUS_DENIED / TTS_UNAVAILABLE)` | 발화로 세지 않는다. 같은 신호·문구는 결과 처리 시각부터 최소 90초 뒤에 재시도한다. 다른 신호·문구의 멈춤·과강도 안내는 이 대기로 막지 않는다. |
| `Skipped(VOICE_DISABLED)` | 발화로 세지 않고 이번 달리기에서 같은 신호로 다시 요청하지 않는다. 판정·기록은 그대로 한다. |
| `Skipped(REPEAT_SUPPRESSED / NO_SESSION / UNKNOWN_PHRASE)` | 다시 요청하지 않는다. `UNKNOWN_PHRASE`는 테스트 실패로 본다. |

처음 1km 과강도: 008은 거리와 관계없이 `fatigue.overload`를 요청한다. 거리 1km 전이면 006이 `pace.first_km_overload`("처음부터 너무 빨라요, 늦춰요")로 바꿔 재생하고 결과를 같은 ticket에 `Spoken`으로 돌려준다(006 FR-019, 008 FR-025). 008은 이 경우를 따로 처리하지 않는다.

"워치만" 기록은 `FatigueSession`을 만들지 않으므로 이 요청이 없다.

## 008 → 006·007·009: 신호

`FatigueSignalSource`(`core/domain/fatigue`, 구현은 `feature/fatigue`의 `FatigueSignalFeed`).

| 멤버 | 타입 | 쓰는 곳 |
| --- | --- | --- |
| `events` | `SharedFlow<FatigueSignal>` | 신호가 열릴 때와 닫힐 때(`endedAt` 채움) 한 번씩 낸다. replay 0, buffer 16. 006 엔진이 구독해 `RunPolicy.onExternalSignal(state, signal)`로 넘긴다. 007은 직접 구독하지 않고 엔진이 넘긴 신호에서 `kind ∈ {FATIGUE, OVERLOAD}`를 id당 한 번 반영한다(007 FR-024·FR-025). |
| `observe(runId)` | `StateFlow<SignalSnapshot>` | 늦게 구독한 쪽이 지금 상태를 읽는다. `signals`(열린 신호 포함), `hasFatigueOrOverload`(009 RP-04: 한 번이라도 `FATIGUE`·`OVERLOAD`가 있었으면 true). |

`events`는 놓친 값을 다시 주지 않는다. 지금 상태가 필요하면 `observe`를 읽는다. 둘 다 프로세스 안 값이며 저장 원본은 001 `RunRecord.fatigueSignals`다. 달리는 중 열리고 닫힌 신호와 발화 여부는 `FatigueSession`이 `RunRepository.appendFatigueSignals`로 바로 쓴다. 저장소 트랜잭션 안에서 신호만 id 기준으로 추가·갱신하고, 006이 저장하는 시간·거리·걸음 수 등 진행 수치는 건드리지 않는다. 끝난 뒤 009는 저장된 `fatigueSignals`로 같은 값을 계산한다.

느린 구독자로 buffer가 차면 발행을 suspend해 이벤트를 버리지 않는다. `Finished`에서는 기존 `observe` 구독자에게 `closed=true`와 빈 신호 목록을 전달하고 내부 snapshot 참조를 제거한다. 같은 run의 세션 재시작은 기존 관찰자를 유지한다. 종료 결과는 repository의 저장된 신호로 읽는다.

## 세션 수명

- `FatigueSession`은 `RunSessionReader.events`의 `Started`에서 `FatigueContextLoader.load(runId)`로 `FatigueContext`(체크인, 직전 기록 체감 강도·직전 스테이지 통과, 경험, 생년)를 한 번 고정하고 시작한다.
- `Finished(runId)`에서 `FatigueSession.finish()`는 구독을 끊고 메모리 상태만 정리한다. 열린 신호 닫기, `later*` 확정, `fatigueEvaluation` 저장은 하지 않는다.
- 초기화·복원은 이벤트 수집과 별도 job으로 실행한다. `Finished`나 다음 `Started`에서 취소하고, 세대 번호를 확인해 취소된 초기화가 뒤늦게 구독을 만들지 못하게 한다. snapshot이 아직 없으면 저장된 run의 모드로 확인하며 워치 전용 기록은 시작하지 않는다.
- 프로세스가 죽었다가 006이 복구하면 `FatigueSession`은 중간 저장된 기록을 재생해 엔진 상태를 되살린 뒤 이어서 구독한다. 같은 신호 id를 유지하고 이미 재생한 시각까지의 샘플은 중복 처리하지 않는다. 발화 로그로 안내 횟수·간격을 복원하며 `spoken=true`만 있고 로그가 아직 없으면 같은 신호의 안내는 보수적으로 막는다.
- 일시 저장 실패는 최신 신호 상태를 id별로 남겨 다음 프레임에 재시도한다. 세션 종료 전까지 저장에 계속 실패하는 경우 디스크 저장은 보장할 수 없다.

## 009 → 008: 마감

`FatigueFinalizer.finish(runId): DomainResult<FatigueEvaluation>`(port는 `core/domain/fatigue`, 구현은 `feature/fatigue`). 009 `FinalizeRunResultUseCase`가 DEM GAP 확정 뒤 한 번 부른다([../../009-run-result-report/contracts/result-values.md](../../009-run-result-report/contracts/result-values.md)).

- `mode=WATCH`이면 저장 기록을 재생해 신호를 만든다. 그 밖에는 달리는 중 저장된 신호를 그대로 두고 열린 신호를 `run.endedAt`으로 닫는다.
- `later*` 근거 값, 미판정 사유, 디커플링·드리프트·과강도 누적을 계산해 `fatigueSignals`와 001 1.1.0 `Tracking.fatigueEvaluation`을 001 `RunRepository.supplementTracking(runId, TrackingSupplement.Fatigue(fatigueSignals, fatigueEvaluation))` 한 번으로 쓴다. 001은 이 묶음을 종료 뒤 한 번만 받으므로 이미 저장됐으면 저장값을 돌려준다.
- 같은 runId로 다시 부르면 저장된 값을 돌려주고 다시 쓰지 않는다.

## 013 심박 보충 알림

013은 심박 보충 저장을 커밋한 뒤 `HeartRateBackfillNotifications.notifyStored(runId)`를 부른다. 알림은 즉시 재계산을 깨우는 힌트다. 큐는 64개이며 차면 가장 오래된 힌트를 버린다. 소비자가 없어도 저장 호출자를 기다리게 하지 않는다.

앱 시작 때 설치한 `HeartRateBackfillListener`는 시작 직후 한 번 DB에 저장된 종료 기록을 50개씩 모든 페이지 읽어 심박 요약을 재계산한다. 시작 시각이 같은 기록은 id 커서로 이어 읽는다. 따라서 보충 커밋 직후 프로세스가 죽었거나 알림이 사라진 기록은 다음 실행 때 복구한다. 페이지를 읽다 실패하면 읽은 데까지의 커서를 기억해 30초 뒤 그 지점부터 이어 확인한다. 그 뒤에는 알림이 온 기록만 다시 계산하고, 기록 전체를 주기적으로 다시 계산하지 않는다. 요약과 DRIFT가 같으면 쓰기와 outbox 생성을 생략한다.

`RunRepository.updateFatigueHeartRate`는 종료 요약의 `hrLimitBpm`·`hrLimitSource`·`decouplingPct`·`driftDetected`·`overloadTotalMs`와 파생 DRIFT 신호를 같은 트랜잭션에서 갱신하고 outbox를 만든다. DRIFT는 계산 결과에 따라 추가·갱신·제거하며 FATIGUE·OVERLOAD, 음성·진행 수치·판정 시각은 유지한다. 미판정 기록에는 DRIFT를 만들지 않는다. 계산에 쓴 심박 표본이 바뀌면 `HR_SAMPLES_CHANGED`로 거절한다. 최신 표본으로 최대 3회 즉시 시도한 뒤에도 실패하거나 로딩·저장에 실패하면, 그 기록만 기억해 30초 뒤 다시 시도하고 성공하면 목록에서 뺀다. 삭제된 기록은 다시 시도하지 않는다. 최종 요약이 아직 없으면 종료 계산이 담당한다.

실시간 심박은 측정 시각 기준으로 중복을 제거하며 최대 30초 지연까지 받는다. 006은 워치의 단조 시각을 기록 시각으로 변환해 전달한다. 008은 페이스 필터의 30초 대기 동안 도착한 표본을 원래 측정된 1분 창에 배정한다. 확정된 창을 바꾸는 30초 초과 지연은 실시간 판정에 넣지 않는다. 종료 후 저장 표본 보충은 위 재계산 경로로 반영한다.

013의 실제 알림 발행 연결과 실기기 검증은 013 구현 때 확인한다. 현재는 알림 계약·큐·listener와 fake/Room 테스트를 제공한다.

## 변경 규칙

필드 추가는 minor, 필드 삭제·의미 변경은 major다. `phraseKey` 추가도 minor다. 문구는 `FatiguePhrases`에만 더하고 coach-rules 버전은 올리지 않는다.
