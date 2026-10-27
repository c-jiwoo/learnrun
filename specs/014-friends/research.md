# 014 친구 기술 결정

기준일: 2026-10-23(R3·R11은 2026-10-26 개정). 공통 기술 선택(언어, DB, 동기화, 오류 형식, 테스트 스택)은 [001 research](../001-foundation/research.md)를 그대로 따르고, 여기서는 014가 새로 정하는 것만 적는다. push token 등록과 FCM 전송도 014가 정한다(R3, 2026-10-26 개정).

## R1. 친구 러닝 알림을 판단하고 보내는 곳

- **Decision**: 서버가 판단하고 보낸다. 001 서버 도메인 이벤트 `RunAreaApplied(section=TRACKING)`를 `@TransactionalEventListener(AFTER_COMMIT)` + `@Async("friendPushExecutor")`로 받아 `FriendRunNotifier`가 새 트랜잭션에서 대상 여부를 판정하고, 판정 커밋 뒤 수신자별 FCM을 보낸다. 판정은 run당 한 번만 한다(`friend_run_checks`).
- **Rationale**: 알림 공개 여부, 친구 목록, 차단, 받는 사람의 수신 설정, 하루 한 번 묶음은 모두 서버에만 모여 있다. 001이 진행 중 run의 tracking 전송을 보류하므로 TRACKING 영역이 처음 반영된 시점이 곧 "서버에 반영된 시각"이다. 010 `FeedbackTrigger`가 같은 이벤트를 같은 방식으로 받는다. 동기화 응답이 FCM 전송(최대 친구 50명)에 묶이지 않도록 비동기로 뺀다.
- **Alternatives considered**: 달린 사람의 앱이 종료 직후 서버에 "알려 달라"고 요청하는 방식은 오프라인 종료, 워치 전달, 다른 기기 복원에서 빠지거나 두 번 간다. DB 큐 + 1초 worker(010 `FeedbackWorker` 방식)는 서버 재시작 때 유실이 없지만, push 자체가 best-effort이고 6시간 기한이 있어 이득이 작다. 서버가 판정 커밋 뒤 전송 전에 죽으면 그날 알림 하나를 잃는 것을 허용한다.

## R2. 알림 대상·하루 한 번·늦은 반영 규칙

- **Decision**: 순수 함수 `FriendRunNotificationPolicy.evaluate(run, runner, now, dayAlreadyUsed)`가 아래 순서로 판정하고 결과 코드를 `friend_run_checks.outcome`에 남긴다.
  1. 이미 판정한 run(같은 runId의 TRACKING 재반영·보충)이면 아무것도 하지 않는다.
  2. `endedAt`이 없으면 판정하지 않는다(다음 TRACKING 반영 때 다시 본다).
  3. `now - endedAt > 6시간`이면 `SKIPPED_LATE`. 그날 묶음을 쓰지 않는다(spec FR-015).
  4. `tracking.movingMs < 5분`이면 `SKIPPED_SHORT`. 그날 묶음을 쓰지 않는다(spec FR-014).
  5. 달린 사람의 `friendNotificationPublic=false`면 `SKIPPED_PRIVATE`. 묶음을 쓰지 않는다. 공개 여부는 달리기 시각이 아니라 판정 시각 값으로 본다.
  6. `(runnerId, start.localDate)` 묶음이 이미 있으면 `SKIPPED_DAY_USED`.
  7. 위를 모두 통과하면 묶음 행을 만들고(`friend_run_daily`, PK 충돌이면 6번으로 처리) `SENT`. 수신자가 0명이어도 묶음은 쓴다.
