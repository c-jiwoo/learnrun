> **폐기 · 2026-11-13 · S15P31E104-550**: 친구 기능을 앱·서버·웹에서 전부 제거하기로 결정했다. 아래 본문은 당시 설계·작업 기록이며 현재 구현 대상이 아니다.

# Implementation Plan: 친구 (MVP2)

**Branch**: `014-friends/spec` | **Date**: 2026-10-23 | **Spec**: [spec.md](spec.md)

**Input**: `specs/014-friends/spec.md`(2026-10-23 clarify 5건 반영). 공통 기술·엔티티·동기화는 [001 plan](../001-foundation/plan.md)을 따른다. push token 등록·FCM 전송은 012가 2026-10-22 clarify로 빼서 014가 직접 정한다(research R3, 2026-10-26 개정).

## Summary

친구 관계와 친구 러닝 알림은 서버가 원본이고 판단도 서버가 한다. 친구 코드(8자, 헷갈리는 글자 제외)로 요청을 만들고, 수락하면 `friendships`에 쌍당 한 행을 남긴다. 거절·차단은 보낸 사람에게 응답 없는 요청과 똑같이 보이게 한다(research R8). 러닝 알림은 001 서버 이벤트 `RunAreaApplied(TRACKING)`를 커밋 뒤 비동기로 받아, 순수 함수 `FriendRunNotificationPolicy`가 판정한다. 판정 기준은 이동 시간 5분 이상, 종료 뒤 6시간 안 반영, 달린 사람 공개, 그날 첫 대상 러닝이다. 통과하면 수신을 켠 친구에게 014가 소유한 FCM 경로(`push_devices` + `FcmSender`)로 data message를 보낸다. 앱은 001 코치 규칙을 통과한 `FriendPhrases` 원형에 닉네임과 분을 채워 표시한다. 친구 화면은 Room 캐시를 읽고, 쓰기는 온라인 전용이다. 두 설정은 001 UserProfile에 두고 기존 profile outbox로 저장한다(001 계약 1.2.0 minor). 공유 링크는 nginx 정적 안내 페이지와 App Link + custom scheme으로 연다.

## Technical Context

**Language/Version**: 001과 같다. 앱 Kotlin 2.2.20 + Jetpack Compose, 서버 Java 21 + Spring Boot 3.5.x.

**Primary Dependencies**: 001 스택에 더해 앱은 Firebase Cloud Messaging(014가 들인다, research R3), Android App Links(intent filter `autoVerify`), Play Install Referrer(Play 배포 뒤, research R5), DataStore(`PendingFriendCodeStore`)를 쓴다. 서버는 Firebase Admin SDK(HTTP v1)를 감싼 014 `FcmSender`, Spring `@TransactionalEventListener` + `@Async`, PostgreSQL advisory lock을 쓴다. 공유 안내 페이지와 `assetlinks.json`은 nginx 정적 파일이다(`infra/nginx/`).

**Storage**: 서버 PostgreSQL `friend_codes`, `friend_requests`, `friendships`, `friend_blocks`, `friend_run_daily`, `friend_run_checks`와 001 `user_profiles`의 `friend_notification_receive`, `friend_share_prompted_at` 열(migration `V29__friends.sql`(작성 시점 V26, 013·012·001이 V26~V28을 먼저 써서 옮김)). 앱 Room(사용자별 DB) version 14 → 15(작성 시점 10 → 11에서 011·012 머지 뒤 옮김): `friend_code`, `friends`, `friend_requests`, `friend_blocks`, `friend_sync_state`(캐시, outbox 없음)와 `user_profiles` 두 열. 상세는 [data-model.md](data-model.md).

**Testing**: 001 테스트 스택. `FriendRunNotificationPolicy`·`FriendCodeGenerator`·`FriendSharePromptPolicy`는 주입 Clock·ZoneId로 순수 단위 테스트한다. 서버 요청 응답 표, 맞요청 동시성, 상한 경계, 차단, 만료, 탈퇴 이벤트, `RunAreaApplied` → `push.provider=log` payload는 Testcontainers로 확인한다. 앱은 Room in-memory, fake flavor `FakeFriendsApi`, Robolectric(`FriendPushHandler`·알림 채널), Compose UI test로 검증한다. `checkCoachPhrases`가 `FriendPhrases`를 검사한다.

**Target Platform**: phone(minSdk 28, targetSdk 37). Android 13+ `POST_NOTIFICATIONS`는 001 권한 흐름을 그대로 쓴다. 워치에는 OS 알림 브리징으로만 보인다. 서버 Linux/JDK 21, 공유 링크는 nginx(EC2).

**Project Type**: Android phone + REST API. 새 feature 모듈 `feature/friends`가 친구 탭, 친구 추가, 설정 > 친구, 차단 목록, 첫 친구 질문을 맡는다. 앱 shell(`app`)은 탭·설정 route 연결, intent filter, `MainActivity` 링크 수신, `AppFeatureFlags.friendsEnabled` 켜기를 맡는다.

