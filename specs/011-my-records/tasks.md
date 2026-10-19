# Tasks: 나의 기록

**Input**: `specs/011-my-records/`의 spec.md, plan.md, research.md, data-model.md, contracts/(android-records.md, openapi.yaml), quickstart.md

**Prerequisites**: 001 Setup·Foundational 완료(Gradle·서버 프로젝트, Room·outbox·cursor 동기화, `RunRepository`·`StageRepository`·`ProfileRepository`·`ConsentRepository`, `core/fixtures`의 `SampleRunGenerator`)

**Tests**: quickstart.md의 시나리오 이름을 테스트 이름 접두어로 쓴다. SC-002·SC-003·SC-004·SC-006~SC-013이 "100% 일치"·"0건"을 요구하므로 각 phase의 테스트 task를 구현보다 먼저 두고, 먼저 실패하는 것을 확인한 뒤 구현한다.

**Organization**: User Story별로 묶었다. 화면 값은 모두 Room과 `core/domain/records` 순수 규칙에서 계산하고, 통과·승급·인정·XP·칼로리는 소유 spec이 저장한 값을 읽기만 한다.

## Format: `[ID] [P?] [Story] 설명 (경로)`

- **[P]**: 다른 파일을 건드리고 앞 task에 의존하지 않아 동시에 할 수 있다
- **[Story]**: User Story phase의 task만 붙인다(US1~US7)

## 경로 규칙

- 순수 규칙·port: `android/core/domain/src/main/kotlin/com/learnrun/core/domain/records/`, 테스트는 `android/core/domain/src/test/kotlin/com/learnrun/core/domain/records/`
- Room·동기화 구현: `android/core/data/src/main/kotlin/com/learnrun/core/data/records/`, 테스트는 `android/core/data/src/test/kotlin/com/learnrun/core/data/records/`
- fixture: `android/core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/records/`
- 화면: `android/feature/records/src/main/kotlin/com/learnrun/feature/records/`, Compose UI 테스트는 `android/feature/records/src/androidTest/kotlin/com/learnrun/feature/records/`
- 서버: `server/src/main/kotlin/com/learnrun/{weight,milestone,training}/`, migration은 `server/src/main/resources/db/migration/`, 테스트는 `server/src/test/kotlin/com/learnrun/{weight,milestone,training}/`
- 그래프: 009가 만드는 `android/core/designsystem/src/main/kotlin/com/learnrun/core/designsystem/chart/`의 `LineChart`·`BarChart`

---

## Phase 1: Setup

**Purpose**: 011 기능 모듈과 서버 패키지만 만든다. 저장소 전체 초기화는 001 Setup이 끝낸 상태를 전제로 한다.

- [ ] T001 `feature/records` 모듈을 만들고 Compose·Hilt·Paging 의존성과 `settings.gradle.kts` include를 추가한다 (android/feature/records/build.gradle.kts, android/settings.gradle.kts)
- [ ] T002 [P] Paging 3(`androidx.paging`, `room-paging`) 버전을 카탈로그에 고정하고 `core/data`에 의존성을 추가한다 (android/gradle/libs.versions.toml, android/core/data/build.gradle.kts)
- [ ] T003 [P] `RecordsDestinations`에 `records/list`, `records/detail/{runId}`, `records/growth`, `records/album/{yyyy-MM}`, `records/weight` 경로를 만들고 001 하단 탭 records에 연결한다 (android/feature/records/src/main/kotlin/com/learnrun/feature/records/navigation/RecordsDestinations.kt)
- [ ] T004 [P] 서버 `training` 패키지의 설정 클래스를 만들고 `@Scheduled`를 켠다. `weight`·`milestone` 패키지는 각 phase에서 만든다 (server/src/main/kotlin/com/learnrun/training/TrainingConfig.kt)

---

## Phase 2: Foundational

**Purpose**: 모든 User Story가 같이 쓰는 port·read model·fixture·완료 기록 view·케이던스 요약·그래프 기반. 002·009·013이 컴파일할 port 정의도 여기서 먼저 연다.

**⚠️ CRITICAL**: 이 phase가 끝나야 User Story 작업을 시작한다

- [ ] T005 contracts/android-records.md의 011 제공 port 네 개(`RecordsReadRepository`, `WeightRecordRepository`, `DistanceMilestoneRepository`, `ResultSeenRepository`)를 signature만 정의한다. 구현은 각 User Story phase에서 한다 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/records/RecordsReadRepository.kt, WeightRecordRepository.kt, DistanceMilestoneRepository.kt, ResultSeenRepository.kt)
- [ ] T006 [P] data-model.md §1·§2·§6·§7의 저장·조회 타입(`WeightRecord`, `DailyWeight`, `DistanceMilestone`, `MilestoneForRun`, `ComparisonTarget`, `ComparisonPhrase`, `RecordListItem`, `RecordDetail`, `WeeklySummary`, `GrowthPoint`·`GrowthSeries`·`GrowthView`, `CumulativeDistanceCard`, `AlbumDayCell`·`AlbumPage`, `WeightTrend`)을 정의한다. null은 미측정이며 0으로 바꾸지 않는다 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/records/RecordsModels.kt)
- [ ] T007 [P] 011이 의존하는 다른 spec 동작(004 `observeWeeklyGuide`, 009 `observeCards`·`updatePerceivedExertion`·`ReportGraphDestination`, 010 `FeedbackRepository.observe`, 012 누적 XP·연속 기록·run별 적립, 003 `RecordEstimator.estimate`·사다리 선택 이어 가기)의 fake를 만든다. 담당 spec의 실제 interface가 아직 없으면 contracts/android-records.md의 이름으로 임시 interface를 두고 Polish에서 교체한다 (android/core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/records/FakeRecordsDependencies.kt)
- [ ] T008 `RecordsScenarios`를 만든다. 001 `SampleRunGenerator` bundle에 체중·이정표·카드·004 주간 안내·012 보상 fake 데이터를 더하고, 고정 시계 `2026-10-23T21:00+09:00`(Asia/Seoul)·고정 seed로 quickstart 시나리오를 seed한다 (android/core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/records/RecordsScenarios.kt)
- [ ] T009 완료 기록 view(`endedAt != null`, id당 1행, 측정 포함)와 `runs(userId, startedAt DESC)` index를 만든다. index는 001 Room migration에 없을 때만 011 migration으로 추가한다 (android/core/data/src/main/kotlin/com/learnrun/core/data/records/RecordsViews.kt)
- [ ] T010 [P] `CadenceSummaryProjector` 단위 테스트를 쓴다. sample 간격 10초 초과·일시정지 구간 제외, sample 없음이면 행 없음, `trackingRevision`이 바뀌면 다시 계산 (android/core/data/src/test/kotlin/com/learnrun/core/data/records/CadenceSummaryProjectorTest.kt)
- [ ] T011 `run_cadence_summaries` entity·DAO·Room migration과 `CadenceSummaryProjector`를 구현한다. `avgSpm = Σ(spm × 간격) / validMs`, 유효 간격 10초는 임시값(research §4, 006 확인 필요) (android/core/data/src/main/kotlin/com/learnrun/core/data/records/RunCadenceSummaryEntity.kt, CadenceSummaryProjector.kt)
- [ ] T012 [P] 009가 만든 `LineChart`·`BarChart`를 확인하고 011에 필요한데 없는 옵션만 추가한다: 계열 key별 선 끊기, 선 없이 점만 찍는 계열("예상"), 점별 marker 종류(체중 출처), null 값 점 생략, 막대 0 값 표시, 접근성 설명. 009 담당과 API를 합의하고 `SyncedMetricCharts`의 그리기 기반을 그대로 쓴다 (android/core/designsystem/src/main/kotlin/com/learnrun/core/designsystem/chart/LineChart.kt, BarChart.kt)
- [ ] T013 011 data 구현의 Hilt 모듈을 만들고 fakeDebug에서는 T007 fake를 바인딩한다 (android/core/data/src/main/kotlin/com/learnrun/core/data/records/di/RecordsDataModule.kt)

