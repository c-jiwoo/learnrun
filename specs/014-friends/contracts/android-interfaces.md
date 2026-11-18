# 014 Android 계약

001 [Android 계약](../../001-foundation/contracts/android-interfaces.md)의 규칙(feature는 `core:domain`·`core:designsystem`에만 의존, 화면은 Room을 읽음, 결과는 `DomainResult`)을 따른다. 아래 port는 `core/domain/.../friends/`에 두고 `core/data/.../friends/`가 구현한다. fake flavor는 `FakeFriendsApi`를 같은 이름의 Hilt module로 바꿔 끼운다(010 `FeedbackApiModule`과 같은 방식).

## FriendRepository

| signature | 설명 |
| --- | --- |
| `observeHome(): Flow<FriendsHome>` | Room 캐시. `FriendsHome(code: FriendCode?, friends, incoming, outgoing, friendLimit, lastSyncedAt: Instant?)`. 한 번도 받지 못했으면 `code=null`, 목록은 비어 있다. |
| `refresh(): DomainResult<Unit>` | `GET /me/friends` 응답으로 네 표를 한 트랜잭션에서 바꾼다. 오프라인이면 `DomainError.Offline`, 캐시는 그대로 둔다. |
| `sendRequest(code: String, source: RequestSource): DomainResult<SendRequestOutcome>` | `SendRequestOutcome.Requested(request)` 또는 `BecameFriends(friend)`. 실패는 서버 code를 001 `DomainError`에 담는다(아래). 성공하면 `refresh()`까지 마친 뒤 돌려준다. |
| `accept(requestId: Id): DomainResult<Friend>` | 성공 뒤 `refresh()` |
| `reject(requestId: Id): DomainResult<Unit>` | 성공하면 Room에서 그 요청을 바로 지운다. |
| `remove(peerId: Id): DomainResult<Unit>` | 친구 삭제. |
| `block(peerId: Id): DomainResult<Unit>` | 친구 또는 받은 요청을 보낸 사람. 성공 뒤 `refresh()`와 차단 목록 갱신. |
| `observeBlocks(): Flow<List<BlockedPeer>>` / `refreshBlocks(): DomainResult<Unit>` | 친구 탭 > 친구 설정 > 차단 목록. |
| `unblock(peerId: Id): DomainResult<Unit>` | |
| `reissueCode(): DomainResult<FriendCode>` | |

오류는 001 `DomainError` 여섯 가지 안에서 표현한다. 400·404·403·422 응답은 `Validation(code)`, 409는 `Conflict(code)`, 429는 `Unavailable(retryAfter)`, 연결 실패는 `Offline`이다. `code`는 서버 code 문자열 그대로이고(`FRIEND_CODE_NOT_FOUND`, `OWN_FRIEND_CODE`, `ALREADY_FRIENDS`, `FRIEND_REQUEST_ALREADY_SENT`, `PEER_BLOCKED_BY_ME`, `FRIEND_REQUEST_NOT_ALLOWED`, `FRIEND_LIMIT_REACHED`, `PEER_FRIEND_LIMIT_REACHED`, `FRIEND_REQUEST_NOT_FOUND`), `core/domain/friends/FriendErrorCodes`에 상수로 둔다. 화면 문구는 feature가 이 code로 고른다(research R8 표).

쓰기 메서드는 모두 온라인 전용이다. 호출 전에 화면이 연결 상태를 보고 버튼을 막지 않고, 호출 결과 `DomainError.Offline`을 받으면 "인터넷에 연결하면 할 수 있어요"를 보여 준다(research R10).

## FriendSharePromptPolicy (순수)

| signature | 설명 |
| --- | --- |
| `decide(profile: UserProfile, friendCount: Int): SharePromptDecision` | `Ask`(질문 표시), `MarkOnly`(공개가 이미 켜져 있어 시각만 기록), `None`. 규칙은 research R9. |

feature는 `Ask`면 `friend.share_prompt` 문구의 `LearnRunConfirmDialog`를 띄우고, 답을 `ProfileRepository.patch(ProfilePatch(friendSharePromptedAt = Set(now), friendNotificationPublic = Set(answer)))` 한 번으로 저장한다. `MarkOnly`는 시각만 저장한다. 호출하는 곳은 수락 성공 직후와 친구 화면 진입(`refresh()` 뒤) 두 곳이다.

## ProfilePatch 1.2.0 필드

