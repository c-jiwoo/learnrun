# Implementation Plan: 달리기 중 — 기록·페이스 코칭·메트로놈

**Branch**: `docs/S15P31E104-73` | **Date**: 2026-10-19 | **Spec**: [spec.md](spec.md)

**Input**: `specs/006-run-tracking-coach/spec.md`(점수·별 삭제, 케이던스 무효와 통과 분리, 흔들림 문구 "페이스를 고르게 가요" 반영본)

## Summary

006은 시작 버튼부터 종료까지 휴대폰에서 도는 달리기 엔진이다. 위치 타입 foreground service 안에서 FusedLocationProvider 1Hz 위치, 걸음 센서, 워치(013) 실시간 값을 받아 거리·이동 시간·페이스·케이던스를 계산하고, TextToSpeech 음성 안내와 AudioTrack 메트로놈을 낸다. 10초마다 Room에 중간 저장해 앱이 죽어도 이어 달리기와 003 측정의 20초 규칙을 처리한다. 종료하면 001 `RunRecord`의 tracking 영역을 확정하고 FR-038 최대 연속 이동 시간, FR-039 축별 완료 여부를 남겨 004·009로 넘긴다.

판정 규칙(위치 필터, 자동 일시정지, 연속 이동, 케이던스 유효성, GAP, 맞바람)은 순수 Kotlin으로 `core/domain/tracking`에 두어 워치 단독 기록(013 FR-023)이 같은 기준을 쓰게 한다. GAP 계산식은 `gap/GapCalculator` 하나다. 006은 달리는 중 기기 고도로 `LiveGap`을 1Hz 샘플에 담고 종료 때 잠정 `gapSplits`를 쓰며, 009가 결과 확정 때 DEM 고도로 같은 계산식을 불러 확정값으로 바꾼다. 멈춤·맞바람·신호 불량·앱 공백 구간(`segments`)은 006만 쓴다. 003 측정·007 인터벌은 `RunPolicy` 확장점으로 엔진에 붙고(시작 저장은 `initialRecord`), 008은 1Hz 샘플·음성 요청 API·메트로놈 요청으로 엔진을 쓰고 `SharedFlow<FatigueSignal>`을 공개해 엔진이 구독한다. 시작 버튼 연결은 005가 맡는다.

## Technical Context

**Language/Version**: 001 결정 그대로 (Kotlin 2.2.20, phone minSdk 28, compile/targetSdk 37). [001 plan](../001-foundation/plan.md) 참고.

**Primary Dependencies**: 001 공통 스택에 더해 아래를 쓴다.
- `play-services-location` `FusedLocationProviderClient`, `LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 1000)`
- `LifecycleService` + `ServiceCompat.startForeground(..., FOREGROUND_SERVICE_TYPE_LOCATION)`, `PowerManager.PARTIAL_WAKE_LOCK`
- `SensorManager` `TYPE_STEP_COUNTER`(걸음·케이던스), `TYPE_PRESSURE`(있으면 고도 보정)
- `android.speech.tts.TextToSpeech`, `AudioFocusRequest`(`AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK`), `AudioTrack`(`PERFORMANCE_MODE_LOW_LATENCY`, PCM 스트리밍 메트로놈)
- `NotificationCompat` 진행 중 알림, `BatteryManager`, `LocationManager.PROVIDERS_CHANGED_ACTION`
- 워치 실시간 심박·케이던스는 013의 `WatchLiveDataSource` Flow를 쓴다.

**Storage**: 001 Room `runs`와 하위 표(`run_route_points`, `run_cadence_samples`, `run_pauses`, `run_voice_logs` 등)에 10초마다 추가분만 쓴다. 엔진 재개용 `run_sessions`(로컬 전용)를 더하고, 구간 목록(신호 불량·멈춤·맞바람·앱 공백)은 001 1.1.0 `run_segments`에 쓴다. 음성 안내 켜기·끄기는 기기 DataStore에 둔다. 자세한 필드는 [data-model.md](data-model.md).

**Testing**: 001 테스트 스택. 규칙은 `core/fixtures`의 위치·센서 재생 스트림으로 JUnit5 단위 테스트, 엔진은 fake clock·fake 위치 소스로 coroutines-test, 서비스는 에뮬레이터 GPX 재생·`setMockMode` instrumentation, 화면 끔·배터리·GPS 끊김은 실기기 현장 테스트([quickstart.md](quickstart.md)).

**Target Platform**: Android phone(001 범위). 현장 기준 기기는 Galaxy S 시리즈(One UI)와 Pixel 각 1대. 워치 단독 기록은 013이 같은 `core/domain/tracking` 규칙으로 구현한다.

**Project Type**: 001 monorepo의 `android/feature/tracking` + `android/core/domain/tracking`. 서버 엔드포인트 추가 없음.

