# Implementation Plan: 달리기 전 준비 — 체크인·GPS·날씨

**Branch**: `docs/S15P31E104-73` | **Date**: 2026-10-19 | **Spec**: [spec.md](spec.md)

**Input**: `specs/005-pre-run-checkin/spec.md`와 001 FOUNDATION 결정([plan](../001-foundation/plan.md), [research](../001-foundation/research.md), [data-model](../001-foundation/data-model.md), [contracts](../001-foundation/contracts/))

## Summary

005는 시작 버튼을 누르기 전까지의 한 화면(`feature/prerun`)이다. 화면은 두 모드다.

- **스테이지 시작 화면**: 004의 `TodayRunPlan`으로 오늘의 달리기·목표·이번 주 몇 번째인지를 보여 주고, 종류·단계 선택 → 체크인 → 달리기 방식 요약 한 줄 → 날씨 → GPS 상태·시작 버튼 순으로 놓는다.
- **측정 모드 시작 화면**: 맨 위에 003의 첫 측정 안내 카드를 두고 체크인·종류 선택 없이 달리기 방식 → 날씨 → GPS → 시작으로 간다.

준비 값은 `PreRunDraft`(Room 로컬 전용, 체크인 완료 후 30분 유효)에 모았다가 시작 버튼에서 `PreRunHandoff`로 묶어 006(휴대폰만·휴대폰+워치)이나 013(워치만)에 넘긴다. run id 발급·시작 조건 저장은 006·013이 001 `StageRepository.prepareStart` + `RunRepository.start`로 한다. 005는 run을 만들지 않는다.

기술 선택은 두 가지다. GPS 준비는 Fused Location Provider의 고정밀 요청으로 정확도 20m 이내·5초 이내 fix를 "잡힘"으로 본다. 날씨는 서버가 기상청 초단기예보를 대신 호출하는 `GET /weather/wind`로 받는다. 앱은 좌표를 소수 둘째 자리로 줄여 보내고 서버는 5km 격자로만 외부에 묻는다.

## Technical Context

**Language/Version**: 001과 같다.

**Primary Dependencies**: 001 공통 스택 + 아래 005 전용 항목.
- phone: `com.google.android.gms:play-services-location`(FusedLocationProviderClient, `Priority.PRIORITY_HIGH_ACCURACY`), `LocationManagerCompat.isLocationEnabled`와 `LocationManager.PROVIDERS_CHANGED_ACTION` broadcast(위치 서비스 꺼짐 감지), `androidx.lifecycle` `repeatOnLifecycle(STARTED)`(화면을 벗어나면 GPS 요청 해제).
- server: Spring `RestClient`, Caffeine 캐시, 기상청 단기예보 조회서비스(공공데이터포털) 초단기예보 `getUltraSrtFcst`의 `WSD`(풍속 m/s)·`VEC`(풍향 deg). 외부 제공자는 `WeatherProvider` port 뒤에 둔다.

**Storage**: Room 로컬 전용 `prerun_drafts`, `weather_cache`. 서버 DB 표는 추가하지 않는다(날씨는 메모리 캐시). 출발 시 체크인·방식·휴대폰 위치·날씨는 001 RunRecord에 들어간다. 상세는 [data-model.md](data-model.md).

**Testing**: 001 도구 + `GpsReadinessEvaluator`·`WeatherFreshnessPolicy`·`PreRunValidator` 순수 단위 테스트, FakeLocationSource로 GPS 상태 전이 테스트, Compose UI test로 접힘·펼침·권한 카드·잠금 상태 확인, 서버는 WireMock으로 기상청 응답을 고정하고 격자 변환·캐시·장애 응답을 검사한다.

**Target Platform**: phone(minSdk 28). 워치만 방식은 준비 값 전달까지이며 워치 GPS 대기·시작은 013.

**Project Type**: 001의 Android phone·watch + REST API monorepo.

**005 전용 기술 요소**:
- `GpsFixMonitor`(core/data): 화면이 STARTED일 때만 1초 간격 고정밀 요청. 006과 같은 `LocationSource` adapter를 써서 출발 직후 fix 기준이 달라지지 않게 한다. 006 서비스가 자기 요청을 등록했다는 ack를 받은 뒤 해제한다.
- `LocationServiceStatusProvider`(core/data): 001 `PermissionStateProvider`는 권한만 다루므로 위치 서비스 켜짐 여부를 따로 Flow로 낸다.
- `WeatherRepository`(core/data): Room 캐시 우선, 1시간·10km 규칙으로 재요청, 실패 시 빈 값.
- 날씨 서버 `com.learnrun.weather`: 위경도 → 기상청 Lambert 격자 변환, 격자·발표 시각 키 캐시, 3시간 slice.
- 코치 문구(통증·바람·첫 구간·GPS 안내)는 001 `shared/coach/coach-rules.json`에 키로 추가하고 `CoachPhraseRuleChecker`를 통과시킨다.

**Performance Goals**: SC-001 체크인·방식 선택 평균 30초 이내(GPS 대기 제외, 사용자 측정). 화면 첫 프레임은 Room만으로 그리고 날씨·GPS는 이후 채운다. 날씨 응답 p95 2초(서버 캐시 hit 기준 내부 목표), 타임아웃 5초 뒤 "날씨를 못 가져왔어요". SC-004 네트워크 연결 시 날씨 표시율 95%는 운영 지표로 본다.

**Constraints**: GPS 잡힘 전 출발 0건(SC-002). 날씨 실패가 시작을 막지 않음(SC-007). 화면을 벗어나면 GPS 해제(FR-022). 좌표는 외부 제공자에 원본으로 보내지 않는다(001 FR-017 정신). 문구는 코치 규칙(해요체, 원인·질환 언급 금지).