- 날짜는 001 RunStartSnapshot의 `localDate`(시작 시각을 시작 당시 `zoneId`로 바꾼 날짜)를 쓴다. 자정을 넘긴 달리기도 시작 날짜에 속한다.
- "오늘" 표기: `now`를 run의 `zoneId`로 바꾼 날짜가 `localDate`와 같으면 `friend.run_finished.today`, 다르면 `friend.run_finished` 문구를 쓴다.
- 달린 시간: `round(movingMs / 60000)` 분(half-up). 5분 하한이 있어 0분은 나오지 않는다.
- 수신자: 달린 사람과 친구 관계이고, 수신자 `friendNotificationReceive=true`이며, 어느 방향으로도 차단이 없고, 계정이 `ACTIVE`인 사용자. 수신자의 OS 알림 권한은 서버가 알 수 없으므로 앱이 받은 뒤 권한이 없으면 표시하지 않는다.
- **Rationale**: spec FR-013~FR-015와 clarify 2·3번 결정을 그대로 옮겼다. 같은 run의 TRACKING이 보충(001 `supplementTracking`)으로 여러 번 반영되므로 run 단위 판정 기록이 있어야 "처음엔 비공개였다가 나중에 공개로 바꾼 뒤 보충 반영"에서 뒤늦게 알림이 가는 일이 없다. 판정 결과 코드는 SC-002~SC-005 확인에도 쓴다.
- **Alternatives considered**: 묶음을 받는 사람 단위 `(runner, recipient, date)`로 두는 안은 수신 설정을 껐다 켠 사람이 같은 날 두 번째 달리기 알림을 받게 돼 "그날 첫 달리기만" 규칙과 어긋난다. 비공개 판정도 묶음을 쓰게 하는 안은 아침에 공개를 켜기 전 달린 기록 때문에 그날 전체가 막혀 사용자 기대와 다르다.

## R3. push 전송 수단(014 소유)

2026-10-26 개정: 012가 2026-10-22 clarify(012 FR-026, research R13)로 FCM token 등록·FCM 전송을 빼고 "014가 친구 알림을 만들 때 직접 정한다"고 넘겼다(014 spec Assumptions). 처음 설계는 012의 `push_devices`·`FcmSender`·`LearnRunMessagingService`를 재사용하는 것이었으나, 이제 이 기반 전체를 014가 만든다.

- **Decision**: 014가 아래를 직접 둔다.
  - 서버 `push_devices` 표: 계정·앱 설치 단위 FCM token(data-model 10절).
  - `PUT/DELETE /me/push-devices/{deviceId}` API([openapi.yaml](contracts/openapi.yaml)). 앱이 로그인 직후, `onNewToken` 때, 앱 시작 때(이전 등록이 실패했으면) PUT하고, 로그아웃 때 DELETE한다. `deviceId`는 001 `PermissionState.deviceId`(앱 설치 단위 UUID)를 그대로 쓴다.
  - 서버 `FcmSender`(Firebase Admin SDK, HTTP v1, `message.token` 단건)와 이를 쓰는 `FcmFriendPushPublisher`. Phase 2의 `FriendPushPublisher` port 뒤에 두므로 요청·알림 코드는 바뀌지 않는다.
  - 앱 Firebase Cloud Messaging SDK, `PushTokenRegistrar`, `LearnRunMessagingService`(FCM 수신 진입점). 014 메시지만 처리하고 모르는 type은 무시한다.
  - 메시지는 data-only·high priority다. 앱이 001 코치 규칙을 통과한 `FriendPhrases` 원형에 닉네임·분을 채워 `friends` 채널로 표시한다([contracts/fcm-messages.md](contracts/fcm-messages.md)).
