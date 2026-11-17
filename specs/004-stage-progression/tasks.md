Epic: S15P31E104-122

# Tasks: 스테이지 진행과 러닝 선택

**Input**: `specs/004-stage-progression/`의 spec.md, plan.md, research.md, data-model.md, contracts/, quickstart.md

**Prerequisites**: 001 FOUNDATION의 Setup·Foundational phase(모노레포, version catalog, Room DB·outbox, 001 엔티티(계약 1.1.0), `StageRepository`·`StageRuleEngine` port, `SampleRunGenerator`, debug 메뉴, `LearnRunNavHost`, 서버 공통 패키지)

**Tests**: plan·quickstart에 정한 규칙 엔진 단위 테스트, golden case(`shared/stage/stage-rule-cases.json`) phone·서버 공용 검증, 재적용 property 테스트(SC-005), Room 판정 반영 테스트, Testcontainers·계약 테스트, Compose UI test를 넣는다. 각 phase에서 테스트 task를 구현 task보다 먼저 둔다.

**Organization**: User Story별로 묶어 스토리마다 따로 구현·검증할 수 있게 했다. 사다리 교체와 서버 동기화는 특정 User Story에 속하지 않아 별도 phase로 뒀다.

## Format: `[ID] [P?] [Story] 설명 (경로)`

- **[P]**: 다른 파일을 건드리고 앞 task에 의존하지 않아 병렬로 할 수 있다
- **[Story]**: User Story phase의 task만 `[US1]`~`[US5]`를 붙인다
- 경로는 plan.md의 Project Structure를 따른다. 자주 쓰는 루트는 아래와 같다.
  - domain: `android/core/domain/src/main/kotlin/com/learnrun/core/domain/stage/`
  - domain test: `android/core/domain/src/test/kotlin/com/learnrun/core/domain/stage/`
  - data: `android/core/data/src/main/kotlin/com/learnrun/core/data/stage/`
  - feature: `android/feature/stage/src/main/kotlin/com/learnrun/feature/stage/`
  - server: `server/src/main/java/com/learnrun/stage/`

---

## Phase 1: Setup (S15P31E104-123)

**Purpose**: 004 기능 모듈과 서버 패키지 자리를 만든다. 저장소 전체 초기화는 001이 끝냈다는 전제다.

- [x] T001 `android/feature/stage` 모듈을 만들고 `android/settings.gradle.kts`에 등록한다. `core:domain`·`core:designsystem` 의존성과 Compose·Hilt 설정은 001의 기존 모듈과 같이 version catalog의 플러그인·라이브러리 별칭으로 붙인다. `core:data`와 다른 feature 모듈에는 의존하지 않는다 (android/feature/stage/build.gradle.kts, android/settings.gradle.kts)
- [x] T002 [P] 서버 `stage` 패키지 뼈대(`ladder`, `weekly`, `rule`)와 테스트 패키지를 만든다 (server/src/main/java/com/learnrun/stage/, server/src/test/java/com/learnrun/stage/)
- [x] T003 [P] phone·서버 공용 golden case 파일과 JSON 스키마 주석(케이스 id, 입력 이벤트, 기대 결과, 근거 FR)을 만든다. 사다리별 스테이지 30과 수치 상한에 먼저 닿는 경우, 교체 사다리의 연속 번호를 예시로 둔다 (shared/stage/stage-rule-cases.json)
- [x] T091 [P] 체중 전용 사다리를 제외하는 계약을 001·002·003·004·005·006·007·011·013에 반영하고, 프로필 체중 목표·체중 기록·칼로리 표시는 유지한다. 001·003의 완료된 phase 구현 변경은 각 변경 Task로 추적한다 (specs/, android/core/domain/, android/core/fixtures/, server/src/main/java/com/learnrun/stage/)

---

## Phase 2: Foundational (S15P31E104-124)

**Purpose**: 모든 User Story와 003이 기다리는 규칙 상수, 모델, 주 경계, 사다리 계산, `LadderRules`, 주간 기본 배치, Room 저장소, 첫 사다리 생성

**⚠️ CRITICAL**: 이 phase가 끝나야 User Story 작업을 시작한다

- [x] T004 초안 수치를 `StageRuleConfig`에 모으고 `ruleVersion = "stage-1.0.0"`으로 묶는다(증가분, 목표 범위, 사다리별 최대 스테이지 30, 교체 페이스 폭 ±15초/km, 낮은 스테이지 제안 3주). 인터벌 자동 배치 수는 두지 않는다 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/stage/StageRuleConfig.kt)
- [x] T005 [P] 사다리 모델 `StageLadder`, `LadderStep`, `LadderSource`, `LadderBasis`를 data-model §1대로 정의한다 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/stage/model/StageLadder.kt)
- [x] T006 [P] 주간·선택 모델 `WeeklyRunGuide`, `RunSlotKind`, `RunSelection`, `ResolvedRunTarget`, `TodayRunPlan`, `ChallengeAvailability`를 data-model §2·§4와 stage-interfaces §2대로 정의한다 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/stage/model/)
- [x] T007 [P] golden case 로더와 공용 assertion 헬퍼를 만든다 (android/core/domain/src/test/kotlin/com/learnrun/core/domain/stage/GoldenCases.kt)
- [x] T008 [P] `WeekCalendar` 단위 테스트를 먼저 쓴다: 월요일 0시 경계, 일요일 23:50 시작 run의 소속 주, 시간대 변경 시 저장된 소속 주 유지(FR-027) (android/core/domain/src/test/kotlin/com/learnrun/core/domain/stage/WeekCalendarTest.kt)
- [x] T009 `WeekCalendar.weekOf(instant, zoneId)`와 `belongingWeek(startedAt, zoneId)`를 순수 함수로 구현한다 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/stage/WeekCalendar.kt)
- [x] T010 [P] `LadderCalculator` 테스트를 먼저 쓰고 golden case에 추가한다: 시간 20→22분, 거리 3.0→3.3km, 기록 줄이기 32→31분·페이스 중심 6:12/km·폭 유지, 사다리 30번째 스테이지 뒤 다음 없음, 교체 사다리 시작 번호 연결, 119→120분 뒤 다음 없음, FR-010 범위 자르기, WEIGHT 사다리 생성 거절, `stepAt(n).challengeGoal == stepAt(n+1).maintenanceGoal`, 최고 스테이지 `challengeGoal == null` (android/core/domain/src/test/kotlin/com/learnrun/core/domain/stage/LadderCalculatorTest.kt, shared/stage/stage-rule-cases.json)
- [x] T011 `LadderCalculator.create`·`stepAt`과 `maxStageNumber` 계산을 구현한다(research §1·§10). 스테이지 축은 DURATION·DISTANCE·RECORD만 허용하고 체중 목표를 거리 사다리로 변환하지 않는다 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/stage/LadderCalculator.kt)
- [x] T012 003이 읽는 `LadderRules`(증가분·축별 범위 자르기·다음 목표 수치, `ruleVersion`)를 `StageRuleConfig`·`LadderCalculator`로 구현하고, 003 `FakeLadderRules`와 같은 케이스로 테스트한다. `nextStageGoal`은 사다리 번호가 없으므로 수치 상한만 판단하고 스테이지 30 제한은 `LadderCalculator.stepAt`이 판단한다. 003은 이 구현을 읽기만 하고 수치를 복제하지 않는다 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/stage/DefaultLadderRules.kt, android/core/domain/src/test/kotlin/com/learnrun/core/domain/stage/LadderRulesTest.kt)
- [x] T013 [P] `WeeklyPlanner` 기본 배치 테스트를 golden case에 추가한다: 주 2~5회 기본 배치(1~N-1 유지, N 도전), N을 넘긴 추가 러닝은 기록 유지(FR-002), `nextSlotIndex = completedRuns + 1` (android/core/domain/src/test/kotlin/com/learnrun/core/domain/stage/WeeklyPlannerTest.kt, shared/stage/stage-rule-cases.json)
- [x] T014 `WeeklyPlanner`로 러닝별 기본 종류(`slotKinds`)와 추가 러닝 기본값을 계산한다. 인터벌은 기본 배치하지 않는다 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/stage/WeeklyPlanner.kt)
- [x] T015 [P] 사다리 Room 엔티티·DAO를 만든다 (android/core/data/src/main/kotlin/com/learnrun/core/data/stage/room/StageLadderEntity.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/stage/room/StageLadderDao.kt)
- [x] T016 [P] 주간 안내 Room 엔티티(`weekly_run_guides`, `weekly_run_guide_runs`)와 로컬 전용 `stage_rule_cursor` 엔티티·DAO를 만든다 (android/core/data/src/main/kotlin/com/learnrun/core/data/stage/room/WeeklyRunGuideEntity.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/stage/room/WeeklyRunGuideDao.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/stage/room/StageRuleCursorEntity.kt)
- [x] T017 004 표 Room migration을 작성하고 001 Room database에 엔티티·migration을 등록한다 (android/core/data/src/main/kotlin/com/learnrun/core/data/stage/room/StageMigrations.kt)
- [x] T018 [P] 서버 Flyway migration으로 `stage_ladders`, `weekly_run_guides`(run 목록 uuid[])를 만든다. 파일 번호는 001 migration 번호 규칙을 따른다 (server/src/main/resources/db/migration/V4_1__create_stage_ladders.sql, server/src/main/resources/db/migration/V4_2__create_weekly_run_guides.sql)
- [x] T019 `WeeklyRunGuideRepositoryImpl`의 `observe(weekStart)`, `observeRange(from, to)`와 runId 추가(합집합, 삭제 없음)를 구현한다 (android/core/data/src/main/kotlin/com/learnrun/core/data/stage/WeeklyRunGuideRepositoryImpl.kt)
- [x] T020 `StageRuleEngineImpl.createInitialLadder(reservation, choice, weeklyFrequency, clock): InitialLadder`를 순수 함수로 구현한다: `LadderCalculator.create(FIRST_ASSESSMENT, …, firstStageNumber = 1)`로 만든 새 사다리, 도전 목표(최고 스테이지면 null), `WeeklyPlanner`로 계산한 적용 주 첫 guide를 돌려준다. 예약 `APPLIED`·StageState 생성·guide·outbox 저장은 001 `StageRepository.selectLadder`(001 T051)가 한 Room 트랜잭션으로 하고 004는 `selectLadder`를 따로 구현하지 않는다. 사다리·도전 목표·guide 값을 검사하는 테스트를 같이 쓴다(FR-005, data-model §3) (android/core/domain/src/main/kotlin/com/learnrun/core/domain/stage/StageRuleEngineImpl.kt, android/core/domain/src/test/kotlin/com/learnrun/core/domain/stage/CreateInitialLadderTest.kt)
- [x] T021 [P] `WeeklyProgressReader`·`NextRunKindReader`·`WeeklyRunGuideRepository.observeWeeklyGuide` Room 테스트를 먼저 쓴다: `observeThisWeek()`는 이번 주 guide의 완료 수·주간 빈도와 같고 늦게 온 runId가 추가되면 다시 방출, `completedRuns(week)`는 그 주 guide run 목록 그대로(측정 제외), `frequencyAt(week)`는 그 주에 고정된 N, `firstCountingWeek()`는 첫 guide 주이고 없으면 null, `nextDefaultKind(today)`는 `WeeklyPlanner`의 다음 러닝 기본 종류이고 스테이지가 없으면 null, `observeWeeklyGuide(week)`는 주 안의 아무 날짜를 받아도 그 주 guide를 내고 guide 없는 주는 null (android/core/data/src/test/kotlin/com/learnrun/core/data/stage/WeeklyProgressReaderTest.kt)
- [x] T022 012·011이 읽는 주간 진행 port를 만든다: `WeeklyProgressReader`·`NextRunKindReader` 인터페이스(core/domain)와 guide·StageState를 읽는 core/data 구현, `WeeklyRunGuideRepository.observeWeeklyGuide(week)`(stage-interfaces §2). 값은 guide에 저장된 것을 그대로 내고 다시 세지 않는다. 인터벌은 기본 배치에 자동 배치하지 않는다 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/stage/WeeklyProgressReader.kt, android/core/domain/src/main/kotlin/com/learnrun/core/domain/stage/NextRunKindReader.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/stage/WeeklyProgressReaderImpl.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/stage/WeeklyRunGuideRepositoryImpl.kt)
- [x] T023 [P] 004 샘플 시나리오 등록 틀과 `STAGE_WEEK_3X_FRESH`(주 3회·스테이지 5·완료 0)를 001 `SampleRunGenerator`·debug 메뉴에 추가한다 (android/core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/stage/StageSampleScenarios.kt)

2026-11-06 스테이지 규칙 개편(`stage-2.0.0`): 축 2개(시간 고정·거리 고정), 여정마다 1단계부터, 비율·VDOT 칸 나누기. 001 1.6.0(`Journey`, `JourneyKind`, `StageState.journeyId`, `RunStart.journeyKind`)이 먼저 들어와야 한다.

