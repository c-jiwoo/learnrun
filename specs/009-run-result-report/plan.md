# Implementation Plan: 러닝 결과 리포트

**Branch**: `docs/S15P31E104-73` | **Date**: 2026-10-19 | **Spec**: [spec.md](spec.md)

**Input**: `specs/009-run-result-report/spec.md`(2026-10-16 작성, 2026-10-19 점수·별 삭제와 004 정리 반영본, 2026-10-21 clarify 4건 반영)

## Summary

러닝이 끝나면 휴대폰이 바로 결과를 계산한다. `core/domain/report`의 순수 Kotlin 판정 엔진이 GAP 반영 1분 페이스로 범위 안 시간 비율, 1km GAP 구간 페이스 변동계수, 통과, 목표 거리 실측 기록, MET 칼로리, 다음에 고칠 점 하나, 다음 러닝 추천을 만들어 001 `report` 영역에 한 번 쓴다. 004는 이 값을 읽어 판정·승급하고, 결과 화면은 004의 판정 상태와 함께 Room을 관찰해 그린다. 서버는 다시 계산하지 않고 값의 일관성만 검사한다.

고도는 GPS 고도 대신 우리 서버가 들고 있는 수치표고모델(DEM)에서 조회한다. 종료 직후 한 번 1.5초 안에 조회해 006 `GapCalculator`로 1km `gapSplits`를 확정하고(이 use case가 유일한 최종 writer), 실패하면 006이 기기 고도로 쓴 값을 그대로 둔다. DEM 조회 API와 앱 연동은 이번에 만들고 로컬 서버·Testcontainers로 검증하며, 실제 DEM 데이터 적재와 배포는 개발 서버(learn-run.run)에서 한다(tasks Phase 9 T089, 2026-11-03에 새 EC2를 기다리지 않기로 정함). 경로 지도는 `RouteMapRenderer` 뒤의 카카오맵 SDK 위에 그리고, 카카오맵 플래그(`learnrun.kakaoMapEnabled`, 기본 off)가 꺼져 있거나 앱 키가 없거나 SDK를 못 쓰는 환경(테스트·에뮬레이터·키 미설정)에서는 지도 배경 없는 `RouteCanvas`로 그린다. 001이 카카오맵 사용을 정하기 전까지 release 빌드는 플래그를 켜지 않는다. 지표 그래프는 011이 만든 `LineChart` 기본형을 확장해 같은 시간축을 공유하는 `SyncedMetricCharts`로 그린다(2026-11-16 별도 지표 그래프 화면과 진입은 폐기했다. 카드 안 그래프는 spec FR-041·FR-049를 따른다). 기록 카드는 Compose 화면을 Bitmap으로 떠서 Android 공유 시트로 보낸다. 피로(008)·AI 피드백(010) 섹션은 고정 자리에 각 스펙이 넘긴 모델을 그린다. 짧은 기록은 006 종료 처리에서 서버 전송을 보류하고, "보관"·응답 없이 이탈·다음 앱 실행 때 보내며 "버리기"면 로컬에서만 지운다. 이동 3분 미만 러닝은 묻지 않고 006 종료 저장 직후 지우고, 저장 여부는 이동 3분 이상·0.5km 미만 기록에만 묻는다(spec FR-006). "워치만" 짧은 기록 예외는 "워치만" 방식과 함께 2026-11-16 없앴다(S15P31E104-622).

## 2026-11-09 늘리기 거리·실패 이유 변경

(2026-11-16 취소, S15P31E104-622: 이 문단과 아래 두 문단의 경사 보정 거리·0.99 여유·`paceCollapsed`·`report-1.4.0` 계획은 폐기했다. 판정은 실제 거리 ≥ 목표 거리, 규칙 버전은 report-1.3.0이다.) 001 계약 1.7.0의 선택 필드 `FixedTimeDistanceMeasurement.gapDistanceMeters`·`Report.paceCollapsed`가 먼저 들어온 뒤 009가 계산·저장·판정·표시를 구현한다(tasks T131~T138). 고정 시간 안 실제 거리와 같은 구간의 GAP 거리를 페이스 판정과 같은 출처(DEM → 기기 고도 → 없음)로 계산하고, 고도 자료가 없으면 null로 저장한다. 판정 거리는 `gapDistanceMeters ?: distanceMeters`, 늘리기 거리 조건은 그 러닝 목표 거리 × 0.99 이상(초안 값)이다. 완료·70%·깊이 가드와 줄이기·버티기 조건은 유지하며 기록 유지·도전은 같은 기준이다.

