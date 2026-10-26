# Implementation Plan: 달리기 전 준비 — 체크인·GPS·날씨

**Branch**: `docs/S15P31E104-73` | **Date**: 2026-10-19 | **Spec**: [spec.md](spec.md)

**Input**: `specs/005-pre-run-checkin/spec.md`와 001 FOUNDATION 결정([plan](../001-foundation/plan.md), [research](../001-foundation/research.md), [data-model](../001-foundation/data-model.md), [contracts](../001-foundation/contracts/))

## Summary

005는 시작 버튼을 누르기 전까지의 한 화면(`feature/prerun`)이다. 화면은 두 모드다.

- **스테이지 시작 화면**: 004의 `TodayRunPlan`으로 오늘의 달리기·목표·이번 주 몇 번째인지를 보여 주고, 종류·단계 선택 → 체크인 → 달리기 방식 요약 한 줄 → 날씨 → GPS 상태·시작 버튼 순으로 놓는다.
- **측정 모드 시작 화면**: 맨 위에 003 `FirstAssessmentGuideCard(plan)`(`AssessmentPlanFactory.create(profile, stage)`로 만든 plan)을 두고 체크인·종류 선택 없이 달리기 방식 → 날씨 → GPS → 시작으로 간다.

준비 값은 `PreRunDraft`(Room 로컬 전용, 체크인 완료 후 30분 유효)에 모았다가 시작 버튼에서 `PreRunStartRequestFactory`로 006 `RunStartRequest`를 만든다. 유효 달리기 방식이 PHONE인데 프로필 기본값과 draft의 `phonePosition`이 모두 null이면 위치 선택지를 펼치고 시작 버튼을 비활성화한다. `PreRunStartRequestFactory`도 같은 조건을 다시 검사해 위치 없는 PHONE 요청을 만들지 않는다. 휴대폰만·휴대폰+워치는 006 `RunSessionController.start`에 직접 넘기고(시작 버튼 연결의 소유자는 005), 워치만은 005가 runId를 한 번 발급해 요청에 넣고, 004 `prepareStart`(mode = WATCH)로 재측정 교체를 적용한 같은 runId의 snapshot과 함께 013 `WatchPrepSender`에 넘긴다(013 contracts/watch-prerun.md §2). 인터벌이면 007 `IntervalPlanner`가 만든 `IntervalPlan`을 시작 화면의 인터벌 구역에 보여 주고 `policyInput`으로 넣는다. `policy`는 006이 `start.kind`에서 정한다. 측정은 003 `AssessmentStartMapper`로 시작 요청을 만든다. 휴대폰 run의 id 발급·시작 조건 저장은 006·004가 한다. 005는 run을 만들지 않으며, 달리기 방식과 휴대폰 위치 기본값은 시작 성공 뒤에만 갱신한다.

기술 선택은 두 가지다. GPS 준비는 006 `LocationUpdates` port(구현 `FusedLocationSource`, core/data)의 고정밀 요청으로 정확도 20m 이내·5초 이내 fix를 "잡힘"으로 본다. 날씨는 서버가 기상청 초단기예보를 대신 호출하는 `GET /weather/wind`로 받는다. 앱은 좌표를 소수 둘째 자리로 줄여 보내고 서버는 5km 격자로만 외부에 묻는다.

## Technical Context

**Language/Version**: 001과 같다.

**Primary Dependencies**: 001 공통 스택 + 아래 005 전용 항목.
- phone: 006 `LocationUpdates` port(core/domain `tracking`)를 그대로 쓴다. 구현은 006이 `core/data/location`에 둔 `FusedLocationSource`(play-services-location, `Priority.PRIORITY_HIGH_ACCURACY`, 1초)이고, 위치 서비스 꺼짐도 같은 port의 `availability()`(`PROVIDERS_CHANGED_ACTION` 기반)가 낸다. `androidx.lifecycle` `repeatOnLifecycle(STARTED)`(화면을 벗어나면 GPS 요청 해제).
- server: Spring `RestClient`, Caffeine 캐시, 기상청 단기예보 조회서비스(공공데이터포털) 초단기예보 `getUltraSrtFcst`의 `WSD`(풍속 m/s)·`VEC`(풍향 deg). 외부 제공자는 `WeatherProvider` port 뒤에 둔다.