**Performance Goals**: SC-002 서버 반영 뒤 1분 안 도착. `RunAreaApplied` 커밋 뒤 판정·전송을 비동기로 바로 시작하고 FCM high priority로 보낸다. `friend_run_checks.checkedAt`과 FCM 응답 로그로 서버 쪽 지연을 잰다. 친구 50명 전송은 수신자별 단건 전송을 executor에서 돌리며 동기화 응답 시간에 영향을 주지 않는다. `GET /me/friends`는 친구 50명 + 요청 목록을 한 번에 돌려준다.

**Constraints**: 알림 본문은 닉네임과 달린 시간만(FR-012, FR-023). 거절·삭제·차단은 상대에게 어떤 신호로도 드러나지 않는다(FR-004, research R8). 같은 달린 사람의 알림은 날짜당 한 번(SC-003, `friend_run_daily` PK). 차단 상대의 요청·알림은 0건(SC-005). 친구 쓰기는 온라인 전용, 설정은 offline-first(001 FR-019). 실제 FCM 전송은 Firebase 프로젝트·service account가 생긴 뒤에만 켠다(research R3).

**Scale/Scope**: User Story 3개, FR-001~025, SC-001~006. 사용자당 친구 50명(초안), 요청 만료 30일, 요청 24시간 20건, 코드 조회 실패 1시간 10건(초안). 트래픽 규모는 001처럼 단일 서버·DB로 시작한다. 닉네임 검색·연락처·추천 친구·친구별 음소거·친구 기록 화면·랭킹·위치 공유는 범위 밖이다.

## Constitution Check

헌법 1.0.0 기준으로 조사 전과 설계 후를 평가했다. PASS는 이번 문서 작업 범위에 대한 판정이며 구현·MR 게이트 통과를 뜻하지 않는다.

| 원칙·게이트 | 조사 전 | 설계 후 | 근거 |
| --- | --- | --- | --- |
| I. 컨텍스트 확인 | PASS | PASS | `AGENTS.md`, `CLAUDE.md`, 헌법, `docs/conventions/jira.md`, 001·012 plan 산출물, 014 spec·checklist를 읽었다. 2026-10-26 012 clarify(FCM 제외)를 읽고 push 기반을 014 소유로 옮겼다. 현재 코드(친구 탭·설정 그룹 placeholder, `friendNotificationPublic`, 서버 이벤트, FCM 부재)를 확인했다. `docs/design/screens.md`에 친구 화면 노드가 없음을 확인했다. |
| II. spec·Jira 우선 | PASS | PASS | 014 spec의 plan 단계다. 코드·Jira는 바꾸지 않는다. 설계 중 드러난 빈틈 하나(요청한 쪽의 첫 친구 질문)를 spec FR-020·US3 시나리오 2에 반영했다(research R9). Jira Epic·phase 이슈는 `/speckit-tasks` 뒤 `/speckit-jira`로 만든다. |
| III. 브랜치·통합 | PASS | PASS | `origin/dev`에서 만든 `014-friends/spec`에서 문서만 바꾼다. rebase·force push 없음. |
| IV. 이름·커밋·MR 단위 | PASS | PASS | spec 브랜치라 커밋은 `docs: ...` 형식이다. 구현은 phase 브랜치(`014-friends/p1`, `u1` …)와 phase별 MR로 한다. |
| V. 한국 개발자의 글 | PASS | PASS | 설명은 한국어, 타입·경로·enum·API code는 English 식별자. |
| 산출물 위치·범위 | PASS | PASS | `specs/014-friends/` 안에만 썼다. 001 schema는 상대 `$ref`로 재사용한다. 001 UserProfile 1.2.0 필드와 친구 FCM 계약은 014 계약에 적고, 001 문서 수정은 구현 task로 넘긴다. |
| 공통 계약·검증 | PASS | PASS | 001 계약 1.1.0의 RunRecord(`endedAt`, `tracking.movingMs`), RunStartSnapshot(`zoneId`, `localDate`), User(`accountHint`, `status`), PermissionState, 서버 이벤트를 읽기만 한다. 001 UserProfile에 선택 필드 2개를 더하는 1.2.0 minor 개정을 요청한다(001 research 11절 규칙 준수). 확인 필요 항목에는 임시 동작을 뒀다(research R3·R5). |

## Project Structure

### Documentation (this feature)

```text
specs/014-friends/
├── spec.md
├── plan.md
├── research.md
├── data-model.md
├── quickstart.md
├── tasks.md                     # /speckit-tasks에서 만든다
├── contracts/
│   ├── openapi.yaml             # 친구 코드·요청·친구·차단 endpoint
│   ├── fcm-messages.md          # FRIEND_RUN_FINISHED·FRIEND_REQUEST_RECEIVED·FRIEND_REQUEST_ACCEPTED
│   └── android-interfaces.md    # FriendRepository·FriendPushHandler·PendingFriendCodeStore·화면 route
└── checklists/requirements.md
```

### Source Code (repository root)

001 monorepo 안에서 014가 더하는 경로다. 이번 작업에서는 만들지 않는다.