- **전송 설정**: `learnrun.friends.push.provider`는 `log`(기본, 보내지 않고 로그·메모리에만 남김) 또는 `fcm`이다. `fcm`은 service account(JSON 경로 또는 base64, 환경 변수로만 받음)가 있을 때만 켜지고, 없으면 기동 경고 뒤 `log`를 쓴다. 010 `feedback.provider`와 같은 방식이다.
- **Rationale**: 친구 알림은 서버가 판단해 다른 사람에게 보내야 하므로 서버 push가 필요하고, 이 기능을 쓰는 곳이 014뿐이라 014가 소유하는 것이 맞다. data-only로 두면 앱이 표시 직전에 로그인 계정(`accountHint`), 로컬 수신 설정, OS 알림 권한을 다시 확인하고, 누르면 친구 탭으로 가는 PendingIntent를 직접 만든다. 문구 원본이 앱의 `PhraseSource` 하나라 `checkCoachPhrases`가 검사한다.
- **payload 규칙**: 닉네임과 달린 시간만 넣는다. 알림 본문 자체가 이 두 값이기 때문이다(spec FR-012). 거리·페이스·위치·userId·runId는 넣지 않는다. 001 계약 1.1.0의 `accountHint`는 012가 FCM을 빼면서 "읽는 곳이 없다"고 남겨 뒀는데, 014가 다시 읽는다(받는 기기의 계정 대조).
- **확인 필요(Phase 6 시작 전)**: Firebase 프로젝트·Android 앱 등록(`google-services.json`)·service account 발급 주체. 그 전까지 서버는 `push.provider=log`로, 앱은 `google-services.json`이 없으면 Firebase 초기화와 token 등록을 건너뛰도록 만든다(빌드가 깨지지 않게).
- **Alternatives considered**: FCM notification message(`notification` 블록)는 앱이 백그라운드일 때 시스템이 바로 표시해 계정 대조·수신 설정 확인을 할 수 없고 탭 동작도 제한된다. 서버가 문구를 완성해 보내는 안은 문구 원본이 서버와 앱에 둘로 나뉘어 코치 규칙 검사를 두 번 해야 한다. token 등록을 001 프로필 필드로 두는 안은 다중 기기를 표현하지 못한다. 012에 token 등록을 다시 넣어 달라고 하는 안은 012가 쓰지 않는 API를 012에 두는 것이라 012 clarify 결정과 맞지 않는다.

## R4. 친구 코드

- **Decision**: 서버가 `SecureRandom`으로 8자리를 만든다. 문자 집합은 헷갈리는 `0 O 1 I L`을 뺀 숫자·대문자 31자(`23456789ABCDEFGHJKMNPQRSTUVWXYZ`)다. 처음 `GET /me/friends`를 부를 때 발급하고, 재발급하면 이전 코드에 `revokedAt`을 찍는다. 코드는 무효가 된 뒤에도 행을 지우지 않아 다른 사용자에게 다시 발급되지 않는다(PK). 입력은 대소문자·공백·하이픈을 무시하고 대문자로 정규화한다.
- **Rationale**: 31^8 ≈ 8.5×10^11이라 R12의 입력 제한과 함께 추측으로 남의 코드를 찾기 어렵다. 지연 발급이면 MVP1 사용자에게 미리 코드를 만들 필요가 없다. 재사용 금지는 spec Edge Cases "재발급하면 이전 코드로는 요청할 수 없다"를 다른 사람 계정으로 연결되는 사고까지 막는 쪽으로 해석한 것이다.
- **Alternatives considered**: userId 기반 해시 코드는 재발급이 안 된다. 6자리는 공간이 10^9 미만이라 제외했다.

## R5. 공유 링크와 앱 미설치

- **Decision**: 공유 링크는 `https://learn-run.run/f/{code}`다(2026-10-27 서비스 도메인 learn-run.run으로 바꿈, 001 T182). nginx `/f/`·assetlinks는 `infra/nginx/learnrun-domain.conf`에 둔다. nginx가 `/f/`에 정적 안내 페이지를, `/.well-known/assetlinks.json`에 App Links 검증 파일을 내준다(`infra/nginx/`). 앱은 이 경로의 App Link와 `learnrun://friend?code=` custom scheme을 함께 받는다.
  - 앱이 있고 App Link 검증이 됐으면 링크가 바로 앱의 "친구 요청" 화면을 연다.
  - 검증이 안 됐거나 브라우저에서 열리면 안내 페이지가 코드를 크게 보여 주고 "앱에서 열기"(`intent://friend?code=...#Intent;scheme=learnrun;package=...;S.browser_fallback_url=...;end`)와 "코드 복사"를 둔다.
  - 앱이 없으면 fallback으로 설치 안내로 간다. Play 배포 뒤에는 Play 스토어 URL에 `referrer=friend_code%3D{code}`를 붙이고, 앱이 첫 실행 때 Play Install Referrer API로 코드를 읽어 `PendingFriendCodeStore`에 넣는다.
  - 받은 코드는 로그인·온보딩이 끝날 때까지 보관했다가 그 뒤 요청 화면을 연다. 7일(초안 값)이 지나면 버린다.