**Checkpoint**: port·fixture·완료 기록 view·케이던스 요약이 준비됐다. User Story를 병렬로 시작할 수 있다.

---

## Phase 3: User Story 1 - 지난 달리기를 목록에서 찾아 자세히 본다 (Priority: P1) 🎯 MVP

**Goal**: 저장된 달리기를 최신순으로 보고, 하나를 열어 001 기록 값 그대로의 상세·그래프·체감 강도 후속 입력·늦은 피드백·보상 내역을 본다.

**Independent Test**: `RecordsScenarios`의 run 5개로 최신순 목록, 상세 값 100% 일치(SC-002), "그래프 보기"로 009 그래프 destination 호출을 확인한다(quickstart §1).

### Tests for User Story 1

- [ ] T014 [P] [US1] 목록 Room 테스트: `LIST_ORDER`(startedAt DESC, id DESC), `NOT_UPLOADED`(syncState ≠ SYNCED 표시·1회 포함), `NEW_RESULT`(열람 행 없음 → 새 결과, 복원 run 제외), 같은 runId 재수신 1행, 측정 유효·무효 이유·사다리 선택 표시 (android/core/data/src/test/kotlin/com/learnrun/core/data/records/RecordsListDaoTest.kt)
- [ ] T015 [P] [US1] 상세 조합 테스트: `DETAIL_EQUALS`(SC-002), `NO_CADENCE`, `PAST_LOWER_STAGE`, `DURATION_CONTINUOUS`(SC-013, 과거 null은 정보 없음), `LATE_FEEDBACK`(HIDDEN 문장 없음, request 호출 0회), targetDistance `CALCULATING`/`MEASURED`/`INCOMPLETE`, 칼로리 `weightSource` (android/core/data/src/test/kotlin/com/learnrun/core/data/records/RecordDetailAssemblerTest.kt)
- [ ] T016 [P] [US1] Compose UI 테스트: 목록·상세 표시, `EMPTY_BEFORE_ASSESSMENT`(002·005·003 미완료 절차 분기), `LATE_RPE`(판정·promotionApplied·사다리 불변), `REWARD_HEADER`(4/3회와 012 값), 상세 진입 시 "새 결과" 해제 (android/feature/records/src/androidTest/kotlin/com/learnrun/feature/records/RecordsListDetailTest.kt)
- [ ] T017 [P] [US1] `LIST_500` 성능 테스트: run 500개에서 첫 page(30개) 표시까지 1초 이내 (android/feature/records/src/androidTest/kotlin/com/learnrun/feature/records/RecordsListPerformanceTest.kt)

### Implementation for User Story 1

- [ ] T018 [US1] `run_result_views` entity·DAO·Room migration과 `ResultSeenRepository` 구현(insert-or-ignore `markSeen`, `observeNewResultIds`)을 만든다 (android/core/data/src/main/kotlin/com/learnrun/core/data/records/RunResultViewEntity.kt, ResultSeenRepositoryImpl.kt)
- [ ] T019 [US1] 목록 `PagingSource` query를 만든다. page 30, `startedAt DESC, id DESC`, `isNewResult`·`notUploaded`·측정 정보(`MeasurementResult`·사다리 선택)·`judgementBadge` 조합 (android/core/data/src/main/kotlin/com/learnrun/core/data/records/RecordsDao.kt)
- [ ] T020 [US1] `RecordDetailAssembler`를 구현한다. 001 snapshot·report·judgement를 그대로 담고 `RunCadenceSummary`, 칼로리 `weightSource`, 시간 축 `maxContinuousMovingMs`·`durationGoalAchieved`, targetDistance 상태, 010 피드백 상태, 012 run별 적립을 조합한다. 현재 stage로 바꾸지 않는다 (android/core/data/src/main/kotlin/com/learnrun/core/data/records/RecordDetailAssembler.kt)
- [ ] T021 [US1] `RecordsReadRepository`의 `pagedList`·`observeDetail`을 구현한다 (android/core/data/src/main/kotlin/com/learnrun/core/data/records/RecordsReadRepositoryImpl.kt)
- [ ] T022 [US1] 목록 화면·ViewModel을 만든다. "새 결과"·"아직 올라가지 않음" 배지, 측정 유효·무효 이유·선택, "실력 재기"로 003 재측정 진입, 기록이 없을 때 온보딩(002)·첫 측정(005 측정 모드 시작)·시작 강도 선택(003) 중 미완료 절차로 안내 (android/feature/records/src/main/kotlin/com/learnrun/feature/records/list/RecordsListScreen.kt, RecordsListViewModel.kt)
- [ ] T023 [US1] 나의 기록 상단 보상 헤더를 만든다. 012 누적 XP·현재·최고 연속 기록과 004 이번 주 완료 수/N을 읽기만 한다 (android/feature/records/src/main/kotlin/com/learnrun/feature/records/list/RecordsHeader.kt)
- [ ] T024 [US1] 상세 화면·ViewModel을 만든다. 거리·총 시간·이동 시간·평균 페이스·1km 구간 페이스·걸음 수·케이던스("측정 안 됨")·칼로리("추정"), 당시 현재·선택 단계와 목표, "목표 페이스로 달린 시간"·통과·"판정 중", 시간 축 전체 이동/최대 연속/달성, 피드백 상태, XP 적립 내역. 진입 때 `markSeen(runId, RECORD_DETAIL)`, "그래프 보기"는 009 `ReportGraphDestination(runId)` (android/feature/records/src/main/kotlin/com/learnrun/feature/records/detail/RecordDetailScreen.kt, RecordDetailViewModel.kt)
- [ ] T025 [US1] 체감 강도 후속 입력을 만든다. 009 `updatePerceivedExertion`만 호출하고 판정·승급·사다리 선택은 다시 계산하지 않는다. 무효 측정은 입력을 요구하지 않고, 유효 측정의 미완료 사다리 선택은 003으로 이어 준다 (android/feature/records/src/main/kotlin/com/learnrun/feature/records/detail/PerceivedExertionInput.kt)

