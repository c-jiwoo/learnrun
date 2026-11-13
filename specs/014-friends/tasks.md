> **폐기 · 2026-11-13 · S15P31E104-550**: 친구 기능을 앱·서버·웹에서 전부 제거하기로 결정했다. 아래 본문은 당시 설계·작업 기록이며 현재 구현 대상이 아니다.

Epic: S15P31E104-250

# Tasks: 친구 (MVP2)

**Input**: `specs/014-friends/`의 spec.md, plan.md, research.md, data-model.md, contracts/, quickstart.md

**Prerequisites**: 001 Setup·Foundational 완료(Gradle·서버 프로젝트, Room·profile outbox, 서버 이벤트 `RunAreaApplied`·`AccountDeletionRequested`, `CoachPhraseRuleChecker`, `SampleRunGenerator`, 친구 탭·설정 그룹 placeholder와 `AppFeatureFlags.friendsEnabled`). 실제 FCM 전송(token 등록·`FcmSender`·앱 수신)은 014가 직접 만들고 Phase 6에서만 붙인다(research R3, 2026-10-26 개정: 012가 FCM을 뺐다). 그 전 phase는 FCM 없이 끝낼 수 있다.

**Tests**: plan·quickstart가 정한 순수 규칙 단위 테스트, 서버 Testcontainers(요청 응답 표·동시성·상한·차단·만료·탈퇴·알림 판정), OpenAPI 계약 테스트, Room in-memory·Robolectric·Compose UI test를 넣는다. 테스트 task는 같은 phase의 구현 task보다 앞에 둔다.

**Push 원칙**: 서버는 `FriendPushPublisher` port 뒤에서 메시지를 보낸다. Phase 2의 기본 구현 `LoggingFriendPushPublisher`는 payload를 로그와 테스트용 메모리에 남기기만 한다. FCM으로 보내는 `FcmFriendPushPublisher`와 그 기반(`push_devices`, `FcmSender`)은 Phase 6에서 014가 만든다(research R3). 앱의 `FriendPushHandler`도 Phase 4에서 단독으로 만들고 테스트하며, FCM 수신 진입점 `LearnRunMessagingService`와 token 등록은 Phase 6에서 만든다.

## Format: `[ID] [P?] [Story] Description`

- **[P]**: 다른 파일을 건드리고 앞 task에 의존하지 않아 병렬로 할 수 있다
- **[Story]**: User Story phase의 task에만 붙인다(US1~US3)
- 경로는 001 plan의 monorepo 구조와 014 plan의 Project Structure를 따른다

---

## Phase 1: Setup (S15P31E104-251)

**Purpose**: 014 모듈·package 뼈대와 설정 기본값, 화면 디자인 확인

- [x] T001 `android/feature/friends` 모듈을 만들고 `android/settings.gradle.kts`에 등록, `core:domain`·`core:designsystem` 의존성 추가. feature 모듈은 `core:data`를 참조하지 않는다(010 T001과 같은 규칙) (android/feature/friends/build.gradle.kts)
- [x] T002 [P] 서버 `friends` package 하위 구조(code·request·relation·notify·api·ratelimit) 생성 (server/src/main/java/com/learnrun/friends/)
- [x] T003 [P] `learnrun.friends.*` 설정 기본값 추가와 `FriendsProperties` 작성: `friend-limit=50`, `request-expiry=30d`, `min-moving=5m`, `late-window=6h`, `request-rate=20/24h`, `code-miss-rate=10/1h`, `share-base-url=https://learn-run.run/f/`, `expiry-job.cron`(매일 04:00 UTC) (server/src/main/resources/application.yml, server/src/main/java/com/learnrun/friends/FriendsProperties.java)
- [x] T004 [P] 친구 화면(친구 탭, 친구 추가, 설정 > 친구, 차단 목록, 첫 친구 질문) Figma 노드를 찾아 기록. 노드가 없으면 디자인 담당에게 받은 뒤 적고, spec과 시안이 다르면 다른 점을 함께 적는다. US1 화면 task 전에 끝낸다 (docs/design/screens.md) — 2026-10-28 사용자 결정으로 완료 처리. Figma에 친구 화면 시안이 없어 spec·`DESIGN.md`·designsystem 컴포넌트로 구현했다(screens.md에 기록). 시안이 나오면 노드를 적고 다른 점을 정리한다

---

## Phase 2: Foundational (S15P31E104-252)

**Purpose**: 모든 User Story가 쓰는 저장 구조, 001 계약 1.2.0 profile 필드, 도메인 port, API·fake, push port, 공용 UI

**⚠️ CRITICAL**: 이 phase가 끝나야 User Story 작업을 시작한다