- **확인 필요(후속: 014/001)**: 001 research 12절대로 지금은 스토어·테스터 배포 채널이 없고 APK만 Jenkins artifact로 남는다. 그동안 설치 뒤 자동으로 코드가 들어가는 흐름(spec FR-010 후반)은 동작하지 않는다. 임시 동작은 안내 페이지가 "설치한 뒤 이 링크를 다시 눌러 주세요"를 보여 주는 것이다. App Links 검증에 쓸 서명 인증서 SHA-256도 배포 서명 키가 정해져야 넣을 수 있다. 그 전까지는 custom scheme으로 동작을 검증한다.
- **Rationale**: 웹 서버를 따로 띄우지 않고 nginx 정적 파일로 끝난다. Firebase Dynamic Links는 2025-08 종료돼 쓸 수 없다. 클립보드에서 코드를 자동으로 읽는 방식은 Android 12+에서 붙여넣기 알림이 뜨고 사용자가 의도하지 않은 읽기라 제외했다.
- **Alternatives considered**: Spring 서버가 `/f/` 페이지를 렌더링하는 안은 공개 경로를 `/api/` 밖으로 넓혀야 한다. 서드파티 deferred deep link SDK(Branch, AppsFlyer)는 비용과 외부 전송 검토가 필요하다.

## R6. 친구 관계 저장 모델

- **Decision**: spec의 "친구 관계" 엔티티 하나를 서버에서 세 표로 나눈다. `friend_requests`(요청 생명주기: `PENDING/ACCEPTED/REJECTED/EXPIRED/CANCELLED`), `friendships`(맺어진 관계, 쌍당 한 행, `user_a < user_b`), `friend_blocks`(한 방향 차단). spec 상태와의 대응은 [data-model.md](data-model.md) 1절 표에 둔다.
- **Rationale**: 요청은 보낸 사람·받은 사람 방향이 있지만 친구 관계는 대칭이고, 차단은 친구였던 적이 없는 상대와도 생긴다(clarify 5번). 한 표에 상태로 섞으면 "친구였다가 차단됐다가 해제됐다가 다시 요청" 같은 이력에서 unique 조건을 걸 수 없다. 친구 수 상한 검사는 `friendships` count 하나로 끝난다.
- **Alternatives considered**: 방향별로 두 행을 두는 친구 표는 삭제·차단 때 두 행을 같이 바꿔야 하고 한쪽만 남는 버그가 생기기 쉽다.

## R7. 동시성·상한·맞요청

- **Decision**: 요청 생성·수락·삭제·차단은 모두 한 트랜잭션에서 두 사용자 쌍의 `pg_advisory_xact_lock(hashtextextended(least||greatest, 0))`을 먼저 잡는다.
  - 상한 50은 `friendships`만 센다. 보낸 요청·받은 요청은 세지 않는다.
  - 요청을 보낼 때는 내 친구 수만 본다. 수락할 때는 나와 상대 둘 다 본다. 내가 꽉 찼으면 `FRIEND_LIMIT_REACHED`, 상대가 꽉 찼으면 `PEER_FRIEND_LIMIT_REACHED`("상대가 친구를 더 맺을 수 없어요")를 돌려주고 요청은 `PENDING`으로 둔다.
  - A가 B에게 요청할 때 B→A `PENDING`이 있으면 그 요청을 수락한 것으로 처리한다(spec Edge Cases). B의 요청은 `ACCEPTED`, 응답은 `BECAME_FRIENDS`, B에게 `FRIEND_REQUEST_ACCEPTED` push를 보낸다. B→A가 `REJECTED`(A가 거절해 둔 것)면 맞요청으로 보지 않고 새 요청을 만든다. 거절한 쪽이 먼저 요청하는 것은 막지 않는다(clarify 4번).
