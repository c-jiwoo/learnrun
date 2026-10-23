# Implementation Plan: 러닝 시뮬레이터와 웹 조작 대시보드

**Branch**: `015-run-simulator/spec` | **Date**: 2026-10-22 | **Spec**: [spec.md](spec.md)

**Input**: `specs/015-run-simulator/spec.md`의 Clarifications, US1~US3, FR-001~024, SC-001~009.

**Note**: `/speckit-plan` Phase 0·1 산출물이다. 구현과 tasks 작성은 포함하지 않는다.

## Summary

015는 기존 달리기 기능에 가상 센서와 시간을 공급하는 debug 도구다. 계산·판정은 006·007·008·009·013에 맡긴다. 순수 Kotlin/JVM `:core:simulator`가 시나리오 해석, 가상 시간, 러너·코스·입력 생성과 이벤트 순서를 맡고, `app/src/debug`가 입력 포트·저장소·로컬 서버에 연결한다. 별도 feature 모듈은 만들지 않는다.

센서 선택은 실행 준비 때 고정한다. debug의 전환형 입력 묶음은 한 실행 동안 실제 소스 또는 가상 소스 중 하나만 사용한다. 배속은 MonotonicClock뿐 아니라 runner·음성 큐의 대기에도 적용한다. 앱은 공급 입력의 동일성을 보장하고, JVM 테스트는 같은 가상 스케줄러로 엔진까지 실행해 기록·판정·코칭 결정도 비교한다.

대시보드는 debug assets의 정적 페이지와 NanoHTTPD/NanoWSD 서버로 제공한다. 기기 loopback과 USB `adb forward`로 접근을 제한하고, 앱 화면의 토큰으로 세션 하나를 연다. 결정 근거는 [research.md](research.md), 메시지와 파일 형식은 [contracts/web-protocol.md](contracts/web-protocol.md)와 [scenario-format.md](contracts/scenario-format.md)에 있다.

## Technical Context

**Language/Version**: Kotlin 2.2.20, JVM target 17. 기존 Android 빌드 환경을 사용한다. 웹은 HTML/CSS/JavaScript이며 별도 Node 런타임이 필요 없다.

**Primary Dependencies**: 기존 Coroutines 1.10.2, kotlinx-serialization-json 1.9.0, Hilt, Room. debug 앱에 NanoHTTPD·nanohttpd-websocket 2.3.1 추가. Leaflet 1.9.4와 uPlot 1.6.32은 버전·해시·라이선스를 고정해 동봉한다. 새 JVM 모듈은 Android·Hilt·서버에 의존하지 않는다. 새 의존성은 version catalog와 모듈별 `gradle.lockfile`을 함께 갱신한다.

**Storage**: 시나리오·기대 결과는 버전 있는 JSON 리소스, 실행 결과·누적 이벤트는 debug 실행별 로컬 파일. 앱 통합 검증은 별도 테스트 Room DB·설정·outbox 공간을 쓴다. 시뮬레이터 실행 상태 복구용 체크포인트는 만들지 않는다. 앱의 006 중간 저장은 유지한다.

**Testing**: JUnit 5·coroutines-test·Turbine. core JVM 모델/계약 테스트, `feature/tracking` 로컬 JVM 테스트에서 실제 엔진 결합, debug instrumentation·PC 브라우저 검증, `serverRelease` 의존성/DEX/assets/manifest 검사. 미완성 의존 기능은 001 FR-021 샘플 경로로 따로 검증하며 통합 성공으로 세지 않는다.

**Target Platform**: Android phone minSdk 28, compile/targetSdk 37, USB PC 브라우저 한 곳. 실제 Wear OS 기기는 필요 없다.

**Project Type**: Android 멀티 모듈 앱의 debug 개발 도구 + 순수 JVM 시나리오 라이브러리.

