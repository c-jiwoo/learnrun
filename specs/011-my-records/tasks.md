Epic: S15P31E104-217

# Tasks: 나의 기록

**Input**: `specs/011-my-records/`의 spec.md, plan.md, research.md, data-model.md, contracts/(android-records.md, openapi.yaml), quickstart.md

**Prerequisites**: 001 Setup·Foundational 완료(Gradle·서버 프로젝트, Room·outbox·cursor 동기화, `RunRepository`·`StageRepository`·`ProfileRepository`·`ConsentRepository`, `core/fixtures`의 `SampleRunGenerator`)와 001 계약 1.1.0(`RunCompleted(runId, origin)` Flow, 서버 `RunAreaApplied`·동의 철회·탈퇴 `ApplicationEvent`, `MeasurementResult.estimatedTargetTimeMs`)

**Tests**: quickstart.md의 시나리오 이름을 테스트 이름 접두어로 쓴다. SC-002·SC-003·SC-004·SC-006~SC-013이 "100% 일치"·"0건"을 요구하므로 각 phase의 테스트 task를 구현보다 먼저 두고, 먼저 실패하는 것을 확인한 뒤 구현한다.

**Organization**: User Story별로 묶었다. 화면 값은 모두 Room과 `core/domain/records` 순수 규칙에서 계산하고, 통과·승급·인정·XP·칼로리·예상 기록은 소유 spec이 저장한 값을 읽기만 한다.

## Format: `[ID] [P?] [Story] 설명 (경로)`

- **[P]**: 다른 파일을 건드리고 앞 task에 의존하지 않아 동시에 할 수 있다
- **[Story]**: User Story phase의 task만 붙인다(US1~US7)

## 경로 규칙

- 순수 규칙·port: `android/core/domain/src/main/kotlin/com/learnrun/core/domain/records/`, 테스트는 `android/core/domain/src/test/kotlin/com/learnrun/core/domain/records/`
- Room·동기화 구현: `android/core/data/src/main/kotlin/com/learnrun/core/data/records/`, 테스트는 `android/core/data/src/test/kotlin/com/learnrun/core/data/records/`
- fixture: `android/core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/records/`
- 화면: `android/feature/records/src/main/kotlin/com/learnrun/feature/records/`, Compose UI 테스트는 `android/feature/records/src/androidTest/kotlin/com/learnrun/feature/records/`
- 서버: `server/src/main/java/com/learnrun/{weight,milestone,training}/`, migration은 `server/src/main/resources/db/migration/`, 테스트는 `server/src/test/java/com/learnrun/{weight,milestone,training}/`
- 그래프: 011이 Foundational에서 만드는 `android/core/designsystem/src/main/kotlin/com/learnrun/core/designsystem/chart/`의 `LineChart`·`BarChart` 기본형. 009는 이것을 재사용·확장하고 `SyncedMetricCharts`는 009가 만든다

---

## Phase 1: Setup (S15P31E104-218)

**Purpose**: 011 기능 모듈과 서버 패키지만 만든다. 저장소 전체 초기화는 001 Setup이 끝낸 상태를 전제로 한다.

- [x] T001 `feature/records` 모듈을 만들고 Compose·Hilt·Paging 의존성과 `settings.gradle.kts` include를 추가한다 (android/feature/records/build.gradle.kts, android/settings.gradle.kts)
- [x] T002 [P] Paging 3(`androidx.paging`, `room-paging`) 버전을 카탈로그에 고정하고 `core/data`에 의존성을 추가한다 (android/gradle/libs.versions.toml, android/core/data/build.gradle.kts)
- [x] T003 [P] `RecordsDestinations`에 `records/list`, `records/detail/{runId}`, `records/growth`, `records/album/{yyyy-MM}`, `records/weight` 경로를 만들고 001 하단 탭 records에 연결한다 (android/feature/records/src/main/kotlin/com/learnrun/feature/records/navigation/RecordsDestinations.kt)
- [x] T004 [P] 서버 `training` 패키지의 설정 클래스를 만들고 `@Scheduled`를 켠다. `weight`·`milestone` 패키지는 각 phase에서 만든다 (server/src/main/java/com/learnrun/training/TrainingConfig.java)

---

## Phase 2: Foundational (S15P31E104-219)

**Purpose**: 모든 User Story가 같이 쓰는 port·read model·fixture·완료 기록 view·케이던스 요약·그래프 기본형과, 002(P2)·013이 먼저 써야 하는 체중 기록 저장(`WeightRecordRepository`)을 만든다. 002·009·013이 컴파일할 port 정의도 여기서 먼저 연다.

**⚠️ CRITICAL**: 이 phase가 끝나야 User Story 작업을 시작한다

- [x] T005 contracts/android-records.md의 011 제공 port 네 개(`RecordsReadRepository`, `WeightRecordRepository`, `DistanceMilestoneRepository`, `ResultSeenRepository`)를 signature만 정의한다. `WeightRecordRepository` 구현은 이 phase에서, 나머지 구현은 각 User Story phase에서 한다 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/records/RecordsReadRepository.kt, WeightRecordRepository.kt, DistanceMilestoneRepository.kt, ResultSeenRepository.kt)
- [x] T006 [P] data-model.md §1·§2·§6·§7의 저장·조회 타입(`WeightRecord`, `WeightEntryPoint`, `DailyWeight`, `DistanceMilestone`, `MilestoneForRun`, `ComparisonTarget`, `ComparisonPhrase`, `RecordListItem`, `RecordDetail`, `WeeklySummary`, `GrowthPoint`·`GrowthSeries`·`GrowthView`, `CumulativeDistanceCard`, `AlbumDayCell`·`AlbumPage`, `WeightTrend`)을 정의한다. null은 미측정이며 0으로 바꾸지 않는다 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/records/RecordsModels.kt)
- [x] T007 [P] 011이 의존하는 다른 spec 동작(004 `observeWeeklyGuide`, 009 `observeCards`·`updatePerceivedExertion`·`ReportGraphDestination`, 010 `FeedbackRepository.observe`, 012 누적 XP·연속 기록·run별 적립, 003 사다리 선택 이어 가기)의 fake를 만든다. 담당 spec의 실제 interface가 아직 없으면 contracts/android-records.md의 이름으로 임시 interface를 두고 Polish에서 교체한다 (android/core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/records/FakeRecordsDependencies.kt)
- [x] T008 `RecordsScenarios`를 만든다. 001 `SampleRunGenerator` bundle에 체중·이정표·카드·004 주간 안내·012 보상 fake 데이터와 다른 userId의 run을 더하고, 고정 시계 `2026-10-23T21:00+09:00`(Asia/Seoul)·고정 seed로 quickstart 시나리오를 seed한다 (android/core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/records/RecordsScenarios.kt)
- [x] T009 완료 기록 view(`endedAt != null`, id당 1행, 측정 포함)와 `runs(userId, startedAt DESC)` index를 만든다. index는 001 Room migration에 없을 때만 011 migration으로 추가한다 (android/core/data/src/main/kotlin/com/learnrun/core/data/records/RecordsViews.kt)
- [x] T010 [P] `CadenceSummaryProjector` 단위 테스트를 쓴다. sample 간격 10초 초과·일시정지 구간 제외, sample 없음이면 행 없음, `trackingRevision`이 바뀌면 다시 계산 (android/core/data/src/test/kotlin/com/learnrun/core/data/records/CadenceSummaryProjectorTest.kt)
- [x] T011 `run_cadence_summaries` entity·DAO·Room migration과 `CadenceSummaryProjector`를 구현한다. `avgSpm = Σ(spm × 간격) / validMs`, 유효 간격 10초는 임시값(research §4, 006 확인 필요) (android/core/data/src/main/kotlin/com/learnrun/core/data/records/RunCadenceSummaryEntity.kt, CadenceSummaryProjector.kt)
- [x] T012 [P] 그래프 기본형 Compose 테스트를 쓴다. 계열 key가 다르면 선이 끊김, 선 없는 점 계열, null 값 점 생략, 막대 0 값 표시, 점별 marker 종류, 접근성 설명(contentDescription) (android/core/designsystem/src/androidTest/kotlin/com/learnrun/core/designsystem/chart/ChartsTest.kt)
- [x] T013 Compose Canvas로 `LineChart`·`BarChart` 기본형을 만든다. 011이 소유하고 009가 재사용·확장한다(`SyncedMetricCharts`는 009 소유). 계열 key별 선 끊기, 선 없이 점만 찍는 계열("예상"), 점별 marker 종류(체중 출처), null 값 점 생략, 막대 0 값 표시, 축 서식·색 token, 접근성 설명을 넣고, 공유 커서처럼 009만 쓰는 기능은 확장 지점만 열어 둔다 (android/core/designsystem/src/main/kotlin/com/learnrun/core/designsystem/chart/LineChart.kt, BarChart.kt)
- [x] T014 [P] 체중 규칙 단위 테스트를 쓴다. `DailyWeightSelector`(같은 날 MANUAL 최신, 없으면 HC 최신, 측정 시각 기준), `CurrentWeightPolicy`(최신 localDate의 대표값, 과거 입력이 새 HC를 덮지 않음) (android/core/domain/src/test/kotlin/com/learnrun/core/domain/records/WeightRulesTest.kt)
- [x] T015 [P] 체중 저장 Room 테스트를 쓴다. `WEIGHT_INPUT_RANGE`(29.9·200.1·70.25 거부, 70.2 저장), `HC_DUP`(skippedDuplicate), HC 범위 밖 skippedOutOfRange, `WEIGHT_SAME_DAY`(원본 2개 보존, 프로필 70.5kg), entryPoint `ONBOARDING`·`GOAL_CHANGE`·`RECORDS`별 저장과 그 밖의 값 거부, 체중 기록과 프로필 `currentWeightKg`가 한 트랜잭션(중간 실패 시 둘 다 롤백), 프로필 값이 같으면 patch 없음 (android/core/data/src/test/kotlin/com/learnrun/core/data/records/WeightRecordRepositoryTest.kt)
- [x] T016 [P] `DailyWeightSelector`와 `CurrentWeightPolicy`를 구현한다 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/records/DailyWeightSelector.kt, CurrentWeightPolicy.kt)
- [x] T017 `weight_records` entity·DAO·Room migration을 만든다. `(userId, source, externalRecordId)` unique, append-only (android/core/data/src/main/kotlin/com/learnrun/core/data/records/WeightRecordEntity.kt)
- [x] T018 `WeightRecordRepository`를 구현한다. 체중 쓰기의 유일한 원본이다. `addManual(input, entryPoint)`는 `ONBOARDING`·`GOAL_CHANGE`·`RECORDS`만 받고 30~200kg·0.1kg를 검증하며, `upsertFromHealthConnect`는 범위·중복을 건너뛰고 수를 센다. `core/data` 안의 Room 트랜잭션 하나에서 체중 기록 insert + outbox + `CurrentWeightPolicy` 결과가 바뀔 때만 프로필 `currentWeightKg` 갱신과 그 patch outbox까지 쓴다. 002·013은 이 port만 부르고 프로필 체중을 직접 patch하지 않는다 (android/core/data/src/main/kotlin/com/learnrun/core/data/records/WeightRecordRepositoryImpl.kt)
- [x] T019 011 data 구현의 Hilt 모듈을 만들고 `WeightRecordRepository` 실제 구현을 바인딩한다. fakeDebug도 기존 data 구조대로 공통 Room 저장소를 쓰고 API만 fake로 교체한다. T007의 외부 의존성 fake는 기록 fixture·조회 테스트에서 쓴다 (android/core/data/src/main/kotlin/com/learnrun/core/data/records/di/RecordsDataModule.kt)

**Checkpoint**: port·fixture·완료 기록 view·케이던스 요약·그래프 기본형·체중 기록 저장이 준비됐다. User Story를 병렬로 시작할 수 있고, 002·013은 `WeightRecordRepository` 실제 구현을 쓸 수 있다(서버 동기화는 Phase 8).

---

## Phase 3: User Story 1 - 지난 러닝을 목록에서 찾아 자세히 본다 (Priority: P1) 🎯 MVP (S15P31E104-220)

**Goal**: 저장된 러닝을 최신순으로 보고, 하나를 열어 001 기록 값 그대로의 상세·그래프·체감 강도 후속 입력·늦은 피드백·보상 내역을 본다.

**Independent Test**: `RecordsScenarios`의 run 5개로 최신순 목록, 상세 값 100% 일치(SC-002), "그래프 보기"로 009 그래프 destination 호출을 확인한다(quickstart §1).

### Tests for User Story 1

- [x] T020 [P] [US1] 목록 Room 테스트: `LIST_ORDER`(startedAt DESC, id DESC), `NOT_UPLOADED`(syncState ≠ SYNCED 표시·1회 포함), `NEW_RESULT`(열람 행 없음 → 새 결과, 복원 run 제외), 같은 runId 재수신 1행, 측정 유효·무효 이유·사다리 선택 표시 (android/core/data/src/test/kotlin/com/learnrun/core/data/records/RecordsListDaoTest.kt)
- [x] T021 [P] [US1] 상세 조합 테스트: `DETAIL_EQUALS`(SC-002), `NO_CADENCE`, `PAST_LOWER_STAGE`, `DURATION_CONTINUOUS`(SC-013, 과거 null은 정보 없음), `LATE_FEEDBACK`(HIDDEN 문장 없음, request 호출 0회), targetDistance `CALCULATING`/`MEASURED`/`INCOMPLETE`, 칼로리 `weightSource` (android/core/data/src/test/kotlin/com/learnrun/core/data/records/RecordDetailAssemblerTest.kt)
- [x] T022 [P] [US1] Compose UI 테스트: 목록·상세 표시, `EMPTY_BEFORE_ASSESSMENT`(002·005·003 미완료 절차 분기), `LATE_RPE`(판정·promotionApplied·사다리 불변), `REWARD_HEADER`(4/3회와 012 값), 상세 진입 시 "새 결과" 해제 (android/feature/records/src/test/kotlin/com/learnrun/feature/records/RecordsListDetailTest.kt)
- [x] T023 [P] [US1] `LIST_500` 성능 테스트: run 500개에서 첫 page(30개) 표시까지 1초 이내 (android/benchmark/src/main/kotlin/com/learnrun/benchmark/RecordsBenchmark.kt)
- [x] T024 [P] [US1] `RunCompleted` 구독 테스트: `origin = SYNC_RESTORE`면 `markSeen(runId, RESTORE)`, `LOCAL_FINISH`·`WATCH_TRANSFER`면 열람 행을 만들지 않아 "새 결과"로 남음, 같은 이벤트 두 번이면 1행 (android/core/data/src/test/kotlin/com/learnrun/core/data/records/RunCompletedSubscriberTest.kt)