**Performance Goals**:
- 60분 화면 끔 달리기에서 기록 끊김 0건(SC-001), 배터리 소모 15% 이하(SC-006, 초안)
- 위치 1Hz 수신, 배치 지연 없음(`maxUpdateDelay 0`). 2시간 7,200점, 6시간 21,600점까지 메모리 안에서 처리
- 중간 저장 10초 주기, 1회 쓰기 p95 50ms 이하. 강제 종료 시 잃는 기록 10초 이내(SC-007)
- 페이스 상태 판정 확정 뒤 5초 안 발화 비율 90% 이상(SC-003). TTS 엔진은 서비스 시작 때 미리 초기화. 기다리는 사이 상태가 바뀌어 버린 안내는 계산에서 빼고, 7초 넘게 밀려 버린 안내는 실패로 센다
- 메트로놈 비트 간격 오차 ±5ms 이내, 누적 드리프트 없음(샘플 단위 스케줄)
- 400m 트랙 거리 오차 ±3%(SC-002)

**Constraints**: 001 FR-019 offline-first. 위치 타입 FGS는 앱이 보일 때만 시작할 수 있어(Android 14+) 프로세스가 죽은 뒤 자동 재시작하지 않고 사용자가 앱을 열 때 이어 간다. 기기 시각 변경은 `SystemClock.elapsedRealtimeNanos` 기준으로 무시한다(FR-011). 진행 중 run의 tracking 영역은 서버로 보내지 않고 종료 때 한 번 보낸다. 백그라운드 위치 권한(`ALWAYS`)은 요구하지 않는다. 배터리 최적화 직접 제외 요청은 001 결정대로 쓰지 않는다.

**Scale/Scope**: User Story 6개, FR-001~039, SC-001~009. 휴대폰 1대에 진행 중 run 1개만 둔다.

## Constitution Check

헌법 1.0.0 기준. 조사 전·설계 후 모두 평가했다. PASS는 이번 문서 작업 범위에 대한 판정이다.

| 원칙·게이트 | 조사 전 | 설계 후 | 근거 |
| --- | --- | --- | --- |
| I. 컨텍스트 확인 | PASS | PASS | `AGENTS.md`, `CLAUDE.md`, 헌법, 001 plan·research·data-model·contracts, 006 spec과 관련 spec(003·004·005·007·008·009·013)을 읽었다. |
| II. spec·Jira 우선 | PASS | PASS | 기존 006 spec의 plan 단계다. 코드·Jira는 바꾸지 않는다. spec과 다르게 보이는 부분은 고치지 않고 research의 임시 기본값과 보고로 남겼다. |
| III. 브랜치·통합 | PASS | PASS | 작업 브랜치 `docs/S15P31E104-73`. 통합 전 `origin/dev` 병합은 MR 단계에서 확인한다. |
| IV. 이름·커밋·MR 단위 | PASS | PASS | 001~012 plan 단일 MR은 사용자 지시(001 research 10절)를 따른다. 구현 MR 규칙은 바꾸지 않는다. |
| V. 한국 개발자의 글 | PASS | PASS | 설명은 한국어, API·클래스·경로는 영어 식별자로 쓴다. |
| 산출물 위치·범위 | PASS | PASS | `specs/006-run-tracking-coach/` 안에만 썼다. tracking 영역 필드는 001 계약 1.1.0을 참조하고([contracts/run-record-output.md](contracts/run-record-output.md)) 001 파일은 고치지 않았다. |
| 001 공통 결정 재사용 | PASS | PASS | 스택·Room·outbox·runId 발급·코치 규칙을 다시 정하지 않고 참조한다. |

위반이 없어 Complexity Tracking은 두지 않는다.

## Project Structure

### Documentation (this feature)

```text
specs/006-run-tracking-coach/
├── spec.md
├── plan.md
├── research.md
├── data-model.md
├── quickstart.md
├── tasks.md
├── contracts/
│   ├── run-session.md          # 진행 중 상태 Flow·명령·RunPolicy (007·008·013·003 사용)
│   ├── voice-guidance.md       # 음성 요청·메트로놈 요청 (007·008·003 사용)
│   └── run-record-output.md    # tracking 영역 출력·001 보강 요청 (004·008·009·011 사용)
└── checklists/requirements.md
```

### Source Code (repository root)

