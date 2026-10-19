# Implementation Plan: 달리기 결과 리포트

**Branch**: `docs/S15P31E104-73` | **Date**: 2026-10-19 | **Spec**: [spec.md](spec.md)

**Input**: `specs/009-run-result-report/spec.md`(2026-10-16 작성, 2026-10-19 점수·별 삭제와 004 정리 반영본)

## Summary

달리기가 끝나면 휴대폰이 바로 결과를 계산한다. `core/domain/report`의 순수 Kotlin 판정 엔진이 GAP 반영 1분 페이스로 범위 안 시간 비율, 1km GAP 구간 페이스 변동계수, 통과, 목표 거리 실측 기록, MET 칼로리, 다음에 고칠 점 하나, 다음 달리기 추천을 만들어 001 `report` 영역에 한 번 쓴다. 004는 이 값을 읽어 판정·승급하고, 결과 화면은 004의 판정 상태와 함께 Room을 관찰해 그린다. 서버는 다시 계산하지 않고 값의 일관성만 검사한다.

고도는 GPS 고도 대신 우리 서버가 들고 있는 수치표고모델(DEM)에서 조회한다. 종료 직후 한 번 1.5초 안에 조회하고, 실패하면 GAP 없이 원 페이스로 계산한다. 경로 지도는 외부 지도 없이 기기 안 Canvas로 그리고(지도 SDK는 확인 필요), 지표 그래프는 같은 시간축을 공유하는 Canvas 차트를 직접 만든다. 기록 카드는 Compose 화면을 Bitmap으로 떠서 Android 공유 시트로 보낸다. 피로(008)·인터벌(007)·AI 피드백(010) 섹션은 고정 자리에 각 스펙이 넘긴 모델을 그린다.

## Technical Context

**Language/Version**: 001 [plan.md](../001-foundation/plan.md)를 따른다(Kotlin 2.2.20, Compose, minSdk 28, Spring Boot 3.5 + PostgreSQL 16).

**Primary Dependencies**: 001 공통 스택. 추가: Compose `GraphicsLayer`(카드 Bitmap), AndroidX Activity `PickVisualMedia`(사진 선택), `FileProvider`(공유). 서버는 DEM 조회에 `mil.nga:tiff`(GeoTIFF 읽기)를 쓴다. 차트·지도는 외부 라이브러리 없이 Compose Canvas로 만든다([research.md](research.md) 4·5절).

**Storage**: 001 `RunRecord`의 report 영역(`inRangeTimeRatio`, 변동 폭, `passed`, `perceivedExertion`, `recommendation`), `CalorieEstimate`, `TargetDistanceMeasurement`. 009 추가 항목(고칠 점, GAP 출처, 기록 카드, 그래프 캐시)은 [data-model.md](data-model.md). 그중 동기화가 필요한 report 필드는 001 1.1.0 minor 개정을 요청한다.

**Testing**: JUnit5 단위 테스트(판정·변동계수·실측 기록·칼로리·고칠 점·추천), 손계산 표본 10개 golden 테스트(SC-002), Compose UI test(섹션 순서·"측정 안 됨"·"판정 중"), Macrobenchmark(결과 표시 3초·2시간 그래프 드래그 프레임), 서버 Testcontainers + OpenAPI 계약 테스트(DEM 조회·축하 이력).

**Target Platform**: Android phone(001). "워치만" 기록은 휴대폰으로 넘어온 뒤 같은 엔진으로 계산한다. 서버 Linux/JDK 21.

**Project Type**: 001 monorepo의 `core/domain/report` + `feature/report` + 서버 `elevation` 패키지.

**Performance Goals**: 종료 → 통과 여부·비율·요약 표시 3초 이내(SC-001, DEM 조회 1.5초 포함). 2시간 기록 그래프에서 커서 드래그 중 프레임 드롭 없이 60fps(SC-006). 카드 공유까지 3번 탭 이하(SC-008).

**Constraints**: 오프라인에서도 결과 표시(DEM만 생략), 점수·별 없음, 확정 값은 재열람 때 다시 계산하지 않음, 카드에 위치·경로·이름 없음, 좌표를 외부 지도·고도 업체에 보내지 않음(001 research 9절).

**Scale/Scope**: 5개 User Story, FR-001~037, SC-001~008. 2시간 기록(경로 점 7,200개 내외) 기준으로 설계한다.

## Constitution Check

헌법 1.0.0 기준으로 조사 전과 설계 후를 평가했다. PASS는 이번 문서 작업 범위에 대한 판정이며 구현·MR 게이트 통과를 뜻하지 않는다.

