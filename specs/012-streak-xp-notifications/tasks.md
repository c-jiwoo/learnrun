Epic: S15P31E104-241

# Tasks: 꾸준히 이어 가기 — 연속 기록·XP·알림

**Input**: `specs/012-streak-xp-notifications/`의 spec.md, plan.md, research.md, data-model.md, contracts/, quickstart.md

**Prerequisites**: 001 Setup·Foundational 완료(Gradle·서버 프로젝트, Room·outbox·`SyncCoordinator`, profile 알림 시간·요일, `PermissionStateProvider`, `CoachPhraseRuleChecker`, `SampleRunGenerator`, 001 계약 1.1.0의 `Tracking.completed`), 004 `StageHomeScreen`

**Tests**: SC-001(XP 100%·미완료 0건), SC-002(연속 기록 기대값 100% 일치), SC-003(한 기기 하루 두 번 0건)이 자동 검증을 요구하므로 `XpRules`·`StreakCalculator`·`ReminderPlanner`·`LookbackFinder`·`ReminderPreviewBuilder` 순수 단위 테스트(주입 Clock·ZoneId), 앱·서버 XP 계약 테스트, Testcontainers, Robolectric 알람 테스트, Compose UI test를 넣는다. 테스트 task는 같은 phase의 구현 task보다 앞에 둔다.

**개정**: 2026-10-22 clarify(FR-007 즉시 증가, FR-018 돌아보기 별도 경로 제거, FR-021 미리보기, FR-025 홈 표시·목표 달성 카드, FR-026 알림 기기 하나)와 plan 개정(FCM 제거, research R13·R17·R18)에 맞춰 다시 썼다. 시작한 task가 없어 번호를 새로 매겼다.

## Format: `[ID] [P?] [Story] Description`

- **[P]**: 다른 파일을 건드리고 앞 task에 의존하지 않아 병렬로 할 수 있다
- **[Story]**: User Story phase의 task에만 붙인다(US1~US4)
- 경로는 001 plan의 monorepo 구조와 012 plan의 Project Structure를 따른다

---

## Phase 1: Setup (S15P31E104-242)

**Purpose**: 012 기능 모듈과 서버 package 뼈대만 만든다. 저장소 전체 초기화는 001이 맡는다.

- [x] T001 `android/feature/engagement` 모듈을 만들고 `android/settings.gradle.kts`에 등록, `core:domain`·`core:designsystem` 의존성 추가(feature 모듈은 `core:data`를 직접 참조하지 않는 레포 규칙을 따름), `gradle.lockfile` 생성 (android/feature/engagement/build.gradle.kts)
- [x] T002 [P] 서버 `engagement` package 하위 구조(xp·streak·notification·api) 생성 (server/src/main/java/com/learnrun/engagement/)
- [x] T003 [P] XP 표 단일 원본 작성: version `1.0.0`, 유지·도전·인터벌·측정 완료 10, 통과 보너스 10 (shared/engagement/xp-rules.json)
- [x] T083 (T001 변경) 테스트가 아직 없는 `feature:engagement`에서 Gradle이 `failOnNoDiscoveredTests`로 CI 단위 테스트를 실패시켜 끈다(011 `feature:records`와 같다) (android/feature/engagement/build.gradle.kts)
- [x] T085 (T001 변경) dev의 011이 공용 모듈에 paging을 더해 `feature:engagement` lockfile이 맞지 않아 Jenkins가 의존성 해석에 실패한다. `--write-locks`로 lockfile을 다시 만든다 (android/feature/engagement/gradle.lockfile)

---

## Phase 2: Foundational (S15P31E104-243)

**Purpose**: 모든 User Story가 기다리는 도메인 모델, 저장 구조, 004 port fake, API 껍데기

**⚠️ CRITICAL**: 이 phase가 끝나야 User Story 작업을 시작한다

- [x] T004 [P] 도메인 모델 작성: `XpAward`·`XpLine`·`XpReason`, `StreakWeek`·`StreakState`(`goalCardShownWeek` 포함)·`StreakSummary`(`thisWeekSuccess`·`goalCardPending` 포함), `NotificationSettings`·`NotificationSettingsView`(`preview` 포함), `ReminderSchedule`·`ReminderLog`·`ReminderOutcome`(`SKIPPED_NOT_SELECTED_DAY` 포함), `LookbackItem`(targetRunId 없음), `ReminderPreview`, `EvaluateReason` (android/core/domain/src/main/kotlin/com/learnrun/core/domain/engagement/)
- [x] T005 [P] 012 제공 port interface 작성: `XpRepository`, `StreakRepository`(`markGoalCardShown(week)` 포함), `NotificationSettingsRepository`(`save(enabled, time, days)`, `refreshFromServer()`), `ReminderScheduler` (android/core/domain/src/main/kotlin/com/learnrun/core/domain/engagement/EngagementRepository.kt)
- [x] T006 [P] 004에서 읽는 port `WeeklyProgressReader`·`NextRunKindReader`의 fake 작성(주별 인정 run·빈도 이력·첫 주·날짜별 기본 종류를 고정값으로 주입) (android/core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/engagement/FakeWeeklyProgressReader.kt)
- [x] T007 Room 엔티티·DAO 작성(`xp_awards`, `streak_weeks`, `streak_state`(`goal_card_shown_week` 포함), `notification_settings`, `reminder_schedule`, `reminder_logs`(PK userId·deviceId·localDate·firedAt), `run_arrivals`), 001 Room database에 등록과 Room migration 추가 (android/core/data/src/main/kotlin/com/learnrun/core/data/engagement/)
- [x] T008 [P] 서버 migration 작성: `xp_awards`((userId, runId) unique, run FK cascade 없음), `streak_weeks`(PK userId·weekStart), `streak_best`, `notification_settings`(`notification_device_id` 포함), `reminder_logs`(append-only, PK userId·deviceId·localDate·firedAt). `push_devices`는 만들지 않는다. Flyway가 `V012_1`을 12.1로 읽어 기존 V22~V25보다 앞서므로 다음 정수 번호를 쓴다. 적용 확인은 `EngagementMigrationTest`(embedded PostgreSQL) (server/src/main/resources/db/migration/V26__engagement.sql)
- [x] T009 [P] 서버 JPA 엔티티·repository 작성 (server/src/main/java/com/learnrun/engagement/)
- [x] T010 [P] Retrofit `EngagementApi`(xp-awards·streak-weeks·streak-weeks:sync·notification-settings·reminder-logs:sync·engagement) 작성. contracts/openapi.yaml 1.1.0을 따른다. server flavor Hilt 모듈 `EngagementApiModule` 포함 (android/core/data/src/main/kotlin/com/learnrun/core/data/engagement/EngagementApi.kt)
- [x] T011 [P] `FakeEngagementApi` 작성: run 동기화 직후 같은 규칙으로 XP 확정 행 주입(`confirmAward`), 주 병합·설정 저장 응답, debug 메뉴 "다른 기기에서 저장"(서버 설정의 `notificationDeviceId`를 다른 값으로 바꿈) fake flavor Hilt 모듈 포함. 010 FakeFeedbackApi처럼 core:data fake source set에 둔다 (android/core/data/src/fake/kotlin/com/learnrun/core/data/engagement/FakeEngagementApi.kt)
- [x] T012 001 `SyncCoordinator`에 engagement 동기화 단계를 run 다음 순서로 등록(XP 증분 조회, 주 결과 sync, 알림 설정 조회, reminder log). 001 `SyncCoordinatorImpl`에는 전송 뒤 `SyncStep` 목록(Hilt multibinding) hook만 더하고, 012 하위 단계(`EngagementSyncPart`)는 각 User Story가 더한다 (android/core/data/src/main/kotlin/com/learnrun/core/data/engagement/EngagementSyncStep.kt)