### Implementation for User Story 1

- [x] T025 [US1] `run_result_views` entity·DAO·Room migration과 `ResultSeenRepository` 구현(insert-or-ignore `markSeen`, `observeNewResultIds`)을 만든다 (android/core/data/src/main/kotlin/com/learnrun/core/data/records/RunResultViewEntity.kt, ResultSeenRepositoryImpl.kt)
- [x] T026 [US1] `RunCompletedSubscriber`를 만든다. 앱 프로세스 범위(@Singleton, 앱 시작 때 구독)에서 001 계약 1.1.0 `RunRepository`의 `RunCompleted(runId, origin)` Flow를 받아 `SYNC_RESTORE`면 `markSeen(runId, RESTORE)`를 부른다. 완료·복원 저장 트랜잭션에 출처를 함께 남기고, 재시작 뒤 복원 열람 표시 누락을 복구한다. 출처가 없는 과거 기록은 복원으로 추정하지 않는다. 이정표 처리는 스토리 4에서 같은 구독자에 붙인다 (android/core/data/src/main/kotlin/com/learnrun/core/data/records/RunCompletedSubscriber.kt)
- [x] T027 [US1] 목록 `PagingSource` query를 만든다. page 30, `startedAt DESC, id DESC`, `isNewResult`·`notUploaded`·측정 정보(`MeasurementResult`·사다리 선택)·`judgementBadge` 조합 (android/core/data/src/main/kotlin/com/learnrun/core/data/records/RecordsDao.kt)
- [x] T028 [US1] `RecordDetailAssembler`를 구현한다. 001 snapshot·report·judgement를 그대로 담고 `RunCadenceSummary`, 칼로리 `weightSource`, 시간 축 `maxContinuousMovingMs`·`durationGoalAchieved`, targetDistance 상태, 010 피드백 상태, 012 run별 적립을 조합한다. 현재 stage로 바꾸지 않는다 (android/core/data/src/main/kotlin/com/learnrun/core/data/records/RecordDetailAssembler.kt)
- [x] T029 [US1] `RecordsReadRepository`의 `pagedList`·`observeDetail`을 구현한다 (android/core/data/src/main/kotlin/com/learnrun/core/data/records/RecordsReadRepositoryImpl.kt)
- [x] T030 [US1] 목록 화면·ViewModel을 만든다. "새 결과"·"아직 올라가지 않음" 배지, 측정 유효·무효 이유·선택, "실력 재기"로 003 재측정 진입, 기록이 없을 때 온보딩(002)·첫 측정(005 측정 모드 시작)·시작 강도 선택(003) 중 미완료 절차로 안내 (android/feature/records/src/main/kotlin/com/learnrun/feature/records/list/RecordsListScreen.kt, RecordsListViewModel.kt)
- [x] T031 [US1] 나의 기록 상단 보상 헤더를 만든다. 012 누적 XP·현재·최고 연속 기록과 004 이번 주 완료 수/N을 읽기만 한다 (android/feature/records/src/main/kotlin/com/learnrun/feature/records/list/RecordsHeader.kt)
- [x] T032 [US1] 상세 화면·ViewModel을 만든다. 거리·총 시간·이동 시간·평균 페이스·1km 구간 페이스·걸음 수·케이던스("측정 안 됨")·칼로리("추정"), 당시 현재·선택 스테이지와 목표, "목표 페이스로 달린 시간"·통과·"판정 중", 시간 축 전체 이동/최대 연속/달성, 피드백 상태, XP 적립 내역. 진입 때 `markSeen(runId, RECORD_DETAIL)`, "그래프 보기"는 009 `ReportRoutes.metrics(runId)` (android/feature/records/src/main/kotlin/com/learnrun/feature/records/detail/RecordDetailScreen.kt, RecordDetailViewModel.kt)
- [x] T033 [US1] 체감 강도 후속 입력을 만든다. 009 `updatePerceivedExertion`만 호출하고 판정·승급·사다리 선택은 다시 계산하지 않는다. 무효 측정은 입력을 요구하지 않고, 유효 측정의 미완료 사다리 선택은 003으로 이어 준다 (android/feature/records/src/main/kotlin/com/learnrun/feature/records/detail/PerceivedExertionInput.kt)

### 판정 표시 맞춤 (2026-11-02, DEC-011-10)

- [x] T104 [US1] 기록 탭 판정을 결과 화면 기준으로 고르는 규칙과 단위 테스트 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/records/RecordVerdict.kt) (S15P31E104-407)
- [x] T105 [US1] 목록 query가 007 인터벌 통과를 함께 읽어 `RecordListItem.verdict`를 채우고, 목록 배지를 통과·실패·판정 중으로 바꾼다. 기록 도전·유지·인터벌·측정별 Room 테스트와 UI 테스트를 더한다 (android/core/data/src/main/kotlin/com/learnrun/core/data/records/RecordsDao.kt, android/feature/records/src/main/kotlin/com/learnrun/feature/records/list/RecordsListScreen.kt) (S15P31E104-407)
- [x] T106 [US1] 상세 머리 배지와 판정 줄을 `RecordDetail.verdict`로 바꾸고 004 승급 반영을 "승급함"·"승급 안 함"·"승급 대상 아님" 승급 줄로 분리한다. 성장세의 "판정 대상 아님"도 지우고 문구는 strings에 둔다. 종류별 UI 테스트를 더한다 (android/feature/records/src/main/kotlin/com/learnrun/feature/records/detail/RecordDetailScreen.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/records/RecordDetailAssembler.kt) (S15P31E104-407)
- [x] T107 [US1] `RecordVerdictRule`과 009 `ResultUiStateFactory`의 판정이 같은지 같은 run 입력으로 비교하는 연결 테스트를 둔다. 기록 도전 판정 4종, 기록 유지 통과·실패·report 없음, 인터벌 통과·실패, 측정을 비교하고 짧은 기록 분기는 예외로 적는다 (android/app/src/testDebug/kotlin/com/learnrun/app/records/RecordVerdictParityTest.kt) (S15P31E104-407)
- [x] T108 [US1] 승급 줄 규칙을 run 종류·004 판정·승급 반영으로 정하는 함수 하나로 모은다. 기록 도전이라도 004 판정이 `NOT_APPLICABLE`이면 "승급 대상 아님"이고, 상세 테스트로 고정한다 (android/feature/records/src/main/kotlin/com/learnrun/feature/records/RecordText.kt) (S15P31E104-407)
- [x] T109 [US1] 성장 비교점에 run 종류를 담고 성장세 승급 줄이 T108 함수를 쓰게 한다. 판정 상태로 기록 도전 여부를 추정하지 않는다 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/records/GrowthSeriesBuilder.kt, android/feature/records/src/main/kotlin/com/learnrun/feature/records/growth/GrowthScreen.kt) (S15P31E104-407)

### 기록 탭 출발선 안내 제거 (2026-11-03, DEC-011-11)

- [x] T110 [US1] 기록 탭의 출발선 섬·이어 하기 카드·미리보기 카드와 `onContinue` 경로를 지운다 (T030·T022 변경) (android/feature/records/src/main/kotlin/com/learnrun/feature/records/list/RecordsListScreen.kt) (S15P31E104-457)

### 기록 탭 실력 측정 제거·지난 러닝 더보기·바로가기 카드 (2026-11-05, DEC-011-12)

- [x] T112 [US1] 기록 탭 "실력 측정" 버튼과 `onReassess`를 지우고, 재측정 경로 테스트는 route로 직접 들어가게 바꾼다 (T030 변경) (android/feature/records/src/main/kotlin/com/learnrun/feature/records/list/RecordsListScreen.kt, android/app/src/main/kotlin/com/learnrun/app/navigation/LearnRunNavHost.kt, android/app/src/test/kotlin/com/learnrun/app/navigation/ReassessEntryNavigationTest.kt, android/app/src/test/kotlin/com/learnrun/app/navigation/RecordsNavigationTest.kt) (S15P31E104-457)
- [x] T113 [US1] 지난 러닝을 최신 5개만 먼저 보이고 "더보기"로 10개씩 펼친다. UI 테스트를 더한다 (T030 변경) (android/feature/records/src/main/kotlin/com/learnrun/feature/records/list/RecordsListScreen.kt, android/feature/records/src/test/kotlin/com/learnrun/feature/records/RecordsListDetailTest.kt) (S15P31E104-457)

### 최근 러닝 목록 정리 (2026-11-06, DEC-011-14)

- [x] T116 [US1] 기록 탭 카드 제목을 "최근 러닝"으로 바꾸고 목록의 "아직 올라가지 않음" 배지를 지운다. 상세 머리의 배지는 남긴다 (T030·T113 변경) (android/feature/records/src/main/kotlin/com/learnrun/feature/records/list/RecordsListScreen.kt) (S15P31E104-460)
- [x] T117 [US1] 목록 query가 004 승급 반영(`judgement.promotionApplied`)을 `RecordListItem.promoted`로 읽게 하고 Room 테스트를 더한다 (T105 변경) (android/core/domain/src/main/kotlin/com/learnrun/core/domain/records/RecordsModels.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/records/RecordsDao.kt, android/core/data/src/test/kotlin/com/learnrun/core/data/records/RecordsListDaoTest.kt) (S15P31E104-460)
- [x] T118 [US1] 목록 항목의 섬 썸네일을 설정 화면과 같은 색 아이콘 키(`SettingsKey`)로 바꾸고, 측정·통과·실패·승급·판정 중에 맞는 lucide 아이콘·톤을 `RecordText`의 함수 하나로 정한다. 판정 배지를 종류 제목 옆으로 옮기고 종류별 UI 테스트를 더한다 (T030·T105 변경) (android/feature/records/src/main/kotlin/com/learnrun/feature/records/list/RecordsListScreen.kt, android/feature/records/src/main/kotlin/com/learnrun/feature/records/RecordText.kt, android/feature/records/src/test/kotlin/com/learnrun/feature/records/RecordsListDetailTest.kt) (S15P31E104-460)

### 스테이지 규칙 개편 반영 (2026-11-06)

- [x] T119 [P] [US1] 상세 조합 1.6.0 테스트를 쓴다(FR-002·FR-037): `startConditions`에 journeyId·journeyKind, 늘리기 run의 `fixedTimeDistance`가 `CALCULATING`(report 없음)·`MEASURED`(거리·목표 거리)·`INCOMPLETE`(report 있고 행 없음), 버티기 거리 run의 `holdDistance`, `durationAxis`는 늘리기·버티기 시간 run과 1.6.0 전 DURATION run, 목표 거리 실측 상태는 줄이기 run과 1.6.0 전 RECORD run, 현재 여정이 바뀌어도 당시 값 그대로 (T021 변경) (android/core/data/src/test/kotlin/com/learnrun/core/data/records/RecordDetailAssemblerTest.kt) (S15P31E104-481)
- [x] T120 [P] [US1] 목록·상세 1.6.0 UI 테스트를 쓴다(FR-002·FR-014, AS11, SC-013): 스테이지 번호를 "늘리기 여정 스테이지 3"처럼 여정 종류와 함께, 늘리기 "30분 안에 4.5km · 목표 4.6km"·"계산 중"·"고정 시간 미달", 버티기 거리는 가장 긴 연속 구간 거리, 고정 시간 20분에 10분 이동·5분 휴식·10분 이동이면 전체 이동 20분·최대 연속 10분·실패 (T022 변경) (android/feature/records/src/test/kotlin/com/learnrun/feature/records/RecordsListDetailTest.kt) (S15P31E104-481)
- [x] T121 [US1] `RecordDetailAssembler`·`RecordsModels`·`RecordsDao`가 시작 조건 journey 필드, 001 `FixedTimeDistanceMeasurement`, `maxContinuousDistanceMeters`를 읽어 `fixedTimeDistance`·`holdDistance`를 채운다. 축 판단은 journeyKind를 먼저 보고 없으면 저장된 축을 쓴다. 001 T216·T218 뒤에 한다 (T028 변경) (android/core/data/src/main/kotlin/com/learnrun/core/data/records/RecordDetailAssembler.kt, android/core/domain/src/main/kotlin/com/learnrun/core/domain/records/RecordsModels.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/records/RecordsDao.kt) (S15P31E104-481)
- [x] T122 [US1] 상세·목록에 여정 종류가 붙은 스테이지 번호와 고정 시간 안 거리·최장 연속 거리 줄을 보이고 문구는 strings에 둔다 (T032 변경) (android/feature/records/src/main/kotlin/com/learnrun/feature/records/detail/RecordDetailScreen.kt, android/feature/records/src/main/kotlin/com/learnrun/feature/records/RecordText.kt, android/feature/records/src/main/kotlin/com/learnrun/feature/records/list/RecordsListScreen.kt) (S15P31E104-481)
- [x] T130 [US1] 1.6.0 전 run(여정 null)은 상세·목록의 스테이지 문구를 여정 종류 없이 지금 문구 그대로 보이고, 고정 시간 안 거리 행이 없을 때 총 거리·평균 페이스로 추정한 값을 보이지 않는다는 케이스를 테스트에 더한다 (FR-002, FR-014) (T120·T122 보완) (android/feature/records/src/test/kotlin/com/learnrun/feature/records/RecordsListDetailTest.kt, android/feature/records/src/main/kotlin/com/learnrun/feature/records/RecordText.kt) (S15P31E104-481)

