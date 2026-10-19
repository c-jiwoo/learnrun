# Tasks: 기반 — 계정·권한·동의·공통 도메인 모델

**Input**: `specs/001-foundation/`의 spec.md, plan.md, research.md, data-model.md, contracts/(openapi.yaml, android-interfaces.md), quickstart.md

**Prerequisites**: 없음. 001은 저장소 전체 초기화(Setup)와 002~014가 함께 쓰는 공통 계약(Foundational)을 맡는다.

**Tests**: quickstart.md의 자동 테스트(JUnit5, Room in-memory, Robolectric, Compose UI test, Testcontainers, OpenAPI 계약 검사, `checkCoachPhrases`)를 task로 넣었다. SC-006(유실 0), SC-007·SC-009(0건), SC-008(위반 0건)은 자동 검증 task가 있다. 테스트 task는 같은 phase의 구현 task보다 앞에 두고, 먼저 실패하는 것을 확인한다.

**Organization**: Setup → Foundational → User Story(P1: US1·US2·US4·US5 → P2: US3 → P3: US6) → Polish 순서다.

## 표기

- **[P]**: 다른 파일을 건드리고 앞선 미완료 task에 의존하지 않아 병렬로 할 수 있다.
- **[USk]**: spec.md의 User Story k에 속한 task. Setup·Foundational·Polish에는 붙이지 않는다.
- Android 패키지는 `com.learnrun.*`, 서버 패키지는 `com.learnrun.<domain>`이다. 경로는 plan.md Project Structure를 따른다.

---

## Phase 1: Setup

**목적**: 모노레포 전체(android·server·shared)를 만들고 로컬과 CI에서 lint·test를 돌릴 수 있게 한다. 002~012의 Setup은 자기 feature 모듈만 추가하고 이 phase를 전제로 한다.

- [ ] T001 Android Gradle 프로젝트 뼈대를 만든다: Gradle wrapper, `settings.gradle.kts`(`:app`, `:wear`, `:core:domain`, `:core:data`, `:core:designsystem`, `:core:fixtures`, `:feature:foundation` include), 루트 `build.gradle.kts` (android/settings.gradle.kts, android/build.gradle.kts, android/gradlew, android/gradlew.bat, android/gradle/wrapper/)
- [ ] T002 version catalog에 Kotlin 2.2.20, AGP, Compose BOM, Compose for Wear OS, Hilt, Coroutines, Room, WorkManager, Retrofit, OkHttp, kotlinx.serialization, Credential Manager, JUnit5, Turbine, Robolectric 버전을 고정하고 dependency locking을 켠다 (android/gradle/libs.versions.toml, android/gradle.properties)
- [ ] T003 [P] `core/domain` 순수 Kotlin JVM 모듈을 만든다. Android·Room·Retrofit 의존성 없이 JUnit5·coroutines-test·Turbine만 둔다 (android/core/domain/build.gradle.kts)
- [ ] T004 [P] `core/data` Android library 모듈을 만든다. minSdk 28, compileSdk 37, JVM 17, core library desugaring, Room schema export, `fake`/`server` product flavor를 설정한다 (android/core/data/build.gradle.kts)
- [ ] T005 [P] `core/designsystem`(Compose), `core/fixtures`(debug/test 전용 소비) 모듈을 만든다 (android/core/designsystem/build.gradle.kts, android/core/fixtures/build.gradle.kts)
- [ ] T006 [P] phone 앱 모듈을 만든다. `fake`/`server` flavor로 `fakeDebug`·`serverDebug` variant를 구성하고 Hilt Application·MainActivity를 둔다 (android/app/build.gradle.kts, android/app/src/main/AndroidManifest.xml, android/app/src/main/kotlin/com/learnrun/app/LearnRunApplication.kt, android/app/src/main/kotlin/com/learnrun/app/MainActivity.kt)
- [ ] T007 [P] Wear OS 앱 모듈을 만든다(minSdk 30, Compose for Wear OS, `core:domain`·`core:data` 의존) (android/wear/build.gradle.kts, android/wear/src/main/AndroidManifest.xml, android/wear/src/main/kotlin/com/learnrun/wear/WearApplication.kt)
- [ ] T008 [P] `feature/foundation` 모듈을 만들고 `core:domain`·`core:designsystem`만 의존하게 한다. feature에서 Retrofit·DAO를 직접 참조하지 못하게 의존성을 막는다 (android/feature/foundation/build.gradle.kts)
- [ ] T009 [P] Android ktlint·Android lint 설정을 넣고 `./gradlew lint ktlintCheck`가 전 모듈에서 돌게 한다 (android/.editorconfig, android/lint.xml, android/build.gradle.kts)
- [ ] T010 서버 Spring Boot 3.5.16 프로젝트를 만든다: Gradle wrapper, Kotlin 2.2.20 plugin, JDK 21 toolchain, Spring MVC·Security·Data JPA·Flyway·Jackson Kotlin, JUnit5·Testcontainers, `local` profile 환경 변수 바인딩 (server/settings.gradle.kts, server/build.gradle.kts, server/gradlew, server/src/main/kotlin/com/learnrun/LearnRunServerApplication.kt, server/src/main/resources/application.yml, server/src/main/resources/application-local.yml)
- [ ] T011 [P] PostgreSQL 16 개발 환경을 healthcheck와 함께 정의한다 (server/compose.yaml)
- [ ] T012 [P] 서버 ktlint 설정을 넣고 `./gradlew ktlintCheck test`가 돌게 한다 (server/.editorconfig, server/build.gradle.kts)
- [ ] T013 [P] `shared/` 폴더를 만들고 코치 규칙 원본 초기본을 둔다: `version`, `displayName=코치`, `speechLevel=HAEYO`, `maxSentencesPerUtterance=1`, `maxSpeechDurationMs=3000`, `textWarningLength=20`, `forbiddenExpressions`, `safeStopPhrase=멈추고 쉬어요` (shared/coach/coach-rules.json)
- [ ] T014 GitLab CI에서 Android `lint`·`ktlintCheck`·`:core:domain:test`·`:core:data:testFakeDebugUnitTest`·`:core:fixtures:test`, 서버 `ktlintCheck`·`test`(Docker 서비스로 Testcontainers)를 돌린다 (.gitlab-ci.yml)

**Checkpoint**: `android/`·`server/`가 빈 테스트로 빌드되고 CI가 초록이다. `docker compose -f server/compose.yaml up -d` 후 서버가 뜬다.

---

## Phase 2: Foundational

**목적**: 002~014가 기다리는 공통 계약 1.0.0을 코드로 만든다. 도메인 모델·port, Room·outbox·SyncCoordinator, 인증 클라이언트, fake API, 샘플 fixture, 앱 내비게이션 뼈대, 서버 공통 계층이다.

**⚠️ 중요**: 이 phase가 끝나기 전에는 001의 User Story와 002~014 작업을 시작하지 않는다.

### 도메인 모델과 port (core/domain)

