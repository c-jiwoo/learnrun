# Tasks: 꾸준히 이어 가기 — 연속 기록·XP·알림

**Input**: `specs/012-streak-xp-notifications/`의 spec.md, plan.md, research.md, data-model.md, contracts/, quickstart.md

**Prerequisites**: 001 Setup·Foundational 완료(Gradle·서버 프로젝트, Room·outbox·`SyncCoordinator`, profile 알림 시간·요일, `PermissionStateProvider`, `CoachPhraseRuleChecker`, `SampleRunGenerator`, 001 계약 1.1.0의 `Tracking.completed`·로그인 응답 `accountHint`)

**Tests**: SC-001(XP 100%·미완료 0건), SC-002(연속 기록 기대값 100% 일치), SC-003(하루 두 번 0건)이 자동 검증을 요구하므로 `XpRules`·`StreakCalculator`·`ReminderPlanner`·`LookbackFinder` 순수 단위 테스트(주입 Clock·ZoneId), 앱·서버 XP 계약 테스트, Testcontainers, Robolectric 알람 테스트, Compose UI test를 넣는다. 테스트 task는 같은 phase의 구현 task보다 앞에 둔다.

## Format: `[ID] [P?] [Story] Description`

- **[P]**: 다른 파일을 건드리고 앞 task에 의존하지 않아 병렬로 할 수 있다
- **[Story]**: User Story phase의 task에만 붙인다(US1~US4)
- 경로는 001 plan의 monorepo 구조와 012 plan의 Project Structure를 따른다

---

## Phase 1: Setup

**Purpose**: 012 기능 모듈과 서버 package 뼈대만 만든다. 저장소 전체 초기화는 001이 맡는다.

- [ ] T001 `android/feature/engagement` 모듈을 만들고 `android/settings.gradle.kts`에 등록, `core:domain`·`core:data`·`core:designsystem` 의존성 추가 (android/feature/engagement/build.gradle.kts)
- [ ] T002 [P] 서버 `engagement` package 하위 구조(xp·streak·notification·push·api) 생성 (server/src/main/kotlin/com/learnrun/engagement/)
- [ ] T003 [P] XP 표 단일 원본 작성: version `1.0.0`, 유지·도전·인터벌·측정 완료 10, 통과 보너스 10 (shared/engagement/xp-rules.json)
- [ ] T004 [P] Firebase Messaging(앱)·Firebase Admin SDK(서버) 의존성 추가, 서버 `push.provider=log` 기본값 설정 (server/src/main/resources/application.yml)

---

## Phase 2: Foundational

**Purpose**: 모든 User Story가 기다리는 도메인 모델, 저장 구조, 004 port fake, API 껍데기

**⚠️ CRITICAL**: 이 phase가 끝나야 User Story 작업을 시작한다

- [ ] T005 [P] 도메인 모델 작성: `XpAward`·`XpLine`·`XpReason`, `StreakWeek`·`StreakState`·`StreakSummary`, `NotificationSettings`·`NotificationSettingsView`, `ReminderSchedule`·`ReminderLog`·`ReminderOutcome`(`SKIPPED_NOT_SELECTED_DAY` 포함), `LookbackItem`, `EvaluateReason` (android/core/domain/src/main/kotlin/com/learnrun/core/domain/engagement/)
- [ ] T006 [P] 012 제공 port interface 작성: `XpRepository`, `StreakRepository`, `NotificationSettingsRepository`(`save(enabled, time, days)`), `ReminderScheduler` (android/core/domain/src/main/kotlin/com/learnrun/core/domain/engagement/EngagementRepository.kt)
- [ ] T007 [P] 004에서 읽는 port `WeeklyProgressReader`·`NextRunKindReader`의 fake 작성(주별 인정 run·빈도 이력·첫 주·다음 기본 종류를 고정값으로 주입) (android/core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/engagement/FakeWeeklyProgressReader.kt)
- [ ] T008 Room 엔티티·DAO 작성(`xp_awards`, `streak_weeks`, `streak_state`, `notification_settings`, `reminder_schedule`, `reminder_logs`(PK userId·deviceId·localDate·firedAt), `run_arrivals`), 001 Room database에 등록과 Room migration 추가 (android/core/data/src/main/kotlin/com/learnrun/core/data/engagement/)
- [ ] T009 [P] 서버 migration 작성: `xp_awards`((userId, runId) unique, run FK cascade 없음), `streak_weeks`(PK userId·weekStart), `streak_best`, `notification_settings`, `push_devices`, `reminder_logs`(append-only, PK userId·deviceId·localDate·firedAt) (server/src/main/resources/db/migration/V012_1__engagement.sql)
- [ ] T010 [P] 서버 JPA 엔티티·repository 작성 (server/src/main/kotlin/com/learnrun/engagement/)
- [ ] T011 [P] Retrofit `EngagementApi`(xp-awards·streak-weeks·streak-weeks:sync·notification-settings·reminder-logs:sync·push-devices·engagement) 작성 (android/core/data/src/main/kotlin/com/learnrun/core/data/engagement/EngagementApi.kt)
- [ ] T012 [P] `FakeEngagementApi` 작성: run 동기화 직후 같은 규칙으로 XP 확정 흉내, 주 병합·설정 저장 응답, debug 메뉴 "설정 변경 수신" 버튼 (android/core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/engagement/FakeEngagementApi.kt)
- [ ] T013 001 `SyncCoordinator`에 engagement 동기화 단계를 run 다음 순서로 등록(XP 증분 조회, 주 결과 sync, 알림 설정, reminder log) (android/core/data/src/main/kotlin/com/learnrun/core/data/engagement/EngagementSyncStep.kt)