깊이 가드 결과는 `paceCollapsed`에 저장한다(true: 처짐, false: 가드 통과, null: 미판정). 화면은 저장값을 읽되 1.7.0 전 null은 기존 소거법을 쓴다. 실패 이유는 미완료 → 처짐 → 범위 70% 미달 → 거리 부족 또는 목표 기록 미달 순서로 고른다. 실제 거리·목표 기록 줄은 항상 보이고 판정 거리가 다르면 경사 반영 거리도 보인다.

규칙 버전은 `report-1.4.0`이다. 서버는 EXTEND 통과의 판정 거리 ≥ 목표 × 0.99, paceCollapsed=true이면 passed=false, gapDistanceMeters가 있으면 0 이상인지 검사한다. 이전 report는 예전 규칙으로 검사하고 재판정하지 않는다. 아래의 과거 변경 버전은 당시 이력이다.

## Technical Context

**Language/Version**: 001 [plan.md](../001-foundation/plan.md)를 따른다(앱 Kotlin 2.2.20, Compose, minSdk 28, 서버 Java 21 + Spring Boot 3.5 + PostgreSQL 16).

**Primary Dependencies**: 001 공통 스택. 추가: Compose `GraphicsLayer`(카드 Bitmap), AndroidX Activity `PickVisualMedia`(사진 선택), `FileProvider`(공유). 카카오맵 Android SDK `com.kakao.maps.open:android:2.15.2`(maven `https://devrepo.kakao.com/nexus/repository/kakaomap-releases/`, 앱 키는 `local.properties` → `BuildConfig.KAKAO_NATIVE_APP_KEY`, 저장소에 커밋하지 않음. 사용 여부는 별도 플래그 `learnrun.kakaoMapEnabled` → `BuildConfig.KAKAO_MAP_ENABLED`, 기본 false). 서버는 DEM 조회에 `mil.nga:tiff`(GeoTIFF 읽기)를 쓴다. 차트와 지도 fallback(`RouteCanvas`)은 외부 라이브러리 없이 Compose Canvas로 만든다([research.md](research.md) 4·5절).

**Storage**: 001 `RunRecord`의 report 영역(`inRangeTimeRatio`, `passed`, `perceivedExertion`, `recommendation`과 001 계약 1.1.0의 `splitPaceCv`·`improvement`·`gapSource`·`elevationProfile`), `CalorieEstimate`, `TargetDistanceMeasurement`, tracking의 확정 `gapSplits`. 기기에만 두는 보조값(`ReportDetail`)과 기록 카드, 짧은 기록 전송 보류(`run_upload_holds`)는 Room에 둔다([data-model.md](data-model.md)).

**Testing**: JUnit5 단위 테스트(판정·변동계수·실측 기록·칼로리·고칠 점·추천·종료 GAP 확정), 손계산 표본 10개 golden 테스트(SC-002), Compose UI test(섹션 순서·구간 페이스 고르기·"측정 안 됨"·"판정 중"), Macrobenchmark(종료 직후 결과 표시 3초. "워치만" 수신 직후 측정과 2시간 그래프 드래그 프레임은 2026-11-16 "워치만" 방식·별도 지표 그래프 폐기로 뺐다), 서버 OpenAPI 계약 테스트(DEM 조회, Testcontainers PostgreSQL + 샘플 GeoTIFF 타일), 짧은 기록 전송 보류 테스트(001 sync·006 종료 연동). 실서버 DEM 확인은 개발 서버(learn-run.run)에서 한다(tasks Phase 9 T089).

