# Implementation Plan: 나의 기록

**Branch**: `docs/S15P31E104-73` | **Date**: 2026-10-19 | **Spec**: [spec.md](spec.md)

**Input**: `specs/011-my-records/spec.md`(2026-10-19 갱신본, DEC-011-01~09 포함)

## Summary

011은 001에 저장된 달리기 기록·측정 결과·사다리 이력과 004·009·010·012·013의 결과를 읽어 나의 기록 탭을 만든다. 목록·상세, 최근 7일 요약과 이번 주 진행, 축별 성장세, 누적 거리 비교, 월별 4×4 앨범, 주간 칼로리·체중 추이를 보여 주고, 서버에서는 개인화 학습 동의 기간의 달리기만 가명 학습용 기록으로 쌓는다.

화면 값은 모두 Room에서 계산한다. 통과·승급·인정·XP·칼로리는 각 소유 spec이 저장한 값을 읽기만 하고 다시 계산하지 않는다. 011이 새로 소유하는 저장 데이터는 체중 기록, 누적 거리 이정표, "새 결과" 열람 표시 세 가지와 서버 전용 학습용 기록·가명 대응표다. 체중 기록과 이정표는 001과 같은 outbox·cursor 방식으로 동기화한다. 학습용 기록은 run sync 뒤 서버 job이 만들며 앱에는 API를 열지 않는다. 그래프는 011이 Foundational에서 `core/designsystem/chart`에 만드는 Compose Canvas `LineChart`·`BarChart` 기본형으로 그린다. 009는 이 기본형을 재사용·확장해 `SyncedMetricCharts`를 만든다. 체중 쓰기는 `WeightRecordRepository.addManual(input, entryPoint)` 하나가 원본이며 `core/data` 트랜잭션 하나에서 체중 기록과 프로필 `currentWeightKg`를 함께 쓴다. 이정표·복원 열람 표시는 001 계약 1.1.0 `RunCompleted(runId, origin)` Flow를, 학습용 기록 수집·삭제는 001 서버 `RunAreaApplied`·`ConsentWithdrawn`·`AccountDeletionRequested` `ApplicationEvent`를 받는다.

## Technical Context

**Language/Version**: 001 plan을 따른다. 앱 Kotlin 2.2.20, 서버 Java 21 + Spring Boot 3.5.x, PostgreSQL 16.

**Primary Dependencies**: 001의 Compose·Hilt·Room·WorkManager·Retrofit 스택에 더해 Paging 3(`androidx.paging`, `room-paging`)를 쓴다. 정확한 버전은 구현 때 `gradle/libs.versions.toml`에 고정한다. 그래프는 외부 차트 라이브러리 없이 011이 `core/designsystem/chart`에 만드는 Compose Canvas `LineChart`·`BarChart` 기본형을 쓰고, 009가 이를 재사용·확장한다(research §14). 서버는 001 스택에 Spring `@Scheduled` job만 더한다.

**Storage**: Room — 001의 `runs` 계열 표와 `measurement_results`·`ladder_replacement_history`를 읽고, 011 소유 표 `weight_records`, `distance_milestones`, `run_result_views`, `weight_pace_notices`와 파생 표 `run_cadence_summaries`를 둔다. PostgreSQL — `weight_records`, `distance_milestones`는 기본 schema, 학습용 기록은 `training` schema, 가명 대응표는 `training_link` schema에 두고 DB role을 나눈다. 상세는 [data-model.md](data-model.md).

**Testing**: 001과 같다. 집계 SQL은 Room in-memory + fixture로, 문구·성장선·체중 규칙은 `core/domain` 순수 단위 테스트로, 학습용 기록 수집·삭제는 Testcontainers로 검증한다. 시나리오와 기대값은 [quickstart.md](quickstart.md).

**Target Platform**: 001과 같다(phone minSdk 28). minSdk 28의 SQLite는 window function이 없어 일별 대표 체중·성장 계열 분리는 Kotlin에서 계산한다.