- **Rationale**: 맞요청 두 개가 동시에 들어오면 둘 다 "상대 요청 없음"으로 보고 요청만 두 개 생긴다. 쌍 단위 잠금이면 순서가 정해진다. 보낸 요청까지 세면 받은 사람이 응답하지 않는 요청 때문에 보낸 사람이 30일 동안 묶인다.
- **Alternatives considered**: `SERIALIZABLE` 격리는 재시도 처리를 모든 endpoint에 넣어야 한다. 행 잠금(`FOR UPDATE`)은 아직 없는 행을 잠글 수 없다.

## R8. 거절·차단을 드러내지 않는 응답

- **Decision**: 보낸 사람이 보는 결과는 아래 표만 쓴다. 받은 사람이 거절하거나 받은 요청에서 차단한 요청은 보낸 사람에게 `expiresAt`까지 `PENDING`과 똑같이 보인다.

| 상황 | 응답 code | 화면 문구 |
| --- | --- | --- |
| 존재하지 않거나 무효가 된 코드 | 404 `FRIEND_CODE_NOT_FOUND` | 코드를 다시 확인해 주세요 |
| 내 코드 | 422 `OWN_FRIEND_CODE` | 내 코드예요 |
| 이미 친구 | 409 `ALREADY_FRIENDS` | 이미 친구예요 |
| 같은 상대에게 보낸 요청이 `PENDING`이거나, 거절됐지만 만료 전 | 409 `FRIEND_REQUEST_ALREADY_SENT` | 이미 요청을 보냈어요 |
| 내가 상대를 차단함 | 422 `PEER_BLOCKED_BY_ME` | 차단한 사람이에요. 차단을 풀면 요청할 수 있어요 |
| 상대가 나를 차단함(만료 전 요청 없음) | 403 `FRIEND_REQUEST_NOT_ALLOWED` | 요청을 보낼 수 없어요 |
| 내 친구 수가 상한 | 409 `FRIEND_LIMIT_REACHED` | 친구는 50명까지 맺을 수 있어요 |

- 차단당한 사람의 친구 목록에서 차단한 사람은 사라진다(친구 관계 삭제). 이것은 상대가 친구를 삭제했을 때와 똑같이 보인다.
- 차단하면 두 사람 사이의 `PENDING` 요청을 정리한다. 내가 보낸 요청은 `CANCELLED`(상대 목록에서 바로 사라짐), 상대가 보낸 요청은 `REJECTED`(상대에게는 만료 시점까지 그대로 보임)다.
- **Rationale**: spec FR-004·FR-005, Edge Cases, clarify 4·5번. 거절과 차단을 응답 하나로 구분할 수 있으면 숨긴 의미가 없다.
- **Alternatives considered**: 차단당한 경우도 404로 돌려주는 안은 spec Edge Cases의 "요청을 보낼 수 없어요" 문구와 다르다.

## R9. 친구 알림 설정과 첫 친구 질문

- **Decision**: 두 설정을 001 사용자 프로필에 둔다(spec FR-021). 001 공통 계약 1.2.0 minor로 `UserProfile`에 선택 필드 `friendNotificationReceive: Boolean`(기본 true)과 `friendSharePromptedAt: Instant?`를 더하고, 기존 `PATCH /me/profile`과 profile outbox로 저장한다. 첫 친구 질문은 앱의 순수 함수 `FriendSharePromptPolicy`가 정한다. `friendSharePromptedAt == null && 친구 수 ≥ 1 && friendNotificationPublic == false`면 묻고, 답하면 `friendSharePromptedAt`을 채운다(켜기를 고르면 공개도 함께 켠다). 이미 공개가 켜져 있으면 묻지 않고 시각만 채운다.
  - 수락한 사람은 수락 성공 직후 묻는다.
  - 요청한 사람은 수락 push를 누르거나 친구 화면을 다음에 열 때 묻는다.