**Target Platform**: Android phone(001). 서버 Linux/JDK 21. ("워치만" 기록을 넘어온 뒤 계산하던 경로는 2026-11-16 "워치만" 방식과 함께 없앴다, S15P31E104-622.)

**Project Type**: 001 monorepo의 `core/domain/report` + `feature/report` + 서버 `elevation` 패키지.

**Performance Goals**: 종료 → 통과 여부·비율·요약 표시 3초 이내(SC-001, DEM 조회 1.5초 포함). 2시간 기록 그래프 커서 드래그 60fps(SC-006)는 별도 지표 그래프와 함께 2026-11-16 폐기했다. 카드 공유까지 3번 탭 이하(SC-008). 서버 DEM 조회는 캐시에 없는 블록도 1.5초 안에 끝나도록 타일 전체가 아니라 필요한 내부 블록만 읽는다(블록 1개 첫 읽기 약 0.15초, [research.md](research.md) 6절).

**Constraints**: 오프라인에서도 결과 표시(DEM만 생략), 점수·별 없음, 확정 값은 재열람 때 다시 계산하지 않음, 카드에 위치·경로·이름 없음. 경로 좌표와 고도 조회 좌표는 외부 업체에 보내지 않는다(001 research 9절). 카카오맵은 경로 좌표를 SDK 안에서만 그리지만 지도 타일 요청에 화면에 보이는 영역이 실려 카카오로 간다. 이것이 001 원칙에 맞는지는 확인 필요(001 담당 결정)이고, 그 전까지는 기본값이 off인 `learnrun.kakaoMapEnabled`를 직접 켠 로컬 빌드에서만 카카오맵을 쓴다. 키가 있어도 플래그가 꺼져 있으면 `RouteCanvas`를 쓰고, release 빌드는 결정 전까지 플래그를 켜지 않는다([research.md](research.md) 5절). 카카오맵 SDK는 `armeabi-v7a`·`arm64-v8a`만 지원해 x86_64 에뮬레이터·JVM 테스트는 `RouteCanvas`로 돈다. 실제 DEM 데이터 적재와 서버 배포(T089, 개발 서버) 전에는 앱이 DEM 실패 경로(`gapSource=DEVICE`)로 동작한다.

**Scale/Scope**: 5개 User Story, FR-001~037, SC-001~008. 2시간 기록(경로 점 7,200개 내외) 기준으로 설계한다.

## Constitution Check

헌법 1.0.0 기준으로 조사 전과 설계 후를 평가했다. PASS는 이번 문서 작업 범위에 대한 판정이며 구현·MR 게이트 통과를 뜻하지 않는다.

| 원칙·게이트 | 조사 전 | 설계 후 | 근거 |
| --- | --- | --- | --- |
| I. 컨텍스트 확인 | PASS | PASS | `AGENTS.md`, `CLAUDE.md`, `docs/conventions/jira.md`, 헌법, 001 plan 산출물, 009와 004·006·008·010·011·012·013 spec을 읽었다. Cushion 라이브러리 지정은 없다. |
| II. spec·Jira 우선 | PASS | PASS | 기존 009 spec의 plan 단계다. 코드·Jira는 바꾸지 않는다. 2026-10-19 분석 결과로 spec 문구를 고쳤고 맞춘 내용과 남은 점은 [research.md](research.md) 14절에 남겼다. |
| III. 브랜치·통합 | PASS | PASS | `core.hooksPath=.githooks` 확인. 통합 전 `origin/dev` 병합은 MR 단계에서 한다. |
| IV. 이름·커밋·MR 단위 | PASS | PASS | 001~012 plan 단일 MR은 사용자 지시를 따른다. 구현 MR 단위는 바꾸지 않는다. |
| V. 한국 개발자의 글 | PASS | PASS | 설명은 한국어, 타입·경로·키는 English 식별자다. 화면 문구는 "목표 페이스를 지킨 시간"으로 통일했다. |
| 산출물 위치·범위 | PASS | PASS | `specs/009-run-result-report/` 안에만 썼다. 001 엔티티는 참조하고, 새 서버 API만 OpenAPI로 두며 001 schema는 `$ref`로 재사용한다. |