### 기록 시작 시각 표시 (2026-11-12)

- [x] T256 [US1] 목록·상세 머리에 시작 당시 시간대의 날짜와 시작 시각을 표시한다. 목록 읽기 모델에 저장된 시간대를 전달하고, 오전·오후·자정 전후·같은 날 여러 기록과 목록·상세 연결을 검증한다. DB·API 저장 형식은 유지한다 (T028·T030·T032 변경) (S15P31E104-545)
- [x] T275 [US1] 최근 러닝 항목에서 여정·스테이지 줄과 무효 사유 줄을 빼고, 무효 측정은 "실력 측정" 옆에 회색 "무효" 배지만 붙인다. 사유는 기록 상세에 그대로 둔다. 목록 UI 테스트를 바뀐 표시로 고친다 (T030·T120·T122·T130 변경, 009 T158의 목록 부분 변경) (android/feature/records/src/main/kotlin/com/learnrun/feature/records/list/RecordsListScreen.kt, android/feature/records/src/test/kotlin/com/learnrun/feature/records/RecordsListDetailTest.kt) (S15P31E104-658)

**Checkpoint**: fakeDebug에서 목록·상세가 독립적으로 동작한다. 이 상태가 MVP다.

**연결 확인 (2026-10-27)**: T031은 012의 실제 누적 XP·연속 기록과 004 주간 안내를 읽는다. T032는 012의 저장된 run별 XP를 `RecordXpReader`로 읽고, 009의 실제 `ReportRoutes.metrics(runId)`로 이동한다. Room 저장·보충·계정 전환과 상세→그래프→동일 상세 복귀를 검증했다. 실행 결과와 한계는 [verification.md](verification.md)에 남겼다.

---

## Phase 4: User Story 2 - 요즘 얼마나 달리는지와 이번 주 진행을 한눈에 본다 (Priority: P1) (S15P31E104-221)

**Goal**: 최근 7일 평균(거리·이동 시간·합산 페이스·가중 케이던스)과 1km 구간 평균 페이스, 이번 주 요일별 거리와 004 인정 횟수 N/M을 현재 단계와 구분해 보여 준다.

**Independent Test**: quickstart §2 fixture로 계산 기대값과 100% 일치(SC-003)하고, 4/3회·측정 제외·재전송 1회 반영을 확인한다.

### Tests for User Story 2

- [x] T034 [P] [US2] `SevenDaySummaryCalculator` 단위 테스트: `AGG_PACE`(7:40/km), `CADENCE_WEIGHTED`(약 173.3SPM, 모두 결측이면 null), `SPLIT_AVG`(완성 구간 ≥ 999.5m만, 잔여 제외), 분모 0이면 null, `NO_RECENT` (android/core/domain/src/test/kotlin/com/learnrun/core/domain/records/SevenDaySummaryCalculatorTest.kt)
- [x] T035 [P] [US2] 주간 Room 테스트: `WINDOW_7D`(저장된 localDate 기준), `WEEK_BARS`, `WEEK_4_OF_3`(측정 거리는 요일별에 포함, 완료 수는 004 값), `SUNDAY_WATCH_LATE`(belongingWeek 유지), `DUP_RESEND`, `RECOGNIZED_INVARIANT`(004 완료 수 = `stageRunRecognized=true` 수) (android/core/data/src/test/kotlin/com/learnrun/core/data/records/WeeklySummaryDaoTest.kt)
- [x] T036 [P] [US2] Compose UI 테스트: 요약 카드 값, "최근 7일 기록이 없어요", "측정 안 됨", "이번 주 4/3회 완료"와 현재 스테이지 분리 표시, stage 없을 때 첫 측정·시작 강도 선택 안내 (android/feature/records/src/androidTest/kotlin/com/learnrun/feature/records/WeeklySummaryTest.kt)
- [x] T037 [P] [US2] `SUMMARY_500` 성능 테스트: run 500개(최근 7일 포함)에서 화면 진입 뒤 최근 7일 카드·이번 주 카드 값이 모두 보일 때까지 1초 이내(plan Performance Goals) (android/benchmark/src/main/kotlin/com/learnrun/benchmark/RecordsBenchmark.kt)

### Implementation for User Story 2

- [x] T038 [US2] `SevenDaySummaryCalculator`를 구현한다. 거리·이동 시간은 값이 있는 기록의 산술 평균, 페이스는 `Σmoving ÷ Σdistance`(둘 다 유효), 케이던스는 `RunCadenceSummary.validMs` 가중 평균, 1km 구간은 같은 index의 완성 구간끼리 `Σmoving ÷ Σdistance` (android/core/domain/src/main/kotlin/com/learnrun/core/domain/records/SevenDaySummaryCalculator.kt)
- [x] T039 [US2] 주간 query를 추가한다. 현재 시간대 오늘 기준 7일 window(기록은 저장된 `localDate`로 판정), 기록별 split·케이던스 요약, `belongingWeek = 이번 주 월요일`인 완료 기록의 `localDate`별 거리 합 (android/core/data/src/main/kotlin/com/learnrun/core/data/records/RecordsDao.kt)
- [x] T040 [US2] `observeWeeklySummary`를 구현한다. T039 결과와 004 `observeWeeklyGuide(이번 주)`를 합치고 stage가 없으면 `weeklyCompleted`·`weeklyTarget`을 null로 둔다. 011이 인정 횟수를 따로 세지 않는다 (android/core/data/src/main/kotlin/com/learnrun/core/data/records/RecordsReadRepositoryImpl.kt)
- [x] T041 [US2] 요약 섹션 UI·ViewModel을 만든다. 최근 7일 카드, 1km 구간 평균 페이스 막대·요일별 거리 막대(`BarChart`), "이번 주 N/M회 완료"와 현재 단계 표시, 미완료 절차 안내 (android/feature/records/src/main/kotlin/com/learnrun/feature/records/summary/WeeklySummarySection.kt, SummaryViewModel.kt)

### 기록 탭 정리 완료 내역 (기존 Jira 키 유지)

- [x] T111 [US2] 이번 주 카드 안의 미완료 절차 안내를 지우고 테스트를 맞춘다 (T041·T036 변경) (android/feature/records/src/main/kotlin/com/learnrun/feature/records/summary/WeeklySummarySection.kt, android/feature/records/src/test/kotlin/com/learnrun/feature/records/WeeklySummaryTest.kt) (S15P31E104-457)
- [x] T115 [US2] 기록 탭의 이번 주 카드(요일별 블록·N/M회 완료·현재 스테이지)와 아이소 블록 그림을 지우고, 요약·디버그 진입·바로가기 테스트를 맞춘다 (T041·T036 변경) (android/feature/records/src/main/kotlin/com/learnrun/feature/records/summary/WeeklySummarySection.kt, android/feature/records/src/main/kotlin/com/learnrun/feature/records/RecordsParts.kt, android/feature/records/src/test/kotlin/com/learnrun/feature/records/WeeklySummaryTest.kt, android/app/src/testFake/kotlin/com/learnrun/app/records/RecordsDebugEntryTest.kt) (S15P31E104-457)

**Checkpoint**: US1·US2가 함께 동작한다. P1 범위 완료.

---

## Phase 5: User Story 3 - 처음보다 얼마나 늘었는지 본다 (Priority: P2) (S15P31E104-222)

**Goal**: 최초 유효 측정부터 재측정·기록 도전 결과를 같은 지표·목표 거리·측정 구성끼리만 이어서 보여 주고, 측정 지속 시간과 도전 이동 시간, 실측 완주와 예상값을 분리한다.

**Independent Test**: quickstart §3 fixture에서 다른 지표·구성·예상값·미완주를 같은 선으로 이은 사례 0건(SC-010·SC-012), 조회로 판정·XP가 바뀐 사례 0건을 확인한다.

### Tests for User Story 3

- [x] T042 [P] [US3] `GrowthSeriesBuilder` 단위 테스트: `DISTANCE_LINE`, `RECORD_SPLIT`(예상 점은 저장된 `estimatedTargetTimeMs` 그대로, null이면 예상 점 없음), `RECORD_CALCULATING`("계산 중"과 "판정 중" 분리), `DURATION_SPLIT`, `CONFIG_SPLIT`, `SINGLE_POINT`, `MISSING_INFO`, `INVALID_REASSESS`, `KEEP_LADDER`, `LOWER_STAGE_KEEP`, `LATE_OLD_LADDER`, `AXIS_CHANGED`. VALUE가 아닌 점과 RECORD_ESTIMATE는 선에 연결되지 않는지 검사한다 (android/core/domain/src/test/kotlin/com/learnrun/core/domain/records/GrowthSeriesBuilderTest.kt)
- [x] T043 [P] [US3] Compose UI 테스트: 시간 축 두 영역 분리, "예상"·측정 거리 표시, "계산 중"·"판정 중", 이전 축 선택, 사다리 교체 이력(적용 주·시작 번호), "두 배"·"쉬지 않고 달린 시간" 문구 없음, 재측정 요구·알림 생성 0건 (android/feature/records/src/androidTest/kotlin/com/learnrun/feature/records/GrowthScreenTest.kt)

### Implementation for User Story 3

- [x] T044 [US3] `GrowthSeriesBuilder`를 구현한다. `SeriesKey(axis, metric, targetDistanceMeters?, configuration?)`로 묶고 같은 key 안에서만 선을 잇는다. 유효 측정만, 도전은 `kind = CHALLENGE`만 점으로 만들고 `valueState`·`judgementState`·`isFirstValid`·`isLatestValid`를 채운다 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/records/GrowthSeriesBuilder.kt)
- [x] T045 [US3] 기록 줄이기 `RECORD_ESTIMATE` 점을 001 계약 1.1.0 `MeasurementResult.estimatedTargetTimeMs`(003이 측정 때 계산해 저장)로 만든다. 011은 다시 계산하지 않고, 값이 null이면(목표 거리 이상 측정, 필드 추가 전 기록) 점을 만들지 않는다. 측정 거리는 `estimateSourceDistanceMeters`에 담는다 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/records/GrowthSeriesBuilder.kt)
- [x] T046 [US3] 성장 query와 `observeGrowth`를 구현한다. 유효 `measurement_results`(`estimatedTargetTimeMs` 포함), 도전 run snapshot·judgement, 009 `TargetDistanceMeasurement`, `ladder_replacement_history`를 읽고, 기본 축은 현재 `StageState.axis`, stage가 없으면 최근 유효 측정의 축을 쓴다. 프로필에 새 축·목표가 저장됐어도 사다리 갱신 전에는 기존 사다리 축을 쓴다 (android/core/data/src/main/kotlin/com/learnrun/core/data/records/RecordsDao.kt, RecordsReadRepositoryImpl.kt)
- [x] T047 [US3] 성장세 화면·ViewModel을 만든다. 축·목표 거리 선택과 이전 축 보기, 계열별 `LineChart`, 시간 축은 측정 구성별 "측정 지속 시간"과 별도 영역 "도전 이동 시간", 점 상세(당시 현재·선택·도전 스테이지, 목표, 판정·승급 반영), 기록 부족·정보 부족·실측 완주 없음 안내 (android/feature/records/src/main/kotlin/com/learnrun/feature/records/growth/GrowthScreen.kt, GrowthViewModel.kt)
- [x] T048 [US3] 사다리 교체 이력 목록을 성장세 화면 아래에 붙인다(적용 주·시작 스테이지 번호, 교체 전 기록 보존) (android/feature/records/src/main/kotlin/com/learnrun/feature/records/growth/LadderHistoryList.kt)

**T046 완료 범위와 과거 호환 보류 (2026-10-27 사용자 승인)**: 현재 001 계약의 필수 측정 필드를 읽는 성장 조회를 T046의 완료 범위로 분리했다. 실제 Room 조회와 성장 계산 회귀를 확인했다. `configuration`·`sustainedMs`가 없는 과거 측정의 실제 저장소 연동은 후속 범위로 보류하며 **미구현·미검증**이다. 001 계약·schema는 바꾸지 않는다. FR-012의 결측 표시와 `MISSING_INFO` 순수 계산·화면 처리는 유지하지만, T046 완료가 과거 형식의 DB 호환을 보장하지 않는다. 근거·실행 결과는 [verification.md](verification.md)에 남겼다.

### 스테이지 규칙 개편 반영 (2026-11-06)