- [x] T100 [P] `Vdot` 테스트를 먼저 쓴다: Daniels–Gilbert 식으로 3km/20분 → 26.32, VDOT·시간 → 거리와 VDOT·거리 → 시간 역산(이분법)이 왕복해도 허용 오차 1e-9 안에서 같고, 3km/20분의 30분 예상 거리 4.41km, 4km/26분의 10km 예상 기록 68:23이 나온다(research §13, FR-008) (android/core/domain/src/test/kotlin/com/learnrun/core/domain/stage/VdotTest.kt) (S15P31E104-472)
- [x] T101 [P] `LadderCalculator` 2.0.0 테스트를 먼저 쓰고 golden case에 추가한다: 늘리기 30분 1단계 3.97km·최종 5km → 19단계·첫 칸 약 0.59점, 최종 목표 없음 → 2단계 4.10km·3단계 4.22km(첫 칸 1.0점), 줄이기 10km 75:59 → 2단계 73:31, 버티기 9분 → 30분은 30단계·첫 칸 약 6.9%·2단계 9분 37초, 버티기 2분 42초는 칸이 15초 하한을 따름, 마지막 칸이 하한(0.3점·1%)보다 작으면 단계 수를 줄여 다시 풂, 120분·42.195km·세계 기록에 먼저 닿으면 그 단계에서 끝, 반올림(늘리기 10m 내림·줄이기 1초 올림·마지막 단계는 여정 목표 그대로), 단계별 페이스 중심(늘리기 = 고정 시간 ÷ 목표 거리, 줄이기 = 목표 기록 ÷ 고정 거리, 버티기 = 1단계 범위)과 폭 유지, `stepAt(n).challengeGoal == stepAt(n+1).maintenanceGoal`, 마지막 단계 `challengeGoal == null`. 교체 번호를 이어 붙이던 기존 케이스(`*-replacement-continues-*`, `*-reaches-cap-at-32`)는 지우고 `stage-1.0.0` 사다리의 `stepAt` 케이스만 읽기용으로 남긴다(FR-007, FR-010, FR-034) (T010 변경) (android/core/domain/src/test/kotlin/com/learnrun/core/domain/stage/LadderCalculatorTest.kt, shared/stage/stage-rule-cases.json) (S15P31E104-472)
- [x] T102 [P] `JourneyRules` 테스트를 먼저 쓰고 golden case에 추가한다: `firstJourney` 3km/20분·30분 고정 → 늘리기 1단계 3.97km(× 0.9, 10m 내림), 4km/26분·10km 고정 → 줄이기 1단계 75:59(÷ 0.9, 1초 올림)와 목표 기록 추천값 68:23, 1.1km/10분·30분 고정 → 1단계 페이스가 8분 30초/km보다 느려 버티기 9분 → 30분, 처음 달려요 최장 연속 3분 → 버티기 1단계 2분 42초와 중간 목표 후보(범위 안 이정표, 기본 선택 = 가장 큰 값), `nextJourney` 같은 고정값은 깬 실제 값 그대로·다른 고정값은 VDOT 환산(0.9 없음)·버티기를 끝냈으면 프로필 고정값의 늘리기·줄이기, `recommendedFinalTarget`, `clampToLimits`가 세계 기록보다 빠른 값을 자름(FR-008, FR-010, FR-036, FR-039) (android/core/domain/src/test/kotlin/com/learnrun/core/domain/stage/JourneyRulesTest.kt, shared/stage/stage-rule-cases.json) (S15P31E104-472)
- [x] T103 `StageRuleConfig`를 `ruleVersion = "stage-2.0.0"`으로 올리고 초안 값을 모은다: 1단계 비율 0.9, 걷기 기준 510초/km, 감쇠 비 q = (1/3)^(1/29), 버티기 칸(첫 칸 ≤ 10%, 모든 칸 ≥ 1%·15초·30m), 늘리기·줄이기 칸(첫 칸 ≤ 1.0점, 모든 칸 ≥ 0.3점), 세계 기록표, 중간 목표 이정표, 긴 휴식 14일, 페이스 폭 ±15초/km, 허용 오차 1e-9. 고정 폭 증가분(`durationStepMs`·`distanceStepMeters`·`recordStepMs`)은 `stage-1.0.0` 사다리 계산용으로만 남긴다(FR-007, FR-008, FR-010, FR-036, FR-040, research §10) (T004 변경) (android/core/domain/src/main/kotlin/com/learnrun/core/domain/stage/StageRuleConfig.kt) (S15P31E104-472)
- [x] T104 `Vdot`(VDOT 계산과 시간·거리 역산)을 순수 함수로 구현한다(research §13) (android/core/domain/src/main/kotlin/com/learnrun/core/domain/stage/Vdot.kt) (S15P31E104-472)
- [x] T105 `StageLadder`에 여정 필드(`journeyId`, `journeyIndex`, `kind`, `fixedDurationMs`, `finalTargetDistanceMeters`, `finalTargetRecordMs`, `journeyGoal`, `intermediateGoal`, `previousLadderId`, `startVdot`, `firstGap`)를 더하고 `LadderSource`에 `NEXT_JOURNEY`·`LEGACY_RESET`을 더한다. `stage-2.0.0` 이상은 축 DURATION·DISTANCE만, `firstStageNumber == 1`, 종류·축 조합(EXTEND = DURATION, REDUCE = DISTANCE)을 검증하고, `stage-1.x` 사다리는 여정 필드가 비어도 읽을 수 있게 둔다(data-model §1, FR-034, FR-035) (T005 변경) (android/core/domain/src/main/kotlin/com/learnrun/core/domain/stage/model/StageLadder.kt, android/core/domain/src/test/kotlin/com/learnrun/core/domain/stage/StageModelValidationTest.kt) (S15P31E104-472)
- [x] T106 `LadderCalculator.create`·`stepAt`을 FR-007 규칙으로 다시 구현한다: 칸 k 크기 = 첫 칸 × q^(k−1), 버티기는 비율, 늘리기·줄이기는 VDOT 차이로 첫 칸과 단계 수를 이분법으로 풀고 하한에 걸리면 단계 수를 줄인다. 최종 목표가 비면 첫 칸 1.0점으로 30단계 또는 FR-010 상한까지 만든다. `ruleVersion`이 `stage-1.x`면 기존 고정 폭 규칙으로 계산한다 (T011 변경) (android/core/domain/src/main/kotlin/com/learnrun/core/domain/stage/LadderCalculator.kt) (S15P31E104-472)
- [x] T107 `JourneyRules` 인터페이스와 `DefaultJourneyRules`(`vdot`, `firstJourney`, `nextJourney`, `goalChangeJourney`, `recommendedFinalTarget`, `clampToLimits`)와 `JourneyPreview`를 만들고, 003 테스트가 쓸 `FakeJourneyRules`를 둔다. 기존 `LadderRules`는 003이 옮겨 갈 때까지 남긴다(stage-interfaces §5, FR-008, FR-036) (T012 변경) (android/core/domain/src/main/kotlin/com/learnrun/core/domain/stage/JourneyRules.kt, android/core/domain/src/main/kotlin/com/learnrun/core/domain/stage/DefaultJourneyRules.kt, android/core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/stage/FakeJourneyRules.kt) (S15P31E104-472)
- [x] T108 `StageRuleEngineImpl.createInitialLadder`가 `JourneyRules.firstJourney`로 첫 여정(`journeyIndex = 1`, 버티기 조건 포함)과 001 `Journey`를 만들게 바꾼다. `choice`는 기본값만 받고 다른 값은 `Validation`으로 돌려준다. 체감 강도·추천 비율은 계산에 쓰지 않는다(FR-005, FR-008, FR-036) (T020 변경) (android/core/domain/src/main/kotlin/com/learnrun/core/domain/stage/StageRuleEngineImpl.kt, android/core/domain/src/test/kotlin/com/learnrun/core/domain/stage/CreateInitialLadderTest.kt) (S15P31E104-472)
- [x] T109 Room `stage_ladders` 여정 열(T105 필드, 열 이름은 data-model §1)을 `StageLadderEntity`·DAO·매퍼에 연결하고, 기존 `stage-1.x` 행은 여정 열을 null로 둔 채 읽히는지 테스트한다. 004는 Room version을 올리지 않는다. 열 추가는 001 T218의 `MIGRATION_23_24`(version 24 하나)가 맡고, 001 T218은 T105의 열 이름이 정해진 뒤 진행한다 (T015·T017 변경) (android/core/data/src/main/kotlin/com/learnrun/core/data/stage/room/StageLadderEntity.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/stage/room/StageLadderDao.kt, android/core/data/src/test/kotlin/com/learnrun/core/data/stage/StageMigrationsTest.kt) (S15P31E104-472)
- [x] T110 [P] 샘플 시나리오 `STAGE_FIRST_JOURNEY_EXTEND`(3km/20분·30분·최종 5km), `STAGE_FIRST_JOURNEY_REDUCE`(4km/26분·10km), `STAGE_FIRST_JOURNEY_HOLD`(1.1km/10분·30분)를 추가하고, 기존 시나리오의 사다리를 `stage-2.0.0` 여정으로 바꾼다(stage-interfaces §8) (T023 변경) (android/core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/stage/StageSampleScenarios.kt) (S15P31E104-472)
- [x] T148 [P] 세계 기록 기준 테스트를 먼저 쓰고 golden case에 VDOT·세계 기록 케이스를 더한다: VDOT 3km/20분 → 26.32, 3.97km/30분 → 22.95와 시간·거리 역산 왕복(서버도 같은 케이스를 읽음), 표준 거리(1500m·3000m·5000m·10000m·하프·마라톤)는 research §17 기록 그대로가 한계, 사이 거리(예: 7.5km)는 양옆 표준 거리 기록의 VDOT를 log(거리)로 선형 보간한 점수의 예상 기록, 1500m 미만은 1500m 기록의 VDOT, 시간 고정의 목표 거리 한계는 같은 기준을 시간으로 역산한 거리, 한계와 같거나 더 빠른 목표 기록은 범위 밖, 성별 구분 없음(FR-010, research §13·§17) (android/core/domain/src/test/kotlin/com/learnrun/core/domain/stage/WorldRecordLimitTest.kt, shared/stage/stage-rule-cases.json) (S15P31E104-472)
- [x] T149 `WorldRecordLimit`을 순수 함수로 구현한다: `StageRuleConfig.worldRecords`(남자 세계 기록 6종목, research §17)로 거리별 최소 기록 `minRecordMs(distanceMeters)`와 시간별 최대 거리 `maxDistanceMeters(durationMs)`를 낸다. `LadderCalculator`의 단계 끝내기, `JourneyRules.clampToLimits`, 002 `GoalInputValidator`가 이 함수를 같이 쓰고 수치를 따로 두지 않는다(FR-010) (android/core/domain/src/main/kotlin/com/learnrun/core/domain/stage/WorldRecordLimit.kt) (S15P31E104-472)
- [x] T150 `LadderBasis.validate`를 source별 근거 조합(data-model §1 검증)으로 고친다: FIRST_ASSESSMENT·REASSESSMENT는 `ladderReservationId`, GOAL_CHANGE는 `goalChangeReservationId`·`profileChangeId` 중 하나와 `basisRunId`, NEXT_JOURNEY는 `profileChangeId`와 `basisRunId`(긴 휴식 뒤 다시 쟀으면 `basisMeasurementId`), LEGACY_RESET은 `basisMeasurementId`가 있어야 한다. `stage-1.x` 사다리는 기존 검증을 그대로 쓴다(FR-035) (T005 변경) (android/core/domain/src/main/kotlin/com/learnrun/core/domain/stage/model/StageLadder.kt, android/core/domain/src/test/kotlin/com/learnrun/core/domain/stage/StageModelValidationTest.kt) (S15P31E104-472)
- [x] T151 [P] 첫 여정 중간 목표 테스트를 먼저 쓴다: `firstJourney`가 30단계로 여정 목표에 못 닿으면 `JourneyPreview`에 닿을 수 있는 최대값(`reachableGoal`)·후보(`intermediateOptions`)·기본 선택(`defaultIntermediate` = 후보 중 가장 큰 값)을 담고, 닿으면 후보가 비어 있다(처음 달려요 `longestContinuous` 3분·30분 고정 → 버티기 2분 42초, 후보 5분·10분 등. 처음 달려요인데 `longestContinuous`가 null이면 `Validation`). `createInitialLadder`는 넘겨받은 `journeyGoal`로 여정을 만들고 `intermediateGoal = true`로 두며, 후보 범위 밖이거나 중간 목표가 필요한데 비었거나 닿는 여정에 최종 목표와 다른 값을 넘기면 `Validation`이다(FR-008, FR-010, US6-4) (T020 변경) (android/core/domain/src/test/kotlin/com/learnrun/core/domain/stage/JourneyRulesTest.kt, android/core/domain/src/test/kotlin/com/learnrun/core/domain/stage/CreateInitialLadderTest.kt, shared/stage/stage-rule-cases.json) (S15P31E104-472)
- [x] T152 `JourneyPreview`에 `reachableGoal`·`intermediateOptions`·`defaultIntermediate`를 채우고 `firstJourney`가 `longestContinuous: ContinuousSegment?`(003이 측정 run에서 다시 구해 넘기는 처음 달려요 최장 연속 구간)를 받게 하며, `createInitialLadder`가 `journeyGoal: Goal?`·`longestContinuous`를 받아 여정 목표 범위를 다시 검사하게 한다. 003은 측정 결과 화면에서 고른 값을 넘기기만 한다. 001 `StageRuleEngine.createInitialLadder`·`StageRepository.selectLadder` 인자에 두 값이 더해져야 한다(001 개정 필요) (FR-008, FR-010, stage-interfaces §1·§5) (T020 변경) (android/core/domain/src/main/kotlin/com/learnrun/core/domain/stage/DefaultJourneyRules.kt, android/core/domain/src/main/kotlin/com/learnrun/core/domain/stage/StageRuleEngineImpl.kt) (S15P31E104-472)

**Checkpoint**: 첫 사다리를 만들고 스테이지 n 목표와 주간 기본 배치를 계산할 수 있으며 주간 안내가 Room에 저장된다. 003은 `LadderRules`를 실제 구현으로 쓸 수 있고, 011·012는 주간 진행 port를 실제 구현으로 쓸 수 있다

---

## Phase 3: User Story 1 - 이번 러닝의 종류와 목표를 확인한다 (Priority: P1) 🎯 MVP (S15P31E104-125)

**Goal**: 홈에 현재 스테이지·운동 목표·다음 러닝의 기본 종류와 목표를 보여 주고(완료 수/N은 기록 탭 상단), 어느 러닝에서도 시작 전에 기록 도전을 고를 수 있게 한다. 첫 유효 측정 전에는 003 잠금 내용을 보여 준다.

**Independent Test**: `STAGE_WEEK_3X_FRESH`로 홈에 첫 러닝 기본 목표가 보이고, 두 번 완료 상태에서 세 번째 기본 종류(기록 도전)가 보이며(0/3·2/3은 기록 탭 상단에서 확인), 어느 러닝에서든 기록 도전을 고를 수 있으면 통과

### Tests for User Story 1

- [x] T024 [P] [US1] `StageRuleEngine.prepare` 주 전환 테스트: 월요일 0시에 완료 수 0/N, 현재 스테이지 그대로, 주간 빈도는 그 주 첫 평가 값 고정, 같은 주 재평가는 cursor로 건너뜀(US1-5, FR-005) (android/core/domain/src/test/kotlin/com/learnrun/core/domain/stage/StageRuleEnginePrepareTest.kt)
- [x] T025 [P] [US1] `SelectionPolicy` 기본 선택 테스트: 기본 선택 `stage = Current`, 1·2·3번째 어느 러닝에서도 CHALLENGE 선택 가능, 도전 대상은 current + 1 목표(US1-3, FR-019, FR-020) (android/core/domain/src/test/kotlin/com/learnrun/core/domain/stage/SelectionPolicyTest.kt)
- [x] T026 [P] [US1] Compose UI test를 먼저 쓴다: READY면 현재 스테이지·축·완료 수/N·다음 종류와 목표가 한 화면에 있고 유닛 정보가 없음(SC-001), READY가 아니면 `lockedContent` slot(테스트용 fake)만 보이고 스테이지 정보가 없음(US1-6) (android/feature/stage/src/androidTest/kotlin/com/learnrun/feature/stage/home/StageHomeScreenTest.kt)