**Project Type**: Android feature module `android/feature/records` + 서버 package `weight`, `milestone`, `training`.

**Performance Goals**: SC-001 기록 500개에서 목록 첫 화면 1초 이내(Paging 3, `(userId, startedAt DESC)` index). 요약·주간 카드는 화면 진입 후 1초 안에 Room 집계를 끝낸다. 학습용 기록 삭제는 철회 서버 수신 뒤 24시간 이내(SC-007), purge job은 1시간 간격이다.

**Constraints**: 조회로 판정·승급·XP·칼로리를 바꾸지 않는다(FR-034·FR-036). 시작 당시 `localDate`·`belongingWeek`·목표로 집계한다(FR-037). 결측은 0으로 채우지 않는다(FR-005·FR-006). 학습용 기록에 사용자·run 식별자, 닉네임, 좌표, 연락처, 사진을 넣지 않는다(FR-030). 체중·칼로리 화면에 의료·영양 진단 문구를 쓰지 않는다(FR-027).

**Scale/Scope**: 7개 User Story, FR-001~039, SC-001~013. 사용자당 기록 수백 개, 체중 기록 수천 개 이하를 전제로 단일 서버·DB로 처리한다.

## Constitution Check

헌법 1.0.0 기준으로 조사 전과 설계 후를 평가했다. PASS는 이번 문서 작업 범위에 대한 판정이며 구현·MR 게이트 통과를 뜻하지 않는다.

| 원칙·게이트 | 조사 전 | 설계 후 | 근거 |
| --- | --- | --- | --- |
| I. 컨텍스트 확인 | PASS | PASS | `AGENTS.md`, `CLAUDE.md`, `docs/conventions/jira.md`, 헌법, 001 plan 산출물, 011 spec·checklist와 002·003·004·009·010·012·013 관련 절을 읽었다. Cushion 라이브러리 지정은 없다. |
| II. spec·Jira 우선 | PASS | PASS | spec Jira 키 `S15P31E104-79`가 있는 011의 설계 단계다. 코드·Jira는 바꾸지 않는다. spec과 다른 점은 research.md에 임시 기본값과 담당 spec으로 남겼다. |
| III. 브랜치·통합 | PASS | PASS | `core.hooksPath=.githooks`를 확인했다. git 쓰기는 하지 않았고 상위 최신 병합은 통합 전에 따로 확인한다. |
| IV. 이름·커밋·MR 단위 | PASS | PASS | 001~012 plan 단일 MR은 사용자 지시(001 research §10)를 따른다. 구현 phase별 커밋·MR 규칙은 바꾸지 않는다. |
| V. 한국 개발자의 글 | PASS | PASS | 설명은 한국어, 타입·경로·라이브러리는 영어 식별자로 쓴다. 화면 문구는 spec 문구("목표 페이스로 달린 시간" 등)를 그대로 쓴다. |
| 산출물 위치·범위 | PASS | PASS | `specs/011-my-records/` 안에만 썼다. spec은 분석 결과 반영(FR-017 판정 기준, US4 독립 테스트, Edge 주간 횟수 문장)만 고쳤다. |
| 001 공통 결정 재사용 | PASS | PASS | 스택·동기화·식별자·달력 소속·동의 모델을 다시 정하지 않고 참조한다. 새 API는 001 schema를 `$ref`로 쓴다. |

`.specify/extensions.yml`이 없어 전후 hook은 없다. 위반이 없어 Complexity Tracking은 두지 않는다.

## Project Structure

### Documentation (this feature)

```text
specs/011-my-records/
├── spec.md
├── plan.md
├── research.md
├── data-model.md
├── quickstart.md
├── tasks.md
├── contracts/
│   ├── openapi.yaml               # 체중 기록·누적 거리 이정표 API
│   └── android-records.md         # 009·012·013 등이 쓰는 Android port
└── checklists/requirements.md
```