**Performance Goals**: 30분/60x 실행부터 결과 확인까지 실제 1분 이하(SC-001). 웹 갱신과 즉시 명령 적용·거절 표시 1초 이하(SC-003·004). 배속별 입력 생략 0건, 누적 이벤트 누락 0건. 동일 조건 10회 비교는 SC-002의 앱/JVM 보장 범위를 구분한다.

**Constraints**: debugImplementation과 소스셋 분리로 릴리스에서 코드·데이터·서버 제외. 실제/가상 입력 혼합과 운영 저장·전송 금지. 시뮬레이터 정지는 달리기 pause가 아니다. 웹 앱 시작/종료·화면 이동·샘플 주입·스테이지/인터벌 선택은 제공하지 않는다. 기존 판정 규칙을 바꾸지 않는다.

**Scale/Scope**: 실행 1개·브라우저 세션 1개. US1(P1): 재생·앱 배속/정지·읽기 전용 웹·자동 테스트. US2(P2): 웹 러너/이벤트/재생 제어·조작 이력·복구. US3(P3): 기본 코스·GPX·구간 설정. 기본 시나리오 6종을 공통 리소스로 쓴다.

## Constitution Check

*GATE: Phase 0 전과 Phase 1 설계 후 모두 확인한다. PASS는 문서 설계 범위의 판정이며 구현 통과를 뜻하지 않는다.*

| 원칙·게이트 | 조사 전 | 설계 후 | 근거 |
| --- | --- | --- | --- |
| I. 컨텍스트 확인 | PASS | PASS | AGENTS·CLAUDE·docs/conventions/jira·헌법·015 원본과 006·013 참고 문서, 실제 코드 확인. DESIGN·화면 대응표도 읽었다. |
| II. spec·Jira 우선 | PASS | PASS | 기존 015 계획 단계. 사용자 지시로 코드·Jira·tasks 변경 없음. 구현 때 Jira 키 확인 절차 유지. |
| III. 브랜치·통합 | PASS | PASS | 실제 브랜치 `015-run-simulator/spec`. 새 브랜치·통합 없음. 상위 최신 병합은 향후 통합 시 확인. |
| IV. 이름·커밋 단위 | PASS | PASS | 커밋·MR·체크박스 완료 처리 없음. 후속 tasks는 독립 커밋 크기로 나눈다. |
| V. 한국 개발자의 글 | PASS | PASS | 기존 plan 문체를 따른다. CLAUDE.md에 따라 codex-rescue 에이전트가 작성했다. |
| 문서 위치·도구 | PASS | PASS | spec-kit 산출물은 레포에 두는 헌법 예외. 쓰기는 015 폴더에 한정. |
| 개발 워크플로 | PASS | PASS | Setup·Foundational 이후 US1→US2→US3. 구현/Jira/커밋/통합 단계는 범위 밖이며 완료로 표시하지 않음. |
| 설계 경계 | PASS | PASS | 기존 기록·판정 재사용. 입력·시간 seam과 debug adapter만 추가. |

설계 후 재평가에서도 헌법 위반은 없다. `.githooks` 설정을 확인했다. 015 전용 Figma 노드는 현재 화면 대응표에 없다. UI 구현 전에 대응표와 디자인 토큰을 보강하고 지정 노드를 확인한다. 이번에는 UI를 구현하거나 임의 시안을 확정하지 않는다.

## Project Structure

### Documentation (this feature)

```text
specs/015-run-simulator/
├── spec.md
├── plan.md
├── research.md
├── data-model.md
├── quickstart.md
└── contracts/
    ├── web-protocol.md
    └── scenario-format.md
```

`tasks.md`는 다음 `/speckit-tasks` 단계에서 만든다.

### Source Code (repository root)

[신규]는 제안 경로이며 나머지는 확인한 기존 경로다. 이번 작업에서는 생성·수정하지 않는다.