- [x] T078 (T007 변경) DB 11에 맞춰 001·004·006 Room migration 테스트의 최신 버전 기대값을 11로 올리고, 10→11 경로와 012 표가 비어 있는지 확인을 더한다 (android/core/data/src/test/kotlin/com/learnrun/core/data/stage/StageMigrationsTest.kt, android/core/data/src/test/kotlin/com/learnrun/core/data/tracking/RunSessionsSchemaTest.kt)

- [x] T079 (T008 변경) V26이 붙어도 004 서버 migration 테스트가 V25 적용을 확인하도록 기대값을 첫 migration만 보게 고친다 (server/src/test/java/com/learnrun/stage/StageMigrationEmbeddedPostgresTest.java)
- [x] T082 (T008 변경) dev에 013 `V26__run_supplemented_heart_rate.sql`이 먼저 들어와 012 migration을 `V27__engagement.sql`로 옮기고 엔티티·테스트 주석의 버전을 맞춘다 (server/src/main/resources/db/migration/V27__engagement.sql)
- [x] T084 (T007 변경) dev에 011이 Room DB 11~13을 먼저 써서 012 표를 DB 14(AutoMigration 13→14)로 옮긴다. 012가 만든 `11.json`은 011 schema로 바꾸고 `14.json`을 export한다. 001·004·006·011 migration 테스트의 최신 버전 기대값을 14로 올리고 13→14 경로를 더하며, 옛 DB를 schema로 만들 때 view(011 `completed_records`)도 만든다 (android/core/data/src/main/kotlin/com/learnrun/core/data/db/LearnRunDatabase.kt, android/core/data/src/test/kotlin/com/learnrun/core/data/stage/StageMigrationsTest.kt)

**Checkpoint**: 모델·저장 구조·fake port 준비 완료

---

## Phase 3: User Story 1 - 스테이지 러닝을 끝내면 XP를 받는다 (Priority: P1) 🎯 MVP (S15P31E104-244)

**Goal**: 종류별 완료 조건(001 계약 1.1.0 `Tracking.completed`)을 채운 run과 완료한 측정마다 XP를 한 번 적립하고, 결과 화면 "+N XP"와 홈 상단·011 상단 누적 XP로 보여 준다. 서버가 같은 규칙으로 runId당 한 번 확정한다.

**Independent Test**: 샘플 여섯 개(유지 완료, 도전 통과, 도전 실패 완료, 미완료, 주간 초과 추가 완료, 주간 초과 추가 미완료)를 저장하면 XP 행이 4개(10·20·10·10)만 생기고, offline 재전송·다른 기기 sync에도 runId당 1행이며, 홈 상단과 011 상단의 누적 XP가 같으면 통과(quickstart 1~9).

### Tests for User Story 1 ⚠️

- [x] T013 [P] [US1] `XpRules` 단위 테스트: 샘플 여섯 개, `tracking.completed=true`인데 `stageRunRecognized=false`(교체 뒤 늦게 도착한 이전 사다리 기록)도 완료 XP 10, `completed=false`·null(측정 제외)이면 null, `LADDER_REPLACED` 뒤 이전 사다리 통과(`promotionApplied=false`) 보너스 없음, 판정 PENDING이면 null, 측정 `FIRST_VALID`·`INVALID_ASSESSMENT` 10·`PERMISSION_REVOKED`·`APP_EXIT` 없음 (android/core/domain/src/test/kotlin/com/learnrun/core/domain/engagement/XpRulesTest.kt)
- [x] T014 [P] [US1] `XpRulesContractTest`: 서버가 앱과 같은 공용 사례 파일(`shared/engagement/xp-rule-cases.json`, 서버는 Kotlin fixture를 못 읽으므로 004 `stage-rule-cases.json` 방식을 따름)과 `xp-rules.json`으로 앱과 같은 lines·amount를 만드는지 확인 (server/src/test/java/com/learnrun/engagement/xp/XpRulesContractTest.java)
- [x] T015 [P] [US1] 통합 테스트(레포 방식대로 embedded PostgreSQL 16): `OFFLINE_PENDING`·`DUPLICATE_MUTATION`으로 같은 run 3회 sync, 두 번째 기기 sync에도 runId당 1행, 측정은 foundation sync에서 적립, 기록 삭제·사다리 교체 뒤에도 행 유지 (server/src/test/java/com/learnrun/engagement/xp/XpAwardServiceIntegrationTest.java)
- [x] T016 [P] [US1] `XpAwardWriter`·확정 병합 테스트: 판정 확정 직후 `PROVISIONAL` 행, 서버 행 수신 시 `CONFIRMED`, 값이 다르면 서버 값으로 바꾸고 불일치 로그, 서버 행이 먼저 오면 바로 `CONFIRMED` (android/core/data/src/test/kotlin/com/learnrun/core/data/engagement/XpAwardWriterTest.kt)
- [x] T017 [P] [US1] "+N XP" 1초 테스트: in-memory Room에서 판정 확정(측정은 `MeasurementResult` 저장) 시각부터 `observeRunAward`가 행을 내보낼 때까지 1초 이내(배지 표시는 feature 모듈이라 T018이 본다), offline에서도 같은 결과 (android/core/data/src/test/kotlin/com/learnrun/core/data/engagement/XpAwardLatencyTest.kt)
- [x] T018 [P] [US1] 009 결과 화면 XP 자리 port 테스트: 009가 이미 `XpSource`→`XpBadgeLabel`로 "+N XP"를 그리므로 012는 `XpSource`만 구현한다. 적립 행이 있으면 `XpBadge(amount)`, 없으면 null(009가 자리를 그리지 않음, US1-4) (android/core/domain/src/test/kotlin/com/learnrun/core/domain/engagement/XpRepositoryXpSourceTest.kt)
- [x] T019 [P] [US1] 누적 XP Compose UI test(Robolectric): `EngagementSummaryHeader`와 `HomeEngagementBar`가 같은 `observeTotal` 값(행 합계)을 표시, 행이 없으면 0 XP, 새 행이 들어오면 둘 다 갱신 (android/feature/engagement/src/test/kotlin/com/learnrun/feature/engagement/TotalXpDisplayTest.kt)

### Implementation for User Story 1