- **spec 반영**: spec FR-020·US3 시나리오 2는 "첫 친구 요청을 수락한 직후"만 적고 있어, 요청한 쪽이 첫 친구를 얻는 경우를 더했다. 요청한 쪽에 묻지 않으면 기본값이 꺼짐이라 요청한 사람의 달리기는 친구에게 알려질 길이 설정 화면밖에 없다.
- **Rationale**: profile은 이미 오프라인 저장·다른 기기 복원·필드별 last-write가 있어 설정을 따로 동기화할 필요가 없다. 질문 여부도 profile에 있어야 다른 기기에서 다시 묻지 않는다.
- **Alternatives considered**: 014 전용 `friend_settings` 표는 FR-021 "001 사용자 프로필에 저장"과 어긋나고 동기화 경로가 하나 더 생긴다. 서버가 수락 응답에 "질문할 것"을 내려주는 안은 요청한 쪽 기기에 알릴 방법이 없다.

## R10. 앱 저장과 오프라인

- **Decision**: 친구 화면은 001 원칙대로 Room만 읽는다. Room 표 `friend_code`, `friends`, `friend_requests`, `friend_blocks`는 서버 응답의 캐시이고 outbox를 쓰지 않는다. 화면 진입, 당겨서 새로고침, 친구 push 수신, 앱 복귀 때 `GET /me/friends`로 통째로 갈아 끼운다. 요청 보내기·수락·거절·삭제·차단·해제·코드 재발급은 온라인에서만 하고, 오프라인이면 버튼을 누를 때 "인터넷에 연결하면 할 수 있어요"를 보여 준다. 설정 두 개는 R9대로 profile outbox라 오프라인에서도 바꿀 수 있다.
- **Rationale**: 요청·수락은 코드 검증, 상한, 차단 같은 서버 판단이 결과를 정한다. outbox로 미뤄 두면 "요청 보냄"을 보여 준 뒤 나중에 실패를 알려야 해서 화면이 사실과 달라진다. 친구 목록은 최대 50명이라 통째로 받아도 작다.
- **Alternatives considered**: 변경분 cursor 동기화(001 `changeSeq`)는 50명 규모에 비해 과하다.

## R11. 계정 삭제

- **Decision**: `AccountDeletionRequested`를 `FriendAccountDeletionHandler`(AFTER_COMMIT)가 받아 그 사용자의 `friendships`, `friend_requests`(양방향), `friend_blocks`(양방향), `friend_codes`와 `push_devices`를 바로 지운다(삭제 대기 계정의 기기로 친구 알림이 가지 않게). 30일 뒤 `AccountPurgeJob`의 `users` 삭제는 FK `ON DELETE CASCADE`로 남은 행(`friend_run_checks`, `friend_run_daily`)을 지운다. 012가 계획했던 계정 삭제 FCM 메시지(`ACCOUNT_DELETED`)는 두지 않는다. 앱은 다음 API 호출의 401/403에서 001 절차대로 정리한다. 모든 친구 조회와 알림 수신자 조회는 `users.status = 'ACTIVE'`만 본다.
- **Rationale**: spec FR-024는 삭제된 사용자가 상대 목록에서 사라져야 한다고 한다. 001은 삭제 요청 즉시 로그인을 막고 복구가 없으므로 30일을 기다릴 이유가 없다. 이벤트 처리가 실패해도 `ACTIVE` 조건 때문에 목록과 알림에서는 빠진다.
- **Alternatives considered**: purge 때 cascade로만 지우는 안은 30일 동안 상대 목록에 남는다.