| 원칙·게이트 | 조사 전 | 설계 후 | 근거 |
| --- | --- | --- | --- |
| I. 컨텍스트 확인 | PASS | PASS | `AGENTS.md`, `CLAUDE.md`, `docs/conventions/jira.md`, 헌법, 001 plan 산출물, 009와 004·006·007·008·010·011·012·013 spec을 읽었다. Cushion 라이브러리 지정은 없다. |
| II. spec·Jira 우선 | PASS | PASS | 기존 009 spec의 plan 단계다. 코드·tasks·Jira는 바꾸지 않는다. spec과 어긋나는 점은 spec을 고치지 않고 [research.md](research.md) 14절에 남겼다. |
| III. 브랜치·통합 | PASS | PASS | `core.hooksPath=.githooks` 확인. 통합 전 `origin/dev` 병합은 MR 단계에서 한다. |
| IV. 이름·커밋·MR 단위 | PASS | PASS | 001~012 plan 단일 MR은 사용자 지시를 따른다. 구현 MR 단위는 바꾸지 않는다. |
| V. 한국 개발자의 글 | PASS | PASS | 설명은 한국어, 타입·경로·키는 English 식별자다. 화면 문구는 "목표 페이스로 달린 시간"으로 통일했다. |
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
│   ├── screen-slots.md      # 007·008·010·012가 채우는 화면 자리
│   ├── gap-elevation.md     # 006·008과 함께 쓰는 DEM 고도·GAP 계산
│   └── openapi.yaml         # 새 서버 API(DEM 조회)
└── checklists/requirements.md
```

`tasks.md`는 `/speckit-tasks` 단계에서 만든다.

### Source Code (repository root)

```text
android/core/domain/src/main/kotlin/com/learnrun/core/domain/report/
├── ReportRuleSet.kt                 # 초안 값·버전, shared/rules/report-rules.json에서 생성
├── gap/GradeAdjustedPace.kt         # Minetti 비용식, 경사 평활화
├── gap/MinutePaceSeries.kt          # 이동 시간 1분 GAP 페이스, 제외 구간
├── judge/InRangeRatioCalculator.kt
├── judge/SplitPaceVariation.kt      # 1km GAP 변동계수
├── judge/TargetDistanceMeasurer.kt  # FR-034
├── judge/ReportJudgementEngine.kt   # 001 JudgementEngine 구현, FR-003·005·006·007·035
├── calorie/MetCalorieEstimator.kt   # 001 CalorieEstimator 구현, 011과 공유
├── coaching/ImprovementSelector.kt  # 고칠 점 하나
├── coaching/RecommendationPolicy.kt # 기록 유지·기록 도전·제안 없음
├── chart/ChartSeriesBuilder.kt      # 10초 평활화·LTTB 600점·배경 띠
└── card/CardContentBuilder.kt       # 카드에 얹을 값, 위치 정보 차단
android/core/designsystem/src/main/kotlin/com/learnrun/core/designsystem/
├── chart/SyncedMetricCharts.kt      # 쌓인 차트·공유 커서
├── chart/LineChart.kt / BarChart.kt # 같은 Canvas 기반의 선·막대(011 성장세·체중·요일 막대)
└── route/RouteCanvas.kt             # 지도 없는 경로 그림
android/core/data/src/main/kotlin/com/learnrun/core/data/
└── elevation/ElevationRepository.kt # 서버 DEM 조회, 1.5초 timeout
android/feature/report/src/main/kotlin/com/learnrun/feature/report/
├── FinalizeRunResultUseCase.kt      # 종료 처리 순서: DEM → GAP → 008 마감 → 판정 → 저장
├── ResultScreen.kt / ResultViewModel.kt
├── sections/                        # 섹션 자리 렌더러(Fatigue·Interval·AiFeedback·Xp)
├── charts/MetricDetailScreen.kt
├── card/RecordCardScreen.kt / CardRenderer.kt / ShareLauncher.kt
├── navigation/ReportNavigation.kt   # FR-037
└── di/ReportModule.kt
android/core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/report/
└── ReportGoldenSamples.kt           # 손계산 표본 10개
android/benchmark/src/main/kotlin/com/learnrun/benchmark/
└── ReportBenchmark.kt               # 결과 표시 3초·그래프 드래그 프레임(Macrobenchmark)
server/src/main/kotlin/com/learnrun/
├── elevation/                       # DEM 타일 로더·조회 API
└── run/report/ReportConsistencyValidator.kt
shared/rules/report-rules.json
```

**Structure Decision**: 계산은 모두 `core/domain/report`의 순수 함수다. 004·010·011은 `feature/report`를 import하지 않고 001 `RunRecord`와 `core/domain/report`의 공개 계약만 읽는다. 차트·경로 그림은 011도 쓰므로 `core/designsystem`에 둔다. 종료 처리 순서(`FinalizeRunResultUseCase`)는 009가 소유하고, 008의 `FatigueFinalizer`와 004의 `StageRuleEngine.applyJudgement`를 port로 호출한다. 서버는 report 영역을 다시 계산하지 않고 `ReportConsistencyValidator`로 값 사이 관계(비율 ↔ 통과 ↔ 실측 기록 ↔ 목표 기록)만 검사해 어긋나면 422로 거절한다.