- [x] T020 [US1] `XpRules.award` 구현: research R2 표, `xp-rules.json`을 build 때 검사해 `GeneratedXpRules`를 만들고(009 report-rules 방식) `XpRuleTable` 생성, 앱 쪽 공용 사례 검사 `XpRulesContractCasesTest` 포함, 012가 완료 여부를 다시 계산하지 않고 `start.kind`·`tracking.completed`·`promotionApplied`·`endReason`만 본다. `stageRunRecognized`는 쓰지 않는다 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/engagement/XpRules.kt)
- [x] T021 [US1] `XpAwardWriter` 구현: 004 판정 확정 로컬 트랜잭션 뒤, 측정은 `MeasurementResult` 저장 뒤 `PROVISIONAL` 행 생성 (android/core/data/src/main/kotlin/com/learnrun/core/data/engagement/XpAwardWriter.kt)
- [x] T022 [US1] 서버 `XpRuleTable`·`XpAwardService` 구현: 001 규칙대로 커밋 뒤에 받는다. `POST /me/runs:sync`는 `RunAreaApplied`(AFTER_COMMIT), `POST /me/foundation:sync`의 측정 저장은 `FoundationSyncHook`에서 커밋 뒤 콜백, 빠진 경우는 조회 앞 `reconcile`로 메운다, 조건은 T020과 같은 `tracking.completed`+종류, `(userId, runId)` unique로 한 번만 생성 (server/src/main/java/com/learnrun/engagement/xp/XpAwardService.java)
- [x] T023 [US1] `GET /me/xp-awards?cursor` 구현 (server/src/main/java/com/learnrun/engagement/api/XpAwardController.java)
- [x] T024 [US1] `XpRepository` 구현(`observeRunAward`·`observeTotal`·`observeAwards`)과 증분 조회 결과로 `PROVISIONAL`→`CONFIRMED` 병합 (android/core/data/src/main/kotlin/com/learnrun/core/data/engagement/DefaultXpRepository.kt)
- [x] T025 [P] [US1] `XpRepositoryXpSource` 구현과 009 `ResultScreenModule`의 `XpSource.None` 기본값을 012 구현으로 교체 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/engagement/XpRepositoryXpSource.kt)
- [x] T026 [US1] `EngagementSummaryHeader`에 누적 XP 표시 구현 (android/feature/engagement/src/main/kotlin/com/learnrun/feature/engagement/EngagementSummaryHeader.kt)
- [x] T027 [P] [US1] `HomeEngagementBar`에 누적 XP 표시 구현(시안 190:2·194:2 상단 왼쪽, `LearnRunTheme` 토큰만 사용. feature 화면에는 다른 feature처럼 프리뷰를 두지 않는다) (android/feature/engagement/src/main/kotlin/com/learnrun/feature/engagement/home/HomeEngagementBar.kt)
- [x] T028 [US1] 004 `StageHomeScreen`에 `topBarContent: @Composable (() -> Unit)?` slot 추가(004 contracts/stage-interfaces.md 7절, null이면 그리지 않음)와 기존 기기 테스트(androidTest)에 slot 사례 추가. 에뮬레이터가 없어 컴파일까지만 확인 (android/feature/stage/src/main/kotlin/com/learnrun/feature/stage/home/StageHomeScreen.kt)
- [x] T029 [US1] 연결: 011 상단에 `EngagementSummaryHeader`(009 결과 화면 XP는 T025의 `XpSource` 교체로 끝), `LearnRunNavHost`에서 홈 `topBarContent`에 `HomeEngagementBar`를 넘긴다. 화면이 아직 없으면 debug 미리보기에서 fake로 확인 (android/app/src/main/kotlin/com/learnrun/app/navigation/LearnRunNavHost.kt)

**Checkpoint**: XP 적립·표시·서버 확정이 동작하고 홈·011·결과 화면 숫자가 같다

---

## Phase 4: User Story 2 - 매주 계획을 채우면 연속 기록이 이어진다 (Priority: P1) (S15P31E104-245)

**Goal**: 주별 004 완료 수와 그 주 월요일 기준 빈도로 성공 주를 판정한다. 이번 주 완료 수가 빈도에 닿는 순간 연속 기록을 1 늘리고(FR-007), 못 채운 채 주가 끝나면 0으로 되돌린다. 012가 적용하는 것은 7일 지연 규칙 필터뿐이고 화면의 이번 주 완료 수는 004 값을 그대로 쓴다. 홈 상단에 "N주 연속", 목표를 채운 주에는 홈에 목표 달성 카드를 한 번 띄운다(FR-025).

**Independent Test**: 빈도 3, 3주 인정 수 3·3·2를 넣으면 1·2주째 세 번째 기록 저장 즉시 1 → 2, 3주째가 끝나면 0, 최고 2로 남는다. 목표를 채운 주에 홈 카드가 한 번만 뜨면 통과(quickstart 10~23, 11a, 12a).

### Tests for User Story 2 ⚠️

- [x] T030 [P] [US2] `StreakCalculator` 단위 테스트: 3·3·2주 기대값(세 번째 인정 run에서 바로 증가), 연속 4주에서 이번 주 세 번째 run이면 즉시 5·best 5이고 주 마감 때 6이 되지 않음, 목표 전 이번 주는 직전 값 유지, 4주 성공 후 실패 주가 끝나면 0·best 4, 도전 실패 인정 주 성공, 사다리 교체 주 보존, 수요일 빈도 3→4 예약 시 이번 주 3·다음 주 4, 앱 3주 꺼둔 뒤 순서대로 판정·결과 동일, 2주 건너뛰면 0, 첫 사다리 적용 주 이전은 판정 안 함 (android/core/domain/src/test/kotlin/com/learnrun/core/domain/engagement/StreakCalculatorTest.kt)
- [x] T031 [P] [US2] 늦은 도착 테스트: `WATCH_ONLY` 일요일 run이 3일 뒤 도착하면 EVALUATED false→true·current 복구, 8일 뒤면 FINAL 유지·XP만, 일 23:50 시작·월 00:20 종료 run은 일요일 주, `TIMEZONE_CHANGED`에도 소속 주 이동 없음, 서버 미반영 run 포함 판정 (android/core/domain/src/test/kotlin/com/learnrun/core/domain/engagement/StreakLateArrivalTest.kt)
- [x] T032 [P] [US2] 주 병합 통합 테스트(embedded PostgreSQL 16, 인정 run 수는 서버 `runs.judgement`의 `stageRunRecognized`로 센다): OPEN 주의 `success=true` 수용, 기기 A·B가 false/true를 어느 순서로 보내도 success true·completedCount max·best max, run 미동기화면 422 `RUNS_NOT_SYNCED`, 빈도 불일치면 422 `FREQUENCY_MISMATCH` (server/src/test/java/com/learnrun/engagement/streak/StreakWeekMergeServiceIntegrationTest.java)
- [x] T033 [P] [US2] `StreakEvaluator` 테스트: `RUN_FINALIZED` 처리가 끝나면 `streak_state.currentStreak`가 이미 늘어 있음, `PENDING_SERVER` 주는 다음 run sync 뒤 재전송, 새 기기 복원 시 서버 주 결과·best로 current 재계산 (FakeEngagementApi를 쓰므로 testFake source set) (android/core/data/src/testFake/kotlin/com/learnrun/core/data/engagement/StreakEvaluatorTest.kt)
- [x] T034 [P] [US2] `StreakRepository` 목표 달성 카드 테스트: `goalCardPending`은 이번 주 성공이고 `goalCardShownWeek != thisWeekStart`일 때만 true, `markGoalCardShown` 뒤 같은 주 false, 네 번째 run에도 false, 다음 주 성공 때 다시 true (android/core/data/src/testFake/kotlin/com/learnrun/core/data/engagement/GoalCardStateTest.kt)
- [x] T035 [P] [US2] 연속 기록 표시 Compose UI test(Robolectric): `EngagementSummaryHeader` "이번 주 {완료}/{빈도}, 연속 {N}주"와 최고 연속, `HomeEngagementBar` "{N}주 연속"이 같은 값, 완료 수는 `WeeklyProgressReader` fake 값 그대로(7일 필터로 줄지 않음), 빈도를 넘으면 4/3처럼 실제 수 표시 (android/feature/engagement/src/test/kotlin/com/learnrun/feature/engagement/StreakDisplayTest.kt)
- [x] T036 [P] [US2] `WeeklyGoalCard` Compose UI test(Robolectric): `goalCardPending`일 때만 그림, "이번 주 목표를 채웠어요"·"연속 {N}주가 됐어요"·{완료}/{빈도}, 알림 켜짐이면 "이번 주 러닝 알림은 쉬어요"·꺼짐이면 없음, 처음 그릴 때 `markGoalCardShown` 1회, 닫기 동작 (android/feature/engagement/src/test/kotlin/com/learnrun/feature/engagement/WeeklyGoalCardTest.kt)

### Implementation for User Story 2