- [x] T005 migration 작성: `friend_codes`(PK code, partial unique `(user_id) WHERE revoked_at IS NULL`), `friend_requests`(status CHECK, partial unique `(requester_id, addressee_id) WHERE status IN ('PENDING','REJECTED')`), `friendships`(PK `(user_a,user_b)`, CHECK `user_a < user_b`, `user_b` index), `friend_blocks`, `friend_run_daily`(PK `(user_id, local_date)`), `friend_run_checks`(PK run_id), `user_profiles.friend_notification_receive boolean NOT NULL DEFAULT true`·`friend_share_prompted_at timestamptz`. 사용자 소유 표는 `users` FK `ON DELETE CASCADE`, run 참조는 `runs` FK cascade. 번호는 dev 마지막 정수 다음(작성 시점 V26, data-model 머리말) (server/src/main/resources/db/migration/V26__friends.sql)
- [x] T006 [P] migration 테스트: 표·제약·partial index 존재, `user_a < user_b` 위반 거절, 같은 쌍 `PENDING` 두 행 거절, `users` 삭제 시 cascade (server/src/test/java/com/learnrun/friends/FriendsMigrationEmbeddedPostgresTest.java)
- [x] T007 서버 profile 1.2.0: `ProfileFields`에 `friendNotificationReceive`(boolean)·`friendSharePromptedAt`(Instant nullable) 추가, `ProfileService.patch`의 파싱·병합·SQL·응답에 반영. `friendSharePromptedAt`의 명시적 null은 무시해 되돌리지 않는다(data-model 7절). 1.1.0 payload(필드 없음)는 기존 값 유지 (server/src/main/java/com/learnrun/profile/ProfileFields.java, server/src/main/java/com/learnrun/profile/ProfileService.java)
- [x] T008 [P] T007 Testcontainers 테스트: 기본값(받기 true, 시각 null), PATCH 반영·revision 증가·change log, 시각 null 무시, 1.1.0 payload 호환 (server/src/test/java/com/learnrun/profile/ProfileFriendFieldsIntegrationTest.java)
- [x] T009 앱 profile 1.2.0: `UserProfile`에 `friendNotificationReceive`(기본 true)·`friendSharePromptedAt`(null), `ProfilePatch`에 같은 이름 `Patch` 필드, Room `user_profiles` 열, `AccountDtos`·`AccountEntityMapper`·`ProfileRepositoryImpl` 직렬화, `FakeFoundationApi`·`InMemoryProfileRepository`·`SampleFactory` 기본값 반영 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/model/UserProfile.kt, android/core/domain/src/main/kotlin/com/learnrun/core/domain/port/ProfileRepository.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/db/entity/AccountEntities.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/network/dto/AccountDtos.kt)
- [x] T010 [P] 도메인 모델·port 작성: `FriendsHome`, `Friend`, `FriendRequestItem`(direction), `FriendCode`, `BlockedPeer`, `SendRequestOutcome`, `RequestSource`, `FriendRepository`, `PendingFriendCodeStore`(`PendingFriendCode`, `PendingSource`), `FriendErrorCodes`(서버 code 문자열 상수) (android/core/domain/src/main/kotlin/com/learnrun/core/domain/friends/)
- [x] T011 Room 캐시 표 `friend_code`·`friends`·`friend_requests`·`friend_blocks`·`friend_sync_state` 엔티티·`FriendDao`(한 트랜잭션 통째 교체 `replaceHome`) 작성, `LearnRunDatabase`에 등록하고 T009의 `user_profiles` 두 열과 함께 version 10→11 AutoMigration 추가. 최종 version을 숫자로 검사하는 `StageMigrationsTest`·`RunSessionsSchemaTest`를 같이 고친다. dev에 다른 spec이 11을 먼저 넣었으면 다음 번호로 올린다 (android/core/data/src/main/kotlin/com/learnrun/core/data/friends/entity/, android/core/data/src/main/kotlin/com/learnrun/core/data/db/LearnRunDatabase.kt)
- [x] T012 [P] Retrofit `FriendsApi`(getFriendsHome·reissueFriendCode·sendFriendRequest·acceptFriendRequest·rejectFriendRequest·removeFriend·listBlocks·blockPeer·unblockPeer)와 DTO 작성, server flavor Hilt module (android/core/data/src/main/kotlin/com/learnrun/core/data/friends/FriendsApi.kt, android/core/data/src/server/kotlin/com/learnrun/core/data/friends/di/FriendsApiModule.kt)
- [x] T013 [P] `FakeFriendsApi` 작성: 메모리 안의 여러 계정(A·B·C)과 계정 전환, research R8 응답 표·맞요청·상한·만료(주입 Clock)를 서버와 같은 code로 흉내 낸다. fake flavor Hilt module 포함 (android/core/data/src/fake/kotlin/com/learnrun/core/data/friends/FakeFriendsApi.kt, android/core/data/src/fake/kotlin/com/learnrun/core/data/friends/di/FriendsApiModule.kt)
- [x] T014 [P] 서버 공통: `FriendErrorCodes`(research R8 code), `FriendPairLock`(`pg_advisory_xact_lock` 쌍 잠금, research R7), `FriendUserDirectory`(ACTIVE 사용자만 닉네임·status·`accountHint` 조회) (server/src/main/java/com/learnrun/friends/api/FriendErrorCodes.java, server/src/main/java/com/learnrun/friends/relation/FriendPairLock.java, server/src/main/java/com/learnrun/friends/relation/FriendUserDirectory.java)
- [x] T015 [P] 서버 `FriendPushPublisher` port(`publish(recipientId, FriendPushMessage)`)와 `FriendPushMessage`(type·phraseKey·nickname·minutes·collapse·ttl, fcm-messages.md) 작성, 기본 구현 `LoggingFriendPushPublisher`(로그와 테스트용 메모리 기록, `push.provider=log`이거나 012 `FcmSender` bean이 없을 때) (server/src/main/java/com/learnrun/friends/notify/)
- [x] T016 [P] `FriendPhrases`(`PhraseSource`) 작성과 `CoachPhraseSources.ALL` 등록: research R13 원형 5개. `checkCoachPhrases` 통과 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/friends/FriendPhrases.kt, android/core/domain/src/main/kotlin/com/learnrun/core/domain/coach/CoachPhraseSources.kt)
- [x] T017 [P] designsystem 공용 UI 추가와 상태별 `@Preview`: `LearnRunTextField`(입력·오류·비활성), `LearnRunListRow`(제목·보조 문구·끝 action), `LearnRunEmptyState`. 색·간격은 `LearnRunTheme` 토큰만 쓴다. 필요한 토큰이 `DESIGN.md`에 없으면 먼저 추가 (android/core/designsystem/src/main/kotlin/com/learnrun/core/designsystem/component/)

**Checkpoint**: 서버 표와 profile 1.2.0, 앱 port·Room·API·fake가 준비됐다

---

## Phase 3: User Story 1 - 친구 코드로 친구를 맺고 정리한다 (Priority: P1) 🎯 MVP (S15P31E104-253)

**Goal**: 친구 코드·링크로 요청을 보내고, 수락·거절·삭제·차단·차단 해제를 하며, 거절·차단이 상대에게 드러나지 않는다. 요청·수락 push는 `FriendPushPublisher`로 보낸다(Phase 6 전에는 로그).

**Independent Test**: spec US1 Independent Test. quickstart 1~15를 서버 Testcontainers와 fake flavor 앱으로 확인한다.

### Tests for User Story 1 ⚠️