```text
android/
├── core/domain/src/main/kotlin/com/learnrun/core/domain/tracking/
│   ├── TrackingRuleConfig.kt        # 초안 값 묶음, 버전 tracking-1
│   ├── RunSessionState.kt           # 상태·스냅샷·이벤트·1Hz 샘플·LiveGap 타입
│   ├── RunSession.kt                # RunSessionReader·RunSessionController·RunStartRequest
│   ├── RunPolicy.kt                 # 003·007이 구현하는 확장점(initialRecord 포함)
│   ├── VoiceGuidance.kt             # VoiceGuidance·MetronomeRequests 인터페이스
│   ├── TrackingPhrases.kt           # 006 문구 키를 001 PhraseRegistry에 등록
│   ├── LocationFilter.kt            # 정확도·속도·시간 역전 필터, 신호 불량 구간
│   ├── MotionDetector.kt            # 자동 일시정지·멈춤(판정 제외)·003 20초 멈춤
│   ├── ContinuousMovingTracker.kt   # FR-038 최대 연속 이동 시간
│   ├── CompletionEvaluator.kt       # FR-039 축별 완료
│   ├── SplitCalculator.kt           # 1km 구간
│   ├── gap/GapCalculator.kt         # Minetti GAP 단일 계산식(LiveGap·잠정 gapSplits, 009 DEM 확정도 사용)
│   ├── CadenceCalculator.kt         # SPM, 케이던스 무효 판정
│   ├── PaceCoach.kt                 # 느림·범위·빠름, 문구 선택·반복 간격
│   ├── HeadwindDetector.kt          # 100m 구간 진행 방향과 풍향 비교
│   └── MetronomeTarget.kt           # 최근 5회 중앙값·기본 170
├── core/data/src/main/kotlin/com/learnrun/core/data/
│   ├── tracking/RunSessionDao.kt        # run_sessions
│   ├── tracking/RunCheckpointWriter.kt  # 10초 추가분 저장 트랜잭션
│   ├── tracking/RunStartWriter.kt       # run 생성 + RunPolicy.initialRecord 보충값 한 트랜잭션
│   └── location/FusedLocationSource.kt  # FLP 1Hz 위치, 005 날씨 위치 조회와 같이 씀
├── core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/tracking/
│   ├── TrackReplaySource.kt         # 400m 트랙·터널·신호 대기·맞바람·언덕·6시간 재생 스트림
│   ├── FakeRunEngine.kt             # 003·007·008 독립 검증용 fake 엔진
│   └── SampleRunStarter.kt          # debug "샘플 목표로 시작"
└── feature/tracking/src/
    ├── main/kotlin/com/learnrun/feature/tracking/
    │   ├── service/RunTrackingService.kt     # LifecycleService, FGS location
    │   ├── service/RunNotification.kt        # 진행 중 알림(일시정지·재개·종료 action)
    │   ├── engine/RunEngine.kt               # 입력 결합·상태 계산·중간 저장
    │   ├── engine/RunSessionControllerImpl.kt
    │   ├── engine/ActiveRunSessionHolder.kt  # @Singleton StateFlow 창구
    │   ├── engine/RunRecovery.kt             # 이어 달리기·003 20초 규칙·종료 저장 재시도
    │   ├── source/StepCounterSource.kt
    │   ├── source/BarometerSource.kt
    │   ├── audio/VoiceGuidanceQueue.kt       # 우선순위·반복 간격·밀린 안내 처리(7초·재확인·다시 만들기)·로그
    │   ├── audio/TtsVoiceOutput.kt           # TTS·오디오 포커스·이어폰 감지(끊기면 스피커로 이어서)
    │   ├── audio/MetronomePlayer.kt          # AudioTrack PCM 스트리밍
    │   ├── audio/MetronomeController.kt      # MetronomeRequests 구현
    │   ├── audio/PauseTonePlayer.kt          # 자동 일시정지 신호음
    │   ├── settings/VoiceGuidanceSettings.kt # 음성 안내 켜기·끄기 DataStore
    │   ├── di/TrackingModule.kt              # Hilt 바인딩, RunPolicy @IntoMap
    │   └── ui/RunScreen.kt, RunViewModel.kt, PaceGauge.kt
    ├── test/                          # 엔진·큐 단위 테스트(fake clock)
    └── androidTest/                   # GPX 재생·mock location·서비스 수명
```

**Structure Decision**: 규칙은 `core/domain/tracking`(Android 의존 없음), 센서·오디오·서비스 adapter는 `feature/tracking`에 둔다. 003·007·008은 `feature/tracking`에 의존하지 않고 `core/domain`의 `RunPolicy`·`VoiceGuidance`·`RunSessionReader` 인터페이스만 쓴다. 정책 구현은 각 모듈의 Hilt 모듈이 `Map<RunPolicyKey, RunPolicy>`에 `@IntoMap`으로 넣는다. `FusedLocationSource`는 005 날씨 위치 조회와 같이 쓰므로 `core/data`에 둔다. 워치(`wear/`)는 같은 domain 규칙에 자기 adapter를 붙인다(013).