- [ ] T015 [P] 공통 타입 검증 테스트를 쓴다: NaN·Infinity 거절, `PaceRange` 0 < fast ≤ slow, `Goal` 축별 묶음(RECORD = distance + targetTime, WEIGHT = weight + periodWeeks), null과 0 구분 (android/core/domain/src/test/kotlin/com/learnrun/core/domain/model/CommonTypesTest.kt)
- [ ] T016 [P] 공통 타입과 결과 표현을 만든다: `Id`, `Axis`, `Goal`, `PaceRange`, `RunMode`, `PhonePosition`, `DomainResult`·`DomainError`(Unauthenticated/Offline/Validation/Conflict/ConsentRequired/Unavailable), `Clock`·`IdGenerator` port (android/core/domain/src/main/kotlin/com/learnrun/core/domain/model/CommonTypes.kt, android/core/domain/src/main/kotlin/com/learnrun/core/domain/common/DomainResult.kt, android/core/domain/src/main/kotlin/com/learnrun/core/domain/common/Clock.kt)
- [ ] T017 [P] 달력 소속·상태 전이 테스트를 쓴다: `zoneId`로 `localDate`·Monday `belongingWeek` 계산, 시간대 변경 후 불변, 목표 변경 예약 `effectiveOn`(월요일에 바꿔도 다음 월요일), `judgementStatus` 전이와 `promotionApplied` 한 번 전이 (android/core/domain/src/test/kotlin/com/learnrun/core/domain/model/CalendarAndTransitionTest.kt)
- [ ] T018 [P] `User`, `UserProfile`, `GoalChangeReservation` 모델과 `effectiveOn` 계산을 만든다(data-model 1~3절) (android/core/domain/src/main/kotlin/com/learnrun/core/domain/model/User.kt, android/core/domain/src/main/kotlin/com/learnrun/core/domain/model/UserProfile.kt, android/core/domain/src/main/kotlin/com/learnrun/core/domain/model/GoalChangeReservation.kt)
- [ ] T019 [P] `StageState`, `MeasurementResult`, `LadderReservation`, `LadderReplacementHistory` 모델과 상태 enum을 만든다(data-model 4·9~11절) (android/core/domain/src/main/kotlin/com/learnrun/core/domain/model/stage/)
- [ ] T020 [P] `RunRecord` aggregate를 만든다: `GoalSnapshot`, `RoutePoint`, `Split`, `CadenceSample`, `HeartRateSample`, `Pause`, `WeatherHour`, `FatigueSignal`, `VoiceLog`, `Recommendation`, `Interval`, `CheckIn`, `RunStartSnapshot`·`Judgement`, `CalorieEstimate`, `TargetDistanceMeasurement`, `syncState`(data-model 5~8·12절) (android/core/domain/src/main/kotlin/com/learnrun/core/domain/model/run/)
- [ ] T021 [P] `PermissionState`, `ConsentRecord`, `ConsentState`(효력 계산, `RECONSENT_REQUIRED` 포함), `ConsentSnapshot`, `CoachCharacterRules` 모델을 만든다(data-model 13~15절) (android/core/domain/src/main/kotlin/com/learnrun/core/domain/model/PermissionState.kt, android/core/domain/src/main/kotlin/com/learnrun/core/domain/model/consent/, android/core/domain/src/main/kotlin/com/learnrun/core/domain/model/CoachCharacterRules.kt)
- [ ] T022 android-interfaces.md의 공개 port를 선언한다: `AuthRepository`, `ProfileRepository`, `StageRepository`, `RunRepository`, `ConsentRepository`, `SyncCoordinator`, `PermissionStateProvider`, `StageRuleEngine`, `JudgementEngine`, `CalorieEstimator`, `FeedbackRepository`, `CoachPhraseRuleChecker` (android/core/domain/src/main/kotlin/com/learnrun/core/domain/port/)

### Room·outbox (core/data)

- [ ] T023 [P] Room in-memory DAO 테스트를 쓴다: run aggregate 저장·조회 왕복(빈 목록과 null 구분, 하위 표 순서), run 저장과 outbox 추가 원자성, 계정별 DB 격리 (android/core/data/src/test/kotlin/com/learnrun/core/data/db/RunAggregateDaoTest.kt, android/core/data/src/test/kotlin/com/learnrun/core/data/db/OutboxDaoTest.kt)
- [ ] T024 계정·프로필·스테이지 쪽 Room entity·DAO를 만든다: `users`, `user_profiles`, `goal_change_reservations`, `stage_states`, `measurement_results`, `ladder_reservations`, `ladder_replacement_history`, `consent_records`, `permission_states` (android/core/data/src/main/kotlin/com/learnrun/core/data/db/entity/, android/core/data/src/main/kotlin/com/learnrun/core/data/db/dao/)
- [ ] T025 run aggregate Room entity·DAO를 만든다: `runs`(start snapshot·judgement typed 열), `run_route_points`, `run_splits`, `run_cadence_samples`, `run_heart_rate_samples`, `run_pauses`, `run_weather`, `run_signals`, `run_voice_logs`, `run_intervals`, `run_calorie_estimates`, `run_target_distance_measurements`, `check_ins` (android/core/data/src/main/kotlin/com/learnrun/core/data/db/entity/run/, android/core/data/src/main/kotlin/com/learnrun/core/data/db/dao/RunDao.kt)
- [ ] T026 `outbox`, `sync_cursors` entity·DAO와 TypeConverter, `LearnRunDatabase`(schema export 1)를 만들고 계정별 DB 파일을 열고 잠그는 `UserDatabaseProvider`를 둔다 (android/core/data/src/main/kotlin/com/learnrun/core/data/db/LearnRunDatabase.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/db/UserDatabaseProvider.kt, android/core/data/schemas/)

### 네트워크·인증 클라이언트 (core/data)

- [ ] T027 [P] openapi.yaml 예제로 DTO 직렬화 테스트를 쓴다: camelCase·RFC3339 UTC·UUID, 알 수 없는 선택 필드 무시, 알 수 없는 enum 원문 보존 (android/core/data/src/test/kotlin/com/learnrun/core/data/network/DtoSerializationTest.kt)
- [ ] T028 openapi.yaml 1.0.0과 같은 kotlinx.serialization DTO와 도메인 매퍼, Retrofit `FoundationApi`를 만든다 (android/core/data/src/main/kotlin/com/learnrun/core/data/network/dto/, android/core/data/src/main/kotlin/com/learnrun/core/data/network/FoundationApi.kt)
- [ ] T029 인증 클라이언트를 만든다: Android Keystore로 감싼 `TokenStore`, access token을 붙이는 OkHttp interceptor, 401이면 refresh를 한 번만 하는 `Authenticator`. 토큰은 로그에 남기지 않는다 (android/core/data/src/main/kotlin/com/learnrun/core/data/auth/TokenStore.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/network/AuthInterceptor.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/network/TokenRefreshAuthenticator.kt)
- [ ] T030 `FakeFoundationApi`를 만든다. 같은 DTO로 revision 충돌(409)·401·429·timeout·부분 성공·동의 문구 버전 변경을 재현한다 (android/core/data/src/fake/kotlin/com/learnrun/core/data/network/FakeFoundationApi.kt)