- [x] T037 [US2] `StreakCalculator.evaluate` 구현: research R4 주 상태 전이(OPEN 주도 완료 수 ≥ 빈도면 즉시 success=true, 주 종료 시 EVALUATED, closesAt 경과 시 FINAL), `closesAt`=다음 주 월요일 0시+7일, `firstSeenAt < closesAt`만 집계(012가 적용하는 유일한 필터), null/false→true만 허용, 현재 연속 수는 이번 주 성공이면 이번 주부터 센다, best는 max만 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/engagement/StreakCalculator.kt)
- [x] T038 [US2] `run_arrivals` 기록 구현: 연속 기록 판정이 004 인정 run을 처음 볼 때(판정 확정 트랜잭션의 휴대폰·워치 run, 복원·앱 시작) `firstSeenAt`을 남기고 바꾸지 않는다 (android/core/data/src/main/kotlin/com/learnrun/core/data/engagement/RunArrivalRecorder.kt)
- [x] T039 [US2] `StreakEvaluator` 구현: 앱 시작·run 판정 확정·워치 기록 도착·날짜 변경·복원 때 `WeeklyProgressReader` 값으로 계산해 `streak_weeks`·`streak_state` 갱신. run 판정 확정 처리 직후 홈·011이 늘어난 값을 읽을 수 있게 한다 (android/core/data/src/main/kotlin/com/learnrun/core/data/engagement/StreakEvaluator.kt)
- [x] T040 [US2] 서버 `StreakWeekMergeService`와 `POST /me/engagement/streak-weeks:sync`, `GET /me/streak-weeks?cursor` 구현. OPEN 주의 success=true도 run 검증 뒤 병합 (server/src/main/java/com/learnrun/engagement/streak/StreakWeekMergeService.java)
- [x] T041 [US2] `StreakRepository` 구현: `observe`로 `StreakSummary`(`thisWeekSuccess`·`goalCardPending` 포함), `markGoalCardShown`, 주 결과 sync와 `PENDING_SERVER` 재전송, 복원 시 서버 결과 반영 (android/core/data/src/main/kotlin/com/learnrun/core/data/engagement/DefaultStreakRepository.kt)
- [x] T042 [US2] `EngagementSummaryHeader`에 "이번 주 {완료}/{빈도}, 연속 {N}주"와 최고 연속 기록 추가. 숫자는 004 값을 그대로 쓴다 (android/feature/engagement/src/main/kotlin/com/learnrun/feature/engagement/EngagementSummaryHeader.kt)
- [x] T043 [P] [US2] `HomeEngagementBar`에 "{N}주 연속" 추가(시안 190:2 상단 오른쪽) (android/feature/engagement/src/main/kotlin/com/learnrun/feature/engagement/home/HomeEngagementBar.kt)
- [x] T044 [P] [US2] `WeeklyGoalCard(onDismiss)` 구현: 시안 194:2, research R17 문구, 알림 켜짐 여부는 `NotificationSettingsRepository.observe()`, 처음 그릴 때 `markGoalCardShown`, `LearnRunTheme` 토큰만 사용. 공용으로 쓸 카드·칩이 `core/designsystem`에 없으면 먼저 추가하고 그 컴포넌트에 상태별 `@Preview`를 붙인다 (android/feature/engagement/src/main/kotlin/com/learnrun/feature/engagement/home/WeeklyGoalCard.kt)
- [x] T045 [US2] 004 `StageHomeScreen`에 `bottomCardContent: @Composable (() -> Unit)?` slot 추가(004 contracts/stage-interfaces.md 7절)와 `LearnRunNavHost`에서 `WeeklyGoalCard`를 넘기는 연결. 알림 켜짐 여부는 US4 전까지 false로 넘기고 T070에서 알림 설정 값으로 바꾼다 (android/feature/stage/src/main/kotlin/com/learnrun/feature/stage/home/StageHomeScreen.kt)
- [x] T086 [US2] dev에 들어온 011 나의 기록 화면이 상단 누적 XP·연속 기록을 011 `RecordsRewardSource` port로 받는다. app 모듈에서 012 `XpRepository`·`StreakRepository`와 로그인 계정으로 이 port를 채운다. 012 `recordsHeader`는 011 저장소가 없을 때의 자리 표시 화면에만 남긴다 (android/app/src/main/kotlin/com/learnrun/app/di/EngagementRecordsModule.kt)

### 완료 후 주 1회 연속 기록 변경 (2026-11-11, C3)

2026-11-09 이후 주부터 인정 1회로 연속 기록을 늘리고 이전 주의 결과·빈도 기준은 유지한다. 위 Goal·Independent Test와 완료된 작업은 당시 구현 이력으로 남긴다.

- [x] T089 [US2] 테스트: StreakCalculator — 2026-11-09 이후 주는 인정 1회 저장 즉시 success·current 증가, 2회째는 그 주 추가 증가 없음, 0회 주 마감 시 0·최고 유지, 2026-11-08 이전 주는 빈도 기준 유지(그 전 주 2/3이면 실패), 늦은 도착 1회로 EVALUATED false→true를 확인한다. 서버 StreakWeekMergeService 통합 테스트 — 2026-11-09 이후 주는 인정 run 1개면 success=true 수락, 0개면 RUNS_NOT_SYNCED, 이전 주는 빈도 기준 유지를 확인한다 (`android/core/domain/src/test/kotlin/com/learnrun/core/domain/engagement/StreakCalculatorTest.kt`, `android/core/domain/src/test/kotlin/com/learnrun/core/domain/engagement/StreakLateArrivalTest.kt`, `server/src/test/java/com/learnrun/engagement/streak/StreakWeekMergeServiceIntegrationTest.java`) (T030·T031·T032 변경) (S15P31E104-525)
- [x] T090 [US2] 앱: StreakCalculator 성공 조건을 주 시작일이 2026-11-09 이후면 완료 수 ≥ 1, 그 전 주는 ≥ 그 주 빈도로 바꾸고, 홈 004 카드 문구를 "이번 주 1번 달리면 연속 {N}주"로 고친다. 목표 카드·알림 생략·진행 표시는 빈도 기준을 유지한다 (`android/core/domain/src/main/kotlin/com/learnrun/core/domain/engagement/StreakCalculator.kt`, `android/feature/stage/src/main/res/values/strings_home.xml`, `android/feature/stage/src/main/kotlin/com/learnrun/feature/stage/home/StageHomeCards.kt`) (T037 변경) (S15P31E104-525)
- [x] T091 [US2] 서버: StreakWeekMergeService가 2026-11-09 이후 주의 success=true를 인정 run 1개 이상이면 받고 이전 주는 기존 검사를 유지한다 (`server/src/main/java/com/learnrun/engagement/streak/StreakWeekMergeService.java`) (T040 변경) (S15P31E104-525)

**Checkpoint**: 연속 기록 즉시 증가·주 마감 초기화·복구·기기 간 병합과 홈 표시·목표 달성 카드가 동작한다

---

## Phase 5: User Story 3 - 하루 한 번 러닝 알림을 받는다 (Priority: P2) (S15P31E104-246)

**Goal**: 알림 기기에서 설정 시각에 알람이 울리면 발송 조건을 확인해 하루 최대 한 번 독려 알림을 보이고, 한 달 전 같은 날짜 기록이 있으면 돌아보기 문구를 붙인다. 알림 어디를 눌러도 005 시작 화면으로 간다(FR-018). 알람이 울릴 때마다 결과를 기록한다.

**Independent Test**: Room에 월·수·금 07:00 켜짐 설정을 넣고 Clock을 옮겨 조건 충족일에 한 번만 오고, 그날 달렸거나 이번 주 목표를 채웠으면 오지 않으며, 한 달 전 같은 날짜 기록이 있으면 문구가 붙고 action button이 없으면 통과(quickstart 24~37).

### Tests for User Story 3 ⚠️