- [x] T123 [P] [US3] 성장 계열 1.6.0 테스트를 쓴다(FR-011~FR-013, AS1·AS6·AS7·AS14): 늘리기 기록 도전은 고정 시간별 `FIXED_TIME_DISTANCE` 계열이고 값은 저장된 고정 시간 안 거리 그대로, `CALCULATING`·`INCOMPLETE` 점은 선에 잇지 않음, 고정 시간이 바뀌면 다른 key, 저장된 스테이지 규칙 버전(`ruleVersion`)이 새 규칙 버전 이상인 거리 고정 run·측정과 1.6.0 전 RECORD run은 목표 거리가 같으면 같은 `RECORD_ACTUAL` 계열, 그보다 낮거나 없는 DISTANCE run·측정은 `DISTANCE` 계열(이전 축 추이)이고 날짜나 journeyId 유무로 가르지 않음(journeyId가 없는 새 규칙 거리 고정 측정 케이스 포함), 거리 고정 측정의 예상 점, 재측정 뒤 스테이지를 유지하면 측정만 "최근 측정"(`KEEP_LADDER` 대체), 여정 전환(NEXT_JOURNEY·REASSESSMENT·GOAL_CHANGE) 뒤에도 같은 축·고정값이면 이어짐, 점에 journeyId·journeyKind (T042 변경) (android/core/domain/src/test/kotlin/com/learnrun/core/domain/records/GrowthSeriesBuilderTest.kt) (S15P31E104-482)
- [x] T124 [P] [US3] 성장세 1.6.0 UI 테스트를 쓴다(FR-012·FR-014): 축 이름 "시간 고정"·"거리 고정", 기본 축은 현재 여정의 축(목표 변경 뒤 새 여정이 아직 없으면 현재 여정), 여정 전환 이력이 "늘리기 여정 스테이지 30 → 줄이기 여정 스테이지 1"·전환 사유·적용 주로 보이고 이어 붙인 번호가 없음, 점 상세의 스테이지 번호에 여정 종류 (T043 변경) (android/feature/records/src/androidTest/kotlin/com/learnrun/feature/records/GrowthScreenTest.kt) (S15P31E104-482)
- [x] T125 [US3] `GrowthSeriesBuilder`에 `GrowthMetric.FIXED_TIME_DISTANCE`, `SeriesKey.fixedDurationMs`, 성장 비교점의 journeyId·journeyKind·ruleVersion을 더하고 축 판단을 journeyKind 우선으로 바꾼다. `DISTANCE` 기록이 거리 고정인지 이전 달리는 거리인지는 `ruleVersion`으로만 가른다 (T044·T045 변경) (android/core/domain/src/main/kotlin/com/learnrun/core/domain/records/GrowthSeriesBuilder.kt, android/core/domain/src/main/kotlin/com/learnrun/core/domain/records/RecordsModels.kt) (S15P31E104-482)
- [x] T126 [US3] 성장 조회가 `run_fixed_time_distance_measurements`, run 시작 조건 journey 필드, run·측정에 저장된 스테이지 규칙 버전(`ruleVersion`), `journeys`, 여정 전환 이력의 새 필드를 읽고 기본 축을 현재 여정 축으로 정한다. 001 T218 뒤에 한다 (T046 변경) (android/core/data/src/main/kotlin/com/learnrun/core/data/records/GrowthReader.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/records/RecordsDao.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/records/RecordsReadRepositoryImpl.kt) (S15P31E104-482)
- [x] T127 [US3] 성장세 화면 축 이름을 바꾸고 사다리 교체 이력 목록을 여정 전환 이력(전환 사유·여정 종류·적용 주, 번호 이어 붙이지 않음)으로 바꾼다 (T047·T048 변경) (android/feature/records/src/main/kotlin/com/learnrun/feature/records/growth/GrowthScreen.kt, android/feature/records/src/main/kotlin/com/learnrun/feature/records/growth/GrowthViewModel.kt, android/feature/records/src/main/kotlin/com/learnrun/feature/records/growth/LadderHistoryList.kt) (S15P31E104-482)
- [x] T131 [US3] 성장세의 목표 거리 선택을 `RECORD`만이 아니라 거리 고정 전체에, 고정 시간 선택을 시간 고정 늘리기 계열에 연다. 고른 값은 `observeGrowth(axis, targetDistanceMeters, fixedDurationMs)`로 넘기고 저장값만 읽으며 다시 계산하지 않는다. ViewModel 테스트를 더한다 (FR-012, FR-013) (T126·T127 보완) (android/feature/records/src/main/kotlin/com/learnrun/feature/records/growth/GrowthViewModel.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/records/RecordsReadRepositoryImpl.kt, android/feature/records/src/test/kotlin/com/learnrun/feature/records/GrowthViewModelTest.kt) (S15P31E104-482)
- [x] T132 [US3] 성장세 화면에서 `ruleVersion`이 새 규칙 전인 달리는 거리 기록을 "이전 축" 추이로 따로 고를 수 있게 보이고, 늘리기 계열은 "30분 안 거리"처럼 고정 시간과 함께 이름을 붙이며 `CALCULATING`·`INCOMPLETE` 점은 "계산 중"·"고정 시간 미달"로 보인다. 1.6.0 전 여정 전환 이력 행은 저장된 시작 번호를 여정 종류 없이 그대로 보인다. designsystem `LineChart`와 `LearnRunTheme` 토큰만 쓰고 Compose UI 테스트를 더한다 (FR-011, FR-012, FR-013, FR-014) (T124·T127 보완) (android/feature/records/src/main/kotlin/com/learnrun/feature/records/growth/GrowthScreen.kt, android/feature/records/src/main/kotlin/com/learnrun/feature/records/growth/LadderHistoryList.kt, android/feature/records/src/androidTest/kotlin/com/learnrun/feature/records/GrowthScreenTest.kt) (S15P31E104-482)

### 기록 탭 정리 완료 내역 (기존 Jira 키 유지)

- [x] T114 [US3] 성장세·칼로리·체중 진입을 기록 탭 안 바로가기 카드 두 장으로 옮긴다 (T047·T080 변경) (android/feature/records/src/main/kotlin/com/learnrun/feature/records/list/RecordsListScreen.kt, android/app/src/main/kotlin/com/learnrun/app/navigation/LearnRunNavHost.kt) (S15P31E104-457)

### 2026-11-10 늘리기 성장선 판정 거리(C3):

- [x] T134 [US3] 늘리기 성장선을 같은 고정 시간의 판정 거리로 잇고 점 상세에 실제 거리를 함께 보여 주도록 명세·의존 관계·후속 작업을 정리한다 (specs/011-my-records/spec.md, specs/011-my-records/tasks.md) (T123 변경) (S15P31E104-509)
- [ ] T135 [US3] 테스트를 먼저 쓴다: 성장 계열은 저장된 `gapDistanceMeters`로 점을 만들고 null이면 `distanceMeters`를 쓴다. 점 상세는 실제 거리와 판정 거리가 다르면 "실제 4.88km · 경사 반영 5.02km"처럼 함께 보이고, 경사 보정 거리가 null이면 실제 거리를 보인다. 계산 중·고정 시간 미달은 선에 잇지 않는다 (android/core/domain/src/test/kotlin/com/learnrun/core/domain/records/GrowthSeriesBuilderTest.kt, android/feature/records/src/test/kotlin/com/learnrun/feature/records/GrowthScreenTest.kt) (T123·T124 변경) (S15P31E104-509) (2026-11-16 취소, S15P31E104-622)
- [ ] T136 [US3] T135 뒤 `GrowthSeriesBuilder`가 `gapDistanceMeters ?: distanceMeters`로 늘리기 성장점을 만들게 하고, 성장 비교점에 실제 거리도 담아 점 상세 UI·문자열에서 실제·경사 반영 거리를 함께 보여 준다. 009의 저장값만 읽고 다시 계산하지 않는다 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/records/GrowthSeriesBuilder.kt, android/core/domain/src/main/kotlin/com/learnrun/core/domain/records/RecordsModels.kt, android/feature/records/src/main/kotlin/com/learnrun/feature/records/growth/GrowthScreen.kt, android/feature/records/src/main/res/values/strings.xml) (T125·T132 변경) (S15P31E104-509) (2026-11-16 취소, S15P31E104-622)

**T135·T136 보류 (2026-11-16, S15P31E104-621)**: 성장세가 실제 고정 시간 안 거리(`distanceMeters`)만 쓰고 경사 반영 거리를 보여 주지 않기로 해서(B안, DEC-011-18) T135·T136은 진행하지 않고 보류한다. 줄과 키(S15P31E104-509)는 지우지 않는다. 취소할지, 009·001의 경사 반영 거리 작업과 어떻게 맞출지는 담당자와 확인한 뒤 정한다.

### 2026-11-16 성장세 화면 개편(C3):

- [x] T265 [US3] 성장세 화면 개편(DEC-011-18)을 명세·작업 목록·화면 차이 문서에 정리하고 T135·T136 보류를 적는다 (specs/011-my-records/spec.md, specs/011-my-records/tasks.md, docs/design/screens.md) (T134 변경) (S15P31E104-621)
- [x] T266 [P] [US3] 도메인 테스트를 먼저 쓴다: 여정별 최고 기록 `journeyBests`(시간 고정은 고정 시간 안 거리 최댓값, 거리 고정은 완주 시간 최솟값, 값 없는 여정은 키 없음), 고정 시간 미달 점의 `partialDistanceMeters`(실패 점 높이에만 쓰고 값·최고 기록에는 안 씀), `startGoal`·`journeys` 채우기, `GrowthBodySignalsCalculator`의 월 평균 페이스(이동 시간 합 ÷ 거리 합)·케이던스(유효 시간 가중 평균)와 최근 6개 달 이하 묶기 (android/core/domain/src/test/kotlin/com/learnrun/core/domain/records/GrowthSeriesBuilderTest.kt, android/core/domain/src/test/kotlin/com/learnrun/core/domain/records/GrowthBodySignalsCalculatorTest.kt) (T123 변경) (S15P31E104-621)
- [x] T267 [US3] T266 뒤 `GrowthView`에 `journeyBests`·`journeys`·`startGoal`·`bodySignals`·`totals`, `GrowthPoint.partialDistanceMeters`를 더하고 `GrowthSeriesBuilder`가 저장값만으로 채우게 한다. 월 평균은 `GrowthBodySignalsCalculator`로 묶는다 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/records/GrowthSeriesBuilder.kt, android/core/domain/src/main/kotlin/com/learnrun/core/domain/records/RecordsModels.kt, android/core/domain/src/main/kotlin/com/learnrun/core/domain/records/GrowthBodySignalsCalculator.kt) (T125 변경) (S15P31E104-621)
- [x] T268 [US3] `GrowthReader`가 누적 기록(달린 횟수·승급 횟수는 최근 7일 요약과 같은 run 조건을 기간 없이, 총 거리는 `DistanceMilestoneDao.observeTotal`)과 월별 페이스·케이던스를 읽게 한다. 케이던스는 저장된 요약 캐시만 읽고 계산·저장하지 않는다. DB 구조·migration 변경은 없다. 테스트 포함 (android/core/data/src/main/kotlin/com/learnrun/core/data/records/GrowthReader.kt, android/core/data/src/test/kotlin/com/learnrun/core/data/records/GrowthReaderTest.kt) (T126 변경) (S15P31E104-621)
- [x] T269 [P] [US3] 화면 테스트를 먼저 쓴다: 카드 순서(누적 기록 → 거리/시간 변화 → 성장 곡선 → 평균 페이스 → 케이던스 → 지난 목표), "처음 기록"·차이 알약, 값 전 "스테이지 1 목표"와 예상값 없음, 곡선 최근 8개·밀어서 이전 8개·말풍선, 계산 중 점 안 그림, 페이스·케이던스 값 없으면 카드 없음, 지난 목표 2줄·더 보기/접기·이전 목표 기록 열고 닫기, 선택 버튼·측정 지속 시간·도전 이동 시간·예상·여정 전환 이력 글 없음 (android/feature/records/src/test/kotlin/com/learnrun/feature/records/GrowthScreenTest.kt, android/feature/records/src/test/kotlin/com/learnrun/feature/records/GrowthViewModelTest.kt, android/feature/records/src/androidTest/kotlin/com/learnrun/feature/records/GrowthScreenTest.kt) (T124·T131 변경) (S15P31E104-621)
- [x] T270 [US3] T269 뒤 성장세 화면을 다시 짠다: 누적 기록, 거리 변화/시간 변화, 성장 곡선(최근 8개·옆으로 밀기·말풍선 "M/D 값 통과·실패", 범례·스테이지 라벨 없음, 거리 축 km 눈금, 계산 중 점 안 그림, 고정 시간 미달은 멈춘 거리 높이의 실패 점, 값 없으면 흐린 예시 선과 스테이지 1 목표 선), 평균 페이스·케이던스 카드(월 평균 선 그래프, 차이 알약 없음). 축·목표 거리·고정 시간 선택, 측정 지속 시간·도전 이동 시간, 예상, 점 목록 글을 뺀다. `LearnRunTheme` 토큰만 쓴다 (android/feature/records/src/main/kotlin/com/learnrun/feature/records/growth/GrowthScreen.kt, android/feature/records/src/main/kotlin/com/learnrun/feature/records/growth/GrowthViewModel.kt, android/feature/records/src/main/kotlin/com/learnrun/feature/records/growth/GrowthTotalsCard.kt, android/feature/records/src/main/kotlin/com/learnrun/feature/records/growth/GrowthCompareCard.kt, android/feature/records/src/main/kotlin/com/learnrun/feature/records/growth/GrowthChartCard.kt, android/feature/records/src/main/kotlin/com/learnrun/feature/records/growth/GrowthBodyCard.kt, android/feature/records/src/main/kotlin/com/learnrun/feature/records/growth/GrowthTrack.kt, android/feature/records/src/main/kotlin/com/learnrun/feature/records/growth/GrowthGoalChip.kt, android/feature/records/src/main/kotlin/com/learnrun/feature/records/growth/GrowthSamples.kt, android/feature/records/src/main/res/values/strings.xml, android/feature/records/src/main/res/drawable/) (T047·T131·T132 변경) (S15P31E104-621)
- [x] T271 [US3] 여정 전환 이력 글 목록(`LadderHistoryList`)을 지우고 "지난 목표" 카드를 붙인다. 최고 기록이 있는 끝난 여정만 "30분 동안 4.21km"·"5km를 33:40에"와 기간(M.d ~ M.d)으로 보이고 2줄이 넘으면 "더 보기"·"접기". 줄을 누르면 "이전 목표 기록"(목표 칩·"스테이지 N까지"·기간, 그 여정의 거리/시간 변화·성장 곡선)을 연다 (android/feature/records/src/main/kotlin/com/learnrun/feature/records/growth/GoalHistoryCard.kt, android/feature/records/src/main/kotlin/com/learnrun/feature/records/growth/LadderHistoryList.kt, android/feature/records/src/main/kotlin/com/learnrun/feature/records/growth/GrowthScreen.kt, android/feature/records/src/main/kotlin/com/learnrun/feature/records/growth/GrowthViewModel.kt) (T048·T127 변경) (S15P31E104-621)
- [x] T272 [US3] 기록 탭에서 칼로리·체중 바로가기를 빼고 성장세 바로가기를 주간 리포트처럼 가로로 긴 카드 한 장으로 둔다. 내비게이션 테스트를 맞춘다 (android/feature/records/src/main/kotlin/com/learnrun/feature/records/list/RecordsListScreen.kt, android/app/src/test/kotlin/com/learnrun/app/records/RecordsNavigationTest.kt) (T114 변경) (S15P31E104-621)
- [x] T273 [US3] MR !617 리뷰를 반영한다: 성장세 조회의 누적·월별 집계를 필요한 열만 읽는 조회로 바꾸고 이전 목표 조회에서는 건너뛴다, 고정 시간 미달 거리는 이동 시간이 고정 시간보다 짧을 때만 담는다, 곡선 페이지·선택 점을 갱신에도 유지한다, 쓰지 않는 누적 시작일 계산을 지운다, 이전 목표 재시도가 성장세 본문을 다시 불러오지 않게 한다. 체중 화면 진입점은 두지 않기로 spec에 적는다 (android/core/data/src/main/kotlin/com/learnrun/core/data/records/, android/core/domain/src/main/kotlin/com/learnrun/core/domain/records/GrowthSeriesBuilder.kt, android/feature/records/src/main/kotlin/com/learnrun/feature/records/growth/, specs/011-my-records/spec.md) (S15P31E104-621)
- [x] T274 [US3] 성장 곡선 빈 상태를 시안에 맞춘다(목표 둘레 y축 눈금·가로선, 축 값 기준 스테이지 1 목표선, 그림자 있는 안내 상자)고 카드 제목을 headline 크기로 키운다 (android/feature/records/src/main/kotlin/com/learnrun/feature/records/growth/GrowthChartCard.kt, android/feature/records/src/main/kotlin/com/learnrun/feature/records/growth/GrowthCompareCard.kt) (S15P31E104-621)