### Repository·동기화 (core/data)

- [ ] T031 [P] SyncCoordinator 테스트를 쓴다(FakeFoundationApi): 동의→profile/기반 상태→run 전송 순서, ack와 outbox 삭제·cursor 갱신이 한 트랜잭션, 프로세스 재시작 시 SYNCING→PENDING 복구, 401 refresh 1회·409 CONFLICT·422 수정 필요, ack보다 로컬 revision이 앞서면 SYNCED 아님 (android/core/data/src/test/kotlin/com/learnrun/core/data/sync/SyncCoordinatorTest.kt)
- [ ] T032 [P] Repository 테스트를 쓴다: `RunRepository.start`가 UUID·시작 조건·outbox를 한 트랜잭션으로 저장, watch가 넘긴 runId는 새로 만들지 않음, 시작 snapshot 재저장 거절, `ProfileRepository.reserveChange`의 동일 항목 재변경 시 이전 예약 취소 (android/core/data/src/test/kotlin/com/learnrun/core/data/repository/RunRepositoryImplTest.kt, android/core/data/src/test/kotlin/com/learnrun/core/data/repository/ProfileRepositoryImplTest.kt)
- [ ] T033 [P] `ProfileRepositoryImpl`(즉시 적용 필드 patch, 목표 변경 예약·취소, 월요일 적용)을 만든다 (android/core/data/src/main/kotlin/com/learnrun/core/data/repository/ProfileRepositoryImpl.kt)
- [ ] T034 [P] `RunRepositoryImpl`(start·appendTracking·finish·supplementReport, 영역별 localRevision)을 만든다 (android/core/data/src/main/kotlin/com/learnrun/core/data/repository/RunRepositoryImpl.kt)
- [ ] T035 [P] `StageRepositoryImpl`의 저장·관찰 부분(observe, observeReservations, saveAssessment, finalizeJudgement의 runId 기준 1회 저장)을 만든다. `prepareStart`의 규칙은 `StageRuleEngine`(004)에 위임한다 (android/core/data/src/main/kotlin/com/learnrun/core/data/repository/StageRepositoryImpl.kt)
- [ ] T036 [P] `ConsentRepositoryImpl`의 로컬 저장·관찰·`snapshotAtStart`를 만든다(철회·재동의·버전 처리는 US5) (android/core/data/src/main/kotlin/com/learnrun/core/data/repository/ConsentRepositoryImpl.kt)
- [ ] T037 `SyncCoordinatorImpl`과 `SyncWorker`를 만든다: 네트워크 조건 one-time unique work, 앱 복귀·종료 저장·연결 복구 때 즉시 호출, 지수 backoff·jitter, 계정별 격리, `observeStatus()` (android/core/data/src/main/kotlin/com/learnrun/core/data/sync/SyncCoordinatorImpl.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/sync/SyncWorker.kt)
- [ ] T038 Hilt 모듈로 `fakeDebug`는 Room + FakeFoundationApi, `serverDebug`는 Room + Retrofit adapter를 주입한다 (android/core/data/src/main/kotlin/com/learnrun/core/data/di/DataModule.kt, android/core/data/src/fake/kotlin/com/learnrun/core/data/di/ApiModule.kt, android/core/data/src/server/kotlin/com/learnrun/core/data/di/ApiModule.kt)

### 샘플 fixture (core/fixtures)

- [ ] T039 [P] fixture 결정성 테스트를 쓴다: 같은 seed·clock·owner는 같은 id·수치·시각, 시나리오끼리 id 겹치지 않음, 모든 bundle이 data-model 검증 규칙을 통과 (android/core/fixtures/src/test/kotlin/com/learnrun/core/fixtures/SampleRunGeneratorTest.kt)
- [ ] T040 `SampleRunGenerator`·`SampleScenario`·`SampleBundle.seedInto`를 만들고 달리기 시나리오를 채운다: `FIRST_VALID`, `INVALID_ASSESSMENT`, `MAINTENANCE`, `CHALLENGE_PASS`, `CHALLENGE_FAIL`, `INTERVAL`, `FATIGUE`, `HIGH_HEART_RATE`, `WATCH_ONLY`, `NO_CADENCE`, `PERMISSION_REVOKED`, `NO_WEIGHT`, `TARGET_DISTANCE_REACHED`, `TARGET_DISTANCE_INCOMPLETE`, `WEEK_BOUNDARY`, `TIMEZONE_CHANGED`, `LADDER_REPLACED` (android/core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/SampleRunGenerator.kt, android/core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/SampleScenario.kt)
- [ ] T041 동기화·동의 시나리오를 더한다: `OFFLINE_PENDING`, `DUPLICATE_MUTATION`, `SAME_TIME_DIFFERENT_IDS`, `CONSENT_WITHDRAWN`, `CONSENT_VERSION_CHANGED`, `RECONSENTED` (android/core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/SyncConsentScenarios.kt)
- [ ] T042 [P] 순수 단위 테스트용 InMemory repository를 만든다 (android/core/fixtures/src/main/kotlin/com/learnrun/core/fixtures/fake/)
- [ ] T043 debug 빌드 전용 샘플 주입 메뉴를 만든다. 운영 빌드에는 generator가 들어가지 않는다 (android/app/src/debug/kotlin/com/learnrun/app/debug/SampleInjectorScreen.kt)

### 앱 뼈대 (designsystem·app)

- [ ] T044 [P] Compose 테마·색·타이포·공통 버튼/다이얼로그를 만든다 (android/core/designsystem/src/main/kotlin/com/learnrun/core/designsystem/)
- [ ] T045 [P] 내비게이션·설정 뼈대 UI 테스트를 쓴다: 하단 탭 스테이지·나의 기록·설정 3개, 첫 유효 측정 전 잠긴 스테이지 홈, 설정 그룹 순서(계정→목표·달리기→알림→연결→권한·기록 안정성→개인정보·동의) (android/app/src/test/kotlin/com/learnrun/app/navigation/NavigationShellTest.kt)
- [ ] T046 NavHost·하단 탭(FR-026)과 설정 화면 그룹 뼈대(FR-027)를 만든다. 각 항목은 담당 feature destination 자리만 두고 친구 탭·그룹은 MVP2 플래그로 숨긴다 (android/app/src/main/kotlin/com/learnrun/app/navigation/LearnRunNavHost.kt, android/app/src/main/kotlin/com/learnrun/app/settings/SettingsScreen.kt)

### 서버 공통 (server)