### Implementation for User Story 1

- [x] T027 [US1] `StageRuleEngineImpl.prepare`에 주 전환과 주간 빈도 고정을 구현한다(목표 변경·재측정 예약 처리는 Phase 8) (android/core/domain/src/main/kotlin/com/learnrun/core/domain/stage/StageRuleEngineImpl.kt)
- [x] T028 [US1] `SelectionPolicy.resolve`로 MAINTENANCE(현재 스테이지)·CHALLENGE(current + 1) 선택을 `ResolvedRunTarget`으로 해석한다 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/stage/SelectionPolicy.kt)
- [x] T029 [US1] `ObserveTodayRunPlan` use case: `readiness`(NEEDS_ONBOARDING / NEEDS_FIRST_ASSESSMENT / NEEDS_LADDER_SELECTION / READY), 완료 수/N, 다음 러닝·기본 종류, `challenge`, `version`을 Room 관찰로 만든다. 화면 진입 때 월요일 평가 결과를 한 트랜잭션으로 저장한다. 005·013도 쓰므로 core/data에 둔다 (android/core/data/src/main/kotlin/com/learnrun/core/data/stage/usecase/ObserveTodayRunPlan.kt)
- [x] T030 [US1] core/data `ClockTicker.observeNow()`가 다음 자정과 `ACTION_TIME_CHANGED`·`ACTION_TIMEZONE_CHANGED`에서 다시 방출하게 하고 `ObserveTodayRunPlan`에 연결한다. `WeekCalendar`는 순수 함수로 두고 broadcast를 받지 않는다(WorkManager·AlarmManager 미사용) (android/core/data/src/main/kotlin/com/learnrun/core/data/stage/ClockTicker.kt)
- [x] T031 [US1] `ResolveRunSelection` use case를 `SelectionPolicy`를 감싼 순수 함수로 구현한다. 005·013도 쓰므로 core/domain에 둔다 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/stage/usecase/ResolveRunSelection.kt)
- [x] T032 [US1] 001 `StageRepositoryImpl`에 `prepareStart`를 구현한다: 월요일 평가 → `RunSelection` 재해석 → snapshot 반환, `SELECTION_STALE`·`CHALLENGE_UNAVAILABLE`·`STAGE_NOT_READY` 오류, 측정 출발이면 stage 값을 비운 snapshot(stage-interfaces §1) (android/core/data/src/main/kotlin/com/learnrun/core/data/repository/StageRepositoryImpl.kt)
- [x] T033 [US1] `StageHomeViewModel`과 `StageHomeScreen`을 만든다. READY가 아니면 app 모듈이 넘긴 `lockedContent` slot(003 `StageLockedContent`)만 보여 주고 잠금 문구·측정 시작 버튼·결과 화면 이동을 004가 따로 만들지 않는다(FR-004). 러닝 시작은 `onStartRun` 콜백으로 넘기고 feature/stage는 005·003 모듈을 참조하지 않는다 (android/feature/stage/src/main/kotlin/com/learnrun/feature/stage/home/StageHomeViewModel.kt, android/feature/stage/src/main/kotlin/com/learnrun/feature/stage/home/StageHomeScreen.kt)
- [x] T034 [US1] app 모듈이 005 시작 화면 slot에 꽂을 `RunSelectionPanel`의 종류 선택(기록 유지·기록 도전)과 도전 시 다음 스테이지 목표 표시를 만든다. 상태는 인자(`TodayRunPlan`, `RunSelection`, `onSelectionChange`)로만 받는다 (android/feature/stage/src/main/kotlin/com/learnrun/feature/stage/selection/RunSelectionPanel.kt)
- [x] T035 [US1] app 모듈 `LearnRunNavHost`에 스테이지 홈 destination을 등록한다. `lockedContent`에는 003 `StageLockedContent`를 넣고 그 `onStart`를 005 `PreRunRoute.assessment(FIRST)`로, `onStartRun`을 005 `PreRunRoute.stage()`로 연결한다. 003·005 화면이 들어오기 전에는 자리 표시 composable을 둔다 (android/app/src/main/kotlin/com/learnrun/app/navigation/LearnRunNavHost.kt)
- [x] T099 [US1] 홈에서 기록 도전 선택(FR-019·FR-020·FR-029, 2026-11-05): 홈 잠긴 스테이지 시트에서 그 스테이지 기록 도전을 준비하고 도전 대상을 시작 전 화면으로 넘긴다(경로 인자·준비 draft). 시작 전 화면은 기록 도전 토글을 없애고 넘겨받은 도전을 기록 유지로 바꾸는 것만 둔다. 에뮬레이터로 확인 (T033·T034·T035 변경) (S15P31E104-442)
- [x] T111 [P] [US1] `ObserveTodayRunPlan` Room 테스트를 먼저 쓴다: READY면 `journey`(`journeyId`, `journeyIndex`, `kind`, `fixedGoal`, `journeyGoal`, `intermediateGoal`, `stageCount`)가 채워지고, 2번째 여정에서는 `selectableStages`가 `1..current`이며 1번째 여정 단계를 고를 수 없다(US1-1, US3-6, FR-004, FR-028) (android/core/data/src/test/kotlin/com/learnrun/core/data/stage/ObserveTodayRunPlanTest.kt) (S15P31E104-473)
- [x] T112 [P] [US1] Compose UI test를 먼저 쓴다: 홈에 "○번째 여정"·여정 종류·고정값·현재 단계/단계 수가 보이고, 전체 여정 지도의 섬 수가 30이 아니라 `stageCount`와 같다(FR-004, SC-001) (android/feature/stage/src/androidTest/kotlin/com/learnrun/feature/stage/home/StageHomeScreenTest.kt) (S15P31E104-473)
- [x] T113 [US1] `TodayRunPlan.journey: JourneySummary?`를 더하고 `ObserveTodayRunPlan`이 저장된 여정으로 채운다(stage-interfaces §2, FR-004) (T029 변경) (android/core/domain/src/main/kotlin/com/learnrun/core/domain/stage/model/TodayRunPlan.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/stage/usecase/ObserveTodayRunPlan.kt) (S15P31E104-473)
- [x] T114 [US1] 스테이지 홈과 전체 여정 지도에 여정 번호·종류·고정값·여정 목표와 "현재/단계 수"를 보여 주고, 지도의 섬을 1~`stageCount`로 그린다. 목표 문구는 여정 종류별("30분 동안 3.97km", "10km 75분 59초", "쉬지 않고 9분")로 맞춘다(FR-004) (T033·T099 변경) (android/feature/stage/src/main/kotlin/com/learnrun/feature/stage/home/StageHomeScreen.kt, android/feature/stage/src/main/kotlin/com/learnrun/feature/stage/home/StageJourneyScreen.kt, android/feature/stage/src/main/kotlin/com/learnrun/feature/stage/home/HomeModel.kt, android/feature/stage/src/main/kotlin/com/learnrun/feature/stage/StageFormat.kt) (S15P31E104-473)
- [x] T153 [US1] `HomeModel`·`StageFormat`이 고정 폭 증가분(`recordStepMs` 등)과 RECORD 분기로 다음 단계와의 차이를 만들던 계산을 지우고 `LadderCalculator.stepAt`의 실제 단계 목표 차이로 바꾼다(FR-004) (T033 변경) (android/feature/stage/src/main/kotlin/com/learnrun/feature/stage/home/HomeModel.kt, android/feature/stage/src/main/kotlin/com/learnrun/feature/stage/StageFormat.kt) (S15P31E104-473)

2026-11-10 홈 여정 표시 제거(C3):

- [x] T172 [US1] 홈 요약 카드의 여정 줄·여정 목표 줄과 전체 여정 지도 부제를 지우고, 홈 마지막 단계 섬 라벨을 "마지막 단계 · 기록 유지"에서 "최고 스테이지 · 기록 유지"로 되돌린다. 여정 단계 수만큼 섬을 그리는 것, 여정 종류별 목표 문구, 요약 카드 거리·시간의 실제 목표값과 `TodayRunPlan.journey` 데이터는 유지하고 UI 테스트를 맞춘다(FR-004) (T114 변경) (android/feature/stage/src/main/kotlin/com/learnrun/feature/stage/home/StageHomeScreen.kt, android/feature/stage/src/main/kotlin/com/learnrun/feature/stage/home/StageJourneyScreen.kt, android/feature/stage/src/main/res/values/strings_home.xml, android/feature/stage/src/androidTest/kotlin/com/learnrun/feature/stage/home/StageHomeScreenTest.kt) (S15P31E104-505)

2026-11-11 단계 시트 러닝 목표(C3):

- [x] T173 [US1] `RunSelectionPanel` 목표 줄을 나눈다: 러닝 시간은 시간만("30분"), "예상 거리"는 "목표 거리"로 바꿔 단계 목표 거리를 넣는다. 거리 고정은 러닝 거리·목표 기록으로 같게 나눈다 (T034 변경) (android/feature/stage/.../selection/RunSelectionPanel.kt) (S15P31E104-529)
- [x] T174 [US1] 홈 단계 시트 아래 빈 칸에 시작 화면과 같은 러닝 목표 줄(러닝 시간·목표 페이스·목표 거리)을 보인다. 두 화면이 같은 컴포저블을 쓴다 (T033 변경) (android/feature/stage/.../home/StageHomeSheet.kt) (S15P31E104-529)
- [x] T175 [US1] 단계 시트 목표 숫자 옆 "이어 달리기"가 좁은 폭에서 세로로 깨지지 않게 자리가 모자라면 다음 줄로 내린다 (T033 변경) (android/feature/stage/.../home/StageHomeSheet.kt) (S15P31E104-529)

2026-11-11 단계 시트 큰 목표 숫자 제거(C3):

- [x] T176 [US1] 단계 시트에서 큰 목표 숫자·"이어 달리기"·페이스 줄을 지우고 알약 줄 → 설명 → 목표 줄 순으로 둔다. 목표 값은 아래 목표 줄이 보인다 (T174·T175 변경) (android/feature/stage/.../home/StageHomeSheet.kt) (S15P31E104-532)

2026-11-16 홈 여정 시작 안내 제거(C3):

- [x] T227 [US1] 첫 여정 시작 안내 카드와 그 복원 아이콘을 제거한다. 기록 탭의 완료 수/N과 다른 홈 안내 카드·러닝 시작은 유지하고 스펙·화면 문서·회귀 테스트를 맞춘다(FR-004, SC-001) (T033 변경) (S15P31E104-653)
- [x] T229 [US1] 첫 여정 카드를 전제로 한 app 통합 테스트를 카드·복원 아이콘 부재 검증으로 바꾸고, 접기·복원·애니메이션 검사는 유지되는 주간 목표 카드로 수행한다. Jenkins #1191의 app 단위 테스트 실패를 해결한다 (T227 변경) (S15P31E104-653)

2026-11-17 홈 내 목표 카드(C3):

- [x] T230 [US1] 홈 아래 안내 자리 맨 아래(하단 메뉴 바로 위)에 내 목표 카드를 늘 둔다. 여정 목표 문구, 단계 수로 채운 진행 막대, 지금 단계 목표·목표까지 남은 양(늘리기·거리 버티기는 거리, 줄이기는 줄일 기록, 시간 버티기는 시간)·남은 단계를 보인다. 오른쪽 위 `−`/`+` 키로 접으면 머리 줄만 남고 같은 키로 다시 편다. 여정이 없거나 다음 목표를 기다리면 두지 않는다(FR-004) (T172 변경) (android/feature/stage/src/main/kotlin/com/learnrun/feature/stage/home/StageHomeCards.kt, android/feature/stage/src/main/kotlin/com/learnrun/feature/stage/home/HomeModel.kt) (S15P31E104-668)

**Checkpoint**: 스테이지 홈과 선택 패널로 오늘의 러닝을 확인하고 기록 도전을 고를 수 있다. MVP 시연 가능

2026-11-17 섬 상태 문구 간소화(C3):

- [x] T228 [US1] 홈·전체 여정 섬 이름표의 "현재"·"기록 도전" 문구만 제거한다. 목표 수치·상태별 시각 표현·접근성 설명과 상세 시트는 유지한다 (T033·T114 변경) (S15P31E104-666)

---

## Phase 4: User Story 2 - 언제든 기록 도전하고 다음 러닝부터 한 스테이지 오른다 (Priority: P1) (S15P31E104-126)

**Goal**: 009가 확정한 기록 도전 통과로 현재 스테이지를 즉시 올리고, 같은 주의 다음 러닝부터 새 스테이지 목표로 안내한다. 실패·기록 유지 좋은 기록·중복 판정으로는 스테이지가 바뀌지 않는다.

**Independent Test**: 주 3회·스테이지 5에서 두 번째 러닝을 기록 도전 통과로 주입하면 현재 스테이지 6, 세 번째 기본 도전은 스테이지 7 목표, 기록 유지로 바꾸면 스테이지 6 목표. 실패로 주입하면 스테이지 5 유지

### Tests for User Story 2

- [x] T036 [P] [US2] `CompletionRule` 테스트: 001 계약 1.1.0 `Tracking.completed`(006 FR-039)가 있으면 그 값을 그대로 쓰고, 값이 없는 기록(1.1.0 이전)만 같은 규칙으로 계산한다. 계산 규칙은 시간 축 `durationGoalAchieved`, 거리·기록 줄이기 `distanceMeters ≥ 목표 거리`이며 누적 이동 시간·범위 안 시간 비율만으로는 완료 아님(FR-011) (android/core/domain/src/test/kotlin/com/learnrun/core/domain/stage/CompletionRuleTest.kt)
- [x] T037 [P] [US2] `JudgementRule` 테스트를 golden case에 추가한다: 도전 통과 → 승급, 실패 → 유지, 같은 주 두 번 승급, 기록 유지 좋은 기록 → 승급 없음, 기록 줄이기 비율 80%·실측 31:20 `report.passed=false` → FAILED, 같은 run 두 번 → 변화 없음, 같은 대상 두 개 통과 → 그 대상까지만, 다른 사다리 늦은 통과 → `promotionApplied=false`, 낮은 대상 결과로 스테이지 하락 없음(US2-4~9, FR-011~013, FR-021, FR-026, FR-031) (android/core/domain/src/test/kotlin/com/learnrun/core/domain/stage/JudgementRuleTest.kt, shared/stage/stage-rule-cases.json)
- [x] T038 [P] [US2] `JudgementApplier` Room 테스트: PENDING run에 report가 들어오면 판정·StageState·guide·outbox가 한 트랜잭션으로 바뀌고, 이미 시작한 run의 snapshot은 그대로이며, 다음 `TodayRunPlan`은 새 스테이지 기준(SC-003, FR-030) (android/core/data/src/test/kotlin/com/learnrun/core/data/stage/JudgementApplierTest.kt)
- [x] T039 [P] [US2] 도전 추천과 선택 자격 분리 테스트: 009 도전 추천이 없거나 피로 등 추천 제외 조건에 걸린 기록 뒤에도 `TodayRunPlan.challenge = Available`이고 `ResolveRunSelection`이 CHALLENGE를 받아들인다. `SelectionPolicy`는 추천 값을 입력으로 받지 않는다(US2-8, FR-018) (android/core/domain/src/test/kotlin/com/learnrun/core/domain/stage/ChallengeRecommendationIndependenceTest.kt)