**Checkpoint**: 모델·저장 구조·fake port 준비 완료

---

## Phase 3: User Story 1 - 스테이지 달리기를 끝내면 XP를 받는다 (Priority: P1) 🎯 MVP

**Goal**: 종류별 완료 조건(001 계약 1.1.0 `Tracking.completed`)을 채운 run과 완료한 측정마다 XP를 한 번 적립하고 결과 화면 "+N XP"와 011 상단 누적 XP로 보여 준다. 서버가 같은 규칙으로 runId당 한 번 확정한다.

**Independent Test**: 샘플 여섯 개(유지 완료, 도전 통과, 도전 미통과 완료, 미완료, 주간 초과 추가 완료, 주간 초과 추가 미완료)를 저장하면 XP 행이 4개(10·20·10·10)만 생기고 offline 재전송·다른 기기 sync에도 runId당 1행이면 통과(quickstart 1~9).

### Tests for User Story 1 ⚠️

- [ ] T014 [P] [US1] `XpRules` 단위 테스트: 샘플 여섯 개, `tracking.completed=true`인데 `stageRunRecognized=false`(교체 뒤 늦게 도착한 이전 사다리 기록)도 완료 XP 10, `completed=false`·null(측정 제외)이면 null, `LADDER_REPLACED` 뒤 이전 사다리 통과(`promotionApplied=false`) 보너스 없음, 판정 PENDING이면 null, 측정 `FIRST_VALID`·`INVALID_ASSESSMENT` 10·`PERMISSION_REVOKED`·`APP_EXIT` 없음 (android/core/domain/src/test/kotlin/com/learnrun/core/domain/engagement/XpRulesTest.kt)
- [ ] T015 [P] [US1] `XpRulesContractTest`: 서버가 같은 `SampleRunGenerator` fixture와 `xp-rules.json`으로 앱과 같은 lines·amount를 만드는지 확인 (server/src/test/kotlin/com/learnrun/engagement/xp/XpRulesContractTest.kt)
- [ ] T016 [P] [US1] Testcontainers 테스트: `OFFLINE_PENDING`·`DUPLICATE_MUTATION`으로 같은 run 3회 sync, 두 번째 기기 sync에도 runId당 1행, 측정은 foundation sync에서 적립, 기록 삭제·사다리 교체 뒤에도 행 유지 (server/src/test/kotlin/com/learnrun/engagement/xp/XpAwardServiceIntegrationTest.kt)
- [ ] T017 [P] [US1] `XpAwardWriter`·확정 병합 테스트: 판정 확정 직후 `PROVISIONAL` 행, 서버 행 수신 시 `CONFIRMED`, 값이 다르면 서버 값으로 바꾸고 불일치 로그, 서버 행이 먼저 오면 바로 `CONFIRMED` (android/core/data/src/test/kotlin/com/learnrun/core/data/engagement/XpAwardWriterTest.kt)
- [ ] T018 [P] [US1] "+N XP" 1초 테스트: in-memory Room에서 판정 확정(측정은 `MeasurementResult` 저장) 시각부터 `observeRunAward`가 행을 내보내고 `XpEarnedBadge`에 "+10 XP"가 보일 때까지 1초 이내, offline에서도 같은 결과 (android/core/data/src/test/kotlin/com/learnrun/core/data/engagement/XpAwardLatencyTest.kt)
- [ ] T019 [P] [US1] `XpEarnedBadge` Compose UI test: 행이 있으면 "+N XP", 없으면 아무것도 그리지 않음 (android/feature/engagement/src/test/kotlin/com/learnrun/feature/engagement/XpEarnedBadgeTest.kt)
- [ ] T020 [P] [US1] `EngagementSummaryHeader` 누적 XP Compose UI test: `observeTotal` 값(행 합계)을 그대로 표시, 행이 없으면 0 XP, 새 행이 들어오면 갱신 (android/feature/engagement/src/test/kotlin/com/learnrun/feature/engagement/EngagementSummaryHeaderXpTest.kt)