- [ ] T047 [P] 서버 테스트 기반을 만든다: Testcontainers PostgreSQL 16 base class, `specs/001-foundation/contracts/openapi.yaml`로 요청·응답을 검사하는 `OpenApiContractValidator` (server/src/test/kotlin/com/learnrun/support/PostgresIntegrationTest.kt, server/src/test/kotlin/com/learnrun/support/OpenApiContractValidator.kt)
- [ ] T048 [P] 공통 오류 응답 `{error:{code,message,traceId,details}}`, 전역 예외 처리, `Clock` bean, 계약 버전 상수, 로그 redaction 필터(토큰·생년월일·좌표)를 만든다 (server/src/main/kotlin/com/learnrun/shared/)
- [ ] T049 계정·동의·세션 표 Flyway migration을 만든다: `users`, `user_profiles`, `auth_sessions`, `consent_documents`, `consent_records`, `sync_mutations`, `change_log` (server/src/main/resources/db/migration/V1__foundation_accounts.sql)
- [ ] T050 기록·스테이지 표 Flyway migration을 만든다: `runs`(조회 키·상태 열 + `start_snapshot`·`tracking`·`report`·`judgement` JSONB, 영역별 revision), `run_calorie_estimates`, `run_target_distance_measurements`, `check_ins`, `goal_change_reservations`, `stage_states`, `measurement_results`, `ladder_reservations`, `ladder_replacement_history` (server/src/main/resources/db/migration/V2__foundation_runs_stage.sql)
- [ ] T051 자체 access JWT 검증 필터와 SecurityConfig를 만든다. 매 요청 계정 status·session 폐기를 확인한다(발급·refresh는 US1) (server/src/main/kotlin/com/learnrun/auth/JwtService.kt, server/src/main/kotlin/com/learnrun/auth/SecurityConfig.kt)

**Checkpoint**: 002~014는 `core/domain` 모델·port, `core/fixtures` 샘플, `fakeDebug` variant로 자기 기능을 개발할 수 있다(SC-005).

---

## Phase 3: User Story 1 - 계정을 만들고 어디서든 내 기록을 이어 본다 (Priority: P1) 🎯 MVP

**Goal**: Google 계정으로 가입·로그인·로그아웃·계정 삭제를 하고, 재설치 뒤 같은 계정으로 닉네임·목표·스테이지·기록을 그대로 본다.

**Independent Test**: quickstart US1 1-1~1-8. 가입 → 로그아웃·재로그인 → 재설치 후 로그인 → 탈퇴까지 돌려 같은 닉네임과 저장 데이터가 보이면 통과.

### Tests for User Story 1

- [ ] T052 [P] [US1] 인증 endpoint 계약 테스트를 쓴다: `POST /auth/challenges`, `/auth/google`, `/auth/refresh`, `/auth/logout`, `/me/deletion-challenges`, `DELETE /me`, `GET·PATCH /me/profile` (server/src/test/kotlin/com/learnrun/auth/AuthContractTest.kt)
- [ ] T053 [P] [US1] 가입 통합 테스트를 쓴다: 만 14세 미만 422·`users`/`consent_records` 행 없음, 생년월일 원문이 DB·로그에 없음, User·Profile·AI_FEEDBACK 동의가 한 트랜잭션, 같은 Google subject는 새로 만들지 않고 로그인, AI 동의 없으면 계정 미생성(SC-009) (server/src/test/kotlin/com/learnrun/auth/SignupIntegrationTest.kt)
- [ ] T054 [P] [US1] 세션·삭제 통합 테스트를 쓴다: refresh 회전, 재사용 시 family 전체 폐기, 로그아웃 뒤 refresh 401, 삭제 요청 즉시 DELETION_PENDING·session 폐기·`purgeAt=요청+30일`, 대기 중 로그인·재가입 거절 (server/src/test/kotlin/com/learnrun/auth/SessionAndDeletionIntegrationTest.kt)
- [ ] T055 [P] [US1] `AuthRepositoryImpl` 테스트를 쓴다: 로그아웃 `UPLOAD_FIRST`/`KEEP_LOCAL`, 보관한 DB·outbox는 같은 계정 재로그인에서만 열림, 삭제 확정 시 로컬 기록·outbox 제거와 작업 취소 (android/core/data/src/test/kotlin/com/learnrun/core/data/auth/AuthRepositoryImplTest.kt)
- [ ] T056 [P] [US1] 가입 화면 Compose UI 테스트를 쓴다: 닉네임 2~12자 검증, 네트워크 없을 때 이유와 재시도, 닉네임·동의 단계에서 종료 후 재실행하면 닉네임부터 다시 시작, 필수 동의 거절 시 "다시 동의"·"가입 취소" (android/feature/foundation/src/androidTest/kotlin/com/learnrun/feature/foundation/signup/SignupFlowTest.kt)

### Implementation for User Story 1

- [ ] T057 [US1] Google ID token 검증기(서명·issuer·audience·expiry·challenge nonce)와 challenge 발급·만료 저장소를 만든다 (server/src/main/kotlin/com/learnrun/auth/GoogleIdTokenVerifier.kt, server/src/main/kotlin/com/learnrun/auth/AuthChallengeService.kt)
- [ ] T058 [US1] 가입·로그인 서비스를 만든다: 닉네임 NFC 정규화, 만 나이를 Asia/Seoul 서버 날짜로 계산하고 생년월일 원문은 버림, `ageVerifiedAt`·`ageVerifiedOn` 저장, User·Profile·AI_FEEDBACK 동의를 원자적으로 생성 (server/src/main/kotlin/com/learnrun/auth/SignupService.kt, server/src/main/kotlin/com/learnrun/auth/AgePolicy.kt)
- [ ] T059 [US1] access 15분·refresh 30일 발급, 매번 회전, refresh 해시 저장, 재사용 감지 시 family 폐기, 로그아웃을 만들고 `AuthController`에 연결한다 (server/src/main/kotlin/com/learnrun/auth/SessionService.kt, server/src/main/kotlin/com/learnrun/auth/AuthController.kt)
- [ ] T060 [US1] 계정 삭제를 만든다: 일회성 confirmation token, 즉시 DELETION_PENDING·session 폐기, 30일 뒤 개인 데이터 삭제 job, 대기 중 같은 subject 재가입 차단 (server/src/main/kotlin/com/learnrun/profile/AccountDeletionService.kt, server/src/main/kotlin/com/learnrun/profile/AccountPurgeJob.kt)
- [ ] T061 [US1] `GET·PATCH /me/profile`을 만든다: 필드 생략은 유지, 명시적 null은 삭제, 즉시 적용 필드는 서버 수신 순서 last-write, 축·목표·빈도는 예약으로만 변경 (server/src/main/kotlin/com/learnrun/profile/ProfileController.kt, server/src/main/kotlin/com/learnrun/profile/ProfileService.kt)
- [ ] T062 [P] [US1] Credential Manager로 Google ID token을 받는 플랫폼 adapter를 만든다 (android/core/data/src/main/kotlin/com/learnrun/core/data/auth/GoogleCredentialAdapter.kt)
- [ ] T063 [US1] `AuthRepositoryImpl`을 만든다: signIn(가입 입력 포함), 계정별 DB 전환, 로그아웃 정책, 삭제 요청·확정 (android/core/data/src/main/kotlin/com/learnrun/core/data/auth/AuthRepositoryImpl.kt)
- [ ] T064 [US1] 로그인 뒤 서버 상태를 Room으로 받는 초기 복원을 만든다(`GET /me/profile`, `/me/foundation`, `/me/runs` 페이지 끝까지, cursor 저장) (android/core/data/src/main/kotlin/com/learnrun/core/data/sync/InitialRestore.kt)
- [ ] T065 [US1] 로그인·닉네임·생년월일 입력 화면과 ViewModel을 만든다. 가입 중간 상태는 저장하지 않는다 (android/feature/foundation/src/main/kotlin/com/learnrun/feature/foundation/signup/)
- [ ] T066 [US1] 가입 동의 단계를 만든다: AI 피드백 외부 전송(필수)·학습 활용(선택)을 따로 받고 보내는 것/보내지 않는 것(위치 좌표·이름·연락처) 설명, 필수 거절 시 "다시 동의"·"가입 취소", 완료하면 002 온보딩 첫 화면으로 이동 (android/feature/foundation/src/main/kotlin/com/learnrun/feature/foundation/signup/SignupConsentStep.kt)
- [ ] T067 [US1] 설정 계정 그룹을 만든다: 닉네임 변경, 로그아웃(미반영 기록이 있으면 "아직 올라가지 않은 기록이 있어요"와 선택지), 계정 삭제 두 번 확인 (android/feature/foundation/src/main/kotlin/com/learnrun/feature/foundation/account/)