### 2026-11-17 버티기 여정 성장 곡선(C3):

- [x] T277 [US3] 버티기 여정 기록 도전을 쉬지 않고 달린 시간·거리로 성장 곡선에 담는다: `GrowthMetric`에 `CONTINUOUS_TIME`·`CONTINUOUS_DISTANCE`를 더하고 `GrowthSeriesBuilder`가 HOLD 기록 도전에 006 저장값 `maxContinuousMovingMs`·`maxContinuousDistanceMeters`로 점을 만든다(목표 거리 실측 점은 만들지 않음, 단계마다 바뀌는 목표 거리로 계열을 나누지 않음). 여정별 최고 기록에 최댓값으로 넣는다. spec 반영과 테스트 포함 (specs/011-my-records/spec.md, android/core/domain/src/main/kotlin/com/learnrun/core/domain/records/GrowthSeriesBuilder.kt, android/core/domain/src/main/kotlin/com/learnrun/core/domain/records/RecordsModels.kt, android/core/domain/src/test/kotlin/com/learnrun/core/domain/records/GrowthSeriesBuilderTest.kt) (T267 변경) (S15P31E104-687)
- [x] T278 [US3] T277 뒤 성장세 화면이 지금 여정이 버티기면 그 값을 같은 카드로 그리게 한다: `GrowthTrack`이 계열 지표로 값 글(시간·km)·좋아지는 방향을 정하고, 변화 카드 제목·차이 알약·곡선 세로축·말풍선·빈 상태·스테이지 1 목표·지난 목표 줄("30분 목표 28:10")을 맞춘다. 버티기 표시·새 문구·목표 점선은 없다. 테스트 포함 (android/feature/records/src/main/kotlin/com/learnrun/feature/records/growth/, android/feature/records/src/main/res/values/strings.xml, android/feature/records/src/test/kotlin/com/learnrun/feature/records/GrowthScreenTest.kt) (T270·T271 변경) (S15P31E104-687)
- [x] T279 [US3] MR !676 리뷰를 반영한다: 버티기 계열 key에 단계 목표 대신 여정 고정값(30분·5km)을 넣어 고정값이 다른 버티기 여정의 점이 섞이지 않게 하고(같은 고정값은 FR-013대로 잇는다), 화면의 지금 여정 판단을 빌더와 같은 기준으로 맞춘다. 이어 달린 시간 감소 알약·버티기 이전 목표 화면·거리 버티기 지난 목표 줄·여정 분리 테스트를 더한다 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/records/GrowthSeriesBuilder.kt, android/core/domain/src/main/kotlin/com/learnrun/core/domain/records/RecordsModels.kt, android/core/domain/src/test/kotlin/com/learnrun/core/domain/records/GrowthSeriesBuilderTest.kt, android/feature/records/src/main/kotlin/com/learnrun/feature/records/growth/GrowthTrack.kt, android/feature/records/src/test/kotlin/com/learnrun/feature/records/GrowthScreenTest.kt) (S15P31E104-687)
- [x] T280 [US3] 값이 하나일 때 성장세를 바꾼다: 변화 카드는 비교 대신 스테이지 1 목표를 보이고(이전 목표 화면은 그 값), 성장 곡선은 첫 점 오른쪽에 흐린 점선과 점선 빈 원 "다음 기록" 자리를 둔다. 안내 문구·목표 선은 없다. spec 반영과 화면 테스트 포함 (specs/011-my-records/spec.md, android/feature/records/src/main/kotlin/com/learnrun/feature/records/growth/GrowthChartCard.kt, android/feature/records/src/main/kotlin/com/learnrun/feature/records/growth/GrowthCompareCard.kt, android/feature/records/src/main/res/values/strings.xml, android/feature/records/src/test/kotlin/com/learnrun/feature/records/GrowthScreenTest.kt) (T270 변경) (S15P31E104-687)
- [x] T281 [US3] 이전 목표 기록 화면에서 값이 하나일 때 변화 카드를 비교 모양으로 바꾼다: 왼쪽 값·"처음 기록", 오른쪽 "–"·"다음 기록"을 같은 줄에 두고 두 줄 안내를 뺀다(성장세 화면 제안 J 탭 P2). spec 반영과 화면 테스트 포함 (specs/011-my-records/spec.md, android/feature/records/src/main/kotlin/com/learnrun/feature/records/growth/GrowthCompareCard.kt, android/feature/records/src/main/res/values/strings.xml, android/feature/records/src/test/kotlin/com/learnrun/feature/records/GrowthScreenTest.kt) (T270 변경) (S15P31E104-687)
- [x] T282 [US3] 버티기 여정 화면 문구를 다른 여정과 같은 모양으로 맞춘다: 스테이지 1 목표는 "9분 동안 1.05km"·"1.1km를 9:26 안에"(1단계 목표 페이스 범위 가운데로 계산, 스테이지 탭 예상 값과 같은 계산), 지난 목표 줄은 "30분 러닝 33:23"·"5km 러닝 4.82km". spec 반영과 화면 테스트 포함 (specs/011-my-records/spec.md, android/core/domain/src/main/kotlin/com/learnrun/core/domain/records/GrowthSeriesBuilder.kt, android/core/domain/src/main/kotlin/com/learnrun/core/domain/records/RecordsModels.kt, android/feature/records/src/main/kotlin/com/learnrun/feature/records/growth/GrowthCompareCard.kt, android/feature/records/src/main/kotlin/com/learnrun/feature/records/growth/GoalHistoryCard.kt, android/feature/records/src/main/res/values/strings.xml, android/feature/records/src/test/kotlin/com/learnrun/feature/records/GrowthScreenTest.kt) (T271 변경) (S15P31E104-687)
- [x] T283 [US3] MR !676 2차 리뷰를 반영한다: ktlint(긴 줄·빈 줄·import 순서) 위반을 고치고, 여정 목록에 없는 버티기 기록 도전도 지금 고른 고정값 계열에 넣어 곡선에서 빠지지 않게 하며(테스트 포함), FR-012·DEC-011-04의 지속 능력 표현 금지가 버티기 저장값에는 해당하지 않음을 spec에 적는다 (specs/011-my-records/spec.md, android/core/domain/src/main/kotlin/com/learnrun/core/domain/records/GrowthSeriesBuilder.kt, android/core/domain/src/main/kotlin/com/learnrun/core/domain/records/RecordsModels.kt, android/core/domain/src/test/kotlin/com/learnrun/core/domain/records/GrowthSeriesBuilderTest.kt, android/feature/records/src/main/kotlin/com/learnrun/feature/records/growth/) (S15P31E104-687)

**Checkpoint**: 성장세가 독립적으로 동작하고 US1·US2에 영향이 없다.

---

## Phase 6: User Story 4 - 누적 거리를 재미있는 비교로 본다 (Priority: P2) (S15P31E104-223)

**Goal**: 모든 저장 기록의 누적 거리를 비교 대상 문구로 보여 주고, 처음 넘은 대상을 이정표로 남겨 009가 한 번만 축하하게 한다. `DistanceMilestone`은 011이 소유하고 009는 `celebratedAt`만 쓴다.

**Independent Test**: quickstart §4의 누적 거리 20개 표본에서 범위·대체·0km·반올림 규칙 일치(SC-004), 이정표 재축하 0건(SC-008), 다른 사용자 기록 반영 0건(FR-020)을 확인한다.

### Tests for User Story 4

- [x] T049 [P] [US4] `ComparisonPhraseFormatter`·후보 선택 단위 테스트: `PHRASE_EIFFEL`, `PHRASE_HALF`, `PHRASE_TABLE_20`, `FALLBACK_NEAREST`, `ROTATE`(주입 Random 고정, 후보 1개면 유지), `ZERO`(빈 목록) (android/core/domain/src/test/kotlin/com/learnrun/core/domain/records/ComparisonPhraseFormatterTest.kt)
- [x] T050 [P] [US4] `MilestoneDetector` 단위 테스트: before < target ≤ after인 대상만, 한 run이 여러 대상을 넘는 경우, 이미 있는 대상 제외 (android/core/domain/src/test/kotlin/com/learnrun/core/domain/records/MilestoneDetectorTest.kt)
- [x] T051 [P] [US4] 이정표 Room 테스트: `SUM_ALL`(측정 포함 15km, id당 1회), `MILESTONE_ONCE`(markCelebrated null→값 1회), `MILESTONE_ORIGIN`(`RunCompleted` origin `LOCAL_FINISH`·`WATCH_TRANSFER`만 생성), `MILESTONE_RESTORE`(`SYNC_RESTORE`·cursor run에서 생성 0건), `OTHER_USER`(다른 userId run이 섞여도 누적 합·이정표·비교 문구에 들어가지 않음, FR-020), 재전송 중복 0건 (android/core/data/src/test/kotlin/com/learnrun/core/data/records/DistanceMilestoneRepositoryTest.kt)
- [x] T052 [P] [US4] 서버 계약 테스트(Testcontainers): `API_MILESTONE_RACE`(먼저 도착한 행 유지, DUPLICATE), `API_MILESTONE_CELEBRATE`(첫 값 유지), `API_MILESTONE_RUN_MISSING`(422 RUN_NOT_SYNCED), `API_RESTORE`(cursor 없이 전체 후 증분), 다른 사용자의 run·이정표는 조회·생성·축하 표시 불가 (server/src/test/java/com/learnrun/milestone/DistanceMilestoneApiTest.java)

### Implementation for User Story 4

- [x] T053 [P] [US4] `ComparisonTargetCatalog`를 만든다. 버전 `draft-2026-10-19`, data-model.md §6의 고정 key 10개와 거리·단위·분류 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/records/ComparisonTargetCatalog.kt)
- [x] T054 [US4] `ComparisonPhraseFormatter`를 구현한다. `r ≥ 2` 정수, `1 ≤ r < 2` 소수 첫째 자리, `r < 1`은 정수 %로 반올림한 값이 50이면 "절반", 33이면 "3분의 1", 나머지 "N%". 후보는 누적의 1/10~10배, 없으면 가장 가까운 대상 하나, 최대 2개, `previousFirstKey`는 첫 자리에서 뺀다 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/records/ComparisonPhraseFormatter.kt)
- [x] T055 [P] [US4] `MilestoneDetector.detect(before, after, catalog, existing)`를 구현한다 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/records/MilestoneDetector.kt)
- [x] T056 [US4] `distance_milestones` entity·DAO·Room migration을 만든다. `(userId, targetKey)` unique, `celebratedAt`은 null→값 한 번만 (android/core/data/src/main/kotlin/com/learnrun/core/data/records/DistanceMilestoneEntity.kt)
- [x] T057 [US4] `DistanceMilestoneRepository`를 구현한다. `observeForRun`, `markCelebrated`(outbox 추가), `observeCumulative`(현재 userId의 완료 run 거리 합, id당 1회), `phrasesFor` (android/core/data/src/main/kotlin/com/learnrun/core/data/records/DistanceMilestoneRepositoryImpl.kt)
- [x] T058 [US4] `RunCompletedSubscriber`에 이정표 처리를 붙인다. 001 계약 1.1.0 `RunCompleted(runId, origin)`의 origin이 `LOCAL_FINISH`·`WATCH_TRANSFER`일 때만 그 run을 뺀 누적(before)과 포함한 누적(after)으로 `MilestoneDetector`를 호출해 이정표 행과 outbox를 한 트랜잭션으로 만든다. `SYNC_RESTORE`면 만들지 않는다 (android/core/data/src/main/kotlin/com/learnrun/core/data/records/MilestoneOnRunCompleted.kt, RunCompletedSubscriber.kt)
- [x] T059 [P] [US4] 서버 migration을 만든다(`(user_id, target_key)` unique, `run_id` FK, changeSeq) (server/src/main/resources/db/migration/V30__distance_milestones.sql)
- [x] T060 [US4] 서버 이정표 API를 구현한다. `GET /me/distance-milestones`(cursor), `POST /me/distance-milestones:sync`(mutationId 멱등, CREATE first-wins·DUPLICATE, MARK_CELEBRATED 첫 값 유지, 없는 run은 422 RUN_NOT_SYNCED) (server/src/main/java/com/learnrun/milestone/DistanceMilestoneController.java, DistanceMilestoneService.java)
- [x] T061 [US4] `RecordsSyncAdapter`에 이정표 outbox push와 cursor pull을 추가한다. 001 동기화 worker에 등록한다 (android/core/data/src/main/kotlin/com/learnrun/core/data/records/RecordsSyncAdapter.kt)
- [x] T062 [US4] 상단 누적 거리 카드를 만든다. 문구 1~2개, 카드를 누르거나 화면을 새로 열면 다른 대상, 0km면 "첫 러닝을 하면 비교가 시작돼요" (android/feature/records/src/main/kotlin/com/learnrun/feature/records/distance/CumulativeDistanceCard.kt)