- [x] T018 [P] [US1] `FriendCodeGenerator` 단위 테스트: 길이 8, 문자 집합(`0 O 1 I L` 없음), 정규화(소문자·공백·하이픈), 형식 오류 판정 (server/src/test/java/com/learnrun/friends/code/FriendCodeGeneratorTest.java)
- [x] T019 [P] [US1] 요청 흐름 통합 테스트(embedded PostgreSQL, 다른 친구 테스트와 같은 방식): research R8 표의 모든 행, 거절 뒤 보낸 사람 outgoing 유지·재요청 409, 만료(주입 Clock 30일+1분) 뒤 재요청 201, 받은 요청에서 차단한 경우 보낸 사람 화면이 거절과 같음, 거절한 쪽의 역요청 허용, 코드 재발급 뒤 이전 코드 404, 요청·수락 때 `LoggingFriendPushPublisher` 기록, 거절·삭제·차단 때 기록 없음 (server/src/test/java/com/learnrun/friends/request/FriendRequestFlowIntegrationTest.java)
- [x] T020 [P] [US1] 동시성·상한 통합 테스트(embedded PostgreSQL): A→B와 B→A를 두 스레드로 동시에 보내 친구 1행, 친구 49/50 경계의 요청·수락, `PEER_FRIEND_LIMIT_REACHED` 뒤 요청 PENDING 유지 (server/src/test/java/com/learnrun/friends/request/FriendRequestConcurrencyTest.java)
- [x] T021 [P] [US1] 차단·해제·삭제 통합 테스트(embedded PostgreSQL): 친구 차단 시 관계 삭제와 PENDING 정리(CANCELLED/REJECTED), 친구도 요청자도 아닌 peer 차단 404, 해제 뒤 관계 미복원, 삭제 뒤 재요청 가능, 차단 목록은 본인만 (server/src/test/java/com/learnrun/friends/relation/FriendBlockIntegrationTest.java)
- [x] T022 [P] [US1] 탈퇴·남용 통합 테스트(embedded PostgreSQL): `AccountDeletionRequested` 뒤 상대 목록·요청·차단 목록에서 즉시 사라짐, 삭제 대기 계정 코드 404, 24시간 21번째 요청·1시간 11번째 코드 조회 실패 429와 `Retry-After` (server/src/test/java/com/learnrun/friends/FriendAccountDeletionAndRateLimitTest.java)
- [x] T023 [P] [US1] OpenAPI 계약 테스트: contracts/openapi.yaml의 요청·응답 schema(`additionalProperties: false`)와 오류 code (server/src/test/java/com/learnrun/friends/api/FriendsContractTest.java)
- [x] T024 [P] [US1] `FriendRepositoryImpl` 테스트(Room in-memory + `FakeFriendsApi`): `refresh` 통째 교체, 오프라인이면 캐시 유지·`DomainError.Offline`, 오류 code → `DomainError` 대응, reject 즉시 Room 삭제 (android/core/data/src/testFake/kotlin/com/learnrun/core/data/friends/FriendRepositoryImplTest.kt. `FakeFriendsApi`가 fake flavor 전용이라 testFake에 둔다)
- [x] T025 [P] [US1] 링크 수신 테스트: `https://.../f/{code}`·`learnrun://friend?code=` 파싱, 형식 오류 버림, 7일 만료, `consume` 한 번만 (android/core/data/src/test/kotlin/com/learnrun/core/data/friends/PendingFriendCodeStoreTest.kt)
- [x] T026 [P] [US1] ViewModel 테스트: 친구 탭(코드 복사·공유 intent, 받은·보낸 요청, 친구 수/상한), 친구 추가(결과 code별 문구, 오프라인 문구 "인터넷에 연결하면 할 수 있어요"), 차단 목록 (android/feature/friends/src/test/kotlin/com/learnrun/feature/friends/)

### Implementation for User Story 1