### Implementation for User Story 1

- [ ] T021 [US1] `XpRules.award` 구현: research R2 표, `xp-rules.json`을 build 때 읽어 `XpRuleTable` 생성, 012가 완료 여부를 다시 계산하지 않고 `start.kind`·`tracking.completed`·`promotionApplied`·`endReason`만 본다. `stageRunRecognized`는 쓰지 않는다 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/engagement/XpRules.kt)
- [ ] T022 [US1] `XpAwardWriter` 구현: 004 판정 확정 로컬 트랜잭션 뒤, 측정은 `MeasurementResult` 저장 뒤 `PROVISIONAL` 행 생성 (android/core/data/src/main/kotlin/com/learnrun/core/data/engagement/XpAwardWriter.kt)
- [ ] T023 [US1] 서버 `XpRuleTable`·`XpAwardService` 구현: 001 `POST /me/runs:sync`의 `judgement` 최종 반영 트랜잭션과 `POST /me/foundation:sync`의 `MeasurementResult` 반영 트랜잭션에 hook, 조건은 T021과 같은 `tracking.completed`+종류, `(userId, runId)` unique로 한 번만 생성 (server/src/main/kotlin/com/learnrun/engagement/xp/XpAwardService.kt)
- [ ] T024 [US1] `GET /me/xp-awards?cursor` 구현 (server/src/main/kotlin/com/learnrun/engagement/api/XpAwardController.kt)
- [ ] T025 [US1] `XpRepository` 구현(`observeRunAward`·`observeTotal`·`observeAwards`)과 증분 조회 결과로 `PROVISIONAL`→`CONFIRMED` 병합 (android/core/data/src/main/kotlin/com/learnrun/core/data/engagement/DefaultXpRepository.kt)
- [ ] T026 [P] [US1] `XpEarnedBadge` 구현 (android/feature/engagement/src/main/kotlin/com/learnrun/feature/engagement/XpEarnedBadge.kt)
- [ ] T027 [US1] `EngagementSummaryHeader`에 누적 XP 표시 구현 (android/feature/engagement/src/main/kotlin/com/learnrun/feature/engagement/EngagementSummaryHeader.kt)
- [ ] T028 [US1] 009 결과 화면에 `XpEarnedBadge`, 011 상단에 `EngagementSummaryHeader`를 끼우고, 화면이 아직 없으면 debug 미리보기에서 fake로 확인 (android/feature/engagement/src/main/kotlin/com/learnrun/feature/engagement/EngagementEntry.kt)

**Checkpoint**: XP 적립·표시·서버 확정이 동작한다

---

## Phase 4: User Story 2 - 매주 계획을 채우면 연속 기록이 이어진다 (Priority: P1)

**Goal**: 주별 004 완료 수와 그 주 월요일 기준 빈도로 성공 주를 판정하고 현재·최고 연속 기록을 계산한다. 012가 적용하는 것은 7일 지연 규칙 필터뿐이고 화면의 이번 주 완료 수는 004 값을 그대로 쓴다. 늦게 도착한 기록은 7일 안이면 다시 판정한다. 서버는 주 결과를 단조 병합해 다른 기기 복원에 쓴다.

**Independent Test**: 빈도 3, 3주 인정 수 3·3·2를 넣고 4주째 월요일 00:01로 Clock을 옮기면 연속 2 → 0, 최고 2로 남으면 통과(quickstart 10~23).

### Tests for User Story 2 ⚠️