### Implementation for User Story 2

- [x] T040 [US2] `CompletionRule.isCompleted(start, tracking, intervals)`를 구현한다. `tracking.completed`를 먼저 읽고 null일 때만 계산한다. 인터벌 분기는 스토리 5에서 채운다 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/stage/CompletionRule.kt)
- [x] T041 [US2] `JudgementRule`과 `StageRuleEngineImpl.applyJudgement`를 research §4 표대로 구현한다: CHALLENGE는 `report != null`일 때 PASSED/FAILED, 승급은 같은 사다리·`challengeStageNumber > current`일 때만, 결과에 run 판정 영역·StageState 변경·guide 추가를 담는다 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/stage/JudgementRule.kt, android/core/domain/src/main/kotlin/com/learnrun/core/domain/stage/StageRuleEngineImpl.kt)
- [x] T042 [US2] `JudgementApplier`가 `endedAt != null && judgementStatus = PENDING`인 run을 Flow로 관찰하고 앱 시작·sync 수신 직후 한 번 훑게 한다 (android/core/data/src/main/kotlin/com/learnrun/core/data/stage/JudgementApplier.kt)
- [x] T043 [US2] `StageRepository.finalizeJudgement`를 멱등으로 구현한다: 이미 최종 상태면 기존 값 반환, 판정·StageState·guide 갱신과 001 outbox 추가를 한 Room 트랜잭션으로 묶는다 (android/core/data/src/main/kotlin/com/learnrun/core/data/repository/StageRepositoryImpl.kt)
- [x] T044 [US2] `TodayRunPlan.judgementPendingRunIds`("판정 중"은 RECORD 도전·종료·PENDING일 때만)와 스테이지 홈의 "판정 중" 표시를 추가하고, 판정 중에도 선택을 허용한다(Edge Cases, FR-031) (android/core/data/src/main/kotlin/com/learnrun/core/data/stage/usecase/ObserveTodayRunPlan.kt, android/feature/stage/src/main/kotlin/com/learnrun/feature/stage/home/StageHomeScreen.kt)
- [x] T045 [US2] 사다리의 최고 스테이지(30번째 또는 수치 상한)에서 `challenge = MaxStageReached`로 도전 자리에 최고 스테이지 도달 안내와 003 `assessment/reassess` 진입을 보여 준다. app 모듈이 `onReassess`를 연결하고 StageState `challengeGoal`은 null로 둔다. 기록 유지·낮은 스테이지·인터벌 선택은 유지한다(FR-010, 001 계약 1.1.0) (android/feature/stage/src/main/kotlin/com/learnrun/feature/stage/selection/RunSelectionPanel.kt, android/core/domain/src/main/kotlin/com/learnrun/core/domain/stage/JudgementRule.kt, android/app/src/main/kotlin/com/learnrun/app/navigation/LearnRunNavHost.kt)
- [x] T046 [P] [US2] 샘플 시나리오 `STAGE_SECOND_RUN_CHALLENGE_PASS`, `STAGE_RECORD_PENDING`, `STAGE_LATE_OLD_LADDER_PASS`, `STAGE_MAX_DURATION`, `STAGE_MAX_LADDER`를 추가한다 (android/core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/stage/StageSampleScenarios.kt)
- [x] T097 [US2] N+M 기록 도전 도메인(FR-019·FR-020·FR-031): 도전 대상을 현재보다 높은 아무 스테이지로 고르고, 통과하면 판정 시점 현재보다 높은 대상까지 승급한다. 주간 기본 배치는 바로 다음 스테이지 (T025·T028·T041 변경) (S15P31E104-443)
- [x] T115 [P] [US2] `CompletionRule` 테스트를 여정 종류 기준으로 바꾼다: 늘리기·시간 버티기는 `durationGoalAchieved`(최대 연속 이동 시간 ≥ 고정 시간), 거리 버티기는 `maxContinuousDistanceMeters ≥ 목표 거리`, 줄이기는 `distanceMeters ≥ 고정 거리`, `stage-1.x` RECORD 기록은 줄이기와 같이 계산하고, `tracking.completed`가 있으면 그 값을 그대로 쓴다(FR-011, FR-036, FR-037) (T036 변경) (android/core/domain/src/test/kotlin/com/learnrun/core/domain/stage/CompletionRuleTest.kt) (S15P31E104-474)
- [x] T116 [P] [US2] `JudgementRule` golden case를 2.0.0 기준으로 바꾼다: 늘리기 2단계 도전 30분 채움·고정 시간 안 4.05km·`report.passed=false` → 완료·FAILED·현재 유지(US2-11), 줄이기 1→2단계 비율 80%·실측 73:50 → FAILED(US2-10, 기존 `judgement-record-ratio80-report-false` 대체), 5에서 8 도전 통과 → 8(US2-7), 여정 마지막 단계 통과 → `challengeGoal = null`, 다른 여정(journeyId) 늦은 통과 → `promotionApplied=false`. 사다리 30번째·수치 상한 케이스는 여정 단계 수 기준으로 바꾼다(FR-010, FR-012, FR-031, FR-037) (T037 변경) (android/core/domain/src/test/kotlin/com/learnrun/core/domain/stage/JudgementRuleTest.kt, shared/stage/stage-rule-cases.json) (S15P31E104-474)
- [x] T117 [P] [US2] `ResultLevelRule` 테스트를 먼저 쓴다: 늘리기 1단계에서 2단계 도전 통과·고정 시간 안 4.25km → 현재 2, `CAN_CLEAR_HIGHER(3)`(US2-12), 도전 실패이고 수준 ≤ 현재 → `TRY_AGAIN`(US2-13), 009 FR-003 기준 미통과 → `NONE`, 수준은 여정 마지막 단계를 넘지 않음, 기록 유지 러닝도 같은 계산, 기준 값은 버티기 = 최대 연속 시간·거리, 늘리기 = 고정 시간 안 거리, 줄이기 = 목표 거리 실측 기록(FR-038, research §14) (android/core/domain/src/test/kotlin/com/learnrun/core/domain/stage/ResultLevelRuleTest.kt) (S15P31E104-474)
- [x] T118 [P] [US2] 다음 목표 대기 테스트를 먼저 쓴다: 여정 마지막 단계를 깨면 `challenge = AwaitingNextGoal`, 마지막 러닝이 14일을 넘었으면 `longBreak = true`, 도전 차례(`slotKinds`의 CHALLENGE)여도 `defaultKind`와 `NextRunKindReader.nextDefaultKind`는 MAINTENANCE이고 `slotKinds` 저장값은 그대로, 기록 유지·낮은 스테이지는 선택 가능, `prepareStart`에 CHALLENGE를 넘기면 `CHALLENGE_UNAVAILABLE`(US6-5, FR-039, FR-040, FR-044) (android/core/data/src/test/kotlin/com/learnrun/core/data/stage/ObserveTodayRunPlanTest.kt, android/core/data/src/test/kotlin/com/learnrun/core/data/stage/WeeklyProgressReaderTest.kt, android/core/data/src/test/kotlin/com/learnrun/core/data/stage/PrepareStageStartTest.kt) (S15P31E104-474)
- [x] T119 [US2] `CompletionRule.isCompleted(start, tracking)`가 시작 당시 `journeyKind`로 완료 기준을 고르게 하고 거리 버티기에 001 1.6.0 `Tracking.maxContinuousDistanceMeters`를 쓴다 (T040 변경) (android/core/domain/src/main/kotlin/com/learnrun/core/domain/stage/CompletionRule.kt) (S15P31E104-474)
- [x] T120 [US2] `JudgementRule`의 승급 조건을 같은 여정(`journeyId`, 없으면 `ladderId`)·`challengeStageNumber > current`·`≤ maxStageNumber`로 바꾸고, 여정 마지막 단계에 오르면 StageState `challengeGoal`을 null로 둔다(FR-012, FR-031, FR-039) (T041·T097 변경) (android/core/domain/src/main/kotlin/com/learnrun/core/domain/stage/JudgementRule.kt, android/core/domain/src/main/kotlin/com/learnrun/core/domain/stage/StageRuleEngineImpl.kt) (S15P31E104-474)
- [x] T121 [US2] `ResultLevelRule.evaluate(ladder, state, run): ResultLevelGuide`를 순수 함수로 구현한다. 004는 저장하지 않고, 009가 report 확정 마지막 단계에서 004 판정·승급 반영 뒤의 `state`로 불러 결과를 009 report에 저장한다(FR-038, data-model §5) (android/core/domain/src/main/kotlin/com/learnrun/core/domain/stage/ResultLevelRule.kt) (S15P31E104-474)
- [x] T122 [US2] `ChallengeAvailability.MaxStageReached`를 `AwaitingNextGoal(longBreak)`로 바꾸고, `ObserveTodayRunPlan`·`SelectionPolicy`·`NextRunKindReaderImpl`이 다음 목표 대기 중 도전 차례를 기록 유지로 내리게 한다. 긴 휴식은 마지막 러닝 종료로부터 14일 초과로 계산한다(FR-039, FR-040, FR-044) (T045·T022 변경) (android/core/domain/src/main/kotlin/com/learnrun/core/domain/stage/model/TodayRunPlan.kt, android/core/domain/src/main/kotlin/com/learnrun/core/domain/stage/SelectionPolicy.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/stage/usecase/ObserveTodayRunPlan.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/stage/NextRunKindReaderImpl.kt) (S15P31E104-474)
- [x] T123 [US2] "판정 중"을 시작 당시 `journeyKind = REDUCE`(또는 `stage-1.x` RECORD) 도전에만 붙인다. 늘리기 도전에는 붙이지 않는다(Edge Cases, FR-037) (T044 변경) (android/core/data/src/main/kotlin/com/learnrun/core/data/stage/usecase/ObserveTodayRunPlan.kt) (S15P31E104-474)
- [x] T124 [US2] 홈과 `RunSelectionPanel`의 최고 단계 안내·실력 재기 버튼(`MaxStageContent`, `onReassess`)을 "다음 목표 정하기"(`onSetNextGoal`)로 바꾸고, 도전 차례면 다음 목표 정하기를 안내하면서 기록 유지로 시작하게 한다(FR-039, FR-044) (T045 변경) (android/feature/stage/src/main/kotlin/com/learnrun/feature/stage/selection/RunSelectionPanel.kt, android/feature/stage/src/main/kotlin/com/learnrun/feature/stage/home/StageHomeScreen.kt, android/feature/stage/src/main/kotlin/com/learnrun/feature/stage/home/HomeModel.kt, android/feature/stage/src/androidTest/kotlin/com/learnrun/feature/stage/selection/RunSelectionPanelTest.kt) (S15P31E104-474)
- [x] T125 [P] [US2] 샘플 시나리오 `STAGE_REDUCE_PENDING`, `STAGE_EXTEND_COMPLETE_NOT_PASSED`, `STAGE_RESULT_LEVEL_HIGHER`, `STAGE_JOURNEY_COMPLETE`를 추가하고 `STAGE_RECORD_PENDING`·`STAGE_MAX_DURATION`·`STAGE_MAX_LADDER`를 대체한다(stage-interfaces §8) (T046 변경) (android/core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/stage/StageSampleScenarios.kt) (S15P31E104-474)
- [x] T154 [P] [US2] 긴 휴식의 "마지막 러닝"을 FR-040 정의대로 계산하고 테스트한다: 완료한 러닝 전부(기록 도전·기록 유지·인터벌은 `Tracking.completed = true`, 측정·재측정은 유효 측정) 중 가장 늦은 `tracking.endedAt`을 쓰고, 중단한 러닝(`completed = false`)과 무효 측정은 뺀다. 14일 정각은 긴 휴식이 아니고 넘으면 `longBreak = true`다. 완료한 러닝이 측정 하나뿐이면 그 측정이 기준이다(FR-040, research §10) (android/core/data/src/main/kotlin/com/learnrun/core/data/stage/usecase/ObserveTodayRunPlan.kt, android/core/data/src/test/kotlin/com/learnrun/core/data/stage/LongBreakTest.kt) (S15P31E104-474)

2026-11-09 늘리기 판정 거리 정합성(C3):

- [x] T170 [US2] 유지·도전의 같은 통과 기준, 판정 거리의 경사 보정 우선, 0.99 여유와 사다리 목표 유지 결정을 문서에 맞추고 결과 수준 안내·다음 여정 1단계·실패 시나리오를 정리한다 (specs/004-stage-progression/spec.md, specs/004-stage-progression/research.md, specs/004-stage-progression/data-model.md, specs/004-stage-progression/contracts/stage-interfaces.md, specs/004-stage-progression/tasks.md) (T117·T121·T125 변경) (S15P31E104-503)
- [ ] T171 [US2] `ResultLevelRule`과 `DefaultJourneyRules.nextJourney`가 늘리기 판정 거리(`gapDistanceMeters ?: distanceMeters`)를 쓰도록 테스트를 먼저 쓰고 구현한다. 유지·도전 모두 경사 보정값 우선·null이면 실제 거리 사용을 확인하고, 다음 여정은 같은 고정값의 1단계와 다른 고정값의 VDOT 환산이 같은 판정 거리를 쓰는지 검증한다. 사다리 목표 거리는 깎지 않는다 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/stage/DefaultJourneyRules.kt, android/core/domain/src/main/kotlin/com/learnrun/core/domain/stage/ResultLevelRule.kt, android/core/domain/src/test/kotlin/com/learnrun/core/domain/stage/JourneyRulesTest.kt, android/core/domain/src/test/kotlin/com/learnrun/core/domain/stage/ResultLevelRuleTest.kt) (T102·T107·T117·T121 변경) (S15P31E104-503) (2026-11-16 취소, S15P31E104-622)