```text
android/
├── settings.gradle.kts
├── gradle/libs.versions.toml
├── core/domain/src/main/kotlin/com/learnrun/core/domain/
│   ├── common/Clock.kt
│   └── tracking/TrackingInputs.kt
├── core/data/src/main/kotlin/com/learnrun/core/data/
│   ├── tracking/TrackingDataModule.kt
│   └── di/DataModule.kt
├── core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/
├── core/simulator/                                      # [신규] 순수 JVM
│   ├── src/main/kotlin/com/learnrun/core/simulator/       # [신규] 모델·파서·시간·생성기
│   ├── src/main/resources/scenarios/                    # [신규] 기본 6종·기대 결과
│   └── src/test/kotlin/com/learnrun/core/simulator/       # [신규] 모델·계약 검증
├── app/src/debug/
│   ├── kotlin/com/learnrun/app/debug/                    # 기존 SampleRun·SampleInjector
│   ├── kotlin/com/learnrun/app/simulator/                # [신규] 세션·DI·서버·화면
│   └── assets/simulator/                                # [신규] 정적 페이지·vendor
└── feature/tracking/src/
    ├── main/kotlin/com/learnrun/feature/tracking/
    │   ├── di/TrackingModule.kt
    │   ├── engine/RunEngineFactory.kt
    │   ├── engine/RunEngineRunner.kt
    │   ├── engine/RunEngine.kt
    │   ├── engine/RunRecovery.kt
    │   ├── source/StepCounterSource.kt
    │   ├── source/BarometerSource.kt
    │   ├── service/RunTrackingService.kt
    │   └── audio/VoiceGuidanceQueue.kt
    └── test/                                           # 엔진+시나리오 JVM 통합
```

**Structure Decision**: `app(debug) → core:simulator → core:domain`. 엔진 통합 테스트는 `feature:tracking`의 testImplementation으로 simulator를 가져와 역방향 의존을 막는다. main의 실제 입력 바인딩은 필요한 항목만 소유 모듈의 debug/release 소스셋으로 나눈다. app에서 main Hilt 바인딩을 중복 선언해 덮어쓰지 않는다. benchmark 등 모든 variant에도 실제 바인딩을 제공한다.

후속 구현 변경 지점:

- `TrackingInputs.kt`·`RunEngineFactory`: 걸음·기압·available 포트 추출. 기존 위치·워치 포트 재사용.
- `TrackingDataModule`·`TrackingModule`·`DataModule`: 소스셋별 단일 바인딩, 실행별 실제/가상 입력·Clock·저장소 선택.
- `RunEngineRunner`·`VoiceGuidanceQueue`: tick/wake/종료 저장 재시도/음성 대기와 timeout 시간원 일치. release 기본값은 실제 시간.
- `RunRecovery` 연결부: wall clock·monotonic·bootCount 기준을 함께 고정하고 복구 선택 전 공급 차단. 복구 알고리즘 유지.
- `RunTrackingService`: 실제 배터리 브로드캐스트와 가상 입력 혼합 차단.
- `core/domain/.../tracking/HeadwindDetector.kt`·`RunEngine`: 생성 때 고정하는 weather를 현재 날씨 입력으로 공급할 seam. 기존 100m 구간·판정식·안내 규칙 유지.
- 013 `WatchStatusProvider`·`WatchLiveData`·보충 처리 연결: 준비 상태, 재전송·방전 입력 연결. 미구현 처리를 015에서 판정으로 대체하지 않음.
- `feature/interval/.../IntervalHeartRateRecalculator.kt`: 통합 테스트에 포함하는 재시도도 같은 테스트 scheduler 사용.
- debug 저장소·동기화·Gradle·lockfile·assets: 별도 테스트 공간, 전송 차단, 결과 보관과 신규 실행 초기화, 릴리스 누출 검사.

## Complexity Tracking

헌법 위반 없음. 정당화할 항목이 없다. 신규 JVM 모듈과 debug adapter는 입력 생성과 Android 연결을 분리하기 위한 경계다.

| Violation | Why Needed | Simpler Alternative Rejected Because |
|-----------|------------|-------------------------------------|