### 2026-11-11 누적 거리 장면 개편(C3):

- [x] T247 [US4] 누적 거리 장면 개편과 비교 대상 18개(버전 `2026-11-11`)를 명세·데이터 모델·quickstart·화면 차이 문서에 정리한다 (specs/011-my-records/spec.md, specs/011-my-records/data-model.md, specs/011-my-records/quickstart.md, specs/011-my-records/tasks.md, docs/design/screens.md) (T053·T062 변경) (S15P31E104-539)
- [x] T248 [P] [US4] 테스트를 먼저 쓴다: `CATALOG_18`, 바뀐 `PHRASE_HALF`·`FALLBACK_NEAREST`·회전 표본, `MILESTONE_ONCE`·`MILESTONE_ORIGIN`을 누적 10km→13km `MARIANA_TRENCH`로 바꾼다 (android/core/domain/src/test/kotlin/com/learnrun/core/domain/records/, android/core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/records/RecordsScenarios.kt, android/core/data/src/test/kotlin/com/learnrun/core/data/records/, android/app/src/test/kotlin/com/learnrun/app/records/RecordsReportIntegrationTest.kt) (T049·T050·T051 변경) (S15P31E104-539)
- [x] T249 [P] [US4] 서버 테스트를 먼저 쓴다: 새 버전·18개 key 이정표와 업데이트 전 outbox 호환용 구버전 CREATE는 각 버전의 key·거리 기준으로 받고, 버전·key 혼용과 미도달 거리는 거부하며, 이미 저장된 예전 key 이정표는 조회된다. 호환 종료는 DEC-011-15의 조건에 따른다 (server/src/test/java/com/learnrun/milestone/) (T052 변경) (S15P31E104-539)
- [x] T250 [US4] `ComparisonTargetCatalog`를 18개·버전 `2026-11-11`로 바꾼다 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/records/ComparisonTargetCatalog.kt) (T053 변경) (S15P31E104-539)
- [x] T251 [US4] 서버 `DistanceMilestoneService`의 `TARGETS`·`VERSION`을 같은 18개·버전으로 바꾼다. DB migration은 없다 (server/src/main/java/com/learnrun/milestone/DistanceMilestoneService.java) (T060 변경) (S15P31E104-539)
- [x] T252 [US4] 장면 색 토큰 `LearnRunTheme.distanceScene`을 DESIGN.md "누적 거리 장면"에 먼저 정의하고 designsystem에 추가한다 (DESIGN.md, android/core/designsystem/src/main/kotlin/com/learnrun/core/designsystem/theme/DistanceSceneColors.kt, android/core/designsystem/src/main/kotlin/com/learnrun/core/designsystem/theme/Theme.kt) (S15P31E104-539)
- [x] T253 [P] [US4] 테스트를 먼저 쓴다: 장면 배치(슬롯 x와 넓은 아이콘 간격, 섬 3개씩, 마스코트 x↔누적 거리 역변환, 다음 목표·누른 대상 기준 표시 값, 내 위치 문구 대상, 내 위치에서 카드 누르기 순환, 새로 지난 대상, 우주 비행 높이 연속) (android/feature/records/src/test/kotlin/com/learnrun/feature/records/distance/DistanceSceneLayoutTest.kt) (S15P31E104-539)
- [x] T254 [US4] T253 뒤 누적 거리 장면을 만든다: 섬 다섯 개와 우주, 아이콘 18개, 앞쪽 길·대상 점·구간 강조, 밧줄 다리, 별·구름, 마스코트(땅 달리기·우주 비행), 이름·거리 라벨, 장면 아래 표시, 대상·마스코트 위치 스냅 (android/feature/records/src/main/kotlin/com/learnrun/feature/records/distance/scene/, android/feature/records/src/main/kotlin/com/learnrun/feature/records/distance/LandmarkScene.kt) (T062 변경) (S15P31E104-539)
- [x] T255 [US4] 카드 동작을 붙인다: 문구 한 줄 슬롯 롤링, 처음 들어올 때 숫자·문구·마스코트·막대 연출, 카드·아이콘·스크롤 규칙(FR-016b·FR-018), 마지막으로 보여 준 누적 거리 저장과 새 대상 지남 연출(FR-019a) (android/feature/records/src/main/kotlin/com/learnrun/feature/records/distance/CumulativeDistanceCard.kt, android/feature/records/src/main/kotlin/com/learnrun/feature/records/distance/CumulativeDistanceViewModel.kt, android/feature/records/src/main/res/values/strings.xml) (T062 변경) (S15P31E104-539)

**Checkpoint**: 누적 거리 카드와 이정표가 동작한다. 009 결과 화면 축하는 이 phase 뒤에 실제 연동할 수 있다.

---

## Phase 7: User Story 5 - 달린 날을 앨범으로 본다 (Priority: P2) (S15P31E104-224)

**Goal**: 달린 날을 월별 4×4 격자로 보여 주고, 각 달 안에서 16일 단위로 페이지를 넘기며 사진 카드·자동 카드·오늘·하루 여러 번을 구분한다.

**Independent Test**: quickstart §5에서 10월 17일치·9월 1일치가 16+1·1칸으로 누락·중복 0건(SC-009), 하루 2회 접근을 확인한다.

### Tests for User Story 5

- [x] T063 [P] [US5] 앨범 Room 테스트: `ALBUM_8`, `ALBUM_17`(page0 16칸·page1 1칸, 9월 분리), `ALBUM_TWO_RUNS`, `ALBUM_EMPTY_MONTH`, 월 소속은 저장된 `localDate` 기준 (android/core/data/src/test/kotlin/com/learnrun/core/data/records/AlbumDaoTest.kt)
- [x] T064 [P] [US5] Compose UI 테스트: `ALBUM_KIND`(PHOTO·AUTO 구분), `ALBUM_TODAY`, 칸을 누르면 카드 원본과 기록 상세로 이동, 하루 2회 칸에서 둘 다 보임 (android/feature/records/src/androidTest/kotlin/com/learnrun/feature/records/AlbumScreenTest.kt)

### Implementation for User Story 5

- [x] T065 [US5] 앨범 query를 추가한다. 기록이 있는 달 목록, 달 안 `GROUP BY localDate` `localDate DESC` `LIMIT 16 OFFSET page×16`, 칸별 runIds(시작 시각순) (android/core/data/src/main/kotlin/com/learnrun/core/data/records/RecordsDao.kt)
- [x] T066 [US5] `observeAlbumMonths`·`observeAlbumPage`를 구현한다. 009 `observeCards`로 칸 종류(사진 카드가 하나라도 있으면 PHOTO, 없으면 AUTO, 카드 없음 NONE)를 정하고 현재 시간대 오늘과 같은 칸에 `isToday`를 붙인다 (android/core/data/src/main/kotlin/com/learnrun/core/data/records/RecordsReadRepositoryImpl.kt)
- [x] T067 [US5] 앨범 화면·ViewModel을 만든다. 이번 달 기본, 이전·다음 달 이동, 4×4 페이지 넘기기, "오늘"·여러 번 표시, 빈 달 안내 (android/feature/records/src/main/kotlin/com/learnrun/feature/records/album/AlbumScreen.kt, AlbumViewModel.kt)
- [x] T068 [US5] 칸을 누르면 여는 하루 시트를 만든다. 그날 기록 전부, 009 카드 원본 보기, 스토리 1 상세 이동 (android/feature/records/src/main/kotlin/com/learnrun/feature/records/album/AlbumDaySheet.kt)

### 간단한 앨범 (DEC-011-16)

- [x] T257 [US5] 009 사진 카드를 저장할 때 기록 글자 없이 사진만 1080×1350으로 다시 그린 이미지(EXIF 없음)를 카드 id로 정한 `files/cards/{id}-photo.webp`에 함께 쓴다. `record_cards`·Room 버전은 바꾸지 않는다. 카드를 바꾸거나 기록을 지울 때 같이 지우고, 앱 시작 정리는 같은 id의 합성 이미지가 남아 있으면 남긴다. 카드 화면 UI는 바꾸지 않는다 (009 data-model 3절) (android/core/domain/src/main/kotlin/com/learnrun/core/domain/report/card/CardPhotoFiles.kt, android/feature/report/src/main/kotlin/com/learnrun/feature/report/card/) (S15P31E104-548)
- [x] T258 [US5] 앨범 query·reader를 달 전체로 바꾼다. 페이지(`LIMIT 16 OFFSET`)를 빼고 칸마다 대표 사진 카드의 사진만 담은 이미지 경로, 섬 스테이지, 거리 합을 담고 월 통계(달린 날·총 거리·사진 카드)를 그 달 전체로 센다. Room 테스트 `ALBUM_8`·`ALBUM_17`·`ALBUM_TWO_RUNS`·`ALBUM_EMPTY_MONTH`·`ALBUM_PHOTO_ONLY` (T063·T065·T066 변경) (android/core/data/src/main/kotlin/com/learnrun/core/data/records/RecordsDao.kt, AlbumReader.kt, android/core/domain/src/main/kotlin/com/learnrun/core/domain/records/RecordsModels.kt, android/core/data/src/test/kotlin/com/learnrun/core/data/records/AlbumDaoTest.kt) (S15P31E104-548)
- [x] T259 [US5] 앨범 화면을 간단한 앨범으로 바꾼다. 4열 세로 스크롤, 달 이동과 월 통계를 한 카드로 합쳐 위에 붙이고 범례·페이지 이동·빈 칸·"N회" 배지·칸 아래 글자를 뺀다. 칸은 사진 또는 고정 자리·크기의 스테이지 섬과 왼쪽 위 날짜 칩, 오늘 테두리, 여러 번 달린 날 겹친 카드. 하루 시트는 그대로 둔다. Compose UI 테스트 `ALBUM_KIND`·`ALBUM_TODAY`·하루 2회 (T064·T067 변경) (android/feature/records/src/main/kotlin/com/learnrun/feature/records/album/AlbumScreen.kt, AlbumViewModel.kt, android/feature/records/src/androidTest/kotlin/com/learnrun/feature/records/AlbumScreenTest.kt) (S15P31E104-548)
- [x] T260 [US5] 하루 시트를 A안으로 바꾼다. 제목 "11월 9일 일요일"과 횟수·합계 거리, 닫기 키, 가운데 카드(저장된 카드 이미지, 없으면 스테이지 섬)를 러닝마다 좌우로 한 장씩 넘기고 이전·다음 키를 두며, 아래에 지금 카드의 러닝 줄(스테이지·종류·판정, 거리·시간·페이스)과 기록 상세 이동을 둔다 (T068 변경) (android/feature/records/src/main/kotlin/com/learnrun/feature/records/album/AlbumDaySheet.kt) (S15P31E104-548)
- [x] T261 [US5] 카드 원본 보기를 어두운 전체 화면 크게 보기로 바꾼다. 위에 닫기·카드 종류·날짜, 사진첩에 저장(Android 10 이상, MediaStore, 앱이 만든 카드 PNG만), 아래에 이 러닝 기록 상세 키를 둔다 (T068 변경) (android/feature/records/src/main/kotlin/com/learnrun/feature/records/album/OriginalCardViewer.kt) (S15P31E104-548)
- [x] T262 [US5] 달 이동을 정리한다. 이번 달에서는 다음 달 키를 막고, 기록 없는 달에는 "최근 달린 달로 가기" 키로 기록이 있는 가장 최근 달을 연다 (T067 변경) (android/feature/records/src/main/kotlin/com/learnrun/feature/records/album/AlbumScreen.kt, AlbumViewModel.kt) (S15P31E104-548)
- [x] T263 [US5] 달 이름을 누르면 화면 가운데 모달에 연도 휠과 월 휠을 나란히 놓고, 굴려서 가운데 줄에 맞춘 달을 "확인"으로 연다(취소·확인은 같은 폭). 고를 수 있는 범위는 2026년 1월부터 이번 달까지이고 2026년 1월에서는 이전 달 키를 막는다. 지금 보고 있는 달에는 보라 점을 붙인다. 기록 없는 달은 섬 그림·안내·"최근 달린 달로 가기"를 한 카드에 모으고, 기록 탭 앨범 카드의 제목 위치를 다른 카드와 맞춘다 (T067 변경) (android/feature/records/src/main/kotlin/com/learnrun/feature/records/album/AlbumScreen.kt, AlbumViewModel.kt) (S15P31E104-548)
- [x] T276 [US5] 하루 시트에서 횟수·합계 거리 부제와 "러닝 n / m"을 빼고, 러닝 줄 제목을 "스테이지 N · 종류"로 쓴다. 보던 러닝 id를 앨범 화면에 저장해 기록 상세에 다녀와도 그 카드에서 다시 연다. 테스트 포함 (T260 변경) (android/feature/records/src/main/kotlin/com/learnrun/feature/records/album/AlbumDaySheet.kt, AlbumScreen.kt, android/feature/records/src/test/kotlin/com/learnrun/feature/records/AlbumDaySheetTest.kt, android/feature/records/src/androidTest/kotlin/com/learnrun/feature/records/AlbumScreenTest.kt) (S15P31E104-658)

**Checkpoint**: 앨범이 독립적으로 동작한다.

---

## Phase 8: User Story 6 - 주간 칼로리와 체중 흐름을 본다 (Priority: P3) (S15P31E104-225)

**Goal**: 이번 주 저장 칼로리 합과 일별 대표 체중 추이를 출처와 함께 보여 주고, 감량이 빠르면 그 주에 한 번 안내한다. 체중 기록 저장(`WeightRecordRepository`)은 Foundational에 있고, 이 phase는 화면·감량 안내·체중 서버 동기화를 붙인다.

**Independent Test**: quickstart §6과 §8의 체중 API 시나리오로 830kcal 합, 출처 구분, 같은 날 직접 입력 우선, 주 1회 안내, 범위 밖 거부를 확인한다.