## R12. 남용 방지

- **Decision**: 친구 요청 생성은 사용자당 24시간 20건(초안 값)까지, 코드 조회 실패(`FRIEND_CODE_NOT_FOUND`)는 사용자당 1시간 10건(초안 값)까지다. 넘으면 001 `429 RATE_LIMITED`와 `Retry-After`를 준다. 요청 건수는 `friend_requests.created_at`으로 세고, 조회 실패는 서버 메모리의 사용자별 sliding window로 센다.
- **Rationale**: 요청마다 상대에게 push가 가므로(clarify 1번) 남발을 막아야 한다. 001 plan이 단일 서버로 시작하므로 메모리 카운터로 충분하고, 재배포로 초기화돼도 손해가 작다.
- **Alternatives considered**: 별도 rate limit 저장소(Redis)는 아직 인프라에 없다.

## R13. 문구

- **Decision**: `core/domain/friends/FriendPhrases.kt`(`PhraseSource`)에 아래 원형을 등록하고 `CoachPhraseSources.ALL`에 더한다. 알림 제목은 앱 이름이다.

| phraseKey | channel | 원형 |
| --- | --- | --- |
| `friend.run_finished.today` | NOTIFICATION | `{nickname}님이 오늘 {minutes}분 달리기를 끝냈어요` |
| `friend.run_finished` | NOTIFICATION | `{nickname}님이 {minutes}분 달리기를 끝냈어요` |
| `friend.request_received` | NOTIFICATION | `{nickname}님이 친구 요청을 보냈어요` |
| `friend.request_accepted` | NOTIFICATION | `{nickname}님과 친구가 됐어요` |
| `friend.share_prompt` | SCREEN | `달리기를 끝내면 친구에게 알릴까요?` |

- **Rationale**: spec FR-017, 001 FR-023. 평가 표현("멋져요", "대단해요")을 넣지 않는다. 닉네임이 길면 `textWarningLength` 경고가 나지만 알림 채널은 경고만 받는다.

## R14. 테스트

- **Decision**:
  - 순수 단위 테스트: `FriendRunNotificationPolicy`(경계 5분, 6시간, 자정, 시간대, 같은 날 두 번째, 보충 재반영), `FriendCodeGenerator`(문자 집합·길이·정규화), `FriendSharePromptPolicy`.
  - 서버 Testcontainers: 요청 응답 표(R8) 전부, 맞요청 동시 실행(두 스레드), 상한 경계 49/50, 차단 뒤 요청·알림 차단, 만료 시점 전후, 계정 삭제 이벤트 뒤 상대 목록, `RunAreaApplied` → `push.provider=log` payload 확인.
  - Android: Room in-memory로 `FriendRepositoryImpl` 캐시 교체, fake flavor `FakeFriendsApi`로 두 계정 흐름, `FriendPushHandler`의 계정 대조·수신 설정·권한 분기를 Robolectric으로, 친구 화면 Compose UI test.
  - 계약: `FakeFriendsApi`와 서버 응답을 같은 JSON fixture로 검사한다(001 OpenAPI 계약 검사).
  - push(R3): `FcmSender`는 Firebase Admin SDK 호출을 감싼 transport를 fake로 바꿔 data·priority·ttl·collapse, `UNREGISTERED`·`INVALID_ARGUMENT` 행 삭제, `UNAVAILABLE`·`INTERNAL` 재시도를 검사한다. push device API는 서버 계약 테스트로, `PushTokenRegistrar`·`LearnRunMessagingService`는 Robolectric으로 확인한다. 실제 전송은 Firebase 프로젝트가 생긴 뒤 실기기 두 대로 확인한다.
- **Rationale**: SC-003·SC-004·SC-005는 0건 지표라 규칙 경계 테스트가 곧 인수 기준이다. SC-001·SC-006은 사용자 지표라 출시 뒤 측정한다.