- [x] T027 [P] [US1] `FriendCodeGenerator`(SecureRandom, research R4)와 `FriendCodeService`(첫 조회 때 발급, 재발급 시 이전 코드 `revoked_at`, 코드 → ACTIVE 사용자 조회) 구현 (server/src/main/java/com/learnrun/friends/code/)
- [x] T028 [P] [US1] `FriendRequestRateLimiter` 구현: 요청 24시간 건수는 `friend_requests.created_at`으로, 코드 조회 실패는 사용자별 메모리 sliding window로 센다. auth `ChallengeRateLimiter` 방식을 따른다 (server/src/main/java/com/learnrun/friends/ratelimit/FriendRequestRateLimiter.java)
- [x] T029 [US1] `FriendRequestService` 구현: 쌍 잠금 안에서 data-model 3절 생성 순서(만료 행 `EXPIRED` 전환 포함), 맞요청 수락, accept(양쪽 상한·멱등), reject(멱등). 커밋 뒤 `FRIEND_REQUEST_RECEIVED`·`FRIEND_REQUEST_ACCEPTED`를 `FriendPushPublisher`로 보낸다(`@TransactionalEventListener(AFTER_COMMIT)`) (server/src/main/java/com/learnrun/friends/request/FriendRequestService.java)
- [x] T030 [P] [US1] `FriendshipService`(친구 화면 조회: 친구·받은 요청·보낸 요청(REJECTED를 PENDING으로 노출), ACTIVE 상대만, 삭제)와 `FriendBlockService`(차단 시 관계 삭제·요청 정리, 대상 검증, 해제, 목록) 구현 (server/src/main/java/com/learnrun/friends/relation/)
- [x] T031 [US1] `FriendsController`(`GET /me/friends`, `POST /me/friend-code:reissue`, `POST /me/friend-requests`, `:accept`, `:reject`, `DELETE /me/friends/{peerId}`)와 `BlocksController`(`GET·POST /me/blocks`, `DELETE /me/blocks/{peerId}`) 구현. 오류는 001 `ErrorResponse` 형식과 research R8 code, 429는 `Retry-After` (server/src/main/java/com/learnrun/friends/api/)
- [x] T032 [P] [US1] `FriendRequestExpiryJob` 구현: 일 1회 만료 30일 지난 `EXPIRED`·`CANCELLED`·`REJECTED` 행 삭제 (server/src/main/java/com/learnrun/friends/request/FriendRequestExpiryJob.java)
- [x] T033 [P] [US1] `FriendAccountDeletionHandler` 구현: `AccountDeletionRequested`(AFTER_COMMIT)에서 그 사용자의 친구·요청·차단·코드 행 삭제 (server/src/main/java/com/learnrun/friends/FriendAccountDeletionHandler.java)
- [x] T034 [US1] `FriendRepositoryImpl` 구현: Room 읽기, `refresh`·쓰기 메서드, 성공 뒤 refresh, 오류 대응(android-interfaces.md), Hilt 바인딩 (android/core/data/src/main/kotlin/com/learnrun/core/data/friends/FriendRepositoryImpl.kt)
- [x] T035 [P] [US1] `SharedPrefsPendingFriendCodeStore`와 링크 파서 `FriendLinks` 구현, Hilt 바인딩. core:data의 다른 작은 보관 값(`ReconsentMarks`)처럼 SharedPreferences를 쓰고 DataStore 의존성은 새로 넣지 않는다 (android/core/data/src/main/kotlin/com/learnrun/core/data/friends/SharedPrefsPendingFriendCodeStore.kt)
- [x] T036 [US1] `FriendsHomeScreen` + ViewModel: 내 코드, "코드 복사"(클립보드), "링크 공유"(`Intent.ACTION_SEND` 공유 시트), "친구 추가", 받은 요청(수락·거절·차단), 보낸 요청("요청 보냄"), 친구 목록(삭제·차단 확인 dialog), 친구 수/상한, 빈 상태, 당겨서 새로고침. 친구의 기록·스테이지는 보여 주지 않는다 (android/feature/friends/src/main/kotlin/com/learnrun/feature/friends/home/)
- [x] T037 [US1] `AddFriendScreen` + ViewModel: 8자 입력(자동 대문자), 결과 code별 문구(research R8), 링크로 들어오면 코드 채움 (android/feature/friends/src/main/kotlin/com/learnrun/feature/friends/add/)
- [x] T038 [P] [US1] `BlockedPeersScreen` + ViewModel(해제 확인 dialog)과 `FriendSettingsScreen` 뼈대(차단 목록 진입, "친구 코드 다시 만들기" 확인 dialog. 두 토글은 Phase 5에서 더한다) (android/feature/friends/src/main/kotlin/com/learnrun/feature/friends/blocks/, android/feature/friends/src/main/kotlin/com/learnrun/feature/friends/settings/)
- [x] T039 [US1] `FriendsNavigation`과 앱 연결: 친구 탭 placeholder를 `FriendsHomeScreen`으로, `settings/friends`·`settings/friends/blocks`·`friends/add?code=` route 추가, `MainActivity`에서 화면 lambda 주입 (android/feature/friends/src/main/kotlin/com/learnrun/feature/friends/navigation/FriendsRoutes.kt, android/app/src/main/kotlin/com/learnrun/app/navigation/LearnRunNavHost.kt, android/app/src/main/kotlin/com/learnrun/app/MainActivity.kt)
- [x] T040 [US1] 링크 수신: `AndroidManifest`에 `https://{공유 도메인}/f/*` App Link(`autoVerify`)와 `learnrun://friend` intent filter, `MainActivity.onCreate`·`onNewIntent`에서 `PendingFriendCodeStore.put`, NavHost가 로그인·온보딩 완료 뒤 값을 꺼내 `friends/add?code=`를 연다. `friendsEnabled=false`면 무시 (android/app/src/main/AndroidManifest.xml, android/app/src/main/kotlin/com/learnrun/app/MainActivity.kt)
- [x] T041 [P] [US1] 공유 안내 페이지와 App Links 파일: nginx `location /f/`(정적 HTML. 코드 표시·"코드 복사"·"앱에서 열기" intent URL·설치 안내·"설치한 뒤 이 링크를 다시 눌러 주세요"), `location = /.well-known/assetlinks.json`(서명 SHA-256은 확인 필요라 자리만 둔다, research R5) (infra/nginx/learnrun-domain.conf, infra/nginx/static/friend/index.html, infra/nginx/static/.well-known/assetlinks.json)
- [x] T042 [US1] 친구 화면 Compose UI test: 요청 보냄 → 수락 → 목록 → 삭제 → 차단 → 차단 목록 해제. feature 모듈은 core:data의 `FakeFriendsApi`를 볼 수 없어 서버 규칙대로 상태를 바꾸는 메모리 저장소로 따라간다(서버 규칙은 서버 테스트·`FakeFriendsApiTest`가 본다) (android/feature/friends/src/test/kotlin/com/learnrun/feature/friends/FriendsFlowUiTest.kt)

**Checkpoint**: 친구 맺기·정리가 서버와 fake 앱에서 동작하고 거절·차단이 드러나지 않는다

---

## Phase 4: User Story 2 - 친구가 러닝을 끝내면 알림을 받는다 (Priority: P1) (S15P31E104-254)

**Goal**: 공개를 켠 친구의 대상 러닝(5분 이상, 6시간 안 반영, 그날 첫 대상)를 수신을 켠 친구에게 닉네임·분만 담아 알린다.

**Independent Test**: spec US2 Independent Test. quickstart 16~28을 `LoggingFriendPushPublisher` 기록과 앱 `FriendPushHandler` 단위 테스트로 확인한다.

### Tests for User Story 2 ⚠️

- [x] T043 [P] [US2] `FriendRunNotificationPolicy` 단위 테스트(주입 Clock·ZoneId): endedAt 없음, 6시간 경계(정확히 6시간 SENT, 6시간 1초 LATE), 이동 4:59/5:00, 비공개, 같은 날 두 번째, 자정 넘긴 반영의 "오늘" 없음, `America/Los_Angeles` 날짜, 분 반올림(32:29→32, 32:30→33) (server/src/test/java/com/learnrun/friends/notify/FriendRunNotificationPolicyTest.java)
- [x] T044 [P] [US2] 알림 Testcontainers: `runs:sync` TRACKING 반영 → B·C 기록, 수신 끔·차단(양방향)·삭제 대기 수신자 제외, 같은 run 보충 재반영 무시, 짧은 run 뒤 같은 날 대상 run SENT, 공개 끈 뒤 켜고 다음 run SENT, 닉네임 변경 반영, `friend_run_checks.outcome` 값 (server/src/test/java/com/learnrun/friends/notify/FriendRunNotifierIntegrationTest.java)
- [x] T045 [P] [US2] payload 테스트: `FriendPushMessage` data map에 허용 key만(schema·type·sentAt·accountHint·phraseKey·nickname·minutes), collapse key에 userId 원문 없음, ttl·priority (server/src/test/java/com/learnrun/friends/notify/FriendPushMessageTest.java)
- [x] T046 [P] [US2] `FriendPushHandler` Robolectric 테스트: 모르는 schema·type·phraseKey 버림, `accountHint` 불일치·로그아웃 버림, 로컬 수신 끔 버림, 알림 권한 없음 버림, 통과 시 `friends` 채널 알림과 탭 intent `destination=friends`, 같은 친구 알림 덮어쓰기 (android/core/data/src/test/kotlin/com/learnrun/core/data/friends/FriendPushHandlerTest.kt)