### Tests for User Story 6

- [x] T069 [P] [US6] `WeightPaceNoticeRule` 단위 테스트: `WEIGHT_TOO_FAST`, `WEIGHT_INSUFFICIENT`(한 주 값 없음, 0·이월 값으로 채우지 않음) (android/core/domain/src/test/kotlin/com/learnrun/core/domain/records/WeightPaceNoticeRuleTest.kt)
- [x] T070 [P] [US6] 주간 칼로리 Room 테스트: `KCAL_WEEK`(830kcal), `KCAL_MISSING`(제외 1개), 기본 체중 사용 표시, `KCAL_FROZEN`(프로필 체중 변경 뒤 합 불변) (android/core/data/src/test/kotlin/com/learnrun/core/data/records/WeeklyCaloriesDaoTest.kt)
- [x] T071 [P] [US6] 서버 계약 테스트(Testcontainers): `API_WEIGHT_DUP`, `API_WEIGHT_HC_DUP`, `API_WEIGHT_RANGE`(항목별 422, 나머지 APPLIED), cursor 복원 (server/src/test/java/com/learnrun/weight/WeightApiTest.java)
- [x] T072 [P] [US6] Compose UI 테스트: `WEIGHT_MIXED`(점별 출처), `WEIGHT_EMPTY`, `WEIGHT_TOGGLE`(축과 무관한 기본 접힘·사용자 펼침), 감량 안내 같은 주 재진입 시 다시 안 뜸, 직접 입력 dialog 검증 메시지 (android/feature/records/src/androidTest/kotlin/com/learnrun/feature/records/WeightScreenTest.kt)

### Implementation for User Story 6

- [x] T073 [P] [US6] `WeightPaceNoticeRule`을 구현한다. 이번 주·지난주(belongingWeek) 마지막 일별 대표값 비교, 감소 > 1.0kg(초안)이면 TOO_FAST, 한쪽 없으면 INSUFFICIENT (android/core/domain/src/main/kotlin/com/learnrun/core/domain/records/WeightPaceNoticeRule.kt)
- [x] T074 [US6] `weight_pace_notices` entity·DAO·Room migration을 만든다. 주당 1행, 동기화하지 않음 (android/core/data/src/main/kotlin/com/learnrun/core/data/records/WeightPaceNoticeEntity.kt)
- [x] T075 [US6] `RecordsSyncAdapter`에 체중 outbox push와 cursor pull을 추가한다. Foundational 뒤 쌓인 체중 outbox도 이때부터 올라간다 (android/core/data/src/main/kotlin/com/learnrun/core/data/records/RecordsSyncAdapter.kt)
- [x] T076 [P] [US6] 서버 migration을 만든다(`(user_id, source, external_record_id)` unique, 30~200 check) (server/src/main/resources/db/migration/V31__weight_records.sql)
- [x] T077 [US6] 서버 체중 API를 구현한다. `GET /me/weights`(cursor), `POST /me/weights:sync`(mutationId 멱등, HC 중복 DUPLICATE, 범위 밖 항목 REJECTED 422, 미래 시각 거절) (server/src/main/java/com/learnrun/weight/WeightController.java, WeightService.java)
- [x] T078 [US6] 주간 칼로리 query와 `WeeklySummary` 칼로리 필드를 채운다. `belongingWeek = 이번 주`의 저장 `caloriesKcal` 합, null 개수, `weightSource = DEFAULT` 여부. 다시 계산하지 않는다 (android/core/data/src/main/kotlin/com/learnrun/core/data/records/RecordsDao.kt)
- [x] T079 [US6] `observeWeightTrend`를 구현한다. 일별 대표값, 주간 비교 상태, 이번 주 안내 표시 여부를 제공하고 스테이지 축으로 접힘 상태를 결정하지 않는다 (android/core/data/src/main/kotlin/com/learnrun/core/data/records/RecordsReadRepositoryImpl.kt)
- [x] T080 [US6] 칼로리·체중 화면·ViewModel을 만든다. 주간 칼로리("추정", 제외 N개, 기본 체중 사용)는 표시하고 체중 추이 영역은 축과 무관하게 기본 접힘·사용자 펼침으로 처리한다. 펼친 영역에는 체중 `LineChart`(출처별 marker), 감량 안내(그 주 한 번 보여 주고 `weight_pace_notices`에 기록), 비교 부족·빈 안내를 보여 준다. 의료·영양 진단 표현과 식단·섭취 입력은 두지 않는다 (android/feature/records/src/main/kotlin/com/learnrun/feature/records/weight/WeightScreen.kt, WeightViewModel.kt)
- [x] T081 [US6] 체중 직접 입력 dialog를 만든다. 측정 날짜·시각과 체중, `addManual(..., RECORDS)` 호출, Validation 오류 표시 (android/feature/records/src/main/kotlin/com/learnrun/feature/records/weight/WeightInputDialog.kt)

**Checkpoint**: 칼로리·체중 화면과 체중 동기화가 동작한다. 002·013이 Foundational 뒤부터 저장한 체중도 이 phase 뒤 서버와 맞춰진다.

---

## Phase 9: User Story 7 - 내 기록이 가명 처리돼 학습에 쓰인다 (Priority: P3) (S15P31E104-226)

**Goal**: 서버에서 개인화 학습 동의 기간에 시작한 러닝만 가명 학습용 기록으로 만들고, 대응표는 분리하며, 철회 24시간·보관 2년·탈퇴 규칙대로 지운다. 앱에는 API를 열지 않는다.

**Independent Test**: quickstart §7의 Testcontainers 시나리오로 미동의·동의 전·철회 후 생성 0건(SC-006), 철회 24시간 안 삭제(SC-007), 중복 생성·복원·동의 기간 간 연결 0건(SC-011)을 확인한다.

### Tests for User Story 7

- [x] T082 [P] [US7] 수집 테스트: 001 `RunAreaApplied` 이벤트 발행으로 시작해 `TR_CONSENTED`, `TR_NOT_CONSENTED`(AI 피드백만 동의), `TR_BEFORE_CONSENT`, `TR_VERSION_CHANGED`, `TR_RESEND_SUPPLEMENT`(같은 run 1개, 영역별 `supplementedAt`, 없는 값 null) (server/src/test/java/com/learnrun/training/TrainingCollectionTest.java)
- [x] T083 [P] [US7] 개인정보 테스트: `TR_FIELDS`(userId·runId·원본 사다리 식별자·닉네임·좌표·연락처·사진·원본 러닝 날짜/시각 열과 JSON key 없음; FR-039 관리 시각은 보존), 학습 파이프라인 role로 `training_link` 조회 불가·`training` 쓰기 불가 (server/src/test/java/com/learnrun/training/TrainingPrivacyTest.java)
- [x] T084 [P] [US7] 다음 러닝 연결 테스트: `TR_NEXT_LINK`(추천 응답과 실제 다음 선택 분리, 연결 불가면 null), `TR_NEXT_ORDER`(수신 순서가 아니라 시작 시각순) (server/src/test/java/com/learnrun/training/TrainingNextRunLinkTest.java)
- [x] T085 [P] [US7] 삭제 테스트: 001 `ConsentWithdrawn`·`AccountDeletionRequested` 이벤트 발행으로 시작해 `TR_WITHDRAW`(purge 뒤 기록·링크 0건), `TR_WITHDRAW_LATE`, `TR_RECONSENT`(새 pseudonymKey, 소급 없음), `TR_EXPIRE`(보충해도 만료 연장 없음, 앞 기록 nextRun 제거), `TR_ACCOUNT_DELETE`(더 이른 기한), 개별 원본 삭제는 학습용 기록 유지 (server/src/test/java/com/learnrun/training/TrainingPurgeTest.java)
- [x] T086 [P] [US7] `TR_FIELD_MAP` 항목별 매핑 테스트: FR-029 항목마다 출처 값이 학습용 기록 필드로 그대로 들어가는지 검사한다. 005 체크인(`start.checkIn`의 pain·painAreas·fatigue → `startConditions.checkIn`), 006 GAP(`tracking.gapSplits`·`gapSource` → `outcome.gapSplitPaces`), 006 날씨(`tracking.weather` → `environment.weather`, 시각 제외), 006 음성 기록(`voiceLogs.phraseKey` → `signals.voice`, 문장 원문 제외), 008 피로(`fatigueSignals`·`fatigueEvaluation` → `signals.fatigue`), 009 추천·응답(→ `recommendation`), 케이던스 요약. 출처 값이 없으면 null이고 0·실패·통증 없음으로 바꾸지 않는다 (server/src/test/java/com/learnrun/training/TrainingRecordMapperTest.java)

### Implementation for User Story 7

- [x] T087 [US7] `training`·`training_link` schema와 role(앱 API role은 두 schema 쓰기, 학습 파이프라인 role은 `training` 읽기만), `training.training_records`, `training_link.pseudonym_links`·`pseudonym_run_links`·`training_jobs` 표를 만든다 (server/src/main/resources/db/migration/V32__training_schemas.sql)
- [x] T088 [US7] 학습용 기록·가명 링크·작업 영속 계층을 만든다. 금지 필드는 entity·DTO에 열 자체가 없다 (server/src/main/java/com/learnrun/training/TrainingRecordRepository.java, PseudonymLinkRepository.java, TrainingJobRepository.java)
- [x] T089 [P] [US7] `TrainingEligibilityPolicy`를 구현한다. run `start.trainingConsentId`의 동의가 지금 GRANTED(현재 문구 버전, 재동의 필요 아님), `startedAt ≥ agreedAt`, 계정 ACTIVE, 링크가 없거나 `revokedAt = null` (server/src/main/java/com/learnrun/training/TrainingEligibilityPolicy.java)
- [x] T090 [P] [US7] `TrainingRecordMapper`를 구현한다. FR-029 항목을 `startConditions`·`outcome`·`signals`·`recommendation`·`environment` JSONB로 나누고, 출처는 001 run의 start(005 체크인 포함)·tracking(006 GAP·날씨·음성 기록, 008 피로 신호·`fatigueEvaluation`)·report(009 추천 응답)·judgement 영역을 읽기만 한다. 날짜 대신 `sequenceIndex`·`dayOfWeek`·`startHourLocal`·`daysSincePrevious`, 음성은 `phraseKey`만, 심박은 요약만 담고 없는 값은 null로 둔다 (server/src/main/java/com/learnrun/training/TrainingRecordMapper.java)
- [x] T091 [US7] `TrainingJobEnqueuer`를 만든다. 001 계약 1.1.0 서버가 run 영역(start·tracking·report·judgement) 반영 커밋 뒤 발행하는 `RunAreaApplied(userId, runId, section, revision)` `ApplicationEvent`를 `@TransactionalEventListener(phase = AFTER_COMMIT)`로 받아 새 트랜잭션에서 `training_jobs`에 runId를 넣는다. 같은 run의 대기 작업이 있으면 하나로 합친다 (server/src/main/java/com/learnrun/training/TrainingJobEnqueuer.java)
- [x] T092 [US7] 1분 간격 `TrainingCollectorWorker`를 구현한다. 수집 조건을 다시 확인하고, (사용자, 학습 동의)마다 무작위 pseudonymKey, run마다 무작위 sourceRefKey를 만들어 upsert하며 영역별 `supplementedAt`을 남기고 `expiresAt = createdAt + 2년`은 바꾸지 않는다 (server/src/main/java/com/learnrun/training/TrainingCollectorWorker.java)
- [x] T093 [US7] `NextRunLinker`를 구현한다. 같은 pseudonymKey 안에서 `runStartedAt` 순으로 `sequenceIndex`와 앞 기록의 `nextRun`(종류·현재·선택 단계·목표·결과)을 다시 계산하고, 다른 pseudonymKey와는 잇지 않는다 (server/src/main/java/com/learnrun/training/NextRunLinker.java)
- [x] T094 [US7] `TrainingConsentListener`를 만든다. 001 계약 1.1.0 서버의 `ConsentWithdrawn`(kind가 개인화 학습일 때만)·`AccountDeletionRequested` `ApplicationEvent`를 `@TransactionalEventListener(phase = AFTER_COMMIT)`로 받아, 철회는 링크 `revokedAt`·`purgeDueAt = withdrawnAt + 24h`, 탈퇴는 `purgeDueAt = min(기존, 001 purgeAt)`로 둔다. 이벤트 처리 전에도 T089가 매번 동의·계정 상태를 다시 보므로 생성·보충은 철회 커밋 즉시 막힌다 (server/src/main/java/com/learnrun/training/TrainingConsentListener.java)
- [x] T095 [US7] 1시간 간격 `TrainingPurgeJob`을 구현한다. 철회된 링크(저장된 이력으로 확인한 철회 포함)는 다음 주기에 24시간 이내 삭제하고, 탈퇴 링크는 `purgeDueAt`이 지나면 학습용 기록·run 링크·대응표를 삭제한다. 2년 만료 기록을 삭제하고 만료 기록을 건너 다음 러닝을 연결하지 않는다 (server/src/main/java/com/learnrun/training/TrainingPurgeJob.java)
- [x] T128 [P] [US7] 학습용 기록 1.6.0 매핑 테스트를 쓴다(FR-029·FR-030): `startConditions`에 journeyKind와 여정 안 스테이지 번호, outcome에 고정 시간 안 거리·`maxContinuousDistanceMeters`, 추천에 `levelGuidance`, `nextRun`에 journeyKind, 원본 journeyId는 원본 사다리 식별자처럼 `TR_FIELDS` 금지 항목에 넣음 (T083·T086 변경) (server/src/test/java/com/learnrun/training/TrainingRecordMapperTest.java, server/src/test/java/com/learnrun/training/TrainingPrivacyTest.java, server/src/test/java/com/learnrun/training/TrainingNextRunLinkTest.java) (S15P31E104-483)
- [x] T129 [US7] `TrainingRecordMapper`·`NextRunLinker`에 T128 항목을 더한다. 001 T229 뒤에 한다 (T090·T093 변경) (server/src/main/java/com/learnrun/training/TrainingRecordMapper.java, server/src/main/java/com/learnrun/training/NextRunLinker.java) (S15P31E104-483)
- [x] T133 [US7] 학습용 기록 `startConditions`·`nextRun`에 여정 구분 키 `journeyRefKey`를 더한다. 원본 journeyId를 넣지 않고 run `sourceRefKey`처럼 무작위 UUID로 만든다. `training_link.pseudonym_journey_links`(pseudonymLinkId, journeyId → journeyRefKey)를 Flyway로 만들어 같은 가명 키 안 같은 여정은 같은 키를 쓰고, 재동의로 가명 키가 바뀌면 새 키를 만들며, 철회·탈퇴 삭제 때 run 링크와 같이 지우고 2년 만료 때는 run 링크처럼 남긴다. 매핑·개인정보(키가 journeyId와 계산 관계 없음)·삭제 테스트를 더한다. 측정과 1.6.0 전 run은 null이다 (FR-029) (T128·T129 보완, T087·T088·T095 변경) (server/src/main/resources/db/migration/, server/src/main/java/com/learnrun/training/PseudonymLinkRepository.java, server/src/main/java/com/learnrun/training/TrainingRecordMapper.java, server/src/main/java/com/learnrun/training/NextRunLinker.java, server/src/main/java/com/learnrun/training/TrainingPurgeJob.java, server/src/test/java/com/learnrun/training/TrainingRecordMapperTest.java, server/src/test/java/com/learnrun/training/TrainingPrivacyTest.java, server/src/test/java/com/learnrun/training/TrainingPurgeTest.java) (S15P31E104-483)