- [x] T046 [P] [US3] `ReminderPlanner.decide` 단위 테스트: research R10 순서대로 `SKIPPED_NOT_ACTIVE`(알림 기기 아님 포함)·`SKIPPED_NOT_SELECTED_DAY`·`MISSED_LATE`(61분)·`SKIPPED_NO_PERMISSION`·`SKIPPED_NO_STAGE`·`SKIPPED_ALREADY_SENT`·`SKIPPED_RAN_TODAY`(06:30 시작)·`SKIPPED_WEEK_DONE`·`SENT` (android/core/domain/src/test/kotlin/com/learnrun/core/domain/engagement/ReminderPlannerDecideTest.kt)
- [x] T047 [P] [US3] `ReminderPlanner.next` 단위 테스트: 다음 선택 요일 계산, 이번 주 목표 달성 시 다음 주 첫 선택 요일, 목표 달성 다음 주 자동 재개, 시간대 변경 (android/core/domain/src/test/kotlin/com/learnrun/core/domain/engagement/ReminderPlannerNextTest.kt)
- [x] T048 [P] [US3] `LookbackFinder` 단위 테스트: 3.2km 하루, 3/31 같은 없는 날짜 제외, 두 번 달린 날 거리·시간 합계, 기준 날짜를 인자로 받음(오늘·다음 예정일) (android/core/domain/src/test/kotlin/com/learnrun/core/domain/engagement/LookbackFinderTest.kt)
- [x] T049 [P] [US3] 알림 문구 템플릿 코치 규칙 테스트: 종류별 제목·돌아보기 문장이 `CoachPhraseRuleChecker` 실패 0건 (android/core/domain/src/test/kotlin/com/learnrun/core/domain/engagement/ReminderCopyRuleTest.kt)
- [x] T050 [P] [US3] Robolectric 테스트: 정확한 알람 허용 시 `setExactAndAllowWhileIdle`, 거부 시 `setAndAllowWhileIdle`, PendingIntent 1개, 같은 날 두 번 실행 시 `firedAt`이 다른 log 두 행과 두 번째 `SKIPPED_ALREADY_SENT`, 부팅 후 그날 알림 없이 다음 선택 요일 재예약, 알림 contentIntent는 `learnrun://prerun`이고 돌아보기가 있어도 action이 0개 (android/core/data/src/test/kotlin/com/learnrun/core/data/engagement/reminder/ReminderAlarmRobolectricTest.kt)
- [x] T051 [P] [US3] reminder log 통합 테스트(embedded PostgreSQL 16): 같은 날 `firedAt`이 다른 두 행이 모두 저장, 같은 PK 재전송은 무시, SENT면 `lastSentOn` max 갱신 (server/src/test/java/com/learnrun/engagement/notification/ReminderLogSyncIntegrationTest.java)

### Implementation for User Story 3

- [x] T052 [US3] `ReminderPlanner`(`next`·`decide`) 구현. "오늘 달렸다"는 `start.localDate`가 오늘인 run이 하나라도 있는 경우, 선택하지 않은 요일에 울리면 `SKIPPED_NOT_SELECTED_DAY` (android/core/domain/src/main/kotlin/com/learnrun/core/domain/engagement/ReminderPlanner.kt)
- [x] T053 [P] [US3] `LookbackFinder.find(date, runsOn)` 구현: `minusMonths` 후 일(day) 비교, 여러 run이면 합계 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/engagement/LookbackFinder.kt)
- [x] T054 [P] [US3] 알림 문구 고정 템플릿과 `run_reminder` 채널(이름 "러닝 알림", importance DEFAULT)을 앱 시작 때 생성 (android/core/data/src/main/kotlin/com/learnrun/core/data/engagement/reminder/ReminderNotifications.kt)
- [x] T055 [US3] `ReminderScheduler` 구현: 계정당 고정 requestCode, `canScheduleExactAlarms()`로 정확/부정확 선택, 꺼짐·권한 없음·알림 기기 아님이면 예약 안 함, `reminder_schedule`에 `blockedReason`·`nextDisplayAt` 기록 (android/core/data/src/main/kotlin/com/learnrun/core/data/engagement/reminder/ReminderScheduler.kt)
- [x] T056 [US3] `ReminderAlarmReceiver` 구현: `decide` 결과로 알림 표시 또는 skip, 004 `NextRunKindReader`로 종류 문구, 돌아보기가 있으면 본문에만 넣고 action button 없음, contentIntent는 `learnrun://prerun`, 울릴 때마다 `firedAt`을 담은 `reminder_logs` 한 행과 `lastSentOn` 갱신, 다음 예약 (android/core/data/src/main/kotlin/com/learnrun/core/data/engagement/reminder/ReminderAlarmReceiver.kt)
- [x] T057 [US3] `RescheduleReceiver` 구현: `BOOT_COMPLETED`·`TIMEZONE_CHANGED`·`TIME_SET`·`MY_PACKAGE_REPLACED`·정확한 알람 권한 변경 broadcast와 앱 복귀 때 다시 예약, manifest 등록 (android/core/data/src/main/kotlin/com/learnrun/core/data/engagement/reminder/RescheduleReceiver.kt)
- [x] T081 (T057 변경) `RescheduleReceiver`의 `@AndroidEntryPoint`를 빼고 Hilt Application일 때만 EntryPoint로 예약기를 꺼낸다. 시각·시간대 변경 broadcast가 Hilt가 아닌 Robolectric 테스트 Application에도 들어와 004 `ClockTickerTest`·`ObserveTodayRunPlanTest`가 깨졌다 (android/core/data/src/main/kotlin/com/learnrun/core/data/engagement/reminder/RescheduleReceiver.kt)
- [x] T058 [US3] 알림 진입 → 005 시작 화면 연결. 006 진행 중 알림처럼 URI 딥링크 대신 런처 intent extra(`ReminderNotifications.EXTRA_OPEN_PRERUN`)를 MainActivity가 받아 `openPreRunSignal`로 NavHost에 넘긴다. 로그인 전·진행 중 러닝이 있으면 움직이지 않는다 (android/app/src/main/kotlin/com/learnrun/app/navigation/LearnRunNavHost.kt)
- [x] T059 [US3] 서버 `POST /me/reminder-logs:sync`(append, PK userId·deviceId·localDate·firedAt)와 `notification_settings.lastSentOn` max 갱신 구현. 앱이 기록을 올리는 `ReminderLogSyncPart`(012 동기화 마지막 단계) 포함 (server/src/main/java/com/learnrun/engagement/notification/ReminderLogController.java)
- [x] T105 [US3] 러닝 알림 제목을 앱 이름으로, 본문을 그날 문구로 바꾸고, 돌아보기는 `BigTextStyle`로 펼쳤을 때만 문구 다음 줄에 보인다. Robolectric 테스트에서 contentTitle·contentText·bigText를 확인한다 (T054·T056 변경) (android/core/data/src/main/kotlin/com/learnrun/core/data/engagement/reminder/ReminderNotifications.kt, android/core/data/src/test/kotlin/com/learnrun/core/data/engagement/reminder/ReminderAlarmRobolectricTest.kt) (S15P31E104-658)

**Checkpoint**: 로컬 알람·발송 조건·돌아보기 문구·시작 화면 딥링크가 동작한다

---

## Phase 6: User Story 4 - 원하는 시간과 요일에 알림을 설정한다 (Priority: P2) (S15P31E104-247)

**Goal**: 처음에는 꺼져 있는 알림을 온보딩 마지막 안내(012 `RunReminderPrompt`, 002가 넣음)나 설정 화면에서 시간·요일을 골라 켜고, 바꾸면 다시 예약한다. 켜짐 상태에서는 "이렇게 와요" 미리보기를 보여 준다(FR-021). 마지막으로 저장한 기기가 알림 기기가 되고, 다른 기기는 다음 동기화나 앱 복귀 때 예약을 지운다(FR-026). OS 알림 권한은 "켜기"를 누를 때 012가 요청한다.