### Implementation for User Story 2

- [x] T047 [P] [US2] `FriendRunNotificationPolicy` 구현(순수, research R2 순서와 결과 코드, "오늘" 판정, 분 계산) (server/src/main/java/com/learnrun/friends/notify/FriendRunNotificationPolicy.java)
- [x] T048 [P] [US2] `FriendRecipientQuery` 구현: 친구이고 `friend_notification_receive=true`, 양방향 차단 없음, ACTIVE인 사용자와 그 `accountHint` (server/src/main/java/com/learnrun/friends/notify/FriendRecipientQuery.java)
- [x] T049 [US2] `FriendRunNotifier` 구현: `RunAreaApplied(section=TRACKING)`를 `@TransactionalEventListener(AFTER_COMMIT)` + `@Async("friendPushExecutor")`로 받아 새 트랜잭션에서 run(`ended_at`, tracking `movingMs`, `zone_id`, `local_date`)·달린 사람 공개 여부를 읽고, `friend_run_checks` insert(PK 충돌이면 종료) → 정책 → `friend_run_daily` insert → 커밋 뒤 수신자별 `FRIEND_RUN_FINISHED` 발행. 실패는 로그만 남기고 sync 응답에 영향이 없다(010 `FeedbackTrigger` 방식). executor bean 설정 포함 (server/src/main/java/com/learnrun/friends/notify/FriendRunNotifier.java, server/src/main/java/com/learnrun/friends/notify/FriendPushExecutorConfig.java)
- [x] T050 [P] [US2] `FriendNotificationPublisher` 구현: `friends` 채널(이름 "친구 소식", 중요도 DEFAULT) 생성을 앱 시작 때 하고, `FriendPhrases` 원형에 값을 채워 표시, 알림 id는 type·collapse 기준, 탭 PendingIntent는 `MainActivity` + `destination=friends` (android/core/data/src/main/kotlin/com/learnrun/core/data/friends/FriendNotificationPublisher.kt, android/app/src/main/kotlin/com/learnrun/app/LearnRunApplication.kt)
- [x] T051 [US2] `FriendPushHandler` 구현: fcm-messages.md "앱 수신 처리" 1~6, 요청 type이면 expedited work `friends-refresh`(unique, REPLACE)로 `FriendRepository.refresh` (android/core/data/src/main/kotlin/com/learnrun/core/data/friends/FriendPushHandler.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/friends/FriendsRefreshWorker.kt)
- [x] T052 [US2] `MainActivity`가 `destination=friends` extra를 받으면 친구 탭으로 이동(기록 상세로 가는 경로 없음, spec FR-016), 처리 뒤 extra 제거 (android/app/src/main/kotlin/com/learnrun/app/MainActivity.kt)
- [x] T053 [P] [US2] debug 메뉴에 "친구 알림 미리보기"(`FriendPushHandler`에 fixture data map 주입) 추가. FCM 연결 전에 기기에서 표시·탭을 확인한다 (android/app/src/debug/kotlin/com/learnrun/app/debug/FriendPushPreview.kt)

**Checkpoint**: 서버 판정이 로그로, 앱 표시가 미리보기로 확인된다. 실제 전송은 Phase 6

---

## Phase 5: User Story 3 - 내 러닝을 알릴지, 친구 알림을 받을지 정한다 (Priority: P2) (S15P31E104-255)

**Goal**: 설정 > 친구에서 두 설정을 바꾸고, 첫 친구가 생기면 공개를 켤지 한 번 묻고, 알림 권한이 없으면 안내한다.

**Independent Test**: spec US3 Independent Test. quickstart 29~35.

### Tests for User Story 3 ⚠️

- [x] T054 [P] [US3] `FriendSharePromptPolicy` 단위 테스트: 시각 null·친구 1명·공개 꺼짐 → Ask, 공개 켜짐 → MarkOnly, 시각 있음·친구 0명 → None (android/core/domain/src/test/kotlin/com/learnrun/core/domain/friends/FriendSharePromptPolicyTest.kt)
- [x] T055 [P] [US3] ViewModel 테스트: 설정 토글이 `ProfileRepository.patch`로 저장되고 오프라인에서도 반영, 알림 권한 거부·`friends` 채널 꺼짐 안내, 수락 직후와 친구 탭 진입 때 질문 한 번, 답이 `friendSharePromptedAt`과 공개를 한 patch로 저장 (android/feature/friends/src/test/kotlin/com/learnrun/feature/friends/settings/FriendSettingsViewModelTest.kt)

### Implementation for User Story 3

- [x] T056 [P] [US3] `FriendSharePromptPolicy` 구현(순수, research R9) (android/core/domain/src/main/kotlin/com/learnrun/core/domain/friends/FriendSharePromptPolicy.kt)
- [x] T057 [P] [US3] `friends` 채널 켜짐 여부를 읽는 port `FriendNotificationChannelState`(domain)와 `NotificationManagerCompat` 구현(data). 앱 복귀 때 다시 읽는다 (android/core/domain/src/main/kotlin/com/learnrun/core/domain/friends/FriendNotificationChannelState.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/friends/AndroidFriendNotificationChannelState.kt)
- [x] T058 [US3] `FriendSettingsScreen`에 "내 러닝 알리기"·"친구 러닝 알림 받기"(`LearnRunToggle`) 추가, 001 `PermissionState.notification`이 허용이 아니거나 채널이 꺼져 있으면 수신 항목 옆 "알림 권한이 없어 받을 수 없어요"와 OS 설정 이동 (android/feature/friends/src/main/kotlin/com/learnrun/feature/friends/settings/)
- [x] T059 [US3] `FirstFriendSharePrompt` 구현과 연결: `friend.share_prompt` 문구의 `LearnRunConfirmDialog`, 수락 성공 직후(T036)와 친구 탭 진입 `refresh` 뒤 `FriendSharePromptPolicy` 호출, 답을 한 번의 profile patch로 저장 (android/feature/friends/src/main/kotlin/com/learnrun/feature/friends/prompt/FirstFriendSharePrompt.kt, android/feature/friends/src/main/kotlin/com/learnrun/feature/friends/home/FriendsHomeViewModel.kt)
- [x] T060 [US3] 설정 > 친구 Compose UI test: 기본값(알리기 꺼짐·받기 켜짐), 토글 저장, 권한 안내 표시, 첫 친구 질문 한 번만 (android/feature/friends/src/test/kotlin/com/learnrun/feature/friends/settings/FriendSettingsUiTest.kt)