**Checkpoint**: 서버 학습용 기록 수집·삭제가 독립적으로 동작한다. 앱 코드에는 학습용 모델이 없다.

---

## Phase 10: Polish & Cross-Cutting Concerns (S15P31E104-227)

**Purpose**: fake를 실제 port로 바꾸고 다른 spec과의 통합, 회귀 묶음, 문구 점검, 검증 기록을 마친다.

- [x] T096 T007 fake를 004·009·010·012·003의 실제 port 구현으로 바꿔 바인딩하고 임시 interface를 지운다 (android/core/data/src/main/kotlin/com/learnrun/core/data/records/di/RecordsDataModule.kt)
- [x] T097 [P] 009 연동 통합 테스트: 결과 화면 진입 `markSeen(RESULT_SCREEN)`, 이정표 축하 1회 뒤 `celebratedAt`, 카드 비교 문구가 `ComparisonPhraseFormatter`와 같은지 (android/app/src/androidTest/kotlin/com/learnrun/app/records/RecordsReportIntegrationTest.kt)
- [x] T098 [P] 001 전체 복원·워치 전송 통합 테스트: 실제 001 `RunRepository`가 전체 복원에서 `RunCompleted(origin = SYNC_RESTORE)`를 내면 `RESTORE` 열람 표시로 "새 결과" 없음·이정표 생성 0건, 워치 전송(`WATCH_TRANSFER`)이면 "새 결과"와 이정표 평가 (android/core/data/src/test/kotlin/com/learnrun/core/data/records/RunCompletedSubscriberTest.kt, DistanceMilestoneRepositoryTest.kt)
- [x] T099 [P] 002·013의 현행 체중 저장 계약을 통합 검증한다. 002 체중 목표 초안 저장은 `addManual(..., ONBOARDING)` 한 번으로 체중·프로필·목표·진행 상태를 같은 트랜잭션에 쓰고 현재 체중을 직접 patch하지 않는다. 013 실제 가져오기는 추이·프로필에 반영하고 원본·직접 입력 우선·재시도를 보존한다. `GOAL_CHANGE`는 011 저장 입구를 검증하며, 실제 목표 변경 UI 연동은 002 T079의 후속 체중 목표 제공 뒤 확인한다. P1에 체중 목표를 추가하지 않는다 (android/core/data/src/test/kotlin/com/learnrun/core/data/onboarding/WeightGoalSaveTest.kt, health/HealthWeightImportCoordinatorTest.kt, records/WeightRecordRepositoryTest.kt)
- [x] T100 [P] SC-008 회귀 묶음: 스테이지·사다리·체중·시간대 변경, 워치 지연 전송, 같은 run 재전송 뒤 과거 목표·소속 주·칼로리 불변, 집계·축하 중복 0건 (android/core/data/src/test/kotlin/com/learnrun/core/data/records/RecordsImmutabilityTest.kt)
- [x] T101 [P] 화면 문구를 점검한다. spec 문구("목표 페이스로 달린 시간", "아직 올라가지 않음", "측정 안 됨", "추정") 사용, 의료·영양 진단 표현과 "익명" 표현 없음, 차트 접근성 설명. 현재 화면과 선행 체중 UI 원본을 대조했고 문구 변경은 필요 없었다 (android/feature/records/src/main/res/values/strings.xml)
- [x] T102 [P] SC-005 사용자 테스트용으로 fakeDebug에서 `WEEK_4_OF_3` fixture를 여는 debug 진입점을 둔다. 실제 기록 화면·메모리 Room·004 주간 안내를 앱에서 조립하며, 중립적인 이름의 별도 프로세스에서 연다. 진입점 준비와 실제 사용자 테스트는 구분한다 (android/app/src/fakeDebug/kotlin/com/learnrun/app/records/RecordsDebugActivity.kt)
- [x] T103 quickstart.md 명령 네 개를 모두 실행하고 시나리오별 통과·실패와 실행 환경을 결과 기록 파일로 남긴다. 실패 0건이 완료 조건이다 (specs/011-my-records/verification.md)

---

## 무효 측정을 누적·평균에서 빼기 (S15P31E104-579)

- [x] T264 [US2] 누적 거리 카드(`DistanceMilestoneDao.observeTotal`)와 최근 7일 집계(`RecordsDao` 7일 쿼리)에서 무효 측정 run을 빼고 기록 목록은 그대로 둔다. 이정표 합계(`processedTotal`)도 같은 기준으로 맞추고, `MilestoneOnRunCompleted`는 무효 측정을 처리만 하고 누적에 더하지 않는다. 판정 행이 아직 없으면 `MeasurementCalculator`로 가린다. DAO·이정표 테스트 포함 (android/core/data/src/main/kotlin/com/learnrun/core/data/records/RecordsDao.kt, DistanceMilestoneDao.kt, MilestoneOnRunCompleted.kt)

## Dependencies & Execution Order

- **늘리기 성장선 판정 거리**: (2026-11-16 취소, S15P31E104-622: 성장선은 실제 거리로 확정해 T135~T136은 하지 않는다.) 001 S15P31E104-502(T242~T246) 뒤에 T135~T136을 진행한다. 계약 1.7.0의 `FixedTimeDistanceMeasurement.gapDistanceMeters`와 기존 `distanceMeters`를 읽는다.
- **성장세 화면 개편**: T265~T272(S15P31E104-621)는 다른 spec 변경 없이 진행한다. T266 → T267 → T268, T269 → T270·T271 순서로 하고 T272는 따로 할 수 있다.

### Phase 의존성

- **Setup(Phase 1)**: 001 Setup·Foundational이 끝나야 시작한다(Gradle·서버 프로젝트, Room DB·outbox·cursor 동기화, `RunRepository`·`StageRepository`·`ProfileRepository`·`ConsentRepository`, `SampleRunGenerator`).
- **Foundational(Phase 2)**: Setup 뒤. 모든 User Story를 막는다. T012·T013의 `LineChart`·`BarChart` 기본형은 011이 먼저 만들고 009가 재사용·확장한다. T014~T018의 체중 저장은 002(P2)·013이 기다리는 지점이다.
- **User Story(Phase 3~9)**: Foundational 뒤 서로 독립. 우선순위 순서는 US1 → US2 → US3 → US4 → US5 → US6 → US7. T058은 T026의 `RunCompletedSubscriber`에 붙이므로 US1 뒤에 한다.
- **Polish(Phase 10)**: 원하는 User Story가 끝난 뒤. T096은 004·009·010·012·003의 실제 port가 있어야 한다. T103은 마지막에 한다.

### 다른 spec과의 의존

- 009 의존: `observeCards`·카드 원본(T066, T068), `ReportRoutes.metrics(runId)`(T032), `updatePerceivedExertion`(T033), `TargetDistanceMeasurement`(T028, T046). fake로 먼저 검증하고 T096에서 바꾼다. T032 그래프 목적지는 실제 구현 연결을 확인했다.
- 009가 011에 의존: `LineChart`·`BarChart` 기본형(T012·T013)을 009 `SyncedMetricCharts`가 재사용·확장한다. `DistanceMilestone`은 011 소유다. 009의 축하는 Phase 6(T056~T061) 뒤에 실제 연동되고, 009는 `celebratedAt`만 쓴다. "새 결과" 해제는 T025의 `ResultSeenRepository`를 쓴다. 009 일정이 앞서면 Phase 6을 US2 다음으로 당긴다.
- 002·013이 011에 의존: `WeightRecordRepository`는 Foundational(T014~T018)에서 구현한다. 002 온보딩·목표 변경 입력은 `addManual(input, ONBOARDING / GOAL_CHANGE)`만 부르고 프로필 `currentWeightKg`를 직접 patch하지 않는다. 체중 서버 동기화는 Phase 8(T075~T077)이다.
- 004: `observeWeeklyGuide`(T040, T031). 011은 인정 횟수를 다시 세지 않는다.
- 003: 사다리 선택 이어 가기(T033). 예상 기록은 003이 측정 때 001 `MeasurementResult.estimatedTargetTimeMs`에 저장한 값을 읽는다(T045).
- 010: `FeedbackRepository.observe`(T028). `request`는 부르지 않는다.
- 012: 누적 XP·연속 기록·run별 적립(T028, T031).
- 학습용 기록 출처(FR-029, 서버에서 읽기만, T086·T090): 005 체크인(`RunStart.checkIn`의 pain·painAreas·fatigue, 001 계약 1.1.0 `painAreas`), 006 GAP(`Tracking.gapSplits`, 최종값은 009 `FinalizeRunResultUseCase`가 쓰고 `gapSource` 표시)·날씨(`Tracking.weather`, 005가 시작 때 넣고 006이 저장)·음성 기록(`voiceLogs`), 008 피로(`fatigueSignals`, 001 계약 1.1.0 `Tracking.fatigueEvaluation`), 009 추천 응답(report 영역).
- 001 계약 1.1.0 연결 지점(승인된 T026의 완료·복원 출처 영속화 외에는 001 코드를 직접 고치지 않는다):
  - T026·T058: `RunRepository`가 완료 저장 뒤 내는 `RunCompleted(runId, origin)` Flow. `LOCAL_FINISH`·`WATCH_TRANSFER`만 이정표를 만들고, 전체 복원의 `SYNC_RESTORE`는 이정표 없이 `RESTORE` 열람 표시만 한다.
  - T091: 서버 run 영역 반영 이벤트 `RunAreaApplied`(Spring `ApplicationEvent`, 커밋 뒤 처리). T094: `ConsentWithdrawn`·`AccountDeletionRequested`.
  - `RunCompleted`의 `SYNC_RESTORE`는 전체 복원과 다른 기기 변경분(cursor) 수신을 모두 뜻한다. 001은 같은 run에 한 번만 내지만 011 구독자는 runId로 중복을 거른다.
  - T045: `MeasurementResult.estimatedTargetTimeMs`(003이 저장).
  - T009: `runs(userId, startedAt DESC)` index는 001 Room migration에 넣어 달라고 요청하고, 없으면 011 migration에서 만든다.
  - 그 밖에 쓰는 `maxContinuousMovingMs`, `trainingConsentId`, `configuration`·`sustainedMs`, `weightSource`, `belongingWeek`는 001에 이미 있다.

### User Story 안에서

- 테스트 task를 먼저 쓰고 실패를 확인한 뒤 구현한다.
- 순수 규칙(`core/domain`) → Room entity·query → repository → ViewModel·화면 순서.
- 서버는 migration → 영속 계층 → 정책·mapper → job·API 순서.

### 병렬 기회

- Phase 1: T002·T003·T004.
- Phase 2: T006·T007·T010·T012·T014·T015·T016은 T005와 별개 파일이라 같이 할 수 있다.
- 각 User Story의 테스트 task([P])는 모두 같이 쓸 수 있다.
- Foundational 뒤 US1(앱 목록·상세)과 US7(서버 학습용 기록)은 파일이 전혀 겹치지 않아 다른 사람이 동시에 진행할 수 있다.
- `RecordsDao.kt`·`RecordsReadRepositoryImpl.kt`·`RecordsSyncAdapter.kt`·`RunCompletedSubscriber.kt`는 여러 Story가 같이 고치므로 해당 task끼리는 순서대로 한다.

---

## Parallel Example: User Story 2

```text
# 테스트를 동시에 작성
T034 SevenDaySummaryCalculatorTest.kt
T035 WeeklySummaryDaoTest.kt
T036 WeeklySummaryTest.kt (Compose UI)
T037 RecordsBenchmark.kt#summary500CardsWithinOneSecond

# 이어서 T038(순수 계산) → T039(주간 query) → T040(repository) → T041(UI)
```

## Parallel Example: User Story 7과 User Story 1

```text
# Foundational 뒤 앱·서버를 나눠 진행
개발자 A: T020~T033 (US1 목록·상세)
개발자 B: T082~T086 테스트 → T087~T095 (US7 학습용 기록, 서버만)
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
3. US6·US7(P3): 칼로리·체중 화면과 체중 동기화(체중 저장은 Foundational에서 이미 002·013에 열림), 서버 학습용 기록
4. Phase 10: 실제 port 교체와 통합 테스트, SC-005는 사용자 테스트로 따로 잰다

### 확인 필요 임시값

- 케이던스 유효 간격 10초·1km 구간 허용 오차 0.5m(006), 학습 저장소 분리 수준(001/011 법무)은 research §24의 임시 기본값으로 구현하고 담당 spec이 정하면 바꾼다.