**Independent Test**: 처음 꺼짐·요일 미선택, 온보딩 건너뛰기 가능, "매일" 선택, 요일 없이 켜면 막힘, 변경 시 예약 하나만 남고 다음 예정·미리보기 갱신, 끄면 알림·미리보기 없음, 다른 기기에서 같은 값이 보이고 이전 기기는 복귀 때 예약을 지우면 통과(quickstart 38~49, 43a).

### Tests for User Story 4 ⚠️

- [x] T060 [P] [US4] `ReminderPreviewBuilder` 단위 테스트: 다음 예정일의 004 기본 종류로 제목, 그 날짜 기준 한 달 전 기록이 있으면 돌아보기 본문, 없으면 본문 null, 꺼짐·권한 없음·다음 예정 없음이면 null, 문구가 `ReminderAlarmReceiver`와 같은 템플릿 (android/core/domain/src/test/kotlin/com/learnrun/core/domain/engagement/ReminderPreviewBuilderTest.kt)
- [x] T061 [P] [US4] `NotificationSettingsRepository` 테스트: `save` 켜는데 요일 없음 `DAYS_REQUIRED`·시간 없음 `TIME_REQUIRED`로 저장 안 함, Room·outbox 한 트랜잭션 후 `reschedule`, 저장한 기기가 `notificationDeviceId`, 변경 시 기존 예약 취소 후 새 예약 하나, 끄면 예약 취소, OS 권한 허용만으로 켜지지 않음, `refreshFromServer`에서 다른 기기가 알림 기기면 `cancelAll`·`NOT_NOTIFICATION_DEVICE`, 서버 `lastSentOn`이 오늘이면 새 알림 기기도 그날 보내지 않음 (FakeEngagementApi를 쓰므로 testFake source set) (android/core/data/src/testFake/kotlin/com/learnrun/core/data/engagement/NotificationSettingsRepositoryTest.kt)
- [x] T062 [P] [US4] 통합 테스트(embedded PostgreSQL 16): `PUT /me/notification-settings`가 profile `notificationTime`·`notificationDays`와 `notification_settings`(`notificationDeviceId`)를 한 트랜잭션에 쓰고 profile revision은 올리지 않음(001 profile 동기화와 409가 나지 않게), 요일 없이 켜면 422 `DAYS_REQUIRED`, 저장한 적 없는 계정의 `GET`은 기본값(enabled=false), 두 기기가 차례로 저장하면 마지막 기기가 알림 기기 (server/src/test/java/com/learnrun/engagement/notification/NotificationSettingsIntegrationTest.java)
- [x] T063 [P] [US4] 설정 화면 Compose UI test(Robolectric): 첫 진입 꺼짐·요일 미선택·07:00 표시만, "매일"이면 월~일 선택, "다음 알림: 화요일 19:00", 켜짐이면 "이렇게 와요" 미리보기·꺼짐이면 없음, 권한 없음·목표 달성 안내, 기기 선택 UI 없음 (android/feature/engagement/src/test/kotlin/com/learnrun/feature/engagement/NotificationSettingsScreenTest.kt)
- [x] T064 [P] [US4] `RunReminderPrompt` Compose UI test(Robolectric, 002 연결 계약. 시안 210:2처럼 토글 + "다음"·"건너뛰기"이고 "다음"이 "켜기" 역할): 제목 "러닝 알림을 받을까요?", 초기 꺼짐·요일 미선택·07:00, "매일" 칩, 요일 없이 "켜기"면 안내·`save` 0회, "켜기"를 누르면 API 33+에서 `POST_NOTIFICATIONS` 요청 1회 후 허용·거절 모두 `save(true, 19:00, 1~7)` 1회와 `onDone`, 건너뛰기는 `save`·권한 요청 0회와 `onSkip` (android/feature/engagement/src/test/kotlin/com/learnrun/feature/engagement/RunReminderPromptTest.kt)

### Implementation for User Story 4

- [x] T065 [US4] 서버 `NotificationSettingsController`·`Service` 구현: `GET`·`PUT /me/notification-settings`, 시간·요일은 001 `user_profiles`, 켜짐·`notificationDeviceId`는 `notification_settings`, 행이 없으면 기본값 응답, 서버 수신 순서 last-write. 다른 기기에 신호를 보내지 않고 profile revision은 올리지 않는다(research R12) (server/src/main/java/com/learnrun/engagement/notification/NotificationSettingsService.java)
- [x] T066 [US4] `ReminderPreviewBuilder.build` 구현: research R18, `ReminderPlanner.next`·`NextRunKindReader.nextDefaultKind(date)`·`LookbackFinder.find(date)`를 받아 제목·본문 생성 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/engagement/ReminderPreviewBuilder.kt)
- [x] T067 [US4] `NotificationSettingsRepository` 구현: `observe`(다음 예정·차단 사유·정확한 알람 허용 여부·이 기기가 알림 기기인지·미리보기), `save(enabled, time, days)`(이 기기를 알림 기기로 저장), `refreshFromServer()`를 앱 시작·foreground 복귀·`EngagementSyncStep`에서 호출(앱 시작·foreground 복귀도 001 동기화 pass로 들어와 `NotificationSettingsSyncPart`가 부른다). 001 `ProfileRepository.patch`로 알림 필드를 바꾸지 않는다 (android/core/data/src/main/kotlin/com/learnrun/core/data/engagement/DefaultNotificationSettingsRepository.kt)
- [x] T068 [US4] `NotificationSettingsScreen`과 ViewModel 구현: 시안 182~185:2, 켜짐·시간(초깃값 07:00, 저장 전 profile에 쓰지 않음)·요일·"매일" 칩, 다음 알림 또는 차단 사유 안내, 켜짐일 때 "이렇게 와요" 미리보기(시안 183:2), "정시에 받기" 링크(`ACTION_REQUEST_SCHEDULE_EXACT_ALARM`), 켤 때 API 33+면 `POST_NOTIFICATIONS` 요청. 기기 선택 UI는 두지 않는다 (android/feature/engagement/src/main/kotlin/com/learnrun/feature/engagement/settings/NotificationSettingsScreen.kt)
- [x] T069 [US4] 002가 온보딩 마지막 단계에 넣는 단독 composable `RunReminderPrompt(onDone, onSkip)`와 ViewModel 구현: 시안 210:2 배치, 제목은 spec 문구 "러닝 알림을 받을까요?", contracts/android-interfaces.md "002 연결 계약"대로 "켜기"에서 `POST_NOTIFICATIONS` 요청 후 `save(true, time, days)`와 `onDone`, 건너뛰기는 저장 없이 `onSkip`. 002 화면 파일은 건드리지 않는다 (android/feature/engagement/src/main/kotlin/com/learnrun/feature/engagement/onboarding/RunReminderPrompt.kt)
- [x] T070 [US4] app 모듈 route 연결: 001 설정 화면의 알림 항목에서 `NotificationSettingsScreen`으로 가는 route를 `LearnRunNavHost`에 추가한다. 온보딩 graph의 알림 slot에 `RunReminderPrompt`를 넘기는 일은 002가 같은 파일에서 한다. 홈 목표 달성 카드(T045)의 알림 켜짐 여부를 `NotificationSettingsRepository.observe()` 값으로 넘긴다 (android/app/src/main/kotlin/com/learnrun/app/navigation/LearnRunNavHost.kt)
- [x] T080 (T067 변경) `SyncCoordinator`가 012 동기화 단계를 거쳐 알림 설정 저장소를 다시 받는 Hilt 순환을 끊는다. Hilt 생성자는 `Provider<SyncCoordinator>`로 받아 동기화를 요청할 때 꺼낸다 (android/core/data/src/main/kotlin/com/learnrun/core/data/engagement/DefaultNotificationSettingsRepository.kt)