**Checkpoint**: 009 report만 넣으면 승급·완료 수가 반영되고 다음 러닝 목표가 바뀐다

---

## Phase 5: User Story 3 - 현재보다 낮은 스테이지를 골라 달린다 (Priority: P1) (S15P31E104-127)

**Goal**: 기록 유지 시작 전에 현재 사다리 시작 스테이지부터 현재 스테이지까지 고를 수 있고, 그 선택이 현재 스테이지를 바꾸지 않게 한다.

**Independent Test**: 현재 스테이지 6에서 스테이지 5 기록 유지를 고르면 안내·저장 목표가 스테이지 5 기준, 완료·미달 모두 현재 6 유지, 다음 기본 선택은 6

### Tests for User Story 3

- [x] T047 [P] [US3] 낮은 스테이지 선택 테스트를 golden case에 추가한다: 현재 6 → 범위 1..6·기본 6, 낮은 스테이지에서 기록 도전으로 바꾸면 대상 7, 현재 = 사다리 시작 스테이지면 낮은 스테이지 없음, 범위를 벗어난 `Lower(n)`은 `SELECTION_STALE`(US3-1·5·6, FR-028, FR-029) (android/core/domain/src/test/kotlin/com/learnrun/core/domain/stage/SelectionPolicyLowerStageTest.kt, shared/stage/stage-rule-cases.json)
- [x] T048 [P] [US3] 낮은 스테이지 run 판정 테스트: 스테이지 5 유지 완료·미달 모두 current 6 유지, 완료면 인정(SC-007, US3-2·3, FR-013) (android/core/domain/src/test/kotlin/com/learnrun/core/domain/stage/LowerStageJudgementTest.kt)

### Implementation for User Story 3

- [x] T049 [US3] `SelectionPolicy`에 `Lower(n)` 해석(`firstStageNumber ≤ n < current`), CHALLENGE 전환 시 Current 정규화, `selectableStages` 계산을 추가한다 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/stage/SelectionPolicy.kt)
- [x] T050 [US3] `RunSelectionPanel`에 스테이지 선택기를 넣고, 이번 선택 스테이지가 현재와 다르면 구분해 보여 준다. 화면을 다시 열면 항상 현재 스테이지가 기본 선택이다(FR-004, FR-029) (android/feature/stage/src/main/kotlin/com/learnrun/feature/stage/selection/RunSelectionPanel.kt)
- [x] T051 [P] [US3] 샘플 시나리오 `STAGE_LOWER_SELECTION`을 추가한다 (android/core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/stage/StageSampleScenarios.kt)

**Checkpoint**: 낮은 스테이지 선택이 기록에만 남고 현재 스테이지는 내려가지 않는다

---

## Phase 6: User Story 4 - 같은 스테이지를 반복하거나 추가로 달린다 (Priority: P2) (S15P31E104-128)

**Goal**: 주간 빈도를 넘긴 추가 러닝과 같은 스테이지 반복을 제한 없이 허용하고, 측정은 완료 수·승급에서 빼며, 세 주 연속 승급이 없으면 낮은 스테이지를 한 번 제안한다.

**Independent Test**: 주 3회 사용자의 네 번째 러닝을 기록 도전 통과로 주입하면 즉시 승급하고 4/3으로 보인다. 측정 기록은 완료 수에 들어가지 않는다

### Tests for User Story 4

- [x] T052 [P] [US4] 추가 러닝·측정 제외 테스트: 네 번째 도전 통과 → 승급·완료 수 4, ASSESSMENT run → `NOT_APPLICABLE`·`stageRunRecognized=false`·guide 미포함, 실패 뒤 추가 도전 통과 → 즉시 승급, 앱 종료로 미완료 → 완료 수·승급 없음(US4-1~4, FR-015~017) (android/core/domain/src/test/kotlin/com/learnrun/core/domain/stage/ExtraRunJudgementTest.kt)
- [x] T053 [P] [US4] 낮은 스테이지 제안 테스트: `current > firstStageNumber`이고 `weekOf(reachedAt)`부터 세 주가 지나 네 번째 주가 시작되면 한 번만 제안, 제안해도 current 그대로(US4-5, FR-014) (android/core/domain/src/test/kotlin/com/learnrun/core/domain/stage/LowerStageSuggestionTest.kt)

### Implementation for User Story 4

- [x] T054 [US4] `JudgementRule`에 ASSESSMENT 분기와 미완료 run 처리를 넣고, guide에는 `stageRunRecognized = true`이고 같은 소속 주인 run만 추가한다 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/stage/JudgementRule.kt)
- [x] T055 [US4] 낮은 스테이지 제안 규칙과 `TodayRunPlan.lowerStageSuggestion`, `MarkLowerStageSuggested()`(guide `lowerStageSuggestedAt` 저장)를 구현한다 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/stage/WeeklyPlanner.kt, android/feature/stage/src/main/kotlin/com/learnrun/feature/stage/usecase/MarkLowerStageSuggested.kt)
- [x] T056 [US4] 스테이지 홈에 N을 넘긴 완료 수(예 4/3) 표시와 "오늘은 낮은 스테이지로 달려 볼까요?" 한 번 안내를 추가한다 (android/feature/stage/src/main/kotlin/com/learnrun/feature/stage/home/StageHomeScreen.kt)

**Checkpoint**: 추가 러닝·반복·측정 제외 규칙이 완료 수와 승급에 맞게 반영된다

---

## Phase 7: User Story 5 - 인터벌을 선택하거나 기록 도전으로 바꾼다 (Priority: P3) (S15P31E104-129)

**Goal**: 기록 유지를 고른 상태에서 인터벌을 고를 수 있게 한다. 기록 도전으로 바꾸면 인터벌을 해제하고, 완료한 인터벌은 기록 유지 1회로 인정하되 승급에는 쓰지 않는다. 인터벌 자동 배치는 하지 않는다.

**Independent Test**: 주 3회 기본 배치는 유지/유지/도전이다. 첫 러닝에서 인터벌을 고른 뒤 기록 도전으로 바꾸면 다음 스테이지 목표가 보이며, 마지막 러닝을 기록 유지로 바꾸면 인터벌을 고를 수 있다. 인터벌 완료는 유지 1회 인정·승급 없음

### Tests for User Story 5

- [x] T057 [P] [US5] `WeeklyPlanner`가 인터벌을 자동 배치하지 않는지 golden case에 추가한다: N=3은 유지/유지/도전이며 사용자가 인터벌을 취소해도 다른 러닝의 기본 종류는 바뀌지 않는다(FR-022) (android/core/domain/src/test/kotlin/com/learnrun/core/domain/stage/WeeklyPlannerIntervalTest.kt, shared/stage/stage-rule-cases.json)
- [x] T058 [P] [US5] 인터벌 선택 테스트: 기록 유지 상태에서만 INTERVAL 가능(기본이 도전인 러닝도 유지로 바꾸면 가능), INTERVAL → CHALLENGE 전환 시 인터벌 정보 해제, `experience = NEW`면 `WALK_RUN`(US5-3·4·6, FR-023, FR-024) (android/core/domain/src/test/kotlin/com/learnrun/core/domain/stage/SelectionPolicyIntervalTest.kt)
- [x] T059 [P] [US5] 인터벌과 낮은 스테이지 테스트: 현재 6에서 INTERVAL·`Lower(5)`를 고르면 선택 스테이지 5, `ResolvedRunTarget.paceRange`(007에 넘길 스테이지 범위)는 스테이지 5 기준, current 6 유지, 이 상태에서 CHALLENGE로 바꾸면 Current로 정규화(FR-028, FR-023) (android/core/domain/src/test/kotlin/com/learnrun/core/domain/stage/SelectionPolicyIntervalLowerStageTest.kt)
- [x] T060 [P] [US5] 인터벌 판정 테스트: 007 완료 조건을 채우면 `NOT_APPLICABLE`·`stageRunRecognized=true`·완료 수 +1, 인터벌 자체 통과로 승급 없음(US5-5, FR-025) (android/core/domain/src/test/kotlin/com/learnrun/core/domain/stage/IntervalJudgementTest.kt)

### Implementation for User Story 5

- [x] T061 [US5] `WeeklyPlanner`의 기본 배치 종류가 사용자 인터벌 선택·취소로 바뀌지 않도록 한다(FR-022) (android/core/domain/src/main/kotlin/com/learnrun/core/domain/stage/WeeklyPlanner.kt)
- [x] T062 [US5] `SelectionPolicy`에 INTERVAL 선택 조건, INTERVAL의 `Lower(n)` 해석(FR-028), CHALLENGE 전환 시 해제, `intervalStyle` 결정을 추가한다 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/stage/SelectionPolicy.kt)
- [x] T063 [US5] `CompletionRule`을 현재 007 저장 계약에 연결한다. `tracking.completed`를 우선하고 없으면 저장된 `intervalSummary.completed`를 읽는다. 둘 다 없으면 판정을 `PENDING`으로 유지하며 구간 목록으로 추정하지 않는다. 실제 007 완료 결과와 Room 판정 연결을 검증한다 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/stage/CompletionRule.kt, android/core/domain/src/main/kotlin/com/learnrun/core/domain/stage/JudgementRule.kt)
- [x] T064 [US5] `RunSelectionPanel`에 인터벌 선택지를 추가하고, 기록 도전으로 바꾸면 인터벌 선택을 지우고 일반 도전 목표를 보여 준다. 인터벌 구성 구역은 005 화면의 007 slot이 맡는다 (android/feature/stage/src/main/kotlin/com/learnrun/feature/stage/selection/RunSelectionPanel.kt)
- [x] T065 [P] [US5] 기록 유지에서 인터벌을 선택하는 샘플 시나리오 `STAGE_INTERVAL_SELECTED`를 추가한다 (android/core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/stage/StageSampleScenarios.kt)

**Checkpoint**: 인터벌 배치·선택·인정 규칙이 004 쪽에서 모두 동작한다

---

## Phase 8: 사다리 교체와 목표 변경 적용 (S15P31E104-130)

**Purpose**: 재측정 교체 예약(003)과 즉시 저장된 프로필 축·목표 변경(002)을 각 경계에서 같은 순서로 적용한다. 기존 AXIS·GOAL 대기 예약과 월요일 주간 빈도 예약도 호환 처리한다. FR-033 예약 유지/취소 판단은 004 `LadderReplacementRule`이 소유하고 003이 호출한다(FR-003, FR-008, FR-032~034, research §8·§9)