**Checkpoint**: `fakeDebug`로 가입·로그아웃·삭제가 되고, `serverDebug`로 quickstart 1-1·1-2·1-4~1-8이 통과한다. 1-3(재설치 복원)은 US4 서버 동기화 endpoint까지 끝나야 최종 확인된다.

---

## Phase 4: User Story 2 - 왜 권한이 필요한지 알고 허용한다 (Priority: P1)

**Goal**: 권한 설명 → 위치(사용 중) → 위치(항상) → 동작·피트니스 → 알림 순서로 요청하고, 결과를 권한 상태로 유지해 다른 spec이 읽게 한다.

**Independent Test**: quickstart US2 2-1~2-6, 2-8을 API 28·33·34+ 에뮬레이터에서 돌려 각 단계 뒤 `permission_states`와 `PermissionStateProvider.observe()` 값이 맞으면 통과.

### Tests for User Story 2

- [ ] T068 [P] [US2] 권한 흐름 단위 테스트를 쓴다: action 순서, `canRequest=false`면 `OpenAppSettings`, 비적용 권한(API 28 동작, API 32 이하 알림) 건너뜀, 위치 NONE이면 시작만 막음 (android/core/domain/src/test/kotlin/com/learnrun/core/domain/permission/PermissionFlowTest.kt)
- [ ] T069 [P] [US2] Robolectric으로 OS 상태 매핑 테스트를 쓴다: API 28·33·34에서 `activityApplicable`·`notificationApplicable`, 설정 복귀 시 재조회, 실행 중 위치 회수 이벤트 (android/core/data/src/test/kotlin/com/learnrun/core/data/permission/AndroidPermissionStateProviderTest.kt)
- [ ] T070 [P] [US2] 권한 화면 Compose UI 테스트를 쓴다: 세 권한 쓰임새 문구, 위치 거절 안내("위치가 없으면 달리기를 기록할 수 없어요")·재요청·OS 설정 버튼·다음 단계 진행, 알림 거절 뒤 배터리 안내로 이동 (android/feature/foundation/src/androidTest/kotlin/com/learnrun/feature/foundation/permission/PermissionFlowScreenTest.kt)

### Implementation for User Story 2

- [ ] T071 [US2] 권한 다음 행동을 정하는 순수 규칙을 만든다(`RequestForegroundLocation`, `ExplainBackgroundLocation`, `OpenAppSettings`, `RequestActivity`, `RequestNotification`, `ShowBatteryGuide`) (android/core/domain/src/main/kotlin/com/learnrun/core/domain/permission/PermissionFlow.kt)
- [ ] T072 [US2] `AndroidPermissionStateProvider`를 만든다: OS 버전별 요청 방식, `permission_states` 저장, 앱 복귀·설정 복귀·달리기 출발 때 refresh, 위치 회수를 Flow 이벤트로 전달 (android/core/data/src/main/kotlin/com/learnrun/core/data/permission/AndroidPermissionStateProvider.kt)
- [ ] T073 [US2] 권한 설명 화면과 단계별 요청·거절 안내 UI를 만들고 Activity result 실행을 UI adapter로 둔다 (android/feature/foundation/src/main/kotlin/com/learnrun/feature/foundation/permission/)
- [ ] T074 [US2] 설정 "권한·기록 안정성" 그룹에 권한 상태 행을 넣는다: 알림 거절 시 달리기 알림을 받을 수 없다는 표시, 위치·동작 상태와 OS 설정 링크 (android/feature/foundation/src/main/kotlin/com/learnrun/feature/foundation/permission/PermissionSettingsSection.kt)

**Checkpoint**: 005·006·012가 `PermissionStateProvider.observe()`로 권한 상태를 읽을 수 있다.

---

## Phase 5: User Story 4 - 모든 기능에서 같은 사용자 데이터를 쓴다 (Priority: P1)

**Goal**: 오프라인에서 저장한 기록이 연결 뒤 자동으로 서버에 반영되고, 여러 기기의 기록을 잃지 않고 합치며, 시작 조건과 확정 결과를 바꾸지 않는다.

**Independent Test**: quickstart US4 4-1~4-7. `MAINTENANCE` 샘플을 저장해 004·009·011 테스트가 같은 값을 읽고, `OFFLINE_PENDING`이 연결 뒤 5분 안에 SYNCED가 되며 유실이 0이면 통과.

### Tests for User Story 4

- [ ] T075 [P] [US4] 동기화 endpoint 계약 테스트를 쓴다: `POST /me/runs:sync`, `GET /me/runs`(opaque cursor, 최대 100), `GET /me/foundation`, `POST /me/foundation:sync`, Key Entities에 없는 필드는 400(`additionalProperties`) (server/src/test/kotlin/com/learnrun/run/RunSyncContractTest.kt)
- [ ] T076 [P] [US4] run 동기화 통합 테스트를 쓴다: 같은 runId는 갱신, 다른 id는 시작 시각이 같아도 보존, 같은 mutationId 재전송은 원래 ack·다른 body는 409, 오래된 영역 revision 409, 시작 snapshot 수정 409, 확정 판정 덮어쓰기 거절, 다른 계정 FK 거절 (server/src/test/kotlin/com/learnrun/run/RunSyncIntegrationTest.kt)
- [ ] T077 [P] [US4] 기반 상태 동기화 통합 테스트를 쓴다: 목표 변경 예약 PENDING→APPLIED/CANCELLED, 사다리 예약 전이, 교체 이력 append-only, `changeSeq` 계정별 직렬 증가와 cursor 누락 없음 (server/src/test/kotlin/com/learnrun/stage/FoundationSyncIntegrationTest.kt)
- [ ] T078 [P] [US4] Android 충돌 병합·복원 일치 테스트를 쓴다: CONFLICT 원문 보존 후 최신 서버 값과 병합(확정 값 유지), 서버 응답과 Room 값의 필드 단위 비교(SC-002), `TIMEZONE_CHANGED`·`WEEK_BOUNDARY`·`LADDER_REPLACED` 재열람 시 재계산 없음 (android/core/data/src/test/kotlin/com/learnrun/core/data/sync/ConflictMergeAndRestoreTest.kt)
- [ ] T079 [P] [US4] 샘플 공유 검증 테스트를 쓴다: `MAINTENANCE` seed=42를 두 번 만들어 같은 값, 004·009·011이 읽을 거리·시간·평균 페이스·케이던스·통과 여부가 한 값으로 나옴, 축 `DISTANCE`·빈도 3이 스테이지 화면과 설정에서 같은 `ProfileRepository.observe()` 값 (android/core/fixtures/src/test/kotlin/com/learnrun/core/fixtures/SharedSampleConsistencyTest.kt)