- [ ] T029 [P] [US2] `StreakCalculator` 단위 테스트: 3·3·2주 기대값, 4주 성공 후 실패 시 best 4 유지, 도전 실패 인정 주 성공, 사다리 교체 주 보존, 수요일 빈도 3→4 예약 시 이번 주 3·다음 주 4, 앱 3주 꺼둔 뒤 순서대로 판정·결과 동일, 2주 건너뛰면 0, 첫 사다리 적용 주 이전은 판정 안 함 (android/core/domain/src/test/kotlin/com/learnrun/core/domain/engagement/StreakCalculatorTest.kt)
- [ ] T030 [P] [US2] 늦은 도착 테스트: `WATCH_ONLY` 일요일 run이 3일 뒤 도착하면 EVALUATED false→true·current 복구, 8일 뒤면 FINAL 유지·XP만, 일 23:50 시작·월 00:20 종료 run은 일요일 주, `TIMEZONE_CHANGED`에도 소속 주 이동 없음, 서버 미반영 run 포함 판정 (android/core/domain/src/test/kotlin/com/learnrun/core/domain/engagement/StreakLateArrivalTest.kt)
- [ ] T031 [P] [US2] Testcontainers 주 병합 테스트: 기기 A·B가 false/true를 어느 순서로 보내도 success true·completedCount max·best max, run 미동기화면 422 `RUNS_NOT_SYNCED`, 빈도 불일치면 422 `FREQUENCY_MISMATCH` (server/src/test/kotlin/com/learnrun/engagement/streak/StreakWeekMergeServiceIntegrationTest.kt)
- [ ] T032 [P] [US2] `StreakEvaluator` 테스트: `PENDING_SERVER` 주는 다음 run sync 뒤 재전송, 새 기기 복원 시 서버 주 결과·best로 current 재계산 (android/core/data/src/test/kotlin/com/learnrun/core/data/engagement/StreakEvaluatorTest.kt)
- [ ] T033 [P] [US2] `EngagementSummaryHeader` 주간 진행 Compose UI test: "이번 주 {완료}/{빈도}, 연속 {N}주"와 최고 연속 표시, 완료 수는 `WeeklyProgressReader` fake 값 그대로(7일 필터로 줄지 않음), 빈도를 넘으면 4/3처럼 실제 수 표시 (android/feature/engagement/src/test/kotlin/com/learnrun/feature/engagement/EngagementSummaryHeaderStreakTest.kt)

### Implementation for User Story 2

- [ ] T034 [US2] `StreakCalculator.evaluate` 구현: research R4 주 상태 전이(OPEN→EVALUATED→FINAL), `closesAt`=다음 주 월요일 0시+7일, `firstSeenAt < closesAt`만 집계(012가 적용하는 유일한 필터), 실패→성공만 허용, best는 max만 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/engagement/StreakCalculator.kt)
- [ ] T035 [US2] `run_arrivals` 기록 구현: run이 이 기기 Room에 처음 저장될 때(휴대폰 시작·워치 수신·서버 복원) `firstSeenAt` 저장 (android/core/data/src/main/kotlin/com/learnrun/core/data/engagement/RunArrivalRecorder.kt)
- [ ] T036 [US2] `StreakEvaluator` 구현: 앱 시작·run 판정 확정·워치 기록 도착·날짜 변경·복원 때 `WeeklyProgressReader` 값으로 계산해 `streak_weeks`·`streak_state` 갱신 (android/core/data/src/main/kotlin/com/learnrun/core/data/engagement/StreakEvaluator.kt)
- [ ] T037 [US2] 서버 `StreakWeekMergeService`와 `POST /me/engagement/streak-weeks:sync`, `GET /me/streak-weeks?cursor` 구현 (server/src/main/kotlin/com/learnrun/engagement/streak/StreakWeekMergeService.kt)
- [ ] T038 [US2] `StreakRepository` 구현: `observe`로 `StreakSummary`, 주 결과 sync와 `PENDING_SERVER` 재전송, 복원 시 서버 결과 반영 (android/core/data/src/main/kotlin/com/learnrun/core/data/engagement/DefaultStreakRepository.kt)
- [ ] T039 [US2] `EngagementSummaryHeader`에 "이번 주 {완료}/{빈도}, 연속 {N}주"와 최고 연속 기록 추가. 숫자는 004 값을 그대로 쓴다 (android/feature/engagement/src/main/kotlin/com/learnrun/feature/engagement/EngagementSummaryHeader.kt)

**Checkpoint**: 연속 기록 판정·복구·기기 간 병합이 동작한다

---

## Phase 5: User Story 3 - 하루 한 번 달리기 알림을 받는다 (Priority: P2)

**Goal**: 알림 기기에서 설정 시각에 알람이 울리면 발송 조건을 확인해 하루 최대 한 번 독려 알림을 보이고, 한 달 전 같은 날짜 기록이 있으면 돌아보기를 붙인다. 알람이 울릴 때마다 결과를 기록한다.

**Independent Test**: Room에 월·수·금 07:00 켜짐 설정을 넣고 Clock을 옮겨 조건 충족일에 한 번만 오고, 그날 달렸거나 이번 주 목표를 채웠으면 오지 않으며, 한 달 전 같은 날짜 기록이 있으면 문구가 붙으면 통과(quickstart 24~37).

### Tests for User Story 3 ⚠️