**Storage**: Room 로컬 전용 `prerun_drafts`, `weather_cache`. 서버 DB 표는 추가하지 않는다(날씨는 메모리 캐시). 출발 시 체크인(`painAreas`)·방식·휴대폰 위치·자동 일시정지·날씨는 001 계약 1.1.0 RunRecord에 들어간다. 상세는 [data-model.md](data-model.md).

**Testing**: 001 도구 + `GpsReadinessEvaluator`·`WeatherFreshnessPolicy`·`PreRunValidator` 순수 단위 테스트, `FakeLocationUpdates`(006 `LocationUpdates` fake)로 GPS 상태 전이 테스트, 013 `FakeWatchStatusProvider`·`FakeWatchPrepSender`(core/fixtures `watch`)로 방식 잠금·워치 전달 테스트, Compose UI test로 접힘·펼침·권한 카드·잠금 상태와 PHONE 휴대폰 위치 미선택 시작 차단을 확인한다. `PreRunStartRequestFactory`는 위치 없는 PHONE 요청을 거부하는지 별도로 검사한다. 서버는 WireMock으로 기상청 응답을 고정하고 격자 변환·캐시·장애 응답을 검사한다.

**Target Platform**: phone(minSdk 28). 워치만 방식은 준비 값 전달까지이며 워치 GPS 대기·시작은 013.

**Project Type**: 001의 Android phone·watch + REST API monorepo.

**005 전용 기술 요소**:
- `GpsFixMonitor`(core/data): 화면이 STARTED일 때만 006 `LocationUpdates.fixes()`를 구독한다. 006 추적과 같은 소스를 써서 출발 직후 fix 기준이 달라지지 않게 한다. 005 전용 위치 소스는 만들지 않는다. 006 추적 runner가 자기 요청을 등록했다는 ack를 받은 뒤 해제한다.
- 실제 구현은 core/domain `PreRunGpsMonitor.observe(mode): Flow<PreRunGpsReading>` port로 주입한다. `PreRunDestination`의 `repeatOnLifecycle(STARTED)`가 ViewModel의 수집을 소유하며, 취소하면 data 모니터의 위치 구독도 해제한다. 권한·서비스 복구와 재진입 시 fix·탐색 타이머를 초기화하고, WATCH는 휴대폰 위치를 구독하지 않는다. 시작 성공 시 준비 수집만 취소하며 006의 앱 범위 추적은 유지한다.
- GPS 인계 ack는 006 RunSession 계약 1.2.0의 `start` 성공 또는 `Started`로 확인한다. 006 추적 구독은 `fixes(onRegistered)`의 실제 OS 요청 등록 완료 뒤에만 시작을 알린다. 첫 fix는 기다리지 않으며 등록 실패·시간 초과(5초 초안 값, 구독이 살아 있으면 한 번 더 기다려 최대 10초)는 `LOCATION_REGISTRATION_FAILED`로 반환해 draft를 유지한다. 별도 공개 시작 API는 추가하지 않는다.
- PHONE_WATCH 시작 요청 중에는 `PreRunState.waitingForWatchStart`로 시작 바의 "워치 연결을 확인하고 있어요"와 비활성 버튼을 표시한다(FR-033). 요청 종료 시 대기 상태를 해제하며, 005에는 타이머·워치 측정 확인·fallback 로직을 추가하지 않는다. 기록 생성 전 최대 10초 확인은 013 `PhoneWatchSessionBridge`와 006의 책임이며, 실제 연결 검증은 013 U2 병합 후 수행한다.
- 위치 서비스 켜짐 여부: 001 `PermissionStateProvider`는 권한만 다루므로 006 `LocationUpdates.availability()`를 쓴다. 005가 별도 provider를 만들지 않는다.
- `WeatherRepository`(core/data): Room 캐시 우선, 1시간·10km 규칙으로 재요청, 실패 시 빈 값. `LocationUpdates`에는 마지막 위치 조회가 없으므로 GPS 전에는 첫 fix(정확도 무관)를 기다린다.
- `PreRunStartRequestFactory`(feature/prerun): draft·004 선택·003/007 plan을 006 `RunStartRequest`로 묶고, PHONE이면 `phonePosition`이 있는지 마지막으로 검증한다([contracts/prerun-handoff.md](contracts/prerun-handoff.md)).
- 날씨 서버 `com.learnrun.weather`: 위경도 → 기상청 Lambert 격자 변환, 격자·발표 시각 키 캐시, 3시간 slice.
- 코치 문구(통증·바람·첫 구간·GPS 안내·방식 잠금 4종)는 `core/domain`의 005 `PhraseSource`에 키로 등록하고 001 `shared/coach/coach-rules.json`을 읽는 `CoachPhraseRuleChecker`를 통과시킨다. 규칙 원본인 JSON에는 문구 키를 넣지 않는다.