### Implementation for User Story 4

- [ ] T080 [US4] `sync_mutations` 멱등 처리(`(userId, mutationId)` unique, payload hash, 원래 ack 재사용)와 `change_log`·`changeSeq` 발급을 커밋과 묶는 공통 서비스를 만든다 (server/src/main/kotlin/com/learnrun/shared/sync/MutationLedger.kt, server/src/main/kotlin/com/learnrun/shared/sync/ChangeLogService.kt)
- [ ] T081 [US4] run JPA entity와 JSONB 영역 검증을 만든다(OpenAPI 스키마와 같은 규칙, NaN·시각 역전·seq 중복 거절) (server/src/main/kotlin/com/learnrun/run/RunEntity.kt, server/src/main/kotlin/com/learnrun/run/RunPayloadValidator.kt)
- [ ] T082 [US4] `POST /me/runs:sync`를 만든다: 항목별 트랜잭션, `start`는 최초 생성만, `tracking`·`report`·`judgement` 영역별 revision 검사와 작성자 권한, 미확정 보충만 허용 (server/src/main/kotlin/com/learnrun/run/RunSyncService.kt, server/src/main/kotlin/com/learnrun/run/RunController.kt)
- [ ] T083 [US4] `GET /me/runs` 계정 범위 cursor 페이지 조회를 만든다 (server/src/main/kotlin/com/learnrun/run/RunQueryService.kt)
- [ ] T084 [US4] `GET /me/foundation`, `POST /me/foundation:sync`를 만든다: 목표 변경 예약, 스테이지 상태, 측정 결과, 사다리 예약·교체 이력의 전이 검증 (server/src/main/kotlin/com/learnrun/stage/FoundationSyncService.kt, server/src/main/kotlin/com/learnrun/stage/FoundationController.kt)
- [ ] T085 [US4] Android에서 서버 변경분을 cursor로 받아 Room에 반영하고 CONFLICT를 병합하는 `ChangePuller`·`ConflictMerger`를 만들어 `SyncCoordinatorImpl`에 연결한다 (android/core/data/src/main/kotlin/com/learnrun/core/data/sync/ChangePuller.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/sync/ConflictMerger.kt)
- [ ] T086 [US4] 동기화 대기·지연 상태를 사용자에게 보여 주는 공통 표시(대기 건수, Doze 등으로 늦어짐)를 만든다 (android/core/designsystem/src/main/kotlin/com/learnrun/core/designsystem/component/SyncStatusBanner.kt)

**Checkpoint**: quickstart 1-3(재설치 복원)과 4-1~4-7이 `serverDebug`에서 통과한다.

---

## Phase 6: User Story 5 - 가입할 때 건강 정보가 어디에 쓰이는지 알고 동의한다 (Priority: P1)

**Goal**: 동의 항목별로 문구 버전·동의·철회 시각을 남기고, 철회·재동의·문구 변경을 처리하며, 서버가 동의 이력으로 외부 전송을 최종 판단한다.

**Independent Test**: quickstart US5 5-1~5-7. 철회 뒤 시작한 run에서 철회한 용도로 데이터가 쓰인 사례 0건(SC-007), `FeedbackInput`에 금지 필드가 없으면 통과.

### Tests for User Story 5

- [ ] T087 [P] [US5] 동의 endpoint 계약 테스트를 쓴다: `GET /consent-documents`, `GET·POST /me/consents`, `POST /me/consents/{consentId}/withdraw` (server/src/test/kotlin/com/learnrun/consent/ConsentContractTest.kt)
- [ ] T088 [P] [US5] 동의 이력 통합 테스트를 쓴다: 같은 종류·버전 활성 행 최대 1개, 재동의는 새 id, 새 문구 발효 시 `RECONSENT_REQUIRED`, offline 철회의 `withdrawalObservedAt`와 효력 시각 구분 (server/src/test/kotlin/com/learnrun/consent/ConsentHistoryIntegrationTest.kt)
- [ ] T089 [P] [US5] 동의 집행 테스트를 쓴다: `CONSENT_WITHDRAWN`·`RECONSENTED` fixture에서 철회 뒤 시작한 run은 `aiConsentId=null`·fake provider 호출 0회, 시작 때 미동의 run은 나중에 동의해도 전송 안 함, 철회 시 미발송 요청 차단, 이미 만든 피드백 유지 (server/src/test/kotlin/com/learnrun/feedback/ConsentEnforcementTest.kt)
- [ ] T090 [P] [US5] `FeedbackInput` 직렬화 테스트를 쓴다: 좌표·경로·이름·닉네임·연락처·계정 식별자·날짜 필드가 타입에 없고 로그에도 남지 않음(FR-017) (server/src/test/kotlin/com/learnrun/feedback/FeedbackInputSerializationTest.kt)
- [ ] T091 [P] [US5] Android 동의 테스트를 쓴다: offline 철회 즉시 로컬 차단·동기화 대기 표시, 동의 outbox가 run보다 먼저 전송, 과거 run의 동의 참조 불변 (android/core/data/src/test/kotlin/com/learnrun/core/data/repository/ConsentRepositoryImplTest.kt)
- [ ] T092 [P] [US5] 설정 동의 화면과 재동의 안내 Compose UI 테스트를 쓴다(철회·재동의, 문구 변경 뒤 앱 실행 시 재동의 화면, 거절해도 앱 사용 가능) (android/feature/foundation/src/androidTest/kotlin/com/learnrun/feature/foundation/consent/ConsentSettingsTest.kt)

### Implementation for User Story 5