- [x] T066 [P] `LadderReplacementRule` 테스트를 golden case에 추가한다: 교체 시작 번호 = 적용 직전 current + 1(스테이지 8·스테이지 9 도전 실패 후 교체 → 9), 시간→거리 변경(최근 통과 22분·3.1km, 현재 6) → 다음 조회·출발 준비에서 스테이지 7 3.1km·003 비율 미적용, 기록 줄이기는 목표 거리 실측 기록 우선·없으면 평균 페이스 × 새 거리, 페이스 범위는 모든 축에서 평균 ±15초/km, 재측정 예약 후 축 변경 → CANCELLED·재선택, 주간 빈도만 변경 → 예약 유지, 유효 재측정 예약이 있으면 목표 변경용 사다리 미생성, 003이 부르는 `checkReservation`과 `prepare` 경로가 같은 판단을 냄 (android/core/domain/src/test/kotlin/com/learnrun/core/domain/stage/LadderReplacementRuleTest.kt, shared/stage/stage-rule-cases.json)
- [x] T067 [P] 사다리 id UUIDv5(`learnrun-stage-ladder`, `userId + 근거 id`) 생성기와 테스트를 만든다 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/stage/LadderIds.kt, android/core/domain/src/test/kotlin/com/learnrun/core/domain/stage/LadderIdsTest.kt)
- [x] T068 [P] 테스트를 먼저 쓴다: 교체 뒤 도착한 이전 사다리 판정은 이전 기록에만 반영하고 새 사다리 번호·목표·current를 바꾸지 않으며, 그 기록의 `Tracking.completed`는 승급 반영 여부와 관계없이 그대로 남는지 `JudgementApplier` Room 테스트로 검사한다(FR-016, FR-031, FR-034) (android/core/data/src/test/kotlin/com/learnrun/core/data/stage/LadderReplacementApplyTest.kt)
- [x] T069 [P] 워치만 경로 테스트를 먼저 쓴다: RESERVED 재측정 예약이 있을 때 005가 워치만으로 넘기며 부른 `prepareStart`(`mode = WATCH`, 휴대폰 run 생성 없음)가 새 사다리 적용·이력 추가·선택 재해석을 하고 새 사다리 기준 snapshot을 돌려준다. 측정 준비와 실패한 호출은 예약을 적용하지 않고, 같은 draft 재호출은 두 번 적용하지 않는다(FR-003, FR-032) (android/core/data/src/test/kotlin/com/learnrun/core/data/stage/WatchOnlyPrepareStartTest.kt)
- [x] T070 `LadderReplacementRule`을 구현한다: 현재 프로필·기존 만기 예약 적용 → 재측정 예약 유지/취소 → 목표 변경 사다리 생성 순서, FR-008 첫 목표 계산과 FR-010 자르기. 예약 유지/취소 판단은 003이 부를 수 있게 `checkReservation`으로 공개한다(FR-033) (android/core/domain/src/main/kotlin/com/learnrun/core/domain/stage/LadderReplacementRule.kt)
- [x] T071 `StageRuleEngineImpl.prepare`에 즉시 저장된 프로필 축·목표 변경, 기존 만기 AXIS·GOAL·주간 빈도 예약 적용과 재측정 예약 검사를 연결하고, 교체 이력(사유 "축·목표 변경")을 남긴다 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/stage/StageRuleEngineImpl.kt)
- [x] T072 `prepareStart`에서 스테이지 러닝 출발이고 RESERVED 재측정 예약이 있으면 새 사다리 적용·이력 추가·선택 재해석을 한 트랜잭션으로 처리한다. 측정 출발이나 취소한 준비로는 적용하지 않는다(FR-003, FR-032) (android/core/data/src/main/kotlin/com/learnrun/core/data/repository/StageRepositoryImpl.kt)
- [x] T073 `prepareStart`에 워치만 경로를 넣는다: `mode = WATCH`이면 휴대폰 run을 만들지 않지만 T070과 같은 RESERVED 교체 적용을 한 트랜잭션으로 하고 snapshot을 돌려준다. 005는 이 snapshot의 목표를 워치로 보내고 013은 그 값으로 시작 조건을 고정한다 (android/core/data/src/main/kotlin/com/learnrun/core/data/repository/StageRepositoryImpl.kt)
- [x] T074 `TodayRunPlan.pendingReplacement`(새 사다리 시작 스테이지·첫 목표·페이스 미리보기)와 `reselectionRequired`를 채운다. 예약 취소 뒤 재선택 안내 화면은 003 US3이 이 값을 읽어 만든다(FR-033) (android/core/data/src/main/kotlin/com/learnrun/core/data/stage/usecase/ObserveTodayRunPlan.kt)
- [x] T075 [P] 샘플 시나리오 `STAGE_GOAL_CHANGE_IMMEDIATE`를 추가한다 (android/core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/stage/StageSampleScenarios.kt)
- [x] T092 002 FR-018과 2026-10-22 사용자 결정에 맞춰 축·목표 즉시 반영 계약을 정리한다. 다음 화면 조회·출발 준비에서 사다리를 맞추고, 진행 중·과거 기록과 이번 주 빈도·기본 배치·완료 수를 보존한다. 주간 빈도는 다음 월요일, 기존 AXIS·GOAL 대기 예약은 effectiveOn 적용을 유지한다. 사다리에 적용한 프로필 목표와 즉시 변경 근거 식별자를 저장해 같은 축의 목표 변경·재시도·복원도 구분한다. 실제 예약 id와 즉시 변경 id를 구분하며, 001 교체 이력·Room·wire·서버 검증과 004 사다리 계약을 하위 호환으로 확장한다. 새 목표 변경 대기 예약을 만들지 않는다 (specs/004-stage-progression/, specs/001-foundation/, android/core/domain/, android/core/data/, server/src/main/java/com/learnrun/stage/, server/src/main/resources/db/migration/)
- [x] T126 [P] `JourneyTransitionRule` 테스트를 먼저 쓰고 golden case의 `replacement-*` 케이스를 바꾼다: 시간 고정 30분 스테이지 6(최근 통과 4.35km, 5km 이상 연속 기록 없음)에서 거리 고정 5km로 바꾸면 줄이기 여정 1단계 38:35(÷ 0.9), 같은 고정값을 해 본 기록이 있으면 VDOT 환산값 그대로, 통과한 도전이 없으면 마지막 적용 측정 사용, 근거 부족이면 `transitionFailure`, 새 고정값에서 1단계 페이스가 걷기 기준보다 느리면 버티기, 새 여정은 `journeyIndex` = 직전 + 1·`firstStageNumber` = 1, 주간 빈도만 바뀌면 여정 유지, WEIGHT로 바꾸면 시간 고정 30분으로 보고 지금 여정이 시간 고정 30분이면 유지, 기존 AXIS·GOAL 대기 예약은 effectiveOn에 적용, 남아 있던 RESERVED 재측정 예약은 CANCELLED로 정리(FR-034, FR-035, FR-042, research §8·§9·§16) (T066 변경) (android/core/domain/src/test/kotlin/com/learnrun/core/domain/stage/JourneyTransitionRuleTest.kt, shared/stage/stage-rule-cases.json) (S15P31E104-475)
- [x] T127 [P] 새 여정 적용 Room 테스트를 먼저 쓴다: 목표 변경 여정을 적용하면 직전 001 `Journey`의 `endedAt`·`endReason`이 채워지고 StageState current = 1·`journeyId` 갱신·교체 이력 reason GOAL_CHANGE가 한 트랜잭션으로 저장되며, 이전 여정의 늦은 통과는 새 여정을 바꾸지 않고 `Tracking.completed`는 그대로 남는다(FR-016, FR-031, FR-034) (T068 변경) (android/core/data/src/test/kotlin/com/learnrun/core/data/stage/LadderReplacementApplyTest.kt) (S15P31E104-475)
- [x] T128 [P] 기존 계정 처리 테스트를 먼저 쓴다: `stage-1.x` 사다리만 있는 계정은 다음 조회에서 마지막 적용 측정으로 `source = LEGACY_RESET`·`journeyIndex = 1` 여정을 "시작" 확인 없이 만들고, 교체 이력은 남기지 않으며, 이전 사다리·판정·XP는 그대로 둔다. 적용 측정이 없으면 `NEEDS_FIRST_ASSESSMENT`다(FR-043, research §15) (android/core/data/src/test/kotlin/com/learnrun/core/data/stage/LegacyResetTest.kt) (S15P31E104-475)
- [x] T129 [P] 워치만 경로 테스트를 바꾼다: RESERVED 예약 적용 대신 목표 변경 여정을 `prepareStart(mode = WATCH)`에서 한 번만 적용하고 새 여정 기준 snapshot(`journeyId`·`journeyKind` 포함)을 돌려준다(FR-003, FR-042) (T069 변경) (android/core/data/src/test/kotlin/com/learnrun/core/data/stage/WatchOnlyPrepareStartTest.kt) (S15P31E104-475)
- [x] T130 `LadderIds`에 다음 목표·목표 변경의 `profileChangeId`(이전 여정 id + 새 축·고정값·최종 목표)와 기존 계정 처리 근거(`"legacy-reset:" + 측정 id`)를 더한다(research §2) (T067 변경) (android/core/domain/src/main/kotlin/com/learnrun/core/domain/stage/LadderIds.kt, android/core/domain/src/test/kotlin/com/learnrun/core/domain/stage/LadderIdsTest.kt) (S15P31E104-475)
- [x] T131 `DefaultLadderReplacementRule`을 `JourneyTransitionRule`로 바꿔 research §8 순서(프로필·기존 만기 예약 → 목표 변경 여정)와 §9 1단계 규칙을 구현한다. 재측정 교체 예약 적용 분기는 지운다. `checkReservation`은 003이 호출을 걷어낼 때까지 남긴다(FR-042) (T070·T093 변경) (android/core/domain/src/main/kotlin/com/learnrun/core/domain/stage/JourneyTransitionRule.kt, android/core/domain/src/main/kotlin/com/learnrun/core/domain/stage/DefaultLadderReplacementRule.kt) (S15P31E104-475)
- [x] T132 `StageRuleEngineImpl.prepare`와 `StagePreparation`이 `StartDecision.newLadder`·`newJourney`로 새 여정을 저장하고 직전 `Journey`를 끝내게 한다. 교체 이력 reason은 GOAL_CHANGE를 쓴다 (T071 변경) (android/core/domain/src/main/kotlin/com/learnrun/core/domain/stage/StageRuleEngineImpl.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/stage/StagePreparation.kt) (S15P31E104-475)
- [x] T133 `prepareStart`에서 RESERVED 재측정 예약을 출발 때 적용하던 흐름을 지우고, 스테이지 출발·워치만 출발 모두 목표 변경 여정 적용과 선택 재해석만 하게 한다. snapshot에 `journeyId`·`journeyKind`를 채운다(FR-003, FR-030, FR-032 삭제) (T072·T073 변경) (android/core/data/src/main/kotlin/com/learnrun/core/data/repository/StageRepositoryImpl.kt) (S15P31E104-475)
- [x] T134 `TodayRunPlan.pendingReplacement`·`reselectionRequired`와 홈의 `reselectionContent` slot, app 모듈의 연결을 지운다(stage-interfaces §2 2.0.0, FR-033 삭제) (T074 변경) (android/core/domain/src/main/kotlin/com/learnrun/core/domain/stage/model/TodayRunPlan.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/stage/usecase/ObserveTodayRunPlan.kt, android/feature/stage/src/main/kotlin/com/learnrun/feature/stage/home/StageHomeScreen.kt, android/app/src/main/kotlin/com/learnrun/app/navigation/LearnRunNavHost.kt) (S15P31E104-475)
- [x] T135 조회·출발 준비에서 `stage-1.x` 사다리만 있는 계정을 감지해 `LEGACY_RESET` 첫 여정을 만들고 StageState를 새 여정 1단계로 바꾼다(FR-043) (android/core/data/src/main/kotlin/com/learnrun/core/data/stage/StagePreparation.kt, android/core/domain/src/main/kotlin/com/learnrun/core/domain/stage/StageRuleEngineImpl.kt) (S15P31E104-475)
- [x] T136 [P] 샘플 시나리오 `STAGE_GOAL_CHANGE_IMMEDIATE`를 시간 고정 30분 스테이지 6 → 거리 고정 5km(1단계 38:35)로 바꾸고 `STAGE_LATE_OLD_LADDER_PASS`를 `STAGE_LATE_OLD_JOURNEY_PASS`로 바꾼다(stage-interfaces §8) (T075·T046 변경) (android/core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/stage/StageSampleScenarios.kt) (S15P31E104-475)
- [x] T155 [P] 다음 목표 정하기 테스트를 먼저 쓴다: `PreviewNextJourney` 기본값은 지금 고정값·최종 목표(버티기를 끝냈으면 프로필 고정값의 늘리기·줄이기, 중간 목표 여정을 끝냈으면 최종 목표를 향한 다음 여정), 30분 여정 마지막 단계를 5.08km로 깨고 최종 목표 6km면 2번째 여정 1단계 5.08km, `measurementId`가 있으면 측정 규칙(× 0.9·버티기 조건), 30단계로 못 닿으면 중간 목표 후보와 기본 선택, 다음 목표 대기가 아니면 `Validation(NOT_AWAITING_NEXT_GOAL)`. `StartNextJourney`는 001 `Journey` 종료·생성, `StageLadder`, StageState, 교체 이력(NEXT_JOURNEY), 바뀐 프로필 값을 한 트랜잭션에 저장하고 1번째 여정 기록·판정·단계 이력은 그대로 둔다(FR-034, FR-039, FR-040, US6-5·6·7) (android/core/data/src/test/kotlin/com/learnrun/core/data/stage/StartNextJourneyTest.kt) (S15P31E104-475)
- [x] T156 `PreviewNextJourney`·`StartNextJourney`를 구현한다. 1단계·단계 수·중간 목표 후보는 `JourneyRules.nextJourney`(긴 휴식 뒤 다시 쟀으면 `firstJourney`)로 구하고, 프로필 저장은 002 프로필 저장소를 쓴다(FR-039, FR-040, stage-interfaces §1) (android/feature/stage/src/main/kotlin/com/learnrun/feature/stage/usecase/PreviewNextJourney.kt, android/feature/stage/src/main/kotlin/com/learnrun/feature/stage/usecase/StartNextJourney.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/repository/StageRepositoryImpl.kt) (S15P31E104-475)
- [x] T157 `NextGoalScreen`(고정값·최종 목표 입력, 1단계·여정 목표·단계 수 미리보기, 중간 목표 선택, "시작")을 만들고 app 모듈이 `onSetNextGoal`·`onReassess`를 연결한다. `longBreak`면 이 화면에서 003 `assessment/reassess`로 실력 재기를 먼저 안내한다. 중간 목표 선택 UI는 003 측정 결과 화면도 같이 쓰므로 `core/designsystem` 공용 컴포넌트로 만들고 상태별 `@Preview`를 붙인다. Figma 노드가 없으면 `docs/design/screens.md`에 적는다. Compose UI test를 같이 쓴다(FR-010, FR-039, FR-040, US6-5·7) (T045 변경) (android/feature/stage/src/main/kotlin/com/learnrun/feature/stage/nextgoal/NextGoalScreen.kt, android/core/designsystem/src/main/kotlin/com/learnrun/core/designsystem/component/JourneyGoalPicker.kt, android/app/src/main/kotlin/com/learnrun/app/navigation/LearnRunNavHost.kt, android/feature/stage/src/androidTest/kotlin/com/learnrun/feature/stage/nextgoal/NextGoalScreenTest.kt) (S15P31E104-475)
- [x] T158 [P] `ReassessmentLevelRule.evaluate(ladder, state, measurement, longestContinuous)`를 테스트와 함께 구현한다: 측정 VDOT(버티기는 쉬지 않고 달린 시간·거리)를 지금 여정 단계 목표와 견줘 채우는 가장 높은 단계로 `AtStage(n)`을 내고 현재 스테이지는 바꾸지 않으며, 1단계보다 낮을 때만 `BelowFirstStage(proposal)`로 측정 기준 새 여정(`firstJourney`)을 제안한다. 수준 계산은 004만 하고 003·011은 결과를 보여 주기만 한다(FR-041, US6-8) (android/core/domain/src/main/kotlin/com/learnrun/core/domain/stage/ReassessmentLevelRule.kt, android/core/domain/src/test/kotlin/com/learnrun/core/domain/stage/ReassessmentLevelRuleTest.kt) (S15P31E104-475)
- [x] T159 여정 중간 재측정의 새 여정 수락을 저장한다: 003이 `LadderReservation`을 APPLIED로 바꾸는 트랜잭션에서 004가 `source = REASSESSMENT` 여정과 001 `Journey` 종료·생성, StageState(`assessmentId` 갱신)·교체 이력(REASSESSMENT)을 함께 쓴다. 받아들이지 않으면 아무것도 저장하지 않는다. Room 테스트를 같이 쓴다(FR-035, FR-041) (android/core/data/src/main/kotlin/com/learnrun/core/data/repository/StageRepositoryImpl.kt, android/core/data/src/test/kotlin/com/learnrun/core/data/stage/ReassessmentJourneyTest.kt) (S15P31E104-475)
- [x] T160 [P] 샘플 시나리오 `STAGE_NEXT_JOURNEY`, `STAGE_NEXT_GOAL_LONG_BREAK`, `STAGE_FIRST_JOURNEY_INTERMEDIATE`를 추가한다(stage-interfaces §8) (android/core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/stage/StageSampleScenarios.kt) (S15P31E104-475)
- [ ] T165 [P] 처음 달려요 예외 제거 테스트를 먼저 쓴다: `firstJourney`·`ReassessmentLevelRule`·`NextJourneyRule`이 `WALK_RUN` 측정도 쉬지 않고 달린 값으로 걷기 판별하고 가장 긴 연속 구간을 요구하지 않는다(FR-036). 공용 golden `journey-rule-first-walk-run-intermediate`·`journey-rule-first-walk-run-requires-longest-continuous`도 같은 규칙으로 바꾼다 (T102·T158 변경) (android/core/domain/src/test/kotlin/com/learnrun/core/domain/stage/, shared/stage/stage-rule-cases.json) (S15P31E104-492)
- [ ] T166 [P] 기존 계정 처리 테스트를 더한다: 마지막 적용 측정이 `WALK_RUN`이고 측정 run의 `maxContinuousMovingMs`·`maxContinuousDistanceMeters`가 비어 있어도 `LEGACY_RESET` 첫 여정을 만들고 `NEEDS_FIRST_ASSESSMENT`를 내지 않는다. 적용 측정이 없거나 무효일 때만 `NEEDS_FIRST_ASSESSMENT`다(spec FR-043, 2026-11-09) (T128 변경) (android/core/data/src/test/kotlin/com/learnrun/core/data/stage/LegacyResetTest.kt) (S15P31E104-492)
- [ ] T167 `longestContinuous: ContinuousSegment?` 인자를 지운다. `JourneyRules.firstJourney`, `ReassessmentLevelRule.evaluate`, `StageRuleEngine.createInitialLadder`, 001 `StageRepository.selectLadder`, `ReassessmentJourneyRepository.acceptReassessmentJourney`와 대역(`FakeJourneyRules`·`InMemoryStageRepository`)에서 빼고, 버티기 1단계는 모든 측정에서 `MeasurementResult`의 쉬지 않고 달린 값으로 계산한다. `ContinuousSegment`를 더 쓰는 곳이 없으면 같이 지운다(stage-interfaces §5·§6, 001 android-interfaces) (T107·T152·T158·T159 변경) (android/core/domain/src/main/kotlin/com/learnrun/core/domain/stage/DefaultJourneyRules.kt, android/core/domain/src/main/kotlin/com/learnrun/core/domain/stage/ReassessmentLevelRule.kt, android/core/domain/src/main/kotlin/com/learnrun/core/domain/stage/ReassessmentJourney.kt, android/core/domain/src/main/kotlin/com/learnrun/core/domain/stage/StageRuleEngineImpl.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/repository/StageRepositoryImpl.kt, android/core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/) (S15P31E104-492)
- [ ] T168 기존 계정 처리(`StageRuleEngineImpl.legacyReset`)와 긴 휴식 뒤 다음 여정(`NextJourneyRule`)에서 측정 run의 최대 연속 이동 값을 읽던 분기를 지우고 측정 결과 값으로 첫 여정을 만든다. 이 값이 없다는 이유로 `NEEDS_FIRST_ASSESSMENT`를 내지 않는다(spec FR-043, 2026-11-09) (T135·T156 변경) (android/core/domain/src/main/kotlin/com/learnrun/core/domain/stage/StageRuleEngineImpl.kt, android/core/domain/src/main/kotlin/com/learnrun/core/domain/stage/NextJourney.kt) (S15P31E104-492)
- [ ] T169 [P] 샘플 시나리오 `STAGE_FIRST_JOURNEY_INTERMEDIATE`를 "쉬지 않고 달린 시간 3분(걷기 기준보다 느린 측정), 30분 고정"으로 바꾸고 처음 달려요 최장 연속 구간 입력을 뺀다(stage-interfaces §8) (T160 변경) (android/core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/stage/StageSampleScenarios.kt) (S15P31E104-492)