**Checkpoint**: fakeDebug에서 목록·상세가 독립적으로 동작한다. 이 상태가 MVP다.

---

## Phase 4: User Story 2 - 요즘 얼마나 달리는지와 이번 주 진행을 한눈에 본다 (Priority: P1)

**Goal**: 최근 7일 평균(거리·이동 시간·합산 페이스·가중 케이던스)과 1km 구간 평균 페이스, 이번 주 요일별 거리와 004 인정 횟수 N/M을 현재 단계와 구분해 보여 준다.

**Independent Test**: quickstart §2 fixture로 계산 기대값과 100% 일치(SC-003)하고, 4/3회·측정 제외·재전송 1회 반영을 확인한다.

### Tests for User Story 2

- [ ] T026 [P] [US2] `SevenDaySummaryCalculator` 단위 테스트: `AGG_PACE`(7:40/km), `CADENCE_WEIGHTED`(약 173.3SPM, 모두 결측이면 null), `SPLIT_AVG`(완성 구간 ≥ 999.5m만, 잔여 제외), 분모 0이면 null, `NO_RECENT` (android/core/domain/src/test/kotlin/com/learnrun/core/domain/records/SevenDaySummaryCalculatorTest.kt)
- [ ] T027 [P] [US2] 주간 Room 테스트: `WINDOW_7D`(저장된 localDate 기준), `WEEK_BARS`, `WEEK_4_OF_3`(측정 거리는 요일별에 포함, 완료 수는 004 값), `SUNDAY_WATCH_LATE`(belongingWeek 유지), `DUP_RESEND`, `RECOGNIZED_INVARIANT`(004 완료 수 = `stageRunRecognized=true` 수) (android/core/data/src/test/kotlin/com/learnrun/core/data/records/WeeklySummaryDaoTest.kt)
- [ ] T028 [P] [US2] Compose UI 테스트: 요약 카드 값, "최근 7일 기록이 없어요", "측정 안 됨", "이번 주 4/3회 완료"와 현재 단계 분리 표시, stage 없을 때 첫 측정·시작 강도 선택 안내 (android/feature/records/src/androidTest/kotlin/com/learnrun/feature/records/WeeklySummaryTest.kt)

### Implementation for User Story 2

- [ ] T029 [US2] `SevenDaySummaryCalculator`를 구현한다. 거리·이동 시간은 값이 있는 기록의 산술 평균, 페이스는 `Σmoving ÷ Σdistance`(둘 다 유효), 케이던스는 `RunCadenceSummary.validMs` 가중 평균, 1km 구간은 같은 index의 완성 구간끼리 `Σmoving ÷ Σdistance` (android/core/domain/src/main/kotlin/com/learnrun/core/domain/records/SevenDaySummaryCalculator.kt)
- [ ] T030 [US2] 주간 query를 추가한다. 현재 시간대 오늘 기준 7일 window(기록은 저장된 `localDate`로 판정), 기록별 split·케이던스 요약, `belongingWeek = 이번 주 월요일`인 완료 기록의 `localDate`별 거리 합 (android/core/data/src/main/kotlin/com/learnrun/core/data/records/RecordsDao.kt)
- [ ] T031 [US2] `observeWeeklySummary`를 구현한다. T030 결과와 004 `observeWeeklyGuide(이번 주)`를 합치고 stage가 없으면 `weeklyCompleted`·`weeklyTarget`을 null로 둔다. 011이 인정 횟수를 따로 세지 않는다 (android/core/data/src/main/kotlin/com/learnrun/core/data/records/RecordsReadRepositoryImpl.kt)
- [ ] T032 [US2] 요약 섹션 UI·ViewModel을 만든다. 최근 7일 카드, 1km 구간 평균 페이스 막대·요일별 거리 막대(`BarChart`), "이번 주 N/M회 완료"와 현재 단계 표시, 미완료 절차 안내 (android/feature/records/src/main/kotlin/com/learnrun/feature/records/summary/WeeklySummarySection.kt, SummaryViewModel.kt)

**Checkpoint**: US1·US2가 함께 동작한다. P1 범위 완료.

---

## Phase 5: User Story 3 - 처음보다 얼마나 늘었는지 본다 (Priority: P2)

**Goal**: 최초 유효 측정부터 재측정·기록 도전 결과를 같은 지표·목표 거리·측정 구성끼리만 이어서 보여 주고, 측정 지속 시간과 도전 이동 시간, 실측 완주와 예상값을 분리한다.

**Independent Test**: quickstart §3 fixture에서 다른 지표·구성·예상값·미완주를 같은 선으로 이은 사례 0건(SC-010·SC-012), 조회로 판정·XP가 바뀐 사례 0건을 확인한다.

### Tests for User Story 3

- [ ] T033 [P] [US3] `GrowthSeriesBuilder` 단위 테스트: `DISTANCE_LINE`, `RECORD_SPLIT`, `RECORD_CALCULATING`("계산 중"과 "판정 중" 분리), `DURATION_SPLIT`, `CONFIG_SPLIT`, `SINGLE_POINT`, `MISSING_INFO`, `INVALID_REASSESS`, `KEEP_LADDER`, `LOWER_STAGE_KEEP`, `LATE_OLD_LADDER`, `AXIS_RESERVED`. VALUE가 아닌 점과 RECORD_ESTIMATE는 선에 연결되지 않는지 검사한다 (android/core/domain/src/test/kotlin/com/learnrun/core/domain/records/GrowthSeriesBuilderTest.kt)
- [ ] T034 [P] [US3] Compose UI 테스트: 시간 축 두 영역 분리, "예상"·측정 거리 표시, "계산 중"·"판정 중", 이전 축 선택, 사다리 교체 이력(적용 주·시작 번호), "두 배"·"쉬지 않고 달린 시간" 문구 없음, 재측정 요구·알림 생성 0건 (android/feature/records/src/androidTest/kotlin/com/learnrun/feature/records/GrowthScreenTest.kt)