`.specify/extensions.yml`이 없어 전후 hook은 없다. 위반이 없어 Complexity Tracking은 두지 않는다.

## Project Structure

### Documentation (this feature)

```text
specs/009-run-result-report/
├── spec.md
├── plan.md
├── research.md
├── data-model.md
├── quickstart.md
├── contracts/
│   ├── result-values.md     # 004·010·011이 읽는 판정·고칠 점·추천 값
│   ├── screen-slots.md      # 008·010·012가 채우는 화면 자리
│   ├── gap-elevation.md     # 006 GapCalculator·DEM 고도·1분 창, 확정 gapSplits writer
│   └── openapi.yaml         # 새 서버 API(DEM 조회)
├── tasks.md
└── checklists/requirements.md
```

### Source Code (repository root)

```text
android/core/domain/src/main/kotlin/com/learnrun/core/domain/report/
├── ReportRuleSet.kt                 # 초안 값·버전, shared/rules/report-rules.json에서 생성
├── MinutePaceSeries.kt              # 이동 시간 1분 GAP 페이스, segments 제외·끊김(008과 공용)
├── gap/FinalGapResolver.kt          # DEM 고도로 006 GapCalculator 호출, gapSource 결정
├── judge/InRangeRatioCalculator.kt
├── judge/SplitPaceVariation.kt      # 1km GAP 변동계수
├── judge/TargetDistanceMeasurer.kt  # FR-034
├── judge/ReportJudgementEngine.kt   # 001 JudgementEngine 구현, FR-003·005·006·035
├── calorie/MetCalorieEstimator.kt   # 001 CalorieEstimator 구현, 011과 공유
├── coaching/ImprovementSelector.kt  # 고칠 점 하나
├── coaching/RecommendationPolicy.kt # 기록 유지·기록 도전·제안 없음
├── chart/ChartSeriesBuilder.kt      # 5초 평활화·LTTB 600점·배경 띠
├── ShortRunPolicy.kt                # 짧은 기록 전송 보류 여부(006 종료 처리가 부름)
└── card/CardContentBuilder.kt       # 카드에 얹을 값, 위치 정보 차단
android/core/designsystem/src/main/kotlin/com/learnrun/core/designsystem/
├── chart/SyncedMetricCharts.kt      # 쌓인 차트·공유 커서(011 LineChart 기본형 확장)
├── chart/LineChart.kt / BarChart.kt # 011 Foundational이 만드는 기본형. 009는 커서 시각·시간 띠·y 범위 띠 옵션만 더함
├── route/RouteMapRenderer.kt       # 경로 지도 인터페이스(카카오맵·fallback 선택)
└── route/RouteCanvas.kt             # 지도 배경 없는 fallback 경로 그림
android/core/data/src/main/kotlin/com/learnrun/core/data/
├── elevation/ElevationRepository.kt # 서버 DEM 조회, 1.5초 timeout
└── report/UploadHoldRepository.kt  # run_upload_holds, 보류·해제·버리기·시작 때 일괄 해제
android/feature/tracking/src/main/kotlin/com/learnrun/feature/tracking/engine/
└── RunEngine.kt / RunRecovery.kt    # 006 기존 코드. 종료 저장 때 ShortRunPolicy로 hold를 같은 트랜잭션에 넣음
android/feature/report/src/main/kotlin/com/learnrun/feature/report/
├── route/KakaoRouteMap.kt           # 카카오맵 SDK 구현(RouteLine·출발·도착 라벨·끊긴 구간)
├── FinalizeRunResultUseCase.kt      # 종료 처리 순서: DEM → gapSplits 확정(006 GapCalculator) → 008 FatigueFinalizer.finish → 판정 → 저장
├── ResultScreen.kt / ResultViewModel.kt
├── sections/                        # 섹션 자리 렌더러(Fatigue·AiFeedback·Xp)
├── charts/MetricDetailScreen.kt     # 별도 지표 그래프 화면(2026-11-16 spec에서 폐기)
├── card/RecordCardScreen.kt / CardRenderer.kt / ShareLauncher.kt
├── navigation/ReportNavigation.kt   # FR-037
└── di/ReportModule.kt
android/core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/report/
└── ReportGoldenSamples.kt           # 손계산 표본 10개
android/benchmark/src/main/kotlin/com/learnrun/benchmark/
└── ReportBenchmark.kt               # 결과 표시 3초·그래프 드래그 프레임(Macrobenchmark)
server/src/main/java/com/learnrun/
├── elevation/                       # DEM 타일 로더·조회 API(타일 경로 설정값, 테스트는 샘플 GeoTIFF)
└── run/report/ReportConsistencyValidator.java
shared/rules/report-rules.json
server/src/test/resources/elevation/   # 샘플 GeoTIFF 타일(서울 일부·바다)
```