- [ ] T093 [US5] 동의 문구 문서 시드 migration과 `GET /consent-documents`를 만든다(종류·버전·발효 시각·고지 본문, 민감정보 처리 목적·항목·보관 기간·거부권 고지 포함) (server/src/main/resources/db/migration/V3__consent_documents_seed.sql, server/src/main/kotlin/com/learnrun/consent/ConsentDocumentController.kt)
- [ ] T094 [US5] 동의 기록·철회 API와 효력 계산 `ConsentPolicyService`를 만든다 (server/src/main/kotlin/com/learnrun/consent/ConsentController.kt, server/src/main/kotlin/com/learnrun/consent/ConsentPolicyService.kt)
- [ ] T095 [US5] run 시작 snapshot의 동의 참조를 서버 이력으로 다시 확인하는 검증을 `RunSyncService`의 start 처리에 넣는다 (server/src/main/kotlin/com/learnrun/consent/RunConsentVerifier.kt)
- [ ] T096 [US5] `FeedbackProvider` port, 허용 수치만 갖는 `FeedbackInput`, `FakeFeedbackProvider`, 전송 직전 동의 검사·로그 redaction 공통 서비스를 만든다. 기본값은 외부 호출 비활성(`LEARNRUN_FEEDBACK_PROVIDER=fake`) (server/src/main/kotlin/com/learnrun/feedback/FeedbackProvider.kt, server/src/main/kotlin/com/learnrun/feedback/FeedbackInput.kt, server/src/main/kotlin/com/learnrun/feedback/FakeFeedbackProvider.kt, server/src/main/kotlin/com/learnrun/feedback/FeedbackTransmissionGate.kt)
- [ ] T097 [US5] `ConsentRepositoryImpl`에 record·withdraw·버전 변경 감지·`observeEffective`를 더하고 `RunRepository.start`가 `snapshotAtStart()`의 동의 id를 복사하게 한다 (android/core/data/src/main/kotlin/com/learnrun/core/data/repository/ConsentRepositoryImpl.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/repository/RunRepositoryImpl.kt)
- [ ] T098 [US5] 설정 "개인정보·동의" 그룹(항목별 철회·재동의, 동기화 대기 표시)과 앱 실행 시 재동의 화면을 만든다 (android/feature/foundation/src/main/kotlin/com/learnrun/feature/foundation/consent/)

**Checkpoint**: 010·011이 `ConsentRepository.observeEffective()`와 run의 동의 참조로 전송·저장 여부를 정할 수 있다.

---

## Phase 7: User Story 3 - 배터리 절전 때문에 기록이 끊기지 않게 한다 (Priority: P2)

**Goal**: 배터리 최적화 제외와 제조사별 절전 예외 설정을 안내하고, 건너뛰어도 설정에서 다시 볼 수 있게 한다.

**Independent Test**: quickstart 2-7. 제조사에 맞는 절차가 보이고 "나중에"로 건너뛴 뒤 설정 "기록이 끊겨요"에서 다시 열리면 통과.

- [ ] T099 [P] [US3] 배터리 안내 Compose UI 테스트를 쓴다: 일반 안내·설정 링크, 삼성 기기면 삼성 절전 예외 절차 추가, "나중에" 뒤 설정에서 재진입, `batteryGuideSeen` 저장 (android/feature/foundation/src/androidTest/kotlin/com/learnrun/feature/foundation/battery/BatteryGuideTest.kt)
- [ ] T100 [US3] 배터리 안내 화면을 만든다: 제조사 판별, 배터리 최적화 설정 화면 링크만 사용(직접 제외 요청 intent는 쓰지 않음), 건너뛰기, 권한 흐름 다음 단계로 연결 (android/feature/foundation/src/main/kotlin/com/learnrun/feature/foundation/battery/BatteryGuideScreen.kt)
- [ ] T101 [US3] 설정 "권한·기록 안정성" 그룹에 "기록이 끊겨요" 항목을 넣어 배터리 안내로 연결한다 (android/feature/foundation/src/main/kotlin/com/learnrun/feature/foundation/permission/PermissionSettingsSection.kt)

**Checkpoint**: 온보딩 뒤 권한 설명 → 배터리 안내 → 005 시작 화면 순서(FR-006)가 이어진다.

---

## Phase 8: User Story 6 - 어디서든 같은 코치가 말을 건다 (Priority: P3)

**Goal**: `shared/coach/coach-rules.json` 하나로 phone·watch·server 문구를 검사하고, 006·008·010·012의 모든 문구가 이름·해요체·한 문장·금지 표현·3초 규칙을 지키게 한다.

**Independent Test**: quickstart US6 6-1~6-3. `./gradlew checkCoachPhrases`가 위반 0건(SC-008)이고 `HIGH_HEART_RATE` voice log가 `멈추고 쉬어요`만 쓰면 통과.

- [ ] T102 [P] [US6] `CoachPhraseRuleChecker` 단위 테스트를 쓴다: 이름 불일치, 해요체 불일치, 한 발화 여러 문장, 금지 표현, 20자 초과 경고, `checkSpeech` 3초 초과 실패 (android/core/domain/src/test/kotlin/com/learnrun/core/domain/coach/CoachPhraseRuleCheckerTest.kt)
- [ ] T103 [P] [US6] `HIGH_HEART_RATE` fixture의 voice log가 안전 문구만 쓰고 질환명·원인 단정이 없는지 검사하는 테스트를 쓴다 (android/core/fixtures/src/test/kotlin/com/learnrun/core/fixtures/CoachSafetyPhraseTest.kt)
- [ ] T104 [US6] 코치 규칙 parser와 `CoachPhraseRuleChecker` 구현, 각 spec이 phrase key를 등록하는 `PhraseRegistry`를 만든다 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/coach/)
- [ ] T105 [US6] `checkCoachPhrases` Gradle task를 만든다: `shared/coach/coach-rules.json`을 phone·watch resource로 복사하고 version·hash 일치 확인, 등록된 phrase key 전부 검사(실패는 빌드 실패, 20자 초과는 경고) (android/build.gradle.kts, android/app/build.gradle.kts, android/wear/build.gradle.kts)
- [ ] T106 [US6] 서버가 같은 규칙 파일을 resource로 읽고 version·hash를 노출하는 로더를 만든다(010 AI 출력 검사에서 사용) (server/build.gradle.kts, server/src/main/kotlin/com/learnrun/shared/coach/CoachRules.kt)
- [ ] T107 [US6] CI에 `checkCoachPhrases`를 추가한다 (.gitlab-ci.yml)

**Checkpoint**: 006·008·010·012가 `PhraseRegistry`에 문구를 등록하면 CI에서 자동 검사된다.

---

## Phase 9: Polish & Cross-Cutting Concerns

**목적**: 여러 Story에 걸친 보안·성능 검증과 quickstart 전체 확인.

- [ ] T108 [P] 서버 로그·DB에 토큰 평문, 생년월일 원문, 좌표가 남지 않는지 검사하는 테스트를 쓴다 (server/src/test/kotlin/com/learnrun/shared/LogRedactionTest.kt)
- [ ] T109 [P] Room migration 테스트 틀을 만들어 schema 1 이후 변경이 검증되게 한다(1.1.0 개정 대비) (android/core/data/src/androidTest/kotlin/com/learnrun/core/data/db/LearnRunDatabaseMigrationTest.kt)
- [ ] T110 SC-006 측정용 instrumentation 테스트를 쓴다: 정상 실행 조건에서 연결 복구 후 5분 안에 SYNCED, 유실 0. Doze·강제 중지 지연은 별도 기록 (android/app/src/androidTest/kotlin/com/learnrun/app/sync/OfflineSyncLatencyTest.kt)
- [ ] T111 quickstart.md 전체 시나리오(US1~US6)를 `fakeDebug`·`serverDebug`로 돌리고 결과와 어긋난 점을 기록한다 (specs/001-foundation/quickstart.md)