```text
android/
├── core/domain/src/main/kotlin/com/learnrun/core/domain/friends/
│   ├── model/                         # FriendsHome, Friend, FriendRequestItem, FriendCode, BlockedPeer
│   ├── FriendRepository.kt            # port
│   ├── FriendErrorCodes.kt
│   ├── FriendSharePromptPolicy.kt     # 첫 친구 질문 (순수)
│   ├── PendingFriendCodeStore.kt      # port
│   └── FriendPhrases.kt               # PhraseSource, CoachPhraseSources.ALL에 등록
├── core/data/src/main/kotlin/com/learnrun/core/data/friends/
│   ├── FriendsApi.kt                  # Retrofit
│   ├── dao/ entity/                   # Room 캐시 표
│   ├── FriendRepositoryImpl.kt
│   ├── FriendPushHandler.kt           # LearnRunMessagingService가 호출
│   ├── push/PushTokenRegistrar.kt     # FCM token 등록·삭제(research R3)
│   ├── FriendNotificationPublisher.kt # friends 채널
│   └── DataStorePendingFriendCodeStore.kt
├── core/data/src/fake/kotlin/com/learnrun/core/data/friends/   # FakeFriendsApi, di/FriendsApiModule
├── core/data/src/server/kotlin/com/learnrun/core/data/friends/di/FriendsApiModule.kt
├── core/designsystem/.../component/   # 텍스트 입력·목록 행·빈 상태(없으면 추가)
├── feature/friends/src/main/kotlin/com/learnrun/feature/friends/
│   ├── home/FriendsHomeScreen.kt + ViewModel
│   ├── add/AddFriendScreen.kt + ViewModel
│   ├── settings/FriendSettingsScreen.kt + ViewModel
│   ├── blocks/BlockedPeersScreen.kt + ViewModel
│   ├── prompt/FirstFriendSharePrompt.kt
│   └── navigation/FriendsNavigation.kt
└── app/
    ├── src/main/AndroidManifest.xml   # App Link(/f/*) + learnrun://friend intent filter
    ├── src/main/kotlin/com/learnrun/app/MainActivity.kt          # 링크 → PendingFriendCodeStore, destination=friends
    ├── src/main/kotlin/com/learnrun/app/navigation/LearnRunNavHost.kt  # 친구 탭·settings/friends route
    ├── src/main/kotlin/com/learnrun/app/AppFeatureFlags.kt       # friendsEnabled
    └── src/main/kotlin/com/learnrun/app/push/LearnRunMessagingService.kt  # FCM 수신 진입점(014 소유)
server/src/main/java/com/learnrun/friends/
├── code/          # FriendCodeGenerator, FriendCodeService
├── request/       # FriendRequestService(쌍 advisory lock, 응답 표), FriendRequestExpiryJob
├── relation/      # FriendshipService, FriendBlockService
├── notify/        # FriendRunNotificationPolicy(순수), FriendRunNotifier(RunAreaApplied 리스너), FriendPushPublisher
├── api/           # FriendsController, BlocksController, FriendErrorCodes
├── ratelimit/     # FriendRequestRateLimiter
├── push/          # PushDeviceController·Service, FcmSender, FcmFriendPushPublisher(Phase 6)
└── FriendAccountDeletionHandler.java
server/src/main/resources/db/migration/V26__friends.sql
server/src/test/java/com/learnrun/friends/
infra/nginx/       # /f/ 안내 페이지, /.well-known/assetlinks.json
```

**Structure Decision**: 판정 규칙 두 개는 순수 함수다. 서버 쪽은 `FriendRunNotificationPolicy`, 앱 쪽은 `FriendSharePromptPolicy`다. 서버는 Android 모듈을 가져오지 않는다. 친구 관계 검사(요청·수락·차단·상한)는 서버에만 있고 앱은 결과 code로 문구만 고른다. 서버 없이(fake flavor) 친구 화면·요청 흐름·설정·첫 친구 질문·링크 수신·push 표시를 개발할 수 있다. 실제 서버가 필요한 것은 두 계정 사이의 요청·알림, 동시성, 탈퇴 정리, FCM 전송이다. FCM 경로(token 등록·전송·수신)는 014 Phase 6에서 붙이고, Firebase 프로젝트가 생기기 전에는 `push.provider=log`로 둔다(research R3).

다른 spec에 넘기는 변경:

- 001: 공통 계약 1.2.0. `UserProfile.friendNotificationReceive`, `friendSharePromptedAt`(data-model 7절)을 `data-model.md`·`openapi.yaml`·서버 `ProfileFields`/`ProfileService`·앱 `UserProfile`/`ProfilePatch`/Room/DTO/`FakeFoundationApi`에 더한다.
- 001: 012가 FCM을 빼면서 "지금은 읽는 곳이 없다"고 적어 둔 `accountHint`를 014 친구 push가 다시 읽는다. 001 data-model·spec의 그 문구를 고친다.
- 012: 넘기는 변경 없음. 012는 FCM을 쓰지 않는다(012 research R13).

## Complexity Tracking

헌법 위반이 없어 비워 둔다.