- [ ] T040 [P] [US3] `ReminderPlanner.decide` 단위 테스트: research R10 순서대로 `SKIPPED_NOT_ACTIVE`·`SKIPPED_NOT_SELECTED_DAY`(선택하지 않은 요일에 울림)·`MISSED_LATE`(61분)·`SKIPPED_NO_PERMISSION`·`SKIPPED_NO_STAGE`·`SKIPPED_ALREADY_SENT`·`SKIPPED_RAN_TODAY`(06:30 시작)·`SKIPPED_WEEK_DONE`·`SENT` (android/core/domain/src/test/kotlin/com/learnrun/core/domain/engagement/ReminderPlannerDecideTest.kt)
- [ ] T041 [P] [US3] `ReminderPlanner.next` 단위 테스트: 다음 선택 요일 계산, 이번 주 목표 달성 시 다음 주 첫 선택 요일, 목표 달성 다음 주 자동 재개, 시간대 변경 (android/core/domain/src/test/kotlin/com/learnrun/core/domain/engagement/ReminderPlannerNextTest.kt)
- [ ] T042 [P] [US3] `LookbackFinder` 단위 테스트: 3.2km 하루, 3/31 같은 없는 날짜 제외, 두 번 달린 날 거리·시간 합계와 가장 먼저 시작한 run 대상 (android/core/domain/src/test/kotlin/com/learnrun/core/domain/engagement/LookbackFinderTest.kt)
- [ ] T043 [P] [US3] 알림 문구 템플릿 코치 규칙 테스트: 종류별 제목·돌아보기 문장이 `CoachPhraseRuleChecker` 실패 0건 (android/core/domain/src/test/kotlin/com/learnrun/core/domain/engagement/ReminderCopyRuleTest.kt)
- [ ] T044 [P] [US3] Robolectric 테스트: 정확한 알람 허용 시 `setExactAndAllowWhileIdle`, 거부 시 `setAndAllowWhileIdle`, PendingIntent 1개, 같은 날 두 번 실행 시 `firedAt`이 다른 log 두 행과 두 번째 `SKIPPED_ALREADY_SENT`, 부팅 후 그날 알림 없이 다음 선택 요일 재예약, 본문 탭은 `learnrun://prerun`·action은 `learnrun://records/{runId}` (android/core/data/src/test/kotlin/com/learnrun/core/data/engagement/reminder/ReminderAlarmRobolectricTest.kt)
- [ ] T045 [P] [US3] Testcontainers reminder log 테스트: 같은 날 `firedAt`이 다른 두 행이 모두 저장, 같은 PK 재전송은 무시, SENT면 `lastSentOn` max 갱신 (server/src/test/kotlin/com/learnrun/engagement/notification/ReminderLogSyncIntegrationTest.kt)

### Implementation for User Story 3

- [ ] T046 [US3] `ReminderPlanner`(`next`·`decide`) 구현. "오늘 달렸다"는 `start.localDate`가 오늘인 run이 하나라도 있는 경우, 선택하지 않은 요일에 울리면 `SKIPPED_NOT_SELECTED_DAY` (android/core/domain/src/main/kotlin/com/learnrun/core/domain/engagement/ReminderPlanner.kt)
- [ ] T047 [P] [US3] `LookbackFinder` 구현: `minusMonths` 후 일(day) 비교 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/engagement/LookbackFinder.kt)
- [ ] T048 [P] [US3] 알림 문구 고정 템플릿과 `run_reminder` 채널(이름 "달리기 알림", importance DEFAULT)을 앱 시작 때 생성 (android/core/data/src/main/kotlin/com/learnrun/core/data/engagement/reminder/ReminderNotifications.kt)
- [ ] T049 [US3] `ReminderScheduler` 구현: 계정당 고정 requestCode, `canScheduleExactAlarms()`로 정확/부정확 선택, 꺼짐·권한 없음·알림 기기 아님이면 예약 안 함, `reminder_schedule`에 `blockedReason`·`nextDisplayAt` 기록 (android/core/data/src/main/kotlin/com/learnrun/core/data/engagement/reminder/ReminderScheduler.kt)
- [ ] T050 [US3] `ReminderAlarmReceiver` 구현: `decide` 결과로 알림 표시 또는 skip, 004 `NextRunKindReader`로 종류 문구, 돌아보기 본문과 "그날 기록 보기" action, 울릴 때마다 `firedAt`을 담은 `reminder_logs` 한 행과 `lastSentOn` 갱신, 다음 예약 (android/core/data/src/main/kotlin/com/learnrun/core/data/engagement/reminder/ReminderAlarmReceiver.kt)
- [ ] T051 [US3] `RescheduleReceiver` 구현: `BOOT_COMPLETED`·`TIMEZONE_CHANGED`·`TIME_SET`·`MY_PACKAGE_REPLACED`·정확한 알람 권한 변경 broadcast와 앱 복귀 때 다시 예약, manifest 등록 (android/core/data/src/main/kotlin/com/learnrun/core/data/engagement/reminder/RescheduleReceiver.kt)
- [ ] T052 [US3] 딥링크 `learnrun://prerun`→005 시작 화면, `learnrun://records/{runId}`→011 상세 연결, 로그인 계정이 없거나 다른 계정 run이면 홈 (android/app/src/main/kotlin/com/learnrun/app/navigation/EngagementDeepLinks.kt)
- [ ] T053 [US3] 서버 `POST /me/reminder-logs:sync`(append, PK userId·deviceId·localDate·firedAt)와 `notification_settings.lastSentOn` max 갱신 구현 (server/src/main/kotlin/com/learnrun/engagement/notification/ReminderLogController.kt)