### Source Code (repository root)

아래는 구현할 경로의 설계다. 이번 작업에서는 코드를 만들지 않는다.

```text
android/
├── core/
│   ├── domain/src/main/kotlin/com/learnrun/core/domain/records/
│   │   ├── RecordsReadRepository.kt        # 목록·상세·요약·성장·앨범 Flow port
│   │   ├── WeightRecordRepository.kt       # 체중 기록 port(002·011·013 입력)
│   │   ├── DistanceMilestoneRepository.kt  # 이정표 port(009 읽기·축하 표시)
│   │   ├── ResultSeenRepository.kt         # "새 결과" 표시 port(009 열람 시 호출)
│   │   ├── SevenDaySummaryCalculator.kt    # FR-006·FR-007
│   │   ├── GrowthSeriesBuilder.kt          # FR-011~FR-013, 계열 분리
│   │   ├── ComparisonTargetCatalog.kt      # 비교 대상 초안 표(버전)
│   │   ├── ComparisonPhraseFormatter.kt    # FR-016~FR-018
│   │   ├── MilestoneDetector.kt            # FR-019
│   │   ├── DailyWeightSelector.kt          # FR-025
│   │   ├── CurrentWeightPolicy.kt          # FR-038, 013 FR-028
│   │   └── WeightPaceNoticeRule.kt         # FR-026
│   ├── designsystem/src/main/kotlin/com/learnrun/core/designsystem/chart/
│   │   └── LineChart.kt / BarChart.kt     # 그래프 기본형(011 소유, 009 재사용·확장)
│   ├── data/src/main/kotlin/com/learnrun/core/data/records/
│   │   ├── RecordsDao.kt / RecordsViews.kt # Room 집계 query·DatabaseView
│   │   ├── WeightRecordRepositoryImpl.kt   # 체중 기록 + 프로필 currentWeightKg 한 트랜잭션
│   │   ├── RunCompletedSubscriber.kt       # 001 RunCompleted 구독(이정표·복원 열람 표시)
│   │   ├── WeightRecordEntity.kt / DistanceMilestoneEntity.kt / RunResultViewEntity.kt
│   │   ├── CadenceSummaryProjector.kt      # run_cadence_summaries 갱신
│   │   └── RecordsSyncAdapter.kt           # 체중·이정표 outbox·cursor
│   └── fixtures/src/main/kotlin/com/learnrun/core/fixtures/records/
│       └── RecordsScenarios.kt             # quickstart 시나리오 seed
└── feature/records/src/
    ├── main/kotlin/com/learnrun/feature/records/
    │   ├── list/ detail/ summary/ growth/ distance/ album/ weight/
    │   └── navigation/RecordsDestinations.kt
    ├── test/                               # ViewModel·use case 단위 테스트
    └── androidTest/                        # Compose UI·Room 집계 테스트
server/src/
├── main/java/com/learnrun/
│   ├── weight/                             # /me/weights API
│   ├── milestone/                          # /me/distance-milestones API
│   └── training/                           # 수집 job·purge job·가명 대응표
├── main/resources/db/migration/
│   ├── V011_1__weight_records.sql
│   ├── V011_2__distance_milestones.sql
│   └── V011_3__training_schemas.sql        # training, training_link schema·role
└── test/java/com/learnrun/{weight,milestone,training}/
```

**Structure Decision**: 화면은 `feature/records`, 순수 규칙과 port는 `core/domain/records`, Room·동기화 구현은 `core/data/records`에 둔다. 009·012·013은 `core/domain/records`의 port만 의존하고 `feature/records`를 가져오지 않는다. 004 주간 완료 수, 009 기록 카드·체감 강도 수정, 010 피드백, 012 보상은 각 spec의 port를 읽는다([contracts/android-records.md](contracts/android-records.md)의 의존 표). 학습용 기록은 서버 `training` package만 쓰고 앱 코드에는 해당 모델이 없다.