**Structure Decision**: 계산은 모두 `core/domain/report`의 순수 함수다. GAP 계산식은 006 `GapCalculator`를 부르고 따로 두지 않는다. 004·010·011은 `feature/report`를 import하지 않고 001 `RunRecord`와 `core/domain/report`의 공개 계약만 읽는다. 선·막대 기본형은 011이 `core/designsystem/chart`에 만들고, 009는 그 위에 `SyncedMetricCharts`를 만들며 경로 그림 인터페이스(`RouteMapRenderer`)와 fallback(`RouteCanvas`)도 011이 같이 쓰므로 `core/designsystem`에 두고, SDK 의존이 있는 `KakaoRouteMap`은 `feature/report`에 둬서 `core/designsystem`이 카카오 SDK에 의존하지 않게 한다. 종료 처리 순서(`FinalizeRunResultUseCase`)는 009가 소유하고, 확정 `gapSplits`를 한 번 쓴 뒤 008의 `FatigueFinalizer.finish(runId)`와 004의 `StageRepository.finalizeJudgement`를 port로 호출한다. 서버는 report 영역을 다시 계산하지 않고 `ReportConsistencyValidator`로 값 사이 관계(비율 ↔ 통과 ↔ 실측 기록 ↔ 목표 기록)만 검사해 어긋나면 422로 거절한다.

짧은 기록 전송 보류는 006이 이미 dev에 머지된 종료 처리(`RunEngine`·`RunRecovery`)와 001 `RunRepository.finish`·`SyncCoordinator`를 고친다. 판정 규칙(`ShortRunPolicy`)은 009가 소유하고, 006은 종료 저장 트랜잭션에서 이 함수를 불러 hold 행을 함께 쓴다. 해제·버리기는 009 결과 화면과 앱 시작 처리가 맡는다([research.md](research.md) 15절).

## US4 변경: 측정 공백·일시정지 (2026-10-30, S15P31E104-386)

기존 Series.gaps와 PAUSE 띠를 조합해 지표별 표시 구간을 만든다. 겹치면 정지를 우선하고 정지 양쪽은 연결하지 않는다. 표시용 점선은 원본·커서 조회에 추가하지 않는다. 공용 차트에 구간 배경·점선·원인 안내를 추가하고, 정상 선은 범위를 넘지 않는 cubic 곡선을 선택적으로 적용한다. 기존 성장세 차트는 직선을 유지한다. 점선 양 끝값 없음, 정지 중첩, 지표별 신호 공백, 심박 보충을 매핑·UI 테스트로 검증한다. 원본과 저장 스키마는 변경하지 않는다. 헌법 확인: 변경 Task와 기존 Epic 연결, 사용자 승인 완료, 최신 origin/dev 기반 별도 브랜치, 기존 로컬 변경 보존.

## US4 짧은 변화 보존 (2026-10-30, S15P31E104-388)