**Checkpoint**: 로컬 알람·발송 조건·돌아보기·딥링크가 동작한다

---

## Phase 6: User Story 4 - 원하는 시간과 요일에 알림을 설정한다 (Priority: P2)

**Goal**: 처음에는 꺼져 있는 알림을 온보딩 마지막 안내(012 `RunReminderPrompt`, 002가 넣음)나 설정 화면에서 시간·요일을 골라 켜고, 바꾸면 다시 예약한다. OS 알림 권한은 "켜기"를 누를 때 012가 요청한다. 설정한 기기가 알림 기기가 되고 다른 기기의 예약은 정리된다.

**Independent Test**: 처음 꺼짐·요일 미선택, 온보딩 건너뛰기 가능, "매일" 선택, 요일 없이 켜면 막힘, 변경 시 예약 하나만 남고 다음 예정 갱신, 끄면 알림 없음, 다른 기기에서 같은 값이 보이면 통과(quickstart 38, 40~48).

### Tests for User Story 4 ⚠️

- [ ] T054 [P] [US4] `NotificationSettingsRepository.save(enabled, time, days)` 테스트: 켜는데 요일 없음 `DAYS_REQUIRED`·시간 없음 `TIME_REQUIRED`로 저장 안 함, Room·outbox 한 트랜잭션 후 `reschedule`, 변경 시 기존 예약 취소 후 새 예약 하나, 끄면 예약 취소, OS 권한 허용만으로 켜지지 않음 (android/core/data/src/test/kotlin/com/learnrun/core/data/engagement/NotificationSettingsRepositoryTest.kt)
- [ ] T055 [P] [US4] Testcontainers 테스트: `PUT /me/notification-settings`가 profile `notificationTime`·`notificationDays`와 `notification_settings`를 한 트랜잭션에 쓰고 profile revision 증가, 요일 없이 켜면 422 `DAYS_REQUIRED`, 저장한 적 없는 계정의 `GET`은 기본값(enabled=false), 요청 기기 외 push device로 `ENGAGEMENT_SETTINGS_CHANGED` payload 생성 (server/src/test/kotlin/com/learnrun/engagement/notification/NotificationSettingsIntegrationTest.kt)
- [ ] T056 [P] [US4] 설정 화면 Compose UI test: 첫 진입 꺼짐·요일 미선택·07:00 표시만, "매일"이면 월~일 선택, "다음 알림: 화요일 19:00", 권한 없음·목표 달성·다른 기기 알림 중 안내 (android/feature/engagement/src/test/kotlin/com/learnrun/feature/engagement/NotificationSettingsScreenTest.kt)
- [ ] T057 [P] [US4] `RunReminderPrompt` Compose UI test(002 연결 계약): 초기 꺼짐·요일 미선택·07:00, "매일" 칩, 요일 없이 "켜기"면 안내·`save` 0회, "켜기"를 누르면 API 33+에서 `POST_NOTIFICATIONS` 요청 1회 후 허용·거절 모두 `save(true, 19:00, 1~7)` 1회와 `onDone`, 건너뛰기는 `save`·권한 요청 0회와 `onSkip` (android/feature/engagement/src/test/kotlin/com/learnrun/feature/engagement/RunReminderPromptTest.kt)

### Implementation for User Story 4