001 `ProfilePatch`에 `friendNotificationReceive: Patch<Boolean>`, `friendSharePromptedAt: Patch<Instant>`를 더한다. `UserProfile`에 같은 이름의 필드를 더한다(기본값 true, null). 기존 `friendNotificationPublic`은 그대로 쓴다. 저장·동기화는 001 profile outbox를 따른다.

## PendingFriendCodeStore

| signature | 설명 |
| --- | --- |
| `put(code: String, source: PendingSource)` | App Link·custom scheme·Install Referrer에서 받은 코드. 형식이 틀리면 버린다. |
| `observe(): Flow<PendingFriendCode?>` | 7일 지난 값은 null로 보인다. |
| `consume(): PendingFriendCode?` | 요청 화면을 열 때 꺼내고 지운다. |

`MainActivity`는 `onCreate`·`onNewIntent`에서 `https://{공유 도메인}/f/{code}`와 `learnrun://friend?code={code}`를 읽어 `put`한다. NavHost는 로그인·온보딩이 끝난 상태에서 값이 있으면 친구 탭 > 요청 화면(코드 입력란이 채워진 상태)을 연다. 친구 기능 플래그(`AppFeatureFlags.friendsEnabled`)가 꺼져 있으면 intent filter는 있어도 값을 무시한다.

## FriendPushHandler

| signature | 설명 |
| --- | --- |
| `handle(data: Map<String, String>): Boolean` | [fcm-messages.md](fcm-messages.md) "앱 수신 처리" 순서대로 확인하고 알림을 띄우면 true. 네트워크를 쓰지 않는다. |

`LearnRunMessagingService`(app 모듈, 014 소유)가 `type`이 `FRIEND_`로 시작하면 호출한다. 이 클래스만 `core/data`에 있고 알림 표시는 `FriendNotificationPublisher`(채널 `friends`, `NotificationManagerCompat`)에 맡긴다.

## PushTokenRegistrar (Phase 6, research R3)

| signature | 설명 |
| --- | --- |
| `register(token: String? = null): DomainResult<Unit>` | 로그인 직후·`onNewToken`·앱 시작 때 부른다. token이 없으면 FCM SDK에서 받는다. `PUT /me/push-devices/{deviceId}`(deviceId = 001 `PermissionState.deviceId`). 실패하면 "다시 보낼 것" 표시를 남겨 다음 앱 시작 때 다시 시도한다. |
| `unregister(): DomainResult<Unit>` | 로그아웃 때 `DELETE /me/push-devices/{deviceId}`. 실패해도 로그아웃은 막지 않는다. |

`google-services.json`이 없어 Firebase가 초기화되지 않은 빌드에서는 둘 다 아무것도 하지 않고 성공을 돌려준다(Firebase 프로젝트 확인 전 개발 빌드). 로그인 계정이 없으면 등록하지 않는다.

## 화면 (feature/friends)

| 화면 | route | 내용 |
| --- | --- | --- |
| `FriendsHomeScreen` | `friends`(탭) | 내 코드, "코드 복사"·"링크 공유"(OS 공유 시트), "친구 추가", 받은 요청(수락·거절·차단), 보낸 요청("요청 보냄"), 친구 목록(삭제·차단, 확인 dialog), 친구 수/상한. 친구 기록·스테이지는 보여 주지 않는다(spec FR-016·FR-023). |
| `AddFriendScreen` | `friends/add?code={code}` | 코드 입력(8자, 자동 대문자), 결과 문구(research R8). 링크로 들어오면 코드가 채워져 있다. |
| `FriendSettingsScreen` | `friends/settings`(친구 탭 머리의 설정 키, 2026-11-06까지는 `settings/friends`) | "내 러닝 알리기", "친구 러닝 알림 받기"(`LearnRunToggle`), 알림 권한·채널이 꺼져 있으면 수신 항목 옆 안내와 OS 설정 이동(spec FR-022), "차단 목록", "친구 코드 다시 만들기"(확인 dialog). |
| `BlockedPeersScreen` | `friends/settings/blocks` | 차단 목록, 해제(확인 dialog). |

designsystem에 없는 공용 UI(텍스트 입력, 목록 행, 빈 상태)는 `core/designsystem`에 먼저 추가하고 상태별 `@Preview`를 붙인다(`AGENTS.md` 화면 규칙). 2026-10-23 기준 `docs/design/screens.md`에 친구 화면 Figma 노드가 없다. 화면 구현 phase 전에 디자인을 받아 `screens.md`에 노드를 적는다(확인 필요).