- [x] T092 [US4] 러닝 알림 요일 선택 동작 개선: 설정에서 요일·매일 선택 시 자동 켜기와 권한 요청, 마지막 요일 해제·알림 끄기 시 미선택 표시와 예약 취소, 저장 시간 보존을 구현하고 상태 전이·재진입·저장·권한 회귀를 검증한다. 기존 저장 형식과 온보딩 동작은 유지한다 (T063·T068 변경) (S15P31E104-570)
- [x] T095 [US4] 러닝 알림을 꺼도 시간·선택 요일을 흐리게 유지하고 스위치·첫 요일 탭으로 기존 설정을 다시 켠다. 매일 선택·최초 설정·마지막 요일 해제·재진입·저장 실패·권한 요청과 온보딩 회귀를 검증한다. 570 후속 개선을 별도 이슈로 추적한다 (T092 변경) (S15P31E104-631)
- [x] T096 [US4] 알림 설정 저장·재예약 중 기존 다음 예정과 미리보기를 유지해 깜빡임을 없애고, 새 예정 교체와 알림 끄기 즉시 숨김을 회귀 검증한다 (T095 변경) (S15P31E104-631)
- [x] T097 [US4] 알림 꺼짐 설명을 제거하고 배경을 고정한다. 다음 예정은 효과 없이 표시하고 안내 자리를 확보해 온오프·재예약 완료 때 시간·요일 카드의 위치를 유지한다. 저장 실패·권한 안내와 미리보기 노출 조건은 유지한다 (T096 변경) (S15P31E104-631)
- [x] T098 [US4] 알림 스위치 카드의 높이는 유지하면서 제목·상태 안내 묶음을 세로 가운데에 배치해 상하 여백을 맞춘다. 기존 온오프·예정 갱신 시 카드 위치 회귀를 검증한다 (T097 변경) (S15P31E104-631)
- [x] T099 [US4] 알림 활성화 시 저장·재예약이 끝난 화면 정보를 새로 읽어 시계·요일·스위치·다음 예정·미리보기를 한 번에 반영한다. 중간 관찰값·빠른 취소·권한 거절·저장 실패 회귀를 검증한다 (T096·T098 변경) (S15P31E104-631)
- [x] T100 [US4] 알림 시간 시트를 처음부터 완전히 펼쳐 확인 버튼까지 보이게 한다. 공용 시간 시트에 펼침 옵션을 전달하고 다른 화면의 기본 동작은 유지한다. 시간 입력·설정 route 회귀와 실기기 최초 노출을 확인한다 (T068 변경) (S15P31E104-631)
- [x] T101 [US4] 시간 입력 모드 탭을 없애고 휠 가운데 시·분을 누르면 같은 자리에서 숫자를 입력한다. 범위 검증·휠 동기화·키보드와 확인 버튼 노출을 검증한다 (T068 변경) (S15P31E104-631)
- [x] T102 [US4] 시간 입력 시트의 스크롤 안쪽에 키캡 그림자 여유를 확보해 확인 버튼 아래가 잘리지 않게 한다. 키보드 표시 전후 실기기 화면을 확인한다 (T101 변경) (S15P31E104-631)
- [x] T103 [US4] MR 리뷰의 시간 입력 미완성 복구·활성화 대기 중 입력 규칙·저장 후 관찰값 불일치 처리를 수정하고 꺼짐 요일 접근성 안내와 경계 상황 회귀 테스트를 보완한다 (T099·T101 변경) (S15P31E104-631)
- [x] T104 [US4] Clarifications의 옛 요일 초기화 결정을 현재 선택 유지·복원 정책으로 개정하고 화면 대응표의 과거 정책에 대체 이력을 명시해 문서 모순을 없앤다 (T095 변경) (S15P31E104-631)
- [x] T106 [US4] "이렇게 와요" 미리보기를 실제 알림처럼 그린다. 앱 이름은 "LearnRun", 아이콘은 LR 앱 로고(`learnrun_logo`), 시각은 앱 이름 바로 옆에 둔다. 문구·돌아보기 줄은 그대로 둔다 (T068 변경) (android/feature/engagement/src/main/kotlin/com/learnrun/feature/engagement/settings/NotificationSettingsScreen.kt, android/feature/engagement/src/main/res/values/strings.xml) (S15P31E104-658)

**Checkpoint**: 알림 설정·미리보기·온보딩 알림 단계·재예약·알림 기기 전환이 동작한다

---

## Phase 7: Polish & Cross-Cutting Concerns (S15P31E104-248)

**Purpose**: 탈퇴·로그아웃 정리, 복원 조회, 001 주석 정리, 지표, 실기기 검증

- [x] T071 [P] `GET /me/engagement`(누적 XP·최고 연속 기록·알림 설정) 구현. 앱 복원은 `XpAwardSyncPart`·`StreakSyncPart`·`NotificationSettingsSyncPart`가 같은 값을 받으므로 앱에서 따로 부르지 않는다(누적 XP는 로컬 적립 행의 합이라 요약 값으로 채울 수 없다, 2026-10-23 구현 결정) (server/src/main/java/com/learnrun/engagement/api/EngagementController.java)
- [x] T072 탈퇴 정리(서버): 012 테이블(`xp_awards`·`streak_weeks`·`streak_best`·`notification_settings`·`reminder_logs`) 삭제를 001 `DELETE /me` 절차에 포함. 001 `AccountPurgeJob`이 users 행을 지우면 012 표 5개가 FK `ON DELETE CASCADE`로 함께 지워지므로 handler는 두지 않고 통합 테스트로 확인한다(2026-10-23 구현 결정) (server/src/test/java/com/learnrun/engagement/EngagementAccountPurgeIntegrationTest.java)
- [x] T073 앱 정리 흐름: 이 기기 탈퇴 확정 때와 다른 기기의 API 401/403(001 로컬 정리)에서 `ReminderScheduler.cancelAll()`·표시 중 `run_reminder` 알림 제거, 로그아웃은 이 기기 예약만 취소. 세 경우 모두 001이 토큰을 지우므로 `TokenStore.tokens`가 비는 순간 한 번 처리하고, 로그아웃 때도 표시 중 알림을 내린다(서버 설정은 그대로 둔다) (android/core/data/src/main/kotlin/com/learnrun/core/data/engagement/EngagementSessionCleanup.kt)
- [x] T074 [P] 001 코드 주석 정리: `accountHint`의 "012 탈퇴 FCM 대조용" 주석을 001 data-model 1절 문구("지금은 읽는 곳이 없다, 하위 호환을 위해 둔다")로 바꾼다. 필드·동작은 바꾸지 않는다 (android/core/data/src/main/kotlin/com/learnrun/core/data/db/entity/AccountEntities.kt, android/core/domain/src/main/kotlin/com/learnrun/core/domain/model/User.kt)
- [x] T075 [P] 지표 조회 SQL 작성: SC-003 `postedAt - scheduledFor`를 `exact=true`는 5분, `exact=false`는 60분 기준으로 나눠 비율 계산, 같은 기기·날짜 SENT 2건 이상 0, 알림 기기 전환 뒤 이전 기기가 설정을 받은 다음의 SENT 0, SC-004 SENT 날짜 run 비율 대 알림 꺼진 사용자, SC-005 4주 연속 성공 직후 주 run 비율 (server/src/main/resources/engagement/metrics.sql)
- [x] T087 debug 012 알림 확인 메뉴(T076·T077 전제): ① "다음 알람 즉시 실행": 예약된 다음 알람 시각으로 `ReminderAlarmHandler`를 바로 부르고 결과(outcome)를 보인다. "61분 늦게 실행"으로 `MISSED_LATE`를 확인한다(quickstart 36) ② 고정 Clock: 기존 debug Clock(`StageDebugClockActions`)에 날짜·시각 지정을 더해 앱 전체 시각을 옮긴다 ③ "다른 기기에서 저장": fake 빌드에서 `FakeEngagementApi.saveFromOtherDevice()`를 부른다. server 빌드는 실제 두 기기로 확인한다 (android/app/src/debug/, android/core/fixtures/) (S15P31E104-419)
- [x] T088 debug 012 연속 기록 샘플(T077 전제): 테스트 공간 샘플 주입에 quickstart 10~23용 `STAGE_STREAK_*` 5개를 더한다. 3·3·2회 뒤 끊김(10), 4주 연속+이번 주 2/3과 지난주 일요일 밤 시작 run(11·12·18·20·23), 4주 연속+이번 주 세 번째 도전 미통과로 3/3(11a·12a·13), 2주 연속 뒤 3주 공백(19), 2주 연속 뒤 이번 주 사다리 교체(14). 012가 마감 전에 이 기기에 들어온 run만 세므로 샘플 run은 끝난 시각을 도착 시각(`run_arrivals`)으로 함께 넣는다 (android/core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/stage/StageSampleScenarios.kt, android/core/data/src/debug/kotlin/com/learnrun/core/data/debug/RoomFoundationSeedWriter.kt)
- [ ] T076 실기기 알람 검증: Android 14(정확한 알람 허용·거부)와 Android 12 기기에서 debug 메뉴 "다음 알람 즉시 실행"으로 quickstart 24~39를 확인하고 기기별 지연 분포를 결과 기록 파일에 남긴다 (specs/012-streak-xp-notifications/verification.md)
- [ ] T077 quickstart 1~49(11a·12a·38a·43a 포함) 전체 시나리오를 실행하고 시나리오별 결과·확인 일시·실패 원인을 결과 기록 파일에 남긴다 (specs/012-streak-xp-notifications/verification.md)