**Scale/Scope**: User Story 5개, FR-001~032, SC-001~007. 화면 1개(두 모드), 서버 endpoint 1개.

## Constitution Check

헌법 1.0.0 기준. 조사 전과 설계 후를 평가했다. PASS는 이번 문서 작업 범위에 대한 판정이다.

| 원칙·게이트 | 조사 전 | 설계 후 | 근거 |
| --- | --- | --- | --- |
| I. 컨텍스트 확인 | PASS | PASS | `AGENTS.md`, `CLAUDE.md`, 헌법, 001 plan 산출물, 005 spec·checklist, 003·004·006·007·009·013 해당 절을 읽었다. |
| II. spec·Jira 우선 | PASS | PASS | 기존 005 spec의 plan 단계다. spec·tasks·Jira는 건드리지 않았다. spec 불일치는 [research.md](research.md) 마지막 절에 남겼다. |
| III. 브랜치·통합 | PASS | PASS | `docs/S15P31E104-73`에서 작업한다. git 쓰기 명령은 실행하지 않았다. |
| IV. 이름·커밋·MR 단위 | PASS | PASS | 001~012 plan 단일 MR 결정을 따른다. |
| V. 한국 개발자의 글 | PASS | PASS | 본문은 한국어, 식별자·경로는 영어. |
| 산출물 위치·범위 | PASS | PASS | `specs/005-pre-run-checkin/` 안에만 썼다. 001 CheckIn·RunRecord·UserProfile·PermissionState는 재정의하지 않는다. |
| 001 공통 계약 준수 | PASS | PASS | 서버 endpoint 1개(`/weather/wind`)만 추가하고 001 `WeatherHour`를 재사용한다. 001과 어긋나는 부분(통증 부위 복수 선택 등)은 개정 후보로 분리했다. |

적용 범위 안 위반이 없어 Complexity Tracking은 두지 않는다.

## Project Structure

### Documentation (this feature)

```text
specs/005-pre-run-checkin/
├── spec.md
├── plan.md
├── research.md
├── data-model.md
├── quickstart.md
├── contracts/
│   ├── weather-api.yaml         # GET /weather/wind
│   └── prerun-handoff.md        # 006·013에 넘기는 출력, 003·004에서 받는 입력
└── checklists/requirements.md
```

### Source Code (repository root)

```text
android/
├── core/domain/src/main/kotlin/com/learnrun/core/domain/prerun/
│   ├── PreRunConfig.kt              # 초안 값(20m, 60초, 30분, 1시간, 3시간, 5m/s, 10km)
│   ├── PainArea.kt                  # 통증 부위 코드 8개
│   ├── PreRunValidator.kt           # 체크인 필수·방식 잠금 규칙
│   ├── RunModePolicy.kt             # 워치 상태·인터벌·측정에 따른 방식 잠금, 접힘/펼침
│   ├── GpsReadinessEvaluator.kt     # fix → SEARCHING/READY/SLOW/UNAVAILABLE
│   ├── WeatherFreshnessPolicy.kt    # 1시간·10km·3시간 slice
│   └── model/                       # PreRunDraft, PreRunHandoff, GpsStatus, WindForecast …
├── core/domain/src/main/kotlin/com/learnrun/core/domain/weather/WindRules.kt   # 강풍 5m/s(006 공유)
├── core/data/src/main/kotlin/com/learnrun/core/data/prerun/
│   ├── PreRunDraftRepositoryImpl.kt
│   ├── room/                        # PreRunDraftEntity, WeatherCacheEntity, DAO
│   └── location/                    # LocationSource(Fused), GpsFixMonitor, LocationServiceStatusProvider
├── core/data/src/main/kotlin/com/learnrun/core/data/weather/
│   ├── WeatherRepositoryImpl.kt
│   └── remote/WeatherApi.kt         # weather-api.yaml Retrofit
├── core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/prerun/   # FakeLocationSource, FakeWeatherApi
└── feature/prerun/src/main/kotlin/com/learnrun/feature/prerun/
    ├── PreRunScreen.kt              # 스테이지·측정 모드 공용 화면
    ├── PreRunViewModel.kt
    ├── section/                     # TodayRunCard, CheckInSection, RunModeSummary, WeatherSection, GpsStartBar, LocationPermissionCard
    └── usecase/                     # ObservePreRunState, SaveCheckIn, BuildHandoff, StartRun, SendToWatch
server/src/main/kotlin/com/learnrun/weather/
├── WeatherController.kt
├── WeatherService.kt                # 3시간 slice, 캐시
├── KmaGridConverter.kt              # 위경도 → (nx, ny)
├── WeatherProvider.kt               # port
└── kma/KmaUltraShortForecastClient.kt
server/src/main/resources/application.yaml   # learnrun.weather.kma.* (service key는 환경 변수)
server/src/test/kotlin/com/learnrun/weather/  # 격자 변환·WireMock·계약 테스트
shared/coach/coach-rules.json                 # 005 문구 키 추가
```

**Structure Decision**: 화면 로직은 `feature/prerun`, 판단 규칙은 `core/domain/prerun`에 두어 013 워치가 같은 GPS 판정 기준(정확도 20m)과 방식 규칙을 쓸 수 있게 한다. 종류·단계 선택 UI는 004의 `RunSelectionPanel`을 그대로 넣고, 측정 안내 카드는 003이 제공하는 composable을 넣는다. 005는 두 기능의 규칙을 다시 구현하지 않는다. 서버 없이 개발할 때는 `FakeWeatherApi`로 성공·실패·지연을 재현한다.