페이스·GAP 표시 평균을 10초에서 5초로 줄인다. shared/rules/report-rules.json의 paceSmoothingMs를 유일한 기본값으로 유지하고 규칙 버전을 report-1.0.1로 올린다. 판정용 시간 창·통과 기준은 유지한다. demo 비교 표본은 1초 간격에 짧은 가속·감속과 작은 센서 변동을 포함하며 가짜 데이터임을 표시한다. 공용 곡선은 기존 측정점을 통과하며 별도 평균은 추가하지 않는다.

## 가상 표본의 곡선 기준 (S15P31E104-389)

사용자 피드백에 따라 비교 표본의 초 단위 잔진동과 뾰족한 가속·감속을 줄인다. 고도와 비슷한 주기의 변화를 사용하고 가속·감속은 양 끝 기울기가 0인 cosine 구간으로 만든다. 1초 간격과 점 수, 공백·정지 구간은 유지한다. 실제 기록의 값·표시 평균과 공용 곡선 렌더러는 변경하지 않는다.

## 실제 기록 표시선 보정 (S15P31E104-390)

ChartSeriesBuilder의 원본 지표와 LTTB 표본 시각을 유지한다. 실제 기록 화면의 공용 매핑에서 원본 지표를 ±15초 범위, sigma 5초의 시간 가중 Gaussian 평균으로 보정해 표시값만 만든다. 불규칙한 표본 간격은 양 옆 시각의 중간점 기준 시간 가중치로 보정한다. 중복 시각은 표시 계산에서만 합치고 원본은 보존한다. 측정 공백·PAUSE 띠로 연속 조각을 나눠 보정하며 공백 안의 값은 제외한다. 표시 점 수는 기존 display 상한을 유지한다. 커서와 저장·판정 경로는 원본 지표를 계속 사용한다.

## 결과 그래프 위치 유효성 (S15P31E104-391)

ChartSeriesBuilder 전용 입력 경로에서 LocationFilter를 재사용한다. 저장 원본·실시간 엔진·공용 RouteTimeline의 판정 경로를 변경하지 않는다. 유효한 좌표로 페이스·GAP·고도 거리축·처음 1km 띠를 함께 계산하고, 센서 시리즈와 기존 곡선·점선·일시정지 UI는 유지한다. 중단 경계에서 필터 기준점을 분리하고 장시간 유효 위치 부재는 그래프 공백으로 표현한다.

## 페이스 축 가독성 (S15P31E104-392)

짧은 시작 저속값이 전체 y축을 지배하면 주요 변화만 읽기 어려워진다. 표시선의 시간 가중 5~95 백분위·최소 30초/km 폭·15% 여백으로 후보 축을 정하고 극단값이 후보 주요 폭의 2배 이상 밖에 있을 때만 확대한다. 시간 가중치에서 공백·정지를 제외하며 표본 수 20 미만/관측 30초 미만은 전체 범위를 쓴다. 공용 LearnRunToggle로 전체 범위를 복원하고 축 밖 값 안내를 표시한다. 원본 지표·커서·시간축·기존 곡선·측정 유효성 로직은 유지한다.

## 점선 대비와 배경 정리 (S15P31E104-393)

실선·축·유효 지표 계산은 유지하고 표현만 수정한다. 공백 연결선은 cautionText·3dp 전용 토큰과 surface 바탕선을 사용한다. Butt cap과 짧은 구간 길이에 맞춘 대시로 빈 간격을 확보한다. 처음 1km·목표 범위 배경/범례는 009 UI 매핑에서만 숨기고 계산 Band는 유지한다. 실제 상태 띠는 공용 ChartBandLegendItem으로 카드 안에 설명한다.

## 페이스 y축 방향 (S15P31E104-394)

ChartAxis.reversed의 기본값은 false다. 페이스·GAP만 true로 주고 ChartFrame→ChartPlot의 좌표 변환에서 y 방향을 반전한다. range.min/max, 시리즈 값, 곡선 계산, 확대 조건은 그대로다. 같은 변환이 눈금·실선·점선에 적용되며 케이던스·고도·심박·기타 차트는 기본 방향을 유지한다. y 띠는 변환된 두 경계의 min/max를 사용해 양의 높이로 그린다.