### Implementation for User Story 3

- [ ] T035 [US3] `GrowthSeriesBuilder`를 구현한다. `SeriesKey(axis, metric, targetDistanceMeters?, configuration?)`로 묶고 같은 key 안에서만 선을 잇는다. 유효 측정만, 도전은 `kind = CHALLENGE`만 점으로 만들고 `valueState`·`judgementState`·`isFirstValid`·`isLatestValid`를 채운다 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/records/GrowthSeriesBuilder.kt)
- [ ] T036 [US3] 기록 줄이기 `RECORD_ESTIMATE` 점을 003 `RecordEstimator.estimate`로 만든다. 저장하지 않고 측정 거리가 목표 거리 이상이면 만들지 않는다. 001에 `estimatedTargetTimeMs`가 추가되면 저장값 읽기로 바꾼다(research §8 확인 필요) (android/core/domain/src/main/kotlin/com/learnrun/core/domain/records/GrowthSeriesBuilder.kt)
- [ ] T037 [US3] 성장 query와 `observeGrowth`를 구현한다. 유효 `measurement_results`, 도전 run snapshot·judgement, 009 `TargetDistanceMeasurement`, `ladder_replacement_history`를 읽고, 기본 축은 현재 `StageState.axis`, stage가 없으면 최근 유효 측정의 축을 쓴다. 예약만 있는 축 변경은 반영하지 않는다 (android/core/data/src/main/kotlin/com/learnrun/core/data/records/RecordsDao.kt, RecordsReadRepositoryImpl.kt)
- [ ] T038 [US3] 성장세 화면·ViewModel을 만든다. 축·목표 거리 선택과 이전 축 보기, 계열별 `LineChart`, 시간 축은 측정 구성별 "측정 지속 시간"과 별도 영역 "도전 이동 시간", 점 상세(당시 현재·선택·도전 단계, 목표, 판정·승급 반영), 기록 부족·정보 부족·실측 완주 없음 안내 (android/feature/records/src/main/kotlin/com/learnrun/feature/records/growth/GrowthScreen.kt, GrowthViewModel.kt)
- [ ] T039 [US3] 사다리 교체 이력 목록을 성장세 화면 아래에 붙인다(적용 주·시작 단계 번호, 교체 전 기록 보존) (android/feature/records/src/main/kotlin/com/learnrun/feature/records/growth/LadderHistoryList.kt)

**Checkpoint**: 성장세가 독립적으로 동작하고 US1·US2에 영향이 없다.

---

## Phase 6: User Story 4 - 누적 거리를 재미있는 비교로 본다 (Priority: P2)

**Goal**: 모든 저장 기록의 누적 거리를 비교 대상 문구로 보여 주고, 처음 넘은 대상을 이정표로 남겨 009가 한 번만 축하하게 한다. `DistanceMilestone`은 011이 소유하고 009는 `celebratedAt`만 쓴다.

**Independent Test**: quickstart §4의 누적 거리 20개 표본에서 범위·대체·0km·반올림 규칙 일치(SC-004), 이정표 재축하 0건(SC-008)을 확인한다.

### Tests for User Story 4

- [ ] T040 [P] [US4] `ComparisonPhraseFormatter`·후보 선택 단위 테스트: `PHRASE_EIFFEL`, `PHRASE_HALF`, `PHRASE_TABLE_20`, `FALLBACK_NEAREST`, `ROTATE`(주입 Random 고정, 후보 1개면 유지), `ZERO`(빈 목록) (android/core/domain/src/test/kotlin/com/learnrun/core/domain/records/ComparisonPhraseFormatterTest.kt)
- [ ] T041 [P] [US4] `MilestoneDetector` 단위 테스트: before < target ≤ after인 대상만, 한 run이 여러 대상을 넘는 경우, 이미 있는 대상 제외 (android/core/domain/src/test/kotlin/com/learnrun/core/domain/records/MilestoneDetectorTest.kt)
- [ ] T042 [P] [US4] 이정표 Room 테스트: `SUM_ALL`(측정 포함 15km, id당 1회), `MILESTONE_ONCE`(markCelebrated null→값 1회), `MILESTONE_RESTORE`(복원·cursor run에서 생성 0건), 재전송 중복 0건 (android/core/data/src/test/kotlin/com/learnrun/core/data/records/DistanceMilestoneRepositoryTest.kt)
- [ ] T043 [P] [US4] 서버 계약 테스트(Testcontainers): `API_MILESTONE_RACE`(먼저 도착한 행 유지, DUPLICATE), `API_MILESTONE_CELEBRATE`(첫 값 유지), `API_MILESTONE_RUN_MISSING`(422 RUN_NOT_SYNCED), `API_RESTORE`(cursor 없이 전체 후 증분) (server/src/test/kotlin/com/learnrun/milestone/DistanceMilestoneApiTest.kt)

### Implementation for User Story 4

- [ ] T044 [P] [US4] `ComparisonTargetCatalog`를 만든다. 버전 `draft-2026-10-19`, data-model.md §6의 고정 key 10개와 거리·단위·분류 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/records/ComparisonTargetCatalog.kt)
- [ ] T045 [US4] `ComparisonPhraseFormatter`를 구현한다. `r ≥ 2` 정수, `1 ≤ r < 2` 소수 첫째 자리, `r < 1`은 정수 %가 50이면 "절반", 33이면 "3분의 1", 나머지 "N%". 후보는 누적의 1/10~10배, 없으면 가장 가까운 대상 하나, 최대 2개, `previousFirstKey`는 첫 자리에서 뺀다 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/records/ComparisonPhraseFormatter.kt)
- [ ] T046 [P] [US4] `MilestoneDetector.detect(before, after, catalog, existing)`를 구현한다 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/records/MilestoneDetector.kt)
- [ ] T047 [US4] `distance_milestones` entity·DAO·Room migration을 만든다. `(userId, targetKey)` unique, `celebratedAt`은 null→값 한 번만 (android/core/data/src/main/kotlin/com/learnrun/core/data/records/DistanceMilestoneEntity.kt)
- [ ] T048 [US4] `DistanceMilestoneRepository`를 구현한다. `observeForRun`, `markCelebrated`(outbox 추가), `observeCumulative`(완료 run 거리 합, id당 1회), `phrasesFor` (android/core/data/src/main/kotlin/com/learnrun/core/data/records/DistanceMilestoneRepositoryImpl.kt)
- [ ] T049 [US4] 이 기기에서 run이 처음 완료 저장된 뒤 저장 전·후 누적 거리로 `MilestoneDetector`를 호출해 이정표 행과 outbox를 만든다. 001 `RunRepository.finish`의 완료 후 hook에 등록하고, 서버 복원·cursor로 받은 run은 건너뛴다 (android/core/data/src/main/kotlin/com/learnrun/core/data/records/MilestoneOnRunFinished.kt)
- [ ] T050 [P] [US4] 서버 migration을 만든다(`(user_id, target_key)` unique, `run_id` FK, changeSeq) (server/src/main/resources/db/migration/V011_2__distance_milestones.sql)
- [ ] T051 [US4] 서버 이정표 API를 구현한다. `GET /me/distance-milestones`(cursor), `POST /me/distance-milestones:sync`(mutationId 멱등, CREATE first-wins·DUPLICATE, MARK_CELEBRATED 첫 값 유지, 없는 run은 422 RUN_NOT_SYNCED) (server/src/main/kotlin/com/learnrun/milestone/DistanceMilestoneController.kt, DistanceMilestoneService.kt)
- [ ] T052 [US4] `RecordsSyncAdapter`에 이정표 outbox push와 cursor pull을 추가한다. 001 동기화 worker에 등록한다 (android/core/data/src/main/kotlin/com/learnrun/core/data/records/RecordsSyncAdapter.kt)
- [ ] T053 [US4] 상단 누적 거리 카드를 만든다. 문구 1~2개, 카드를 누르거나 화면을 새로 열면 다른 대상, 0km면 "첫 달리기를 하면 비교가 시작돼요" (android/feature/records/src/main/kotlin/com/learnrun/feature/records/distance/CumulativeDistanceCard.kt)