---

## Dependencies & Execution Order

### Phase 의존성

- **Setup (Phase 1)**: 의존성 없음. 002~014 전체의 Setup이 이 phase를 전제로 한다.
- **Foundational (Phase 2)**: Setup 완료 후. 001의 모든 User Story와 002~014의 Foundational·User Story를 막는다.
- **US1·US2·US4·US5 (Phase 3~6, P1)**: Foundational 완료 후 병렬 가능. 단 아래 Story 간 연결을 따른다.
- **US3 (Phase 7, P2)**: US2의 권한 흐름(T073) 다음 단계로 연결되며 T074와 같은 파일(T101)을 고친다.
- **US6 (Phase 8, P3)**: Foundational 후 바로 가능. 코치 규칙 원본(T013)은 Setup에 있어 006·008·010·012가 US6 전에도 같은 파일을 볼 수 있다.
- **Polish (Phase 9)**: 원하는 Story가 끝난 뒤.

### Story 간 연결

- US1의 가입 동의 단계(T066)가 US5 AS1·AS2와 SC-009를 함께 다룬다. 가입은 필수 동의 없이 끝날 수 없어서 US1에 두었다. US5는 설정에서의 철회·재동의·문구 버전·서버 집행을 맡는다.
- US1의 재설치 복원(quickstart 1-3, T064)의 서버 검증은 US4 서버 endpoint(T082~T084) 뒤에 최종 확인한다. 그 전에는 `FakeFoundationApi`로 검증한다.
- US5 T095는 US4 T082(`RunSyncService`)에 동의 검증을 붙인다.

### Phase 안 순서

- 테스트 task를 먼저 쓰고 실패를 확인한 뒤 구현한다.
- 모델 → Room·DTO → repository → sync → UI, 서버는 migration → 서비스 → controller 순서다.

### 002~014가 기다리는 지점

- 도메인 모델·port: T016~T022
- Room·repository·SyncCoordinator: T024~T038
- 샘플 fixture: T040~T043
- 내비게이션·설정 뼈대: T046
- 권한 상태: US2(T072), 동의 효력: US5(T097), 코치 checker: US6(T104·T105)

### 후속: 001 계약 1.1.0

아래는 다른 spec의 plan이 001에 추가를 요청했지만 001 data-model.md·openapi.yaml(1.0.0)에 아직 없는 항목이다. 이 tasks.md에는 task를 만들지 않았다. spec.md 공통 계약 개정 → data-model·openapi·fixture 순서로 001을 먼저 고친 뒤 001 tasks에 변경 task로 추가한다(research 6절). 그 전까지 요청한 spec은 자기 Room 표에만 저장한다.

| 요청 spec | 항목 | 출처 |
| --- | --- | --- |
| 006 | `Tracking.segments`(`TrackSegment`: SIGNAL_LOSS·STOPPED_EXCLUDED·HEADWIND·APP_GAP), `cadenceValid`, `completed`, `goalCompletedAt`, `trackingRuleVersion` 선택 필드 | 006 contracts/run-record-output.md, data-model.md 6절 |
| 006 | `trackingEndReason` 코드 목록(USER·GOAL·SAFETY_LIMIT·STOP·APP_EXIT·PERMISSION_REVOKED·LOCATION_OFF·START_FAILED)을 001에 명시, `SyncCoordinator`가 `endedAt == null`인 run의 tracking mutation을 보내지 않는 규칙 | 006 contracts/run-record-output.md |
| 007 | `Tracking.intervalSummary`(`IntervalSummary`, `IntervalAdjustment`) | 007 data-model.md 4절 |
| 008 | `tracking.fatigueEvaluation`(판정 여부·미판정 이유·기준 버전·디커플링·과강도 누적) | 008 research.md 11절, data-model.md |
| 009 | `Report.splitPaceVariationSecPerKm` → `splitPaceCv` 개명, `Report`에 `ReportDetail` 선택 필드, `Report.elevationProfile` | 009 research.md 14절, data-model.md 1절 |

1.1.0으로 명시하지 않은 001 개정 후보도 같이 모아 둔다.

- 002 R4·003 R3: `Goal`의 RECORD `targetTimeMs`, WEIGHT `targetWeightKg`·`periodWeeks`를 선택으로 완화하거나 `GoalSnapshot.goal`을 nullable로.
- 004 §12: 축 공통 `completed: Boolean?`(006 요청과 같은 필드).
- 005: `CheckIn.painAreas: List<PainArea>`(지금은 `painArea` 문자열에 쉼표로 이어 저장).
- 010: 운영자 인증(`ROLE_OPERATOR`)이 확정되면 001 인증 범위에 추가.

---

## Parallel Example: Foundational

```bash
# 도메인 모델은 파일이 달라 함께 진행
Task: "T018 User·UserProfile·GoalChangeReservation 모델 (android/core/domain/.../model/)"
Task: "T019 StageState·MeasurementResult·LadderReservation·LadderReplacementHistory 모델 (android/core/domain/.../model/stage/)"
Task: "T020 RunRecord aggregate (android/core/domain/.../model/run/)"
Task: "T021 PermissionState·ConsentRecord·CoachCharacterRules 모델"
```

## Parallel Example: User Story 1

```bash
# 테스트 먼저 함께 작성
Task: "T052 인증 endpoint 계약 테스트 (server/src/test/kotlin/com/learnrun/auth/AuthContractTest.kt)"
Task: "T053 가입 통합 테스트 (server/src/test/kotlin/com/learnrun/auth/SignupIntegrationTest.kt)"
Task: "T055 AuthRepositoryImpl 테스트 (android/core/data/src/test/.../auth/AuthRepositoryImplTest.kt)"
Task: "T056 가입 화면 Compose UI 테스트 (android/feature/foundation/src/androidTest/.../signup/SignupFlowTest.kt)"
```

---

## Implementation Strategy

### MVP (User Story 1)

1. Phase 1 Setup → Phase 2 Foundational을 끝낸다. 이 시점에 002~014 담당자가 fixture와 `fakeDebug`로 병렬 개발을 시작한다.
2. Phase 3 US1(가입·로그인·로그아웃·삭제, 가입 동의 단계 포함)을 끝낸다.
3. quickstart 1-1·1-2·1-4~1-8로 US1을 따로 검증한다.

### 이후 순서

1. US2(권한) → US4(서버 동기화·복원, quickstart 1-3 최종 확인) → US5(동의 관리·서버 집행)를 P1으로 진행한다. 인원이 있으면 Foundational 뒤 서버(US4·US5 서버 task)와 Android(US1·US2 화면)를 나눠 병렬로 한다.
2. US3(배터리 안내) → US6(코치 규칙 검사) → Polish.
3. 001 계약 1.1.0 개정은 위 "후속" 목록을 spec.md부터 고친 뒤 변경 task로 추가한다.