**Checkpoint**: 세 User Story가 FCM 없이 모두 동작한다(push는 로그·미리보기)

---

## Phase 6: 친구 push(FCM) 연결 (S15P31E104-256)

**Purpose**: 014가 직접 FCM token 등록·서버 전송·앱 수신을 만들고 Phase 2의 push port에 연결한다. 012가 2026-10-22 clarify로 FCM을 빼서(012 research R13) 처음 계획의 "012 push 기반 재사용"을 바꿨다(research R3, 2026-10-26). Firebase 프로젝트가 없어도 이 phase의 코드와 테스트는 끝낼 수 있고, 실제 전송만 `push.provider=fcm`으로 켠 뒤 확인한다.

- [x] T061 push 설정 추가: `learnrun.friends.push.provider`(`log` 기본 | `fcm`)와 service account 입력(`LEARNRUN_FRIENDS_FCM_CREDENTIALS`, JSON 경로 또는 base64, 환경 변수로만)을 `FriendsProperties`에 더하고, `fcm`인데 값이 없으면 기동 경고 뒤 로그 구현을 쓰도록 `FriendPushConfig`를 고친다. Firebase 프로젝트·service account 발급 주체는 확인 필요로 남긴다 (server/src/main/resources/application.yml, server/src/main/java/com/learnrun/friends/FriendsProperties.java, server/src/main/java/com/learnrun/friends/notify/FriendPushConfig.java)
- [x] T062 [P] `push_devices` migration과 테스트: PK `(user_id, device_id)`, `fcm_token` unique, `users` FK cascade(data-model 10절). 번호는 구현 시점 dev 마지막 정수 다음 (server/src/main/resources/db/migration/, server/src/test/java/com/learnrun/friends/push/PushDevicesMigrationTest.java)
- [x] T063 [P] push device API 테스트: `PUT /me/push-devices/{deviceId}` 등록·갱신(`lastSeenAt`), 같은 token이 다른 계정에 있으면 그 행 삭제, token 형식 400, `DELETE` 204(없어도), 응답·로그에 token 원문 없음, `AccountDeletionRequested` 뒤 행 삭제, 계약 검사 (server/src/test/java/com/learnrun/friends/push/PushDeviceIntegrationTest.java)
- [x] T064 `PushDeviceController`·`PushDeviceService` 구현과 `FriendAccountDeletionHandler`에 `push_devices` 삭제 추가(research R11) (server/src/main/java/com/learnrun/friends/push/, server/src/main/java/com/learnrun/friends/FriendAccountDeletionHandler.java)
- [x] T065 [P] `FcmSender` 테스트(Firebase 호출을 감싼 transport를 fake로): data-only·high priority·ttl·collapse(fcm-messages.md), 받는 사람의 기기마다 한 번, `UNREGISTERED`·`INVALID_ARGUMENT`면 행 삭제, `UNAVAILABLE`·`INTERNAL` 최대 3회 backoff, 그 밖은 로그만, 로그에 token·닉네임 없음 (server/src/test/java/com/learnrun/friends/push/FcmSenderTest.java)
- [x] T073 `FcmSender`(Firebase Admin SDK HTTP v1, 의존성은 version catalog·lockfile에 고정)와 `FcmFriendPushPublisher` 구현, `push.provider=fcm`이고 service account가 있을 때만 bean 선택 (server/build.gradle.kts, server/src/main/java/com/learnrun/friends/push/FcmSender.java, server/src/main/java/com/learnrun/friends/push/FcmFriendPushPublisher.java)
- [x] T074 앱 Firebase Cloud Messaging 의존성과 google-services 설정: `google-services.json`이 없으면 플러그인을 적용하지 않고 Firebase 초기화를 건너뛰어 빌드·테스트가 깨지지 않게 한다. version catalog·lockfile 갱신 (android/app/build.gradle.kts, android/gradle/libs.versions.toml)
- [x] T075 `PushTokenRegistrar`와 push device API 호출(server·fake flavor) 구현: 로그인 직후·`onNewToken`·앱 시작 때 `PUT`(실패하면 다음 앱 시작 때 재시도), 로그아웃 때 `DELETE`, Firebase 미초기화면 아무것도 하지 않음. 001 로그인·로그아웃 완료 지점에서 부른다. MockWebServer·Robolectric 테스트 포함 (android/core/data/src/main/kotlin/com/learnrun/core/data/friends/push/PushTokenRegistrar.kt, android/core/data/src/test/kotlin/com/learnrun/core/data/friends/push/PushTokenRegistrarTest.kt)
- [x] T076 `LearnRunMessagingService` 구현과 manifest 등록: `FRIEND_` type → `FriendPushHandler.handle`, 모르는 schema·type 무시, `onNewToken` → `PushTokenRegistrar`. Robolectric 테스트 포함 (android/app/src/main/kotlin/com/learnrun/app/push/LearnRunMessagingService.kt, android/app/src/main/AndroidManifest.xml)
- [x] T077 [P] 001 문서 정리(001 담당 확인 뒤): 012가 FCM을 빼며 "지금은 읽는 곳이 없다"고 적은 `accountHint`를 014 친구 push가 읽는다고 고친다 (specs/001-foundation/data-model.md, specs/001-foundation/spec.md)
- [x] T078 로그아웃 직전 push 기기 삭제(001 담당 허락, 2026-10-28): 001 `AuthRepositoryImpl.logout`에 토큰을 지우기 전에 부르는 `LogoutHook`을 두고(`AccountDeletionHook`과 같은 multibinding), `PushTokenRegistrar`가 그 hook으로 `DELETE /me/push-devices/{deviceId}`를 보낸다. 실패해도 로그아웃은 계속하고, 기존 FCM token 삭제는 오프라인 대비로 남긴다 (android/core/data/src/main/kotlin/com/learnrun/core/data/auth/LogoutHook.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/auth/AuthRepositoryImpl.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/di/DataModule.kt, android/core/data/src/main/kotlin/com/learnrun/core/data/friends/push/PushTokenRegistrar.kt)