**Performance Goals**: SC-001 체크인·방식 선택 평균 30초 이내(GPS 대기 제외, 사용자 측정). 화면 첫 프레임은 Room만으로 그리고 날씨·GPS는 이후 채운다. 날씨 응답 p95 2초(서버 캐시 hit 기준 내부 목표), 타임아웃 5초 뒤 "날씨를 못 가져왔어요". SC-004 네트워크 연결 시 날씨 표시율 95%는 운영 지표로 본다.

**Constraints**: GPS 잡힘 전 출발 0건(SC-002). 날씨 실패가 시작을 막지 않음(SC-007). 화면을 벗어나면 GPS 해제(FR-022). 좌표는 외부 제공자에 원본으로 보내지 않는다(001 FR-017 정신). 문구는 코치 규칙(해요체, 원인·질환 언급 금지).

**Scale/Scope**: User Story 5개, FR-001~033, SC-001~007. 화면 1개(두 모드), 서버 endpoint 1개.

## Constitution Check

헌법 1.0.0 기준. 조사 전과 설계 후를 평가했다. PASS는 이번 문서 작업 범위에 대한 판정이다.

| 원칙·게이트 | 조사 전 | 설계 후 | 근거 |
| --- | --- | --- | --- |
| I. 컨텍스트 확인 | PASS | PASS | `AGENTS.md`, `CLAUDE.md`, 헌법, 001 plan 산출물, 005 spec·checklist, 003·004·006·007·009·013 해당 절을 읽었다. |
| II. spec·Jira 우선 | PASS | PASS | 기존 005 spec의 plan이다. 2026-10-20 clarification의 PHONE 휴대폰 위치 필수 선택 규칙을 반영했고, 기존 분석에서 남은 불일치는 [research.md](research.md) §11에 유지했다. Jira는 건드리지 않았다. |
| III. 브랜치·통합 | PASS | PASS | 규칙에 맞는 `005-pre-run-checkin/spec` 브랜치에서 작업한다. push·merge는 실행하지 않았다. |
| IV. 이름·커밋·MR 단위 | PASS | PASS | 이번 산출물 변경은 005 spec 브랜치에 한정했고 커밋·MR은 만들지 않았다. |
| V. 한국 개발자의 글 | PASS | PASS | 본문은 한국어, 식별자·경로는 영어. |
| 산출물 위치·범위 | PASS | PASS | `specs/005-pre-run-checkin/` 안에만 썼다. 001 CheckIn·RunRecord·UserProfile·PermissionState는 재정의하지 않는다. |
| 001 공통 계약 준수 | PASS | PASS | 서버 endpoint 1개(`/weather/wind`)만 추가하고 001 `WeatherHour`를 재사용한다. 통증 부위 목록·`autoPause`·`defaultPhonePosition` nullable은 001 계약 1.1.0을 따른다. nullable은 처음 사용자의 미선택 상태를 나타내며, PHONE 시작 전 필수 선택은 005에서 검증한다. |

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
│   └── prerun-handoff.md        # 006 RunStartRequest·013 전달 출력, 003·004·006·007 입력, 화면 slot
└── checklists/requirements.md
```

### Source Code (repository root)

```text
android/
├── core/domain/src/main/kotlin/com/learnrun/core/domain/prerun/
│   ├── PreRunConfig.kt              # 초안 값(20m, 60초, 30분, 1시간, 3시간, 5m/s, 10km)
│   ├── PainArea.kt                  # 통증 부위 코드 8개
│   ├── PreRunValidator.kt           # 체크인 필수·방식 잠금·PHONE 휴대폰 위치 필수 규칙
│   ├── RunModePolicy.kt             # 워치 상태·인터벌·측정에 따른 방식 잠금, 접힘/펼침
│   ├── GpsReadinessEvaluator.kt     # fix → SEARCHING/READY/SLOW/UNAVAILABLE
│   ├── WeatherFreshnessPolicy.kt    # 1시간·10km·3시간 slice
│   ├── PreRunPhrases.kt             # 시작 화면 안내·방식 잠금 문구 키
│   └── model/                       # PreRunDraft, PreRunState, GpsStatus, RunModeLock, WindForecast …
├── core/domain/src/main/kotlin/com/learnrun/core/domain/weather/WindRules.kt   # 강풍 5m/s. 006 TrackingRuleConfig.headwindMps 기본값도 이 값을 쓴다
├── core/data/src/main/kotlin/com/learnrun/core/data/prerun/
│   ├── PreRunDraftRepositoryImpl.kt
│   ├── room/                        # PreRunDraftEntity, WeatherCacheEntity, DAO
│   └── location/                    # GpsFixMonitor(006 LocationUpdates 사용)
├── core/data/src/main/kotlin/com/learnrun/core/data/weather/
│   ├── WeatherRepositoryImpl.kt
│   └── remote/WeatherApi.kt         # weather-api.yaml Retrofit
├── core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/prerun/   # FakeLocationUpdates, FakeTodayRunPlanReader, FakeRunSessionController, FakeWeatherApi
│                                                                     # 013 Fake는 core/fixtures/watch 것을 그대로 쓴다
├── feature/prerun/src/main/kotlin/com/learnrun/feature/prerun/
│   ├── PreRunRoute.kt               # stage()·assessment(type), app 모듈이 등록
│   ├── PreRunScreen.kt              # 스테이지·측정 모드 공용 화면, selectionPanel·intervalSection·assessmentGuide slot
│   ├── PreRunViewModel.kt
│   ├── section/                     # TodayRunCard, CheckInSection, RunModeSummary, WeatherSection, GpsStartBar, LocationPermissionCard
│   ├── settings/AutoPauseSettingItem.kt   # app SettingsScreen의 "목표·달리기" 그룹에 넣는 항목
│   └── usecase/                     # ObservePreRunState, SaveCheckIn, PreRunStartRequestFactory, StartRun, SendToWatch
└── app/src/main/kotlin/com/learnrun/app/
    ├── navigation/LearnRunNavHost.kt   # run-start/stage·run-start/assessment/* 자리 화면을 PreRunRoute로 교체, 004·007·003 slot 연결
    └── settings/SettingsScreen.kt      # AutoPauseSettingItem 배치(001 파일에 추가)