---

## 측정 XP 하루 1회 (S15P31E104-580)

- [x] T093 [US1] 측정 XP를 하루(run 시작 지역 날짜) 1회로 제한한다. 서버 `XpAwardService`는 같은 날 다른 측정에 XP가 있으면 행을 만들지 않고, 앱 `XpAwardWriter`도 같은 규칙으로 임시 행을 만들지 않는다. 서버 통합 테스트와 앱 테스트 포함 (server/src/main/java/com/learnrun/engagement/xp/XpAwardService.java, android/core/data/src/main/kotlin/com/learnrun/core/data/engagement/XpAwardWriter.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/engagement/room/EngagementDaos.kt)
- [x] T094 [US1] 같은 날 두 번째 측정의 결과 화면에서 "+10 XP"를 보이지 않는다. 지금은 첫 측정이면 적립 여부와 관계없이 `AssessmentDemo.FIRST_MEASUREMENT_XP`를 보인다. 실제 적립 여부(같은 날 측정 XP 유무)를 결과 상태로 넘겨 표시를 맞춘다. 후속 작업이라 Jira는 따로 만든다 (android/feature/assessment/src/main/kotlin/com/learnrun/feature/assessment/result/AssessmentResultScreen.kt)

## Dependencies & Execution Order

### Phase Dependencies

- **001 Setup·Foundational**: 012 Setup 전에 끝나야 한다. 001 run sync·foundation sync, profile 알림 필드, `PermissionStateProvider`, `CoachPhraseRuleChecker`, `SampleRunGenerator`, outbox를 쓴다.
- **Setup(Phase 1)** → **Foundational(Phase 2)** → User Story phase들
- **US1(Phase 3)**: Foundational 뒤. MVP
- **US2(Phase 4)**: Foundational 뒤 독립. T042는 T026, T043은 T027, T045는 T028(같은 `StageHomeScreen` 파일) 뒤. T044의 알림 켜짐 문구는 US4 전에는 fake 설정 값으로 검증한다
- **US3(Phase 5)**: Foundational 뒤 독립(Room에 넣은 설정으로 검증). `SKIPPED_WEEK_DONE`은 004 fake 값을 쓴다
- **US4(Phase 6)**: US3의 `ReminderScheduler`(T055)·`ReminderPlanner`(T052)·`LookbackFinder`(T053) 뒤(재예약·미리보기)
- **Polish(Phase 7)**: T073은 T055 뒤

### 다른 spec 의존

- 004 `WeeklyProgressReader`·`NextRunKindReader`, 판정 확정 trigger: T006 fake로 먼저 검증하고 004 구현이 나오면 실제 port를 주입한다. 이름이 다르면 004 쪽을 따른다.
- **004 홈 slot**: `topBarContent`(T028)·`bottomCardContent`(T045)는 004 `StageHomeScreen` 파일을 고친다. 004 contracts/stage-interfaces.md 7절에 계약을 적어 두었다. 004 화면 동작(잠금·재선택 안내·출발)은 바꾸지 않는다.
- 009 결과 화면, 011 상단, 005 시작 화면: T029·T058에서 연결하고, 화면이 없으면 debug 미리보기로 확인한다.
- **002 온보딩 마지막 단계**: 화면·저장·OS 알림 권한 요청은 012 소유다. 002는 T069 `RunReminderPrompt(onDone, onSkip)`(저장은 T067 `save(enabled, time, days)`)를 app 모듈 `LearnRunNavHost`에서 온보딩 graph의 알림 slot으로 넘겨 넣기만 하고, `onDone`·`onSkip`에서 온보딩 단계를 끝낸다. T069·T067 전에는 002가 자리 표시 composable로 검증한다.
- **001 계약 1.1.0 사용 항목**
  - `Tracking.completed`(006 FR-039, 인터벌은 007이 같은 값을 채움): T013, T020, T022
  - 로그인 응답 `accountHint`: 012는 읽지 않는다. 주석만 T074에서 고친다
- **공용 push·018**: FCM token 등록은 공용 push 패키지가 맡고 018 주간 리포트에서 쓴다(2026-11-13 014 제거, S15P31E104-550). 012에는 FCM task가 없다.

### Within Each User Story

- 테스트를 먼저 쓰고 실패를 확인한 뒤 구현한다.
- 순수 규칙(core/domain) → Room·repository(core/data) → 서버 → Compose 순서다.

---

## Parallel Example: User Story 1

```text
# 테스트 먼저 병렬로
T013 XpRulesTest
T014 XpRulesContractTest
T015 XpAwardServiceIntegrationTest
T016 XpAwardWriterTest
T017 XpAwardLatencyTest
T018 XpRepositoryXpSourceTest
T019 TotalXpDisplayTest
```

## Parallel Example: User Story 2

```text
T030 StreakCalculatorTest
T031 StreakLateArrivalTest
T032 StreakWeekMergeServiceIntegrationTest
T033 StreakEvaluatorTest
T034 GoalCardStateTest
T035 StreakDisplayTest
T036 WeeklyGoalCardTest
```

## Parallel Example: User Story 3

```text
T046 ReminderPlannerDecideTest
T047 ReminderPlannerNextTest
T048 LookbackFinderTest
T049 ReminderCopyRuleTest
T050 ReminderAlarmRobolectricTest
T051 ReminderLogSyncIntegrationTest
```

---

## Implementation Strategy

### MVP First (User Story 1)

1. Phase 1 Setup, Phase 2 Foundational을 끝낸다.
2. Phase 3 US1을 끝내고 quickstart 1~9를 확인한다. 결과 화면 "+N XP"와 홈·011 누적 XP가 보이면 데모할 수 있다.

### Incremental Delivery

1. US1(XP) → US2(연속 기록·홈 카드)까지가 P1 범위다.
2. US3(로컬 알람)과 US4(설정·미리보기·온보딩 알림 단계·알림 기기 전환)를 더한다. Firebase 설정은 필요 없다.
3. Polish에서 탈퇴 정리, 001 주석 정리, 실기기 알람 검증을 끝낸다.