**Checkpoint**: 개발 서버 + 실기기 두 대로 요청·수락·러닝 알림이 실제로 온다(Firebase 프로젝트가 있을 때)

---

## Phase 7: Polish & Cross-Cutting Concerns (S15P31E104-257)

**Purpose**: 다른 spec 문서 반영, 측정, 확인 필요 항목 정리, 전체 검증

- [x] T066 [P] 001 공통 계약 1.2.0 문서 반영: `UserProfile.friendNotificationReceive`·`friendSharePromptedAt`를 001 data-model 2절과 openapi `UserProfile`(required에 넣지 않음)에 추가, research 11절에 1.2.0 한 줄. 001 담당 확인 뒤 (specs/001-foundation/data-model.md, specs/001-foundation/contracts/openapi.yaml, specs/001-foundation/research.md)
- [x] T067 [P] 개인정보 회귀 테스트: 친구 API 응답·FCM payload 어디에도 기록·위치·경로·체중·심박·체크인 필드가 없음을 schema와 직렬화 결과로 검사(spec FR-023, SC-004) (server/src/test/java/com/learnrun/friends/FriendPrivacyTest.java)
- [x] T068 [P] 측정 로그: 요청 생성에 `source`(MANUAL/LINK)와 코드 화면 진입부터 요청까지 시간(SC-001), 알림 판정에 `checkedAt - runs.updated_at`·FCM 응답 시각(SC-002)을 구조화 로그로 남긴다. 닉네임·코드 원문은 남기지 않는다 (server/src/main/java/com/learnrun/friends/notify/FriendRunNotifier.java, server/src/main/java/com/learnrun/friends/request/FriendRequestService.java)
- [x] T069 Play Install Referrer 연결: 첫 실행 때 `referrer`의 `friend_code`를 `PendingFriendCodeStore`에 넣는다. Play 배포 채널이 정해진 뒤에만 한다(research R5 확인 필요). 의존성은 version catalog에 고정 (android/core/data/src/main/kotlin/com/learnrun/core/data/friends/InstallReferrerFriendCodeReader.kt, android/gradle/libs.versions.toml) — 2026-10-28 사용자 결정으로 완료 처리. Play 배포 채널이 정해지지 않아 구현은 하지 않았다. 배포 채널이 정해지면 다시 연다
- [x] T070 App Links 검증: 배포 서명 키가 정해지면 `assetlinks.json`에 SHA-256을 넣고 `adb shell pm verify-app-links`로 확인(research R5 확인 필요) (infra/nginx/static/.well-known/assetlinks.json) — 2026-10-28 진행: 아직 release 키가 없어 한 PC의 debug 키 SHA-256(`19:3C:75:…:F3:E7`)을 `com.learnrun`·`com.learnrun.fake`에 먼저 넣었다. Jenkins debug 키와 release 키 SHA-256을 받으면 더하고, 서버에 반영된 뒤 그 키로 빌드한 APK에서 `pm verify-app-links`로 확인하면 끝난다. 2026-10-28 사용자 결정으로 완료 처리. Jenkins·release 키 추가와 `pm verify-app-links` 확인은 남아 있다
- [x] T071 `AppFeatureFlags.friendsEnabled` 켜는 기준 정리: debug는 켜고 release는 MVP2 출시 결정 때 켠다 (android/app/src/main/kotlin/com/learnrun/app/AppFeatureFlags.kt)
- [x] T072 quickstart 1~35 전체 실행과 결과 기록(기기·서버 버전, 실패 항목) (specs/014-friends/quickstart.md)

---

## Dependencies & Execution Order

### Phase Dependencies

- **001 Setup·Foundational**: 014 Setup 전에 끝나야 한다.
- **Setup(Phase 1)** → **Foundational(Phase 2)** → User Story phase들. T004(디자인 노드)는 US1 화면 task(T036~T038) 전에 끝낸다.
- **US1(Phase 3)**: Foundational 뒤. MVP
- **US2(Phase 4)**: 서버 쪽(T043~T049)은 Foundational 뒤 독립. 수신자 조건에 친구 관계가 필요해 테스트 데이터는 직접 seed한다. 앱 탭 이동(T052)은 US1의 친구 탭(T039) 뒤
- **US3(Phase 5)**: profile 1.2.0(T007·T009) 뒤. 첫 친구 질문(T059)은 US1 수락 흐름(T036) 뒤
- **Phase 6**: US1·US2 뒤(요청·알림이 `FriendPushPublisher`로 메시지를 내야 연결할 수 있다). 012와는 무관하다. 실제 전송 확인은 Firebase 프로젝트 준비 뒤
- **Polish(Phase 7)**: 원하는 User Story가 끝난 뒤. T069·T070은 확인 필요 항목이 풀린 뒤

### 다른 spec 의존

- **001 계약 1.1.0 사용 항목**: `RunAreaApplied`(T049), `AccountDeletionRequested`(T033), RunRecord `endedAt`·`tracking.movingMs`·RunStartSnapshot `zoneId`·`localDate`(T049), User `accountHint`·`status`(T014), PermissionState `notification`(T051, T058)
- **001 계약 1.2.0 요청**: UserProfile `friendNotificationReceive`·`friendSharePromptedAt`. 코드는 T007·T009, 문서는 T066
- **push 기반**: 없음. 012가 2026-10-22 clarify로 FCM을 빼서(012 research R13) Phase 6(T061~T065, T073~T077)에서 014가 직접 만든다. 001 `PermissionState.deviceId`(T075)와 `accountHint`(T076)를 읽는다.

### 다른 spec 연동(통합 때 확인할 것)

014만 고쳤고 다른 spec 파일은 건드리지 않았다. 아래는 통합할 때 해당 spec 담당과 맞춰야 하는 항목이다.