**Checkpoint**: 누적 거리 카드와 이정표가 동작한다. 009 결과 화면 축하는 이 phase 뒤에 실제 연동할 수 있다.

---

## Phase 7: User Story 5 - 달린 날을 앨범으로 본다 (Priority: P2)

**Goal**: 달린 날을 월별 4×4 격자로 보여 주고, 각 달 안에서 16일 단위로 페이지를 넘기며 사진 카드·자동 카드·오늘·하루 여러 번을 구분한다.

**Independent Test**: quickstart §5에서 10월 17일치·9월 1일치가 16+1·1칸으로 누락·중복 0건(SC-009), 하루 2회 접근을 확인한다.

### Tests for User Story 5

- [ ] T054 [P] [US5] 앨범 Room 테스트: `ALBUM_8`, `ALBUM_17`(page0 16칸·page1 1칸, 9월 분리), `ALBUM_TWO_RUNS`, `ALBUM_EMPTY_MONTH`, 월 소속은 저장된 `localDate` 기준 (android/core/data/src/test/kotlin/com/learnrun/core/data/records/AlbumDaoTest.kt)
- [ ] T055 [P] [US5] Compose UI 테스트: `ALBUM_KIND`(PHOTO·AUTO 구분), `ALBUM_TODAY`, 칸을 누르면 카드 원본과 기록 상세로 이동, 하루 2회 칸에서 둘 다 보임 (android/feature/records/src/androidTest/kotlin/com/learnrun/feature/records/AlbumScreenTest.kt)

### Implementation for User Story 5

- [ ] T056 [US5] 앨범 query를 추가한다. 기록이 있는 달 목록, 달 안 `GROUP BY localDate` `localDate DESC` `LIMIT 16 OFFSET page×16`, 칸별 runIds(시작 시각순) (android/core/data/src/main/kotlin/com/learnrun/core/data/records/RecordsDao.kt)
- [ ] T057 [US5] `observeAlbumMonths`·`observeAlbumPage`를 구현한다. 009 `observeCards`로 칸 종류(사진 카드가 하나라도 있으면 PHOTO, 없으면 AUTO, 카드 없음 NONE)를 정하고 현재 시간대 오늘과 같은 칸에 `isToday`를 붙인다 (android/core/data/src/main/kotlin/com/learnrun/core/data/records/RecordsReadRepositoryImpl.kt)
- [ ] T058 [US5] 앨범 화면·ViewModel을 만든다. 이번 달 기본, 이전·다음 달 이동, 4×4 페이지 넘기기, "오늘"·여러 번 표시, 빈 달 안내 (android/feature/records/src/main/kotlin/com/learnrun/feature/records/album/AlbumScreen.kt, AlbumViewModel.kt)
- [ ] T059 [US5] 칸을 누르면 여는 하루 시트를 만든다. 그날 기록 전부, 009 카드 원본 보기, 스토리 1 상세 이동 (android/feature/records/src/main/kotlin/com/learnrun/feature/records/album/AlbumDaySheet.kt)

**Checkpoint**: 앨범이 독립적으로 동작한다.

---

## Phase 8: User Story 6 - 주간 칼로리와 체중 흐름을 본다 (Priority: P3)

**Goal**: 이번 주 저장 칼로리 합과 일별 대표 체중 추이를 출처와 함께 보여 주고, 감량이 빠르면 그 주에 한 번 안내한다. 체중 기록 쓰기 port는 002·013도 쓴다.

**Independent Test**: quickstart §6과 §8의 체중 API 시나리오로 830kcal 합, 출처 구분, 같은 날 직접 입력 우선, 주 1회 안내, 범위 밖 거부를 확인한다.

### Tests for User Story 6

- [ ] T060 [P] [US6] 체중 규칙 단위 테스트: `DailyWeightSelector`(같은 날 MANUAL 최신, 없으면 HC 최신, 측정 시각 기준), `CurrentWeightPolicy`(최신 localDate의 대표값, 과거 입력이 새 HC를 덮지 않음), `WeightPaceNoticeRule`(`WEIGHT_TOO_FAST`, `WEIGHT_INSUFFICIENT`) (android/core/domain/src/test/kotlin/com/learnrun/core/domain/records/WeightRulesTest.kt)
- [ ] T061 [P] [US6] 체중 저장 Room 테스트: `WEIGHT_INPUT_RANGE`(29.9·200.1·70.25 거부, 70.2 저장), `HC_DUP`(skippedDuplicate), HC 범위 밖 skippedOutOfRange, `WEIGHT_SAME_DAY`(원본 2개 보존, 프로필 70.5kg), 프로필 값이 같으면 patch 없음 (android/core/data/src/test/kotlin/com/learnrun/core/data/records/WeightRecordRepositoryTest.kt)
- [ ] T062 [P] [US6] 주간 칼로리 Room 테스트: `KCAL_WEEK`(830kcal), `KCAL_MISSING`(제외 1개), 기본 체중 사용 표시, `KCAL_FROZEN`(프로필 체중 변경 뒤 합 불변) (android/core/data/src/test/kotlin/com/learnrun/core/data/records/WeeklyCaloriesDaoTest.kt)
- [ ] T063 [P] [US6] 서버 계약 테스트(Testcontainers): `API_WEIGHT_DUP`, `API_WEIGHT_HC_DUP`, `API_WEIGHT_RANGE`(항목별 422, 나머지 APPLIED), cursor 복원 (server/src/test/kotlin/com/learnrun/weight/WeightApiTest.kt)
- [ ] T064 [P] [US6] Compose UI 테스트: `WEIGHT_MIXED`(점별 출처), `WEIGHT_EMPTY`, `WEIGHT_COLLAPSED`, 감량 안내 같은 주 재진입 시 다시 안 뜸, 직접 입력 dialog 검증 메시지 (android/feature/records/src/androidTest/kotlin/com/learnrun/feature/records/WeightScreenTest.kt)