**Checkpoint**: 재측정·목표 변경 교체가 번호를 이어 붙이고 이전 기록을 덮어쓰지 않으며, 워치만 출발도 같은 교체를 적용한다

---

## Phase 9: 서버 동기화와 규칙 검증 (S15P31E104-131)

**Purpose**: 사다리·주간 안내 복원 endpoint 4개와 서버 측 규칙 검증(research §11, contracts/stage-api.yaml)

- [x] T076 [P] 서버 규칙이 같은 golden case 파일로 phone과 같은 결과를 내는지 검사하는 테스트를 쓴다 (server/src/test/java/com/learnrun/stage/rule/StageRuleGoldenCaseTest.java)
- [x] T077 [P] 계약 테스트: 응답이 `stage-api.yaml`과 일치하는지 검사한다 (server/src/test/java/com/learnrun/stage/StageApiContractTest.java)
- [x] T078 [P] Testcontainers 테스트: 사다리 같은 id·같은 내용 → DUPLICATE, 다른 내용 → CONFLICT, 교체 `firstStageNumber ≠ 직전 current + 1` → 422 `STAGE_RULE_VIOLATION`, guide runId 집합 두 번 → 합집합, 서버에 없는 run → `REJECTED(RUN_NOT_SYNCED)` (server/src/test/java/com/learnrun/stage/StageSyncIntegrationTest.java)
- [x] T079 서버 규칙(시작 번호, `ruleVersion`·사다리별 스테이지 30과 수치 상한을 반영한 `maxStageNumber` 재계산, `promotionApplied` judgement가 같은 사다리·`challengeStageNumber = 이전 current + 1`인지, guide run의 계정·소속 주·인정 여부)을 구현한다 (server/src/main/java/com/learnrun/stage/rule/StageRuleValidator.java)
- [x] T080 `GET /me/stage-ladders`, `POST /me/stage-ladders:sync` controller·service·repository를 구현한다 (server/src/main/java/com/learnrun/stage/ladder/)
- [x] T081 `GET /me/weekly-run-guides`, `POST /me/weekly-run-guides:sync`를 구현한다. N·`slotKinds`·`axis`는 먼저 저장된 값을 유지한다 (server/src/main/java/com/learnrun/stage/weekly/)
- [x] T082 001 `foundation:sync`·`runs:sync` judgement 처리에 `StageRuleValidator`를 연결해 임의 승급을 422로 거절한다 (server/src/main/java/com/learnrun/stage/rule/StageSyncValidationHook.java)
- [x] T083 Android `StageApi` Retrofit·DTO와 FakeStageApi를 만든다 (android/core/data/src/main/kotlin/com/learnrun/core/data/stage/remote/StageApi.kt, android/core/data/src/fake/kotlin/com/learnrun/core/data/stage/remote/FakeStageApi.kt)
- [x] T084 001 outbox·sync worker에서 참조 run·측정·선택 전 예약을 먼저 준비하고, 사다리 → 적용 foundation 및 판정 runs → 승급 foundation → weekly guides 의존 순서로 004 항목을 올린다. 이후 로그인 복원 때 사다리·guide를 내려받아 Room에 병합한다. CONFLICT면 서버 값을 받는다 (android/core/data/src/main/kotlin/com/learnrun/core/data/stage/remote/StageSyncHandler.kt)
- [x] T098 [US2] 서버 N+M 승급 허용(FR-012·FR-031): current + 1 고정과 한 단계 승급 제한을 없애고 판정 시점 현재보다 높은 대상의 늦은 통과를 받는다 (T079·T082 변경) (S15P31E104-444)
- [x] T137 [P] 서버 golden case 테스트가 `stage-2.0.0` 케이스(VDOT, 칸 나누기, 버티기, 첫 여정·다음 여정·목표 변경 1단계)를 phone과 같은 결과로 내는지 검사하게 바꾼다 (T076 변경) (server/src/test/java/com/learnrun/stage/rule/StageRuleGoldenCaseTest.java) (S15P31E104-476)
- [x] T138 [P] 계약 테스트를 `stage-api.yaml` 2.0.0(여정 필드, `LadderSource`의 NEXT_JOURNEY·LEGACY_RESET, `stage-1.x` 사다리는 여정 필드 null)에 맞춘다 (T077 변경) (server/src/test/java/com/learnrun/stage/StageApiContractTest.java) (S15P31E104-476)
- [x] T139 [P] Testcontainers 테스트를 바꾼다: `journeyIndex ≠ 직전 + 1`·`firstStageNumber ≠ 1`·`firstGap`/`maxStageNumber`/`journeyGoal` 불일치·축 RECORD·종류와 축 조합 오류 → 422 `STAGE_RULE_VIOLATION`, `challengeStageNumber > maxStageNumber`인 승급 → 422, 늘리기 도전 통과인데 고정 시간 안 거리 < 목표 거리 → 422, 교체 번호 이어 붙이기 검사(`firstStageNumber = 직전 current + 1`) 케이스는 삭제(research §11) 001 Phase 2가 `[1.6.0-보류]`로 뺀 재측정 사다리 교체 전제 테스트 5건(`StageCanonicalSyncIntegrationTest` 4건·`StageSyncIntegrationTest` 1건)도 여정 전환으로 다시 살린다. (T078 변경) (server/src/test/java/com/learnrun/stage/StageSyncIntegrationTest.java) (S15P31E104-476)
- [x] T140 서버 Flyway migration으로 `stage_ladders`에 여정 열(`journey_id`, `journey_index`, `kind`, `fixed_duration_ms`, `final_target_distance_meters`, `final_target_record_ms`, `journey_goal`, `intermediate_goal`, `previous_ladder_id`, `start_vdot`, `first_gap`)을 더하고 `source` 값에 NEXT_JOURNEY·LEGACY_RESET을 허용한다. 파일은 001 T226 `V45__contract_1_6_0_journey.sql` 다음인 `V46`이다 (T018 변경) (server/src/main/resources/db/migration/V46__stage_ladders_journey.sql) (S15P31E104-476)
- [x] T141 `StageRules`·`StageRuleValidator`를 `stage-2.0.0`으로 바꾼다: VDOT·칸 계산 Java 구현, 여정 생성 검증(`firstStageNumber = 1`, `journeyIndex`, 첫 칸·단계 수·여정 목표 재계산, source별 근거 id), 승급 대상 ≤ `maxStageNumber`, 늘리기 통과의 고정 시간 안 거리 일치, 같은 여정 판단을 `journeyId`로. `stage-1.x` 사다리는 기존 규칙으로 읽기만 한다(FR-007, FR-010, FR-034, FR-037, research §11) (T079·T094·T098 변경) (server/src/main/java/com/learnrun/stage/rule/StageRules.java, server/src/main/java/com/learnrun/stage/rule/StageRuleValidator.java) (S15P31E104-476)
- [x] T142 서버 `StageLadder`·`StageLadderCreate`·service에 여정 필드를 더하고 GET이 `stage-1.x` 사다리를 여정 필드 null로 돌려주게 한다 (T080 변경) (server/src/main/java/com/learnrun/stage/ladder/) (S15P31E104-476)
- [x] T143 Android `StageApi` DTO·매핑과 `FakeStageApi`에 여정 필드를 더한다 (T083 변경) (android/core/data/src/main/kotlin/com/learnrun/core/data/stage/remote/StageDtos.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/stage/remote/StageMapping.kt, android/core/data/src/fake/kotlin/com/learnrun/core/data/stage/remote/FakeStageApi.kt) (S15P31E104-476)
- [x] T144 `StageSyncHandler`가 여정 → foundation(`Journey`·StageState·예약·이력) → runs judgement → weekly guides 순서로 올리고, 복원 때 `Journey`와 사다리를 함께 병합하게 한다(data-model §5, stage-api.yaml) (T084 변경) (android/core/data/src/main/kotlin/com/learnrun/core/data/stage/remote/StageSyncHandler.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/stage/remote/StageRestore.kt) (S15P31E104-476)
- [x] T161 서버 `Axis.stageAxis()`와 `StageRuleValidator`의 `PROFILE_GOAL_SNAPSHOT` 비교를 002 `ProfileStageTarget`과 같은 매핑으로 바꾼다: 이어 달리는 시간 → 시간 고정, 달리는 거리 → 거리 고정, 기록 줄이기 → 거리 고정 + 목표 기록, WEIGHT → 시간 고정 30분, 값이 비면 30분/5km. 스테이지 축 RECORD는 새로 받지 않는다(용어와 기본 규칙, FR-042) (T094 변경) (server/src/main/java/com/learnrun/shared/model/Axis.java, server/src/main/java/com/learnrun/stage/rule/StageRuleValidator.java) (S15P31E104-476)
- [x] T162 [P] 서버 테스트를 더한다: 세계 기록 기준 Java 구현이 T148 golden case와 같은 값을 내고, `intermediateGoal = true`인 `journeyGoal`이 30단계 안에 닿는 범위 밖이면 422, `ruleVersion`이 `stage-1.x`인 사다리 생성은 배포 첫날부터 422 `STAGE_RULE_VIOLATION`, T161 매핑으로 `PROFILE_GOAL_SNAPSHOT`을 비교하는지 본다(FR-010, FR-042, research §11·§17) (server/src/test/java/com/learnrun/stage/rule/StageRuleGoldenCaseTest.java, server/src/test/java/com/learnrun/stage/StageSyncIntegrationTest.java) (S15P31E104-476)
- [x] T163 서버 `WorldRecordLimit`(T149와 같은 표·log 보간)을 `stage/rule`에 두고 `StageRuleValidator`가 목표 기록·목표 거리 범위와 사용자가 고른 중간 목표(30단계 안에 닿는 범위인지)를 검사하게 한다. 002 `GoalInputPolicy`가 같은 클래스를 쓰도록 공개한다(FR-010, research §11·§17) (server/src/main/java/com/learnrun/stage/rule/WorldRecordLimit.java, server/src/main/java/com/learnrun/stage/rule/StageRuleValidator.java) (S15P31E104-476)
- [x] T164 [P] Android `StageSyncContractTest`를 stage-api 2.0.0 여정 필드와 `stage-1.x` 사다리의 null 여정 필드 복원에 맞춘다(FR-026, FR-034) (T083 변경) (android/core/data/src/testFake/kotlin/com/learnrun/core/data/stage/remote/StageSyncContractTest.kt) (S15P31E104-476)

**Checkpoint**: 두 기기·재설치에서 사다리와 주간 안내가 복원되고 서버가 규칙 위반을 거절한다

---

## Phase 10: Polish & Cross-Cutting Concerns (S15P31E104-132)

**Purpose**: 재현성 검증, 실제 연동, quickstart 확인

- [x] T085 [P] `StageReplayPropertyTest`: seed 고정 무작위 이벤트 열 1,000개를 두 번 적용한 최종 상태가 100% 같고 같은 판정을 끼워 넣어도 current가 더 오르지 않음(SC-005, FR-026) (android/core/domain/src/test/kotlin/com/learnrun/core/domain/stage/StageReplayPropertyTest.kt)
- [x] T086 [P] 월요일·시간대 경계 Room 테스트: 일요일 23:50 출발·월요일 00:20 종료한 도전 통과는 지난주 완료 수·판정 시각 승급, 수요일 빈도 3→4 변경은 다음 월요일 N=4, 시간대 변경 후 저장된 소속 주 유지(quickstart §4) (android/core/data/src/test/kotlin/com/learnrun/core/data/stage/WeekBoundaryTest.kt)
- [x] T087 debug 메뉴에 Clock 조작(다음 월요일, 시간대 변경)을 추가해 quickstart §3·§4 화면 시나리오를 수동으로 돌릴 수 있게 한다 (android/core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/stage/StageDebugClockActions.kt)
- [x] T088 007 `IntervalPolicy.finalize`, 006의 실제 종료·`Tracking.completed` 저장, 009의 실제 report 저장을 Room과 `JudgementApplier` 자동 관찰에 연결해 검증한다 (android/app/src/testDebug/kotlin/com/learnrun/app/stage/StageCompletionIntegrationTest.kt)
- [x] T089 스테이지 홈 첫 프레임 300ms, report 저장 뒤 1초 안 화면 반영을 측정하고 기준을 넘으면 쿼리·인덱스를 손본다 (android/core/data/src/main/kotlin/com/learnrun/core/data/stage/room/)
- [x] T090 quickstart.md 1~4절을 처음부터 끝까지 실행하고 절별 결과(통과·실패·메모)를 `verification.md`에 기록한다 (specs/004-stage-progression/verification.md)
- [x] T091 최신 dev의 새 홈 화면(!243)에서 첫 프레임이 300ms를 넘는 원인(첫 프레임 CPU 270~350ms, 측정 구간 내 계속 다시 그림)을 줄이고, 새 홈에 맞지 않게 된 `StageHomeScreenTest` 6건·`RunSelectionPanelTest` 2건을 정비해 `StageBenchmark.firstFrame`과 `:feature:stage:connectedDebugAndroidTest`를 통과시킨다(T089 후속, verification.md "최신 dev 병합 후") (android/feature/stage/src/main/kotlin/com/learnrun/feature/stage/home/StageHomeScreen.kt) (S15P31E104-345)