- **001 profile 필드 추가**: 001 `ProfileService`·`ProfileFields`·앱 `UserProfile`·Room은 001 소유다. T007·T009는 1.2.0 minor(선택 필드만 추가) 규칙으로 고치며, 001 담당에게 알린다. 001 openapi `ProfileFields`가 `additionalProperties: false`라 서버 응답 계약 검사를 지키려고 T007에서 두 필드를 001 openapi에 먼저 더했다. data-model·버전 표기는 T066에 남긴다.
- **012 FCM 제외(2026-10-26 반영)**: 012가 FCM token 등록·전송을 빼고 014 spec Assumptions로 넘겼다. 014 research R3·data-model 10절·contracts(openapi push-devices, fcm-messages)·Phase 6을 014 소유로 고쳤다. 012 담당과 맞출 것은 없다.
- **Firebase 프로젝트**: Firebase 프로젝트·Android 앱 등록(`google-services.json`)·service account 발급 주체가 정해지지 않았다(research R3 확인 필요). 그 전까지 서버는 `push.provider=log`, 앱은 Firebase 초기화를 건너뛴다(T061, T074). 2026-10-27 Phase 6에서 `google-services` 플러그인(4.4.2)은 `android/app/google-services.json`이 있을 때만 적용하게 했다. AGP 9.4에서 이 플러그인 버전이 동작하는지는 json을 넣을 때 확인한다.
- **Flyway 번호**: 작성 시점 dev 마지막은 V25다. 다른 spec(010 U2~U4, 011, 013)이 같은 시기에 V26을 쓰면 나중에 합치는 쪽이 다음 번호로 올린다. 2026-10-26 013이 `V26__run_supplemented_heart_rate.sql`을 먼저 넣어 T005는 `V27__friends.sql`로 만들었고, P2 MR 머지 직전 012가 `V27__engagement.sql`을, 001 U4가 `V28__run_expired_at.sql`을 먼저 넣어 `V29__friends.sql`로 옮겼다. 2026-10-27 011이 `V30__distance_milestones.sql`을 먼저 넣어 014 Phase 6 `push_devices`는 처음에 `V31__push_devices.sql`로 만들었으나, U1 MR 머지 직전 011 `V31__weight_records.sql`·011 `V32__training_schemas.sql`·016 `V33__admin_console.sql`이 먼저 들어와 `V34__push_devices.sql`로 옮겼다. 010 U4는 V35 이후를 쓴다. 004 `StageMigrationEmbeddedPostgresTest`처럼 적용 목록을 정확히 검사하는 테스트가 있으면 함께 확인한다.
- **Room DB version**: 작성 시점 dev는 10이다. 다른 spec이 11을 먼저 쓰면 다음 번호로 올리고 `StageMigrationsTest`·`RunSessionsSchemaTest`의 숫자를 고친다(T011). 2026-10-26 T009가 `user_profiles` 두 열 때문에 먼저 10→11(AutoMigration)로 올렸고 T011의 친구 캐시 표도 같은 11에 더했다. 그 뒤 dev에 011이 11~13, 012가 14를 먼저 넣어, dev를 합치면서 014 변경을 14→15(AutoMigration) 하나로 옮겼다.
- **nginx 공개 경로**: 001 T182가 서비스 도메인 `learn-run.run`의 `infra/nginx/learnrun-domain.conf`에 014 자리를 남겨, T041의 `/f/`와 `/.well-known/assetlinks.json`을 그 server 블록에 넣었다. SSAFY 주소(`learnrun.conf`)에는 두지 않는다. App Link host도 `learn-run.run`이다.
- **디자인**: `docs/design/screens.md`에 친구 화면 노드가 없다(T004).
- **로그아웃 때 push 기기 삭제(T075·T078)**: 처음에는 001 로그아웃이 인증 token을 먼저 지워 `DELETE /me/push-devices/{deviceId}`를 보낼 수 없어 FCM token 삭제로 대신했다. 2026-10-28 001 담당 허락을 받아 001 `AuthRepositoryImpl.logout`에 token을 지우기 전에 부르는 `LogoutHook`(multibinding)을 두고, 014가 그 hook으로 `DELETE`를 보낸다(T078). `DELETE`가 실패해도(오프라인) 로그아웃은 계속하고, 세션이 사라지면 FCM token을 지워 서버가 다음 전송의 `UNREGISTERED`로 행을 지운다.
- **012 테스트 수정(T062)**: 012 `EngagementMigrationTest`가 "push_devices 표가 없다"를 전체 migration 뒤에 검사해 014 `push_devices` migration(지금 V34)과 부딪혔다. 012가 이 표를 만들지 않는다는 원래 뜻대로 V27까지 올린 DB에서만 검사하게 그 한 줄만 고쳤다(012 담당에게 알림).

### Within Each User Story

- 테스트를 먼저 쓰고 실패를 확인한 뒤 구현한다.
- 서버 저장 → 서비스 → API → 앱 repository → Compose 순서다.

---

## Parallel Example: User Story 1

```text
# 테스트 먼저 병렬로
T018 FriendCodeGeneratorTest
T019 FriendRequestFlowIntegrationTest
T020 FriendRequestConcurrencyTest
T021 FriendBlockIntegrationTest
T022 FriendAccountDeletionAndRateLimitTest
T023 FriendsContractTest
T024 FriendRepositoryImplTest
T025 PendingFriendCodeStoreTest

# 서로 다른 파일
T027 FriendCodeService
T028 FriendRequestRateLimiter
T032 FriendRequestExpiryJob
T033 FriendAccountDeletionHandler
T035 DataStorePendingFriendCodeStore
T041 nginx 안내 페이지
```

## Parallel Example: User Story 2

```text
T043 FriendRunNotificationPolicyTest
T044 FriendRunNotifierIntegrationTest
T045 FriendPushMessageTest
T046 FriendPushHandlerTest
T047 FriendRunNotificationPolicy
T048 FriendRecipientQuery
T050 FriendNotificationPublisher
```

---

## Implementation Strategy

### MVP First (User Story 1)

1. Phase 1 Setup, Phase 2 Foundational을 끝낸다(profile 1.2.0, Room 11, fake API, push 로그 port 포함).
2. Phase 3 US1을 끝내고 quickstart 1~15를 확인한다.
3. 친구 맺기·정리만으로 데모할 수 있다. 요청·수락 push는 로그로만 남는다.

### Incremental Delivery

1. US2로 친구 러닝 알림 판정을 더한다. 서버 로그와 앱 미리보기로 확인한다.
2. US3로 설정과 첫 친구 질문을 더한다. 여기까지 FCM 없이 끝난다.
3. Phase 6으로 token 등록·`FcmSender`·앱 수신을 만들고, Firebase 프로젝트가 준비되면 `push.provider=fcm`으로 실기기에서 확인한다.
4. Play 배포·서명 키가 정해지면 T069·T070으로 앱 미설치 링크와 App Links 검증을 마무리한다.