### Implementation for User Story 6

- [ ] T065 [P] [US6] `DailyWeightSelector`와 `CurrentWeightPolicy`를 구현한다 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/records/DailyWeightSelector.kt, CurrentWeightPolicy.kt)
- [ ] T066 [P] [US6] `WeightPaceNoticeRule`을 구현한다. 이번 주·지난주(belongingWeek) 마지막 일별 대표값 비교, 감소 > 1.0kg(초안)이면 TOO_FAST, 한쪽 없으면 INSUFFICIENT (android/core/domain/src/main/kotlin/com/learnrun/core/domain/records/WeightPaceNoticeRule.kt)
- [ ] T067 [US6] `weight_records`·`weight_pace_notices` entity·DAO·Room migration을 만든다. `(userId, source, externalRecordId)` unique, append-only (android/core/data/src/main/kotlin/com/learnrun/core/data/records/WeightRecordEntity.kt, WeightPaceNoticeEntity.kt)
- [ ] T068 [US6] `WeightRecordRepository`를 구현한다. `addManual`은 30~200kg·0.1kg 검증, `upsertFromHealthConnect`는 범위·중복을 건너뛰고 수를 센다. 한 트랜잭션에서 Room insert + outbox + `CurrentWeightPolicy` 결과가 바뀔 때만 `ProfileRepository.patch(currentWeightKg)` (android/core/data/src/main/kotlin/com/learnrun/core/data/records/WeightRecordRepositoryImpl.kt)
- [ ] T069 [US6] `RecordsSyncAdapter`에 체중 outbox push와 cursor pull을 추가한다 (android/core/data/src/main/kotlin/com/learnrun/core/data/records/RecordsSyncAdapter.kt)
- [ ] T070 [P] [US6] 서버 migration을 만든다(`(user_id, source, external_record_id)` unique, 30~200 check) (server/src/main/resources/db/migration/V011_1__weight_records.sql)
- [ ] T071 [US6] 서버 체중 API를 구현한다. `GET /me/weights`(cursor), `POST /me/weights:sync`(mutationId 멱등, HC 중복 DUPLICATE, 범위 밖 항목 REJECTED 422, 미래 시각 거절) (server/src/main/kotlin/com/learnrun/weight/WeightController.kt, WeightService.kt)
- [ ] T072 [US6] 주간 칼로리 query와 `WeeklySummary` 칼로리 필드를 채운다. `belongingWeek = 이번 주`의 저장 `caloriesKcal` 합, null 개수, `weightSource = DEFAULT` 여부. 다시 계산하지 않는다 (android/core/data/src/main/kotlin/com/learnrun/core/data/records/RecordsDao.kt)
- [ ] T073 [US6] `observeWeightTrend`를 구현한다. 일별 대표값, 주간 비교 상태, 이번 주 안내 표시 여부, 현재 축이 WEIGHT가 아니면 접힘 (android/core/data/src/main/kotlin/com/learnrun/core/data/records/RecordsReadRepositoryImpl.kt)
- [ ] T074 [US6] 칼로리·체중 화면·ViewModel을 만든다. 주간 칼로리("추정", 제외 N개, 기본 체중 사용), 체중 `LineChart`(출처별 marker), 감량 안내를 그 주 한 번 보여 주고 `weight_pace_notices`에 기록, 비교 부족·빈 안내. 의료·영양 진단 표현과 식단·섭취 입력은 두지 않는다 (android/feature/records/src/main/kotlin/com/learnrun/feature/records/weight/WeightScreen.kt, WeightViewModel.kt)
- [ ] T075 [US6] 체중 직접 입력 dialog를 만든다. 측정 날짜·시각과 체중, `addManual(..., RECORDS)` 호출, Validation 오류 표시 (android/feature/records/src/main/kotlin/com/learnrun/feature/records/weight/WeightInputDialog.kt)

**Checkpoint**: 칼로리·체중 화면과 체중 동기화가 동작한다. 002·013은 이 phase 뒤 `WeightRecordRepository` 실제 구현을 쓸 수 있다.

---

## Phase 9: User Story 7 - 내 기록이 가명 처리돼 학습에 쓰인다 (Priority: P3)

**Goal**: 서버에서 개인화 학습 동의 기간에 시작한 달리기만 가명 학습용 기록으로 만들고, 대응표는 분리하며, 철회 24시간·보관 2년·계정 삭제 규칙대로 지운다. 앱에는 API를 열지 않는다.

**Independent Test**: quickstart §7의 Testcontainers 시나리오로 미동의·동의 전·철회 후 생성 0건(SC-006), 철회 24시간 안 삭제(SC-007), 중복 생성·복원·동의 기간 간 연결 0건(SC-011)을 확인한다.

### Tests for User Story 7

- [ ] T076 [P] [US7] 수집 테스트: `TR_CONSENTED`, `TR_NOT_CONSENTED`(AI 피드백만 동의), `TR_BEFORE_CONSENT`, `TR_VERSION_CHANGED`, `TR_RESEND_SUPPLEMENT`(같은 run 1개, 영역별 `supplementedAt`, 없는 값 null) (server/src/test/kotlin/com/learnrun/training/TrainingCollectionTest.kt)
- [ ] T077 [P] [US7] 개인정보 테스트: `TR_FIELDS`(userId·runId·닉네임·좌표·연락처·사진·절대 날짜 열과 JSON key 없음), 학습 파이프라인 role로 `training_link` 조회 불가·`training` 쓰기 불가 (server/src/test/kotlin/com/learnrun/training/TrainingPrivacyTest.kt)
- [ ] T078 [P] [US7] 다음 달리기 연결 테스트: `TR_NEXT_LINK`(추천 응답과 실제 다음 선택 분리, 연결 불가면 null), `TR_NEXT_ORDER`(수신 순서가 아니라 시작 시각순) (server/src/test/kotlin/com/learnrun/training/TrainingNextRunLinkTest.kt)
- [ ] T079 [P] [US7] 삭제 테스트: `TR_WITHDRAW`(purge 뒤 기록·링크 0건), `TR_WITHDRAW_LATE`, `TR_RECONSENT`(새 pseudonymKey, 소급 없음), `TR_EXPIRE`(보충해도 만료 연장 없음, 앞 기록 nextRun 제거), `TR_ACCOUNT_DELETE`(더 이른 기한), 개별 원본 삭제는 학습용 기록 유지 (server/src/test/kotlin/com/learnrun/training/TrainingPurgeTest.kt)