- [ ] T058 [US4] 서버 `NotificationSettingsController`·`Service` 구현: `GET`·`PUT /me/notification-settings`, 시간·요일은 001 `user_profiles`, 켜짐·`notificationDeviceId`는 `notification_settings`, 행이 없으면 기본값 응답, 서버 수신 순서 last-write (server/src/main/kotlin/com/learnrun/engagement/notification/NotificationSettingsService.kt)
- [ ] T059 [US4] `NotificationSettingsRepository` 구현: `observe`(다음 예정·차단 사유·정확한 알람 허용 여부·이 기기가 알림 기기인지), `save(enabled, time, days)`, `claimThisDevice`. 001 `ProfileRepository.patch`로 알림 필드를 바꾸지 않는다 (android/core/data/src/main/kotlin/com/learnrun/core/data/engagement/DefaultNotificationSettingsRepository.kt)
- [ ] T060 [US4] `NotificationSettingsScreen`과 ViewModel 구현: 켜짐·시간(초깃값 07:00, 저장 전 profile에 쓰지 않음)·요일·"매일" 칩, 다음 알림 또는 차단 사유 안내, "정시에 받기" 링크(`ACTION_REQUEST_SCHEDULE_EXACT_ALARM`), "이 기기로 받기", 켤 때 API 33+면 `POST_NOTIFICATIONS` 요청 (android/feature/engagement/src/main/kotlin/com/learnrun/feature/engagement/settings/NotificationSettingsScreen.kt)
- [ ] T061 [US4] 002가 온보딩 마지막 단계에 넣는 단독 composable `RunReminderPrompt(onDone, onSkip)`와 ViewModel 구현: contracts/android-interfaces.md "002 연결 계약"대로 "켜기"에서 `POST_NOTIFICATIONS` 요청 후 `save(true, time, days)`와 `onDone`, 건너뛰기는 저장 없이 `onSkip`. 002 화면 파일은 건드리지 않는다 (android/feature/engagement/src/main/kotlin/com/learnrun/feature/engagement/onboarding/RunReminderPrompt.kt)
- [ ] T062 [US4] app 모듈 route 연결: 001 설정 화면의 알림 항목에서 `NotificationSettingsScreen`으로 가는 route를 `LearnRunNavHost`에 추가한다. 온보딩 graph의 알림 slot에 `RunReminderPrompt`를 넘기는 일은 002가 같은 파일에서 한다 (android/app/src/main/kotlin/com/learnrun/app/navigation/LearnRunNavHost.kt)
- [ ] T063 [P] [US4] 서버 `PushDeviceController`(`PUT`·`DELETE /me/push-devices/{deviceId}`, 같은 token이 다른 계정에 있으면 그 행 삭제) 구현 (server/src/main/kotlin/com/learnrun/engagement/push/PushDeviceController.kt)
- [ ] T064 [US4] `FcmSender` 구현: data-only, `schema`·`type`·`sentAt` 공통 key, type별 collapse·ttl·priority, `UNREGISTERED`·`INVALID_ARGUMENT`면 행 삭제, `UNAVAILABLE`·`INTERNAL` 최대 3회 backoff, `push.provider=log`면 로그만. 설정 저장 뒤 `ENGAGEMENT_SETTINGS_CHANGED` 발송 (server/src/main/kotlin/com/learnrun/engagement/push/FcmSender.kt)
- [ ] T065 [US4] `PushTokenRegistrar` 구현: 로그인·`onNewToken` 때 `PUT /me/push-devices/{deviceId}` 즉시 시도, 실패하면 다음 앱 시작 때 재시도, 로그아웃 때 `DELETE` (android/core/data/src/main/kotlin/com/learnrun/core/data/engagement/push/PushTokenRegistrar.kt)
- [ ] T066 [US4] `LearnRunMessagingService` 구현: `ENGAGEMENT_SETTINGS_CHANGED` 수신 시 revision 비교 후 expedited work `engagement-push-sync`로 설정 조회·`reschedule`, 알림 기기가 아니면 예약 취소, 모르는 schema·type 무시 (android/app/src/main/kotlin/com/learnrun/app/push/LearnRunMessagingService.kt)

**Checkpoint**: 알림 설정·온보딩 알림 단계·재예약·기기 간 동기화가 동작한다

---

## Phase 7: Polish & Cross-Cutting Concerns

**Purpose**: 계정 삭제·로그아웃 정리, 복원 조회, 지표, 실기기 검증

- [ ] T067 [P] `GET /me/engagement`(누적 XP·최고 연속 기록·알림 설정) 구현과 새 기기 복원 때 호출 연결 (server/src/main/kotlin/com/learnrun/engagement/api/EngagementController.kt)
- [ ] T068 계정 삭제 정리: 001 `DELETE /me` 커밋 직후 session 폐기·`push_devices` 삭제 전에 001 계약 1.1.0 `accountHint`를 담은 `ACCOUNT_DELETED` 발송, 012 테이블 삭제를 001 절차에 포함 (server/src/main/kotlin/com/learnrun/engagement/push/EngagementAccountDeletionHandler.kt)
- [ ] T069 앱 정리 흐름: `ACCOUNT_DELETED` 수신 시 로그인 응답의 `accountHint`와 같으면, 또는 API 401/403에서 알람 취소·표시 중 알림 제거·Room 정리 시작, 로그아웃은 이 기기 예약 취소와 token 삭제 (android/app/src/main/kotlin/com/learnrun/app/push/LearnRunMessagingService.kt)
- [ ] T070 [P] 지표 조회 SQL 작성: SC-003 `postedAt - scheduledFor`를 `exact=true`는 5분, `exact=false`는 60분 기준으로 나눠 비율 계산, 같은 계정·날짜 SENT 2건 이상 0, SC-004 SENT 날짜 run 비율 대 알림 꺼진 사용자, SC-005 4주 연속 성공 직후 주 run 비율 (server/src/main/resources/engagement/metrics.sql)
- [ ] T071 실기기 알람 검증: Android 14(정확한 알람 허용·거부)와 Android 12 기기에서 debug 메뉴 "다음 알람 즉시 실행"으로 quickstart 24~39를 확인하고 기기별 지연 분포를 결과 기록 파일에 남긴다 (specs/012-streak-xp-notifications/verification.md)
- [ ] T072 quickstart 1~49 전체 시나리오를 실행하고 시나리오별 결과·확인 일시·실패 원인을 결과 기록 파일에 남긴다 (specs/012-streak-xp-notifications/verification.md)