server/src/main/java/com/learnrun/weather/
├── WeatherController.java
├── WeatherService.java                # 3시간 slice, 캐시
├── KmaGridConverter.java              # 위경도 → (nx, ny)
├── WeatherProvider.java               # port
└── kma/KmaUltraShortForecastClient.java
server/src/main/resources/application.yaml   # learnrun.weather.kma.* (service key는 환경 변수)
server/src/test/java/com/learnrun/weather/  # 격자 변환·WireMock·계약 테스트
shared/coach/coach-rules.json                 # 005 문구 키 추가
```

**Structure Decision**: 화면 로직은 `feature/prerun`, 판단 규칙은 `core/domain/prerun`에 두어 013 워치가 같은 GPS 판정 기준(정확도 20m)과 방식 규칙을 쓸 수 있게 한다. `feature/prerun`은 다른 feature 모듈과 core:data에 의존하지 않는다(루트 `build.gradle.kts`의 feature 의존 검사). 004 계획은 core/domain port `TodayRunPlanReader`(구현 `ObserveTodayRunPlan`, core/data)로 받고, `ResolveRunSelection`(core/domain)은 그대로 쓴다. `GpsFixMonitor`·`WeatherRepository`처럼 core/data에 두는 구현도 core/domain port로 주입받는다. 종류·단계 선택은 004 `RunSelectionPanel`, 인터벌 구역은 007 `IntervalPlanSection`, 측정 안내 카드는 003 `FirstAssessmentGuideCard`를 app 모듈이 slot으로 넣고, 005는 세 기능의 규칙을 다시 구현하지 않는다. 자동 일시정지 설정 항목은 001 설정 뼈대의 "목표·달리기" 그룹에 들어가지만 구현은 `feature/prerun`의 `AutoPauseSettingItem` composable이고 app 모듈 `SettingsScreen`이 배치한다. 위치는 006 `LocationUpdates`를 재사용한다. 서버 없이 개발할 때는 `FakeWeatherApi`로 성공·실패·지연을 재현한다.