### Implementation for User Story 7

- [ ] T080 [US7] `training`·`training_link` schema와 role(앱 API role은 두 schema 쓰기, 학습 파이프라인 role은 `training` 읽기만), `training.training_records`, `training_link.pseudonym_links`·`pseudonym_run_links`·`training_jobs` 표를 만든다 (server/src/main/resources/db/migration/V011_3__training_schemas.sql)
- [ ] T081 [US7] 학습용 기록·가명 링크·작업 영속 계층을 만든다. 금지 필드는 entity·DTO에 열 자체가 없다 (server/src/main/kotlin/com/learnrun/training/TrainingRecordRepository.kt, PseudonymLinkRepository.kt, TrainingJobRepository.kt)
- [ ] T082 [P] [US7] `TrainingEligibilityPolicy`를 구현한다. run `start.trainingConsentId`의 동의가 지금 GRANTED(현재 문구 버전, 재동의 필요 아님), `startedAt ≥ agreedAt`, 계정 ACTIVE, 링크가 없거나 `revokedAt = null` (server/src/main/kotlin/com/learnrun/training/TrainingEligibilityPolicy.kt)
- [ ] T083 [P] [US7] `TrainingRecordMapper`를 구현한다. FR-029 항목을 `startConditions`·`outcome`·`signals`·`recommendation`·`environment` JSONB로 나누고 날짜 대신 `sequenceIndex`·`dayOfWeek`·`startHourLocal`·`daysSincePrevious`, 음성은 `phraseKey`만, 심박은 요약만 담는다. 없는 값은 null로 둔다 (server/src/main/kotlin/com/learnrun/training/TrainingRecordMapper.kt)
- [ ] T084 [US7] run sync 영역(start·tracking·report·judgement) 반영 성공 뒤 `training_jobs`에 runId를 넣는다. 001 run sync가 내는 반영 이벤트를 받는 listener로 만든다 (server/src/main/kotlin/com/learnrun/training/TrainingJobEnqueuer.kt)
- [ ] T085 [US7] 1분 간격 `TrainingCollectorWorker`를 구현한다. 수집 조건을 다시 확인하고, (사용자, 학습 동의)마다 무작위 pseudonymKey, run마다 무작위 sourceRefKey를 만들어 upsert하며 영역별 `supplementedAt`을 남기고 `expiresAt = createdAt + 2년`은 바꾸지 않는다 (server/src/main/kotlin/com/learnrun/training/TrainingCollectorWorker.kt)
- [ ] T086 [US7] `NextRunLinker`를 구현한다. 같은 pseudonymKey 안에서 `runStartedAt` 순으로 `sequenceIndex`와 앞 기록의 `nextRun`(종류·현재·선택 단계·목표·결과)을 다시 계산하고, 다른 pseudonymKey와는 잇지 않는다 (server/src/main/kotlin/com/learnrun/training/NextRunLinker.kt)
- [ ] T087 [US7] 동의 철회·계정 삭제 listener를 만든다. 철회 반영 트랜잭션에서 링크 `revokedAt`·`purgeDueAt = 반영 + 24h`, 계정 삭제는 `purgeDueAt = min(기존, 001 purgeAt)`로 두고 생성·보충을 즉시 막는다 (server/src/main/kotlin/com/learnrun/training/TrainingConsentListener.kt)
- [ ] T088 [US7] 1시간 간격 `TrainingPurgeJob`을 구현한다. `purgeDueAt`이 지난 링크의 학습용 기록·run 링크·대응표 삭제, 2년 만료 기록 삭제와 앞 기록 `nextRun` 제거 (server/src/main/kotlin/com/learnrun/training/TrainingPurgeJob.kt)

**Checkpoint**: 서버 학습용 기록 수집·삭제가 독립적으로 동작한다. 앱 코드에는 학습용 모델이 없다.

---

## Phase 10: Polish & Cross-Cutting Concerns

**Purpose**: fake를 실제 port로 바꾸고 다른 spec과의 통합, 회귀 묶음, 문구 점검을 마친다.

- [ ] T089 T007 fake를 004·009·010·012·003의 실제 port 구현으로 바꿔 바인딩하고 임시 interface를 지운다 (android/core/data/src/main/kotlin/com/learnrun/core/data/records/di/RecordsDataModule.kt)
- [ ] T090 [P] 009 연동 통합 테스트: 결과 화면 진입 `markSeen(RESULT_SCREEN)`, 이정표 축하 1회 뒤 `celebratedAt`, 카드 비교 문구가 `ComparisonPhraseFormatter`와 같은지 (android/app/src/androidTest/kotlin/com/learnrun/app/records/RecordsReportIntegrationTest.kt)
- [ ] T091 [P] 001 전체 복원 통합 테스트: 복원 run은 `RESTORE` 열람 표시로 "새 결과" 없음, 이정표 생성 0건 (android/core/data/src/test/kotlin/com/learnrun/core/data/records/RecordsRestoreIntegrationTest.kt)
- [ ] T092 [P] 002·013 체중 입력 경로 통합 테스트: 온보딩 `addManual(..., ONBOARDING)`가 프로필 저장과 같은 트랜잭션, 013 `upsertFromHealthConnect` 결과가 추이와 프로필에 반영 (android/app/src/androidTest/kotlin/com/learnrun/app/records/WeightEntryIntegrationTest.kt)
- [ ] T093 [P] SC-008 회귀 묶음: 단계·사다리·체중·시간대 변경, 워치 지연 전송, 같은 run 재전송 뒤 과거 목표·소속 주·칼로리 불변, 집계·축하 중복 0건 (android/core/data/src/test/kotlin/com/learnrun/core/data/records/RecordsImmutabilityTest.kt)
- [ ] T094 [P] 화면 문구를 점검한다. spec 문구("목표 페이스로 달린 시간", "아직 올라가지 않음", "측정 안 됨", "추정") 사용, 의료·영양 진단 표현과 "익명" 표현 없음, 차트 접근성 설명 (android/feature/records/src/main/res/values/strings.xml)
- [ ] T095 quickstart.md 명령 네 개를 모두 실행해 실패 0건을 확인하고, SC-005 사용자 테스트용으로 fakeDebug에서 `WEEK_4_OF_3` fixture를 여는 debug 진입점을 둔다 (android/feature/records/src/debug/kotlin/com/learnrun/feature/records/RecordsDebugSeed.kt)