2026-10-29 체중 줄이기 목표를 이어 달리는 시간 사다리로 연결: 프로필은 `axis=WEIGHT`·`goal={WEIGHT, targetWeightKg?, periodWeeks?}`를 그대로 저장하고, 프로필 → 스테이지 경계에서만 003 `ProfileStageTarget`으로 목표 없는 DURATION 사다리로 해석한다. 스테이지 안의 WEIGHT 축 금지 불변식과 `weight-ladder-is-rejected` golden은 유지한다.

- [x] T093 `DefaultLadderReplacementRule`이 프로필 축·목표·목표 거리를 `ProfileStageTarget`으로 읽게 한다. 목표 시간이 있던 DURATION 사용자가 WEIGHT로 바꾸면 목표 없는 시간 사다리로 GOAL_CHANGE 교체하고, 목표 없는 DURATION↔WEIGHT는 교체하지 않는다(T070 변경) (android/core/domain/src/main/kotlin/com/learnrun/core/domain/stage/DefaultLadderReplacementRule.kt, android/core/domain/src/test/kotlin/com/learnrun/core/domain/stage/LadderReplacementRuleTest.kt) (S15P31E104-345)
- [x] T094 서버 `Axis.stageAxis()`를 추가하고 `StageRuleValidator`의 `PROFILE_GOAL_SNAPSHOT` 비교에서 프로필 행을 같은 매핑으로 읽는다. 사다리·guide의 WEIGHT 축 거절은 그대로 둔다(T079 변경) (server/src/main/java/com/learnrun/shared/model/Axis.java, server/src/main/java/com/learnrun/stage/rule/StageRuleValidator.java) (S15P31E104-345)
- [x] T095 `ObserveTodayRunPlan`의 홈 준비 조건에서 WEIGHT 제외를 없애고, `prepareStart`가 만드는 시작 snapshot의 축·목표 거리를 `ProfileStageTarget` 값으로 쓴다(T074·T072 변경) (android/core/data/src/main/kotlin/com/learnrun/core/data/stage/usecase/ObserveTodayRunPlan.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/repository/StageRepositoryImpl.kt) (S15P31E104-345)
- [x] T096 001·004 spec·data-model·contracts의 "체중 목표는 후속 설계" 문구를 이 결정으로 바꾼다 (specs/001-foundation/, specs/004-stage-progression/) (S15P31E104-345)

2026-11-06 스테이지 규칙 개편 마무리:

- [x] T145 [P] `StageReplayPropertyTest` 이벤트 열에 다음 목표 대기·목표 변경 여정·늦게 온 이전 여정 판정을 넣고, 두 번 적용한 최종 여정·현재 스테이지가 100% 같으며 같은 입력·같은 규칙 버전이면 같은 단계 목표가 나오는지 확인한다(SC-005, FR-026) (T085 변경) (android/core/domain/src/test/kotlin/com/learnrun/core/domain/stage/StageReplayPropertyTest.kt) (S15P31E104-477)
- [ ] T146 003이 `JourneyRules`·`ReassessmentLevelRule`로 옮긴 뒤 `LadderRules`·`DefaultLadderRules`·`LadderReplacementRule.checkReservation`·`ReplacementDecision`의 교체 예약 필드와 관련 테스트를 지운다(stage-interfaces 2.0.0) (T012·T070 변경) (android/core/domain/src/main/kotlin/com/learnrun/core/domain/stage/) (S15P31E104-477)
- [ ] T147 quickstart.md를 2.0.0 시나리오(첫 여정 늘리기·줄이기·버티기, 다음 목표 대기, 목표 변경 여정, 기존 계정 처리)로 고친 뒤 처음부터 끝까지 실행하고 결과를 `verification.md`에 기록한다 (T090 변경) (specs/004-stage-progression/quickstart.md, specs/004-stage-progression/verification.md) (S15P31E104-477)

---

## Dependencies & Execution Order

### Phase Dependencies

- **2026-11-09 판정 거리 통일(T171)**: (2026-11-16 취소, S15P31E104-622: 실제 거리만 쓰므로 할 일이 없다.) 001 1.7.0의 `Report.fixedTimeDistanceMeasurement.gapDistanceMeters` 선택 필드가 먼저 필요하다. 009 FR-043의 판정·거리 저장과 같은 거리 정의를 쓰며, 004는 통과를 다시 계산하지 않는다.

- **001 선행**: 001 Setup·Foundational(모노레포, Room DB·outbox, 001 엔티티와 port, `SampleRunGenerator`·debug 메뉴, `LearnRunNavHost`, 서버 공통 패키지·Flyway)이 끝나야 Phase 1을 시작한다.
- **Setup (Phase 1)** → **Foundational (Phase 2)** → User Story phase. Foundational이 끝나기 전에는 User Story를 시작하지 않는다. `WeeklyPlanner` 기본 배치(T013·T014)는 `createInitialLadder`(T020)가 첫 주 guide를 만들 때 필요해 Foundational에 둔다. 011·012가 읽는 주간 진행 port(T021·T022)도 guide 저장소 뒤 Foundational에서 만든다.
- **US1 (Phase 3)**: Foundational 뒤. `prepareStart`·`SelectionPolicy` 기본형을 만들어 이후 스토리가 쓴다.
- **US2 (Phase 4)**: Foundational 뒤 시작 가능. 화면 확인(T044·T045)은 US1의 `ObserveTodayRunPlan`·`RunSelectionPanel`이 있어야 한다.
- **US3 (Phase 5)**: US1의 `SelectionPolicy`·`RunSelectionPanel` 뒤.
- **US4 (Phase 6)**: US2의 `JudgementRule` 뒤.
- **US5 (Phase 7)**: US1의 `SelectionPolicy`, US2의 `CompletionRule`, US3의 `Lower(n)` 해석(T049) 뒤.
- **사다리 교체 (Phase 8)**: US1(`prepare`·`prepareStart`)과 US2(`JudgementApplier`) 뒤. 003 재측정 교체를 실제로 붙이려면 이 phase가 필요하다.
- **서버 동기화 (Phase 9)**: Foundational 뒤 서버 task(T076~T082)는 Android 작업과 병렬로 할 수 있다. T082는 US2·Phase 8 뒤.
- **Polish (Phase 10)**: 모든 phase 뒤.
- **2026-11-06 개편(T100~T147)**: 001 1.6.0(`Journey`, `JourneyKind`, `Tracking.maxContinuousDistanceMeters`, `Report.fixedTimeDistanceMeasurement`)이 먼저 들어와야 한다. 순서는 T103·T104 → T105 → T106 → T107 → T108·T109, 그 뒤 Phase 3(T113·T114)·Phase 4(T119~T124)·Phase 8(T130~T135)을 진행한다. 서버 T140~T142는 T106 뒤 Android와 병렬로 할 수 있고, T144는 T143과 001 `Journey` 동기화 뒤다. T146은 003이 `JourneyRules`로 옮긴 뒤, T147은 마지막이다.
- **2026-11-09 처음 달려요 측정 변경(T165~T169)**: 003 spec FR-001·FR-013 변경을 따른다. T165·T166 테스트 → T168 기존 계정·다음 여정 → T167 인자 제거 → T169 순서다. T168은 인자를 남긴 채 쓰지 않게만 바꿔 003 코드 없이 먼저 머지할 수 있다(예전 규칙 계정이 첫 측정 화면에 갇히는 버그를 먼저 고친다). T167은 003 T139(`longestContinuous` 전달 제거)와 같은 MR에 넣거나 003 쪽을 먼저 머지해야 컴파일된다.
- **2026-11-06 개편 보강(T148~T164)**: T148·T149는 T103·T104 뒤, T106·T107 앞이다(단계 끝내기와 `clampToLimits`가 세계 기록 기준을 쓴다). T151·T152는 T107·T108 뒤이고, 003이 붙이려면 001 `selectLadder`에 `journeyGoal` 인자가 있어야 한다. T155~T157은 T122·T124 뒤, T159는 T158과 003 재측정 결과 화면 뒤다. 서버 T161~T163은 T141과 같이 하고, 1.6.0 서버와 앱은 함께 배포한다.

### 다른 spec과의 관계

- 002: 설정에서 바꾼 축·목표 값은 바로 프로필에 쓰이고(002 FR-018 개정), 주간 빈도만 001 목표 변경 예약으로 온다. 축·목표 변경은 T092의 사용자 결정대로 다음 조회·출발 준비에서 반영한다.
- 003: 첫 측정 선택 확정 때 001 `StageRepository.selectLadder`를 호출하고, 그 구현이 004 `createInitialLadder`(T020)로 사다리·도전 목표·첫 주 guide를 받아 저장한다. 추천 계산에는 `LadderRules`(T012)를 읽는다. 재측정 예약은 003이 만들고, "지금 스테이지 유지" 취소와 무효 측정·미선택 결과 무시도 003이 한다. 축·목표 불일치에 따른 예약 유지/취소 판단(FR-033)은 003이 004 `LadderReplacementRule.checkReservation`(T070)을 호출해 얻는다. 예약 적용(사다리 교체)은 004 `prepareStart`(T072·T073)가 하고, 취소 뒤 재선택 안내 UI는 003 US3이 만든다. 잠금 화면 내용은 003 `StageLockedContent`이고 004는 slot으로 넣기만 한다(T033·T035). 003 없이 `core/fixtures` 샘플로 검증한다.
- 005: `ObserveTodayRunPlan`(core/data), `ResolveRunSelection`(core/domain), `RunSelectionPanel`(app 모듈이 005 화면 slot에 꽂음), `prepareStart` 오류 코드를 쓴다. 워치만으로 넘길 때도 `prepareStart`를 불러 교체가 적용된 목표를 보낸다(T073).
- 006·013: `prepareStart` snapshot을 001 시작 조건으로 저장한다. 완료 여부는 006이 001 계약 1.1.0 `Tracking.completed`(006 FR-039)에 쓰고 `CompletionRule`이 읽는다.
- 007: `IntervalPolicy.finalize`가 요약과 `Tracking.completed`를 저장한다. 실제 Room·자동 판정 연결은 T088.
- 009: `report.passed`를 쓰기만 한다. 004는 다시 계산하지 않는다(FR-011). 도전 추천은 선택 자격과 무관하다(T039).
- 011·012: 011은 `WeeklyRunGuideRepository.observeWeeklyGuide`, 012는 `WeeklyProgressReader`·`NextRunKindReader`(T022)와 run 판정 영역을 읽는다. 012 XP는 `Tracking.completed`와 종류로 판단하고 통과 보너스만 `promotionApplied`를 본다.

### 001 계약 1.1.0과 남은 개정 후보 (research §12)

004는 001의 기존 엔티티 의미를 재정의하지 않는다. T092에서는 예약 없는 목표 변경을 저장하기 위해 교체 이력에 선택 필드와 대응 검증·매핑만 하위 호환으로 추가한다. 나머지는 아래 1.1.0 항목을 전제로 구현한다.

- `StageState.challengeGoal` nullable: 최고 스테이지에서 null로 둔다(T045).
- 스테이지 축은 DURATION·DISTANCE·RECORD만 허용한다. 체중 목표용 `Goal`은 프로필에 남고 사다리 목표로 쓰지 않는다(T011).
- `Tracking.completed`: `CompletionRule`은 이 값을 읽고 없을 때만 계산한다(T040).

1.1.0에 들어가지 않아 남은 후보:

- 001 data-model에 기록 유지·인터벌의 `judgementStatus = NOT_APPLICABLE` 명시 필요(T041).
- 001 `FoundationMutation`에 사다리·주간 안내 자리가 없어 004 전용 endpoint를 쓴다(Phase 9).

### Within Each User Story

- 테스트를 먼저 쓰고 실패를 확인한 뒤 구현한다.
- domain 규칙 → data(Room·repository) → use case → 화면 순서로 간다.
- 체크박스 하나를 끝내면 바로 커밋하고 `[x]`를 표시한다.

## Parallel Example: Phase 2 Foundational

```text
T005 사다리 모델           (model/StageLadder.kt)
T006 주간·선택 모델        (model/)
T007 golden case 로더      (test/GoldenCases.kt)
T015 사다리 Room 엔티티    (data/stage/room/StageLadder*)
T016 주간 안내 Room 엔티티 (data/stage/room/WeeklyRunGuide*, StageRuleCursorEntity)
T018 서버 Flyway           (server/src/main/resources/db/migration/)
```

## Parallel Example: User Story 2 테스트

```text
T036 CompletionRuleTest
T037 JudgementRuleTest + golden case
T038 JudgementApplierTest
T039 ChallengeRecommendationIndependenceTest
```

## Implementation Strategy

### MVP First (User Story 1)

1. Phase 1 Setup → Phase 2 Foundational
2. Phase 3 US1: 스테이지 홈·선택 패널·`prepareStart`
3. 멈추고 확인: `STAGE_WEEK_3X_FRESH`로 SC-001과 US1 Independent Test 통과. 005가 이 시점부터 시작 화면을 붙일 수 있다

### Incremental Delivery

1. US1 → US2(승급, SC-003) → US3(낮은 스테이지, SC-007)까지가 P1 묶음이다
2. US4(추가 러닝·측정 제외) → US5(인터벌)
3. Phase 8 사다리 교체는 003 재측정이 붙기 전에 끝낸다
4. Phase 9 서버 동기화는 서버 담당이 Phase 2 뒤부터 병렬로 진행한다
5. Phase 10에서 SC-005 property 테스트와 quickstart 전체를 돌린다