---

## Dependencies & Execution Order

### Phase Dependencies

- **001 Setup·Foundational**: 012 Setup 전에 끝나야 한다. 001 run sync·foundation sync, profile 알림 필드, `PermissionStateProvider`, `CoachPhraseRuleChecker`, `SampleRunGenerator`, outbox를 쓴다.
- **Setup(Phase 1)** → **Foundational(Phase 2)** → User Story phase들
- **US1(Phase 3)**: Foundational 뒤. MVP
- **US2(Phase 4)**: Foundational 뒤 독립. T039는 US1의 `EngagementSummaryHeader`(T027) 뒤
- **US3(Phase 5)**: Foundational 뒤 독립(Room에 넣은 설정으로 검증). `SKIPPED_WEEK_DONE`은 004 fake 값을 쓴다
- **US4(Phase 6)**: US3의 `ReminderScheduler`(T049) 뒤(저장 후 재예약)
- **Polish(Phase 7)**: T068·T069는 US4의 push 구성 뒤

### 다른 spec 의존

- 004 `WeeklyProgressReader`·`NextRunKindReader`, 판정 확정 trigger: T007 fake로 먼저 검증하고 004 구현이 나오면 실제 port를 주입한다. 이름이 다르면 004 쪽을 따른다.
- 009 결과 화면, 011 상단, 005 시작 화면: T028·T052에서 연결하고, 화면이 없으면 debug 미리보기로 확인한다.
- **002 온보딩 마지막 단계**: 화면·저장·OS 알림 권한 요청은 012 소유다. 002는 T061 `RunReminderPrompt(onDone, onSkip)`(저장은 T059 `save(enabled, time, days)`)를 app 모듈 `LearnRunNavHost`에서 온보딩 graph의 알림 slot으로 넘겨 넣기만 하고, `onDone`·`onSkip`에서 온보딩 단계를 끝낸다. T061·T059 전에는 002가 자리 표시 composable로 검증한다.
- **001 계약 1.1.0 사용 항목**
  - `Tracking.completed`(006 FR-039, 인터벌은 007이 같은 값을 채움): T014, T021, T023
  - 로그인 응답 `accountHint`(계정 삭제 FCM 대조용): T068, T069

### Within Each User Story

- 테스트를 먼저 쓰고 실패를 확인한 뒤 구현한다.
- 순수 규칙(core/domain) → Room·repository(core/data) → 서버 → Compose 순서다.

---

## Parallel Example: User Story 1

```text
# 테스트 먼저 병렬로
T014 XpRulesTest
T015 XpRulesContractTest
T016 XpAwardServiceIntegrationTest
T017 XpAwardWriterTest
T018 XpAwardLatencyTest
T019 XpEarnedBadgeTest
T020 EngagementSummaryHeaderXpTest
```

## Parallel Example: User Story 3

```text
T040 ReminderPlannerDecideTest
T041 ReminderPlannerNextTest
T042 LookbackFinderTest
T043 ReminderCopyRuleTest
T044 ReminderAlarmRobolectricTest
T045 ReminderLogSyncIntegrationTest
```

---

## Implementation Strategy

### MVP First (User Story 1)

1. Phase 1 Setup, Phase 2 Foundational을 끝낸다.
2. Phase 3 US1을 끝내고 quickstart 1~9를 확인한다. 결과 화면 "+N XP"와 011 누적 XP가 보이면 데모할 수 있다.

### Incremental Delivery

1. US1(XP) → US2(연속 기록)까지가 P1 범위다.
2. US3(로컬 알람)과 US4(설정·온보딩 알림 단계·기기 간 동기화)를 더한다. Firebase 프로젝트가 확인되기 전에는 `push.provider=log`로 둔다.
3. Polish에서 계정 삭제 정리와 실기기 알람 검증을 끝낸다.