---

## Dependencies & Execution Order

### Phase 의존성

- **Setup(Phase 1)**: 001 Setup·Foundational이 끝나야 시작한다(Gradle·서버 프로젝트, Room DB·outbox·cursor 동기화, `RunRepository`·`StageRepository`·`ProfileRepository`·`ConsentRepository`, `SampleRunGenerator`).
- **Foundational(Phase 2)**: Setup 뒤. 모든 User Story를 막는다. T012는 009가 `core/designsystem/chart`의 `LineChart`·`BarChart`를 만든 뒤 하고, 없으면 011이 필요한 범위만 같은 경로에 추가하되 009 담당과 API를 맞춘다.
- **User Story(Phase 3~9)**: Foundational 뒤 서로 독립. 우선순위 순서는 US1 → US2 → US3 → US4 → US5 → US6 → US7.
- **Polish(Phase 10)**: 원하는 User Story가 끝난 뒤. T089는 004·009·010·012·003의 실제 port가 있어야 한다.

### 다른 spec과의 의존

- 009 의존: `LineChart`·`BarChart`(T012, T032, T038, T074), `observeCards`·카드 원본(T057, T059), `ReportGraphDestination`(T024), `updatePerceivedExertion`(T025), `TargetDistanceMeasurement`(T020, T037). fake로 먼저 검증하고 T089에서 바꾼다.
- 009가 011에 의존: `DistanceMilestone`은 011 소유다. 009의 축하는 Phase 6(T047~T052) 뒤에 실제 연동되고, 009는 `celebratedAt`만 쓴다. "새 결과" 해제는 T018의 `ResultSeenRepository`를 쓴다. 009 일정이 앞서면 Phase 6을 US2 다음으로 당긴다.
- 002·013이 011에 의존: `WeightRecordRepository`는 T005에서 signature를 먼저 열고 실제 구현은 Phase 8(T067~T069)이다. 002 온보딩 체중 저장이 먼저 필요하면 Phase 8의 T065·T067·T068을 앞당긴다.
- 004: `observeWeeklyGuide`(T031, T023). 011은 인정 횟수를 다시 세지 않는다.
- 003: `RecordEstimator.estimate`와 사다리 선택 이어 가기(T025, T036).
- 010: `FeedbackRepository.observe`(T020). `request`는 부르지 않는다.
- 012: 누적 XP·연속 기록·run별 적립(T020, T023).
- 001 쪽 변경이 필요한 곳(011에서 001 코드를 직접 고치지 않는다):
  - T049: `RunRepository.finish` 완료 뒤 호출할 hook(또는 "이 기기 최초 완료" 구분)이 001 계약에 있어야 한다.
  - T091: 001 `RunSyncAdapter`가 전체 복원 트랜잭션에서 `ResultSeenRepository.markSeen(runId, RESTORE)`를 불러야 한다(contracts/android-records.md "새 결과" 규칙).
  - T084: 001 서버 run sync가 영역 반영 성공 이벤트를 내야 한다. T087은 001 consent 철회·계정 삭제 반영 이벤트가 필요하다.
  - T009: `runs(userId, startedAt DESC)` index는 001 Room migration에 넣어 달라고 요청하고, 없으면 011 migration에서 만든다.
  - T036: 001 `MeasurementResult`에 `estimatedTargetTimeMs`가 생기면 저장값 읽기로 바꾼다(권장안, 필수 아님). 그 밖에 011이 요구하는 001 계약 1.1.0 필드는 없다(`maxContinuousMovingMs`, `trainingConsentId`, `configuration`·`sustainedMs`, `weightSource`, `belongingWeek`는 001에 이미 있다).

### User Story 안에서

- 테스트 task를 먼저 쓰고 실패를 확인한 뒤 구현한다.
- 순수 규칙(`core/domain`) → Room entity·query → repository → ViewModel·화면 순서.
- 서버는 migration → 영속 계층 → 정책·mapper → job·API 순서.

### 병렬 기회

- Phase 1: T002·T003·T004.
- Phase 2: T006·T007·T010·T012는 T005와 별개 파일이라 같이 할 수 있다.
- 각 User Story의 테스트 task([P])는 모두 같이 쓸 수 있다.
- Foundational 뒤 US1(앱 목록·상세)과 US7(서버 학습용 기록)은 파일이 전혀 겹치지 않아 다른 사람이 동시에 진행할 수 있다.
- `RecordsDao.kt`·`RecordsReadRepositoryImpl.kt`·`RecordsSyncAdapter.kt`는 여러 Story가 같이 고치므로 해당 task끼리는 순서대로 한다.

---

## Parallel Example: User Story 2

```text
# 테스트를 동시에 작성
T026 SevenDaySummaryCalculatorTest.kt
T027 WeeklySummaryDaoTest.kt
T028 WeeklySummaryTest.kt (Compose UI)

# 이어서 T029(순수 계산) → T030(주간 query) → T031(repository) → T032(UI)
```

## Parallel Example: User Story 7과 User Story 1

```text
# Foundational 뒤 앱·서버를 나눠 진행
개발자 A: T014~T025 (US1 목록·상세)
개발자 B: T076~T079 테스트 → T080~T088 (US7 학습용 기록, 서버만)
```

---

## Implementation Strategy

### MVP 먼저 (User Story 1만)

1. Phase 1 Setup
2. Phase 2 Foundational
3. Phase 3 US1: 목록·상세·체감 강도 후속 입력·보상 헤더
4. **멈추고 검증**: quickstart §1을 fakeDebug에서 통과(SC-001·SC-002·SC-013)
5. 이어서 US2까지 끝내면 DEC-011-07의 1차 MVP(P1) 범위다

### 점진 전달

1. US1 → US2: P1 완료, 나의 기록 탭 기본 화면
2. US3·US4·US5(P2): 성장세, 누적 거리·이정표(009 축하 연동), 앨범. 009 일정에 따라 US4를 먼저 할 수 있다
3. US6·US7(P3): 칼로리·체중(002·013 연동), 서버 학습용 기록
4. Phase 10: 실제 port 교체와 통합 테스트, SC-005는 사용자 테스트로 따로 잰다

### 확인 필요 임시값

- 케이던스 유효 간격 10초·1km 구간 허용 오차 0.5m(006), 예상 기록 저장 방식(001/003), 학습 저장소 분리 수준(001/011 법무)은 research §24의 임시 기본값으로 구현하고 담당 spec이 정하면 바꾼다.
