# 014 데이터 모델

공통 타입(`Id`, `Instant`, `LocalDate`, `ZoneId`)과 저장 원칙은 [001 data-model](../001-foundation/data-model.md) "공통 타입·저장 원칙"을 따른다. 서버는 PostgreSQL, 앱은 사용자별 Room DB다. 서버 migration은 구현 시점의 다음 정수 번호를 쓴다(작성 시점 `V26__friends.sql`, 실제로는 013·012·001이 V26~V28을 먼저 써서 `V29__friends.sql`. `V014_1` 같은 이름은 Flyway가 14.1로 읽어 이미 적용된 V22 이후 번호보다 앞서므로 쓰지 않는다).

## 1. spec 엔티티와 저장 표

| spec 엔티티 | 서버 | 앱 Room |
| --- | --- | --- |
| 친구 관계 | `friend_requests`, `friendships`, `friend_blocks` | `friend_requests`, `friends`, `friend_blocks`(캐시) |
| 친구 코드 | `friend_codes` | `friend_code`(캐시) |
| 친구 알림 묶음 | `friend_run_daily`, `friend_run_checks` | 없음 |
| 친구 알림 설정 | 001 `user_profiles`의 3개 열 | 001 `user_profiles` |
| (spec 엔티티 아님) push 기기 | `push_devices`(10절, research R3) | 없음. 기기 token은 FCM SDK가 들고 있다 |

spec "친구 관계" 상태와 서버 표의 대응:

| spec 상태 | 서버 표현 |
| --- | --- |
| 요청됨 | `friend_requests.status = PENDING`, `expires_at > now` |
| 수락됨 | `friendships` 행 존재(요청은 `ACCEPTED`) |
| 거절됨 | `friend_requests.status = REJECTED`. 보낸 사람에게는 `expires_at`까지 `PENDING`과 같게 보인다 |
| 만료됨 | `PENDING` 또는 `REJECTED`이면서 `expires_at <= now`. 새 요청을 만들 때 같은 쌍의 행을 `EXPIRED`로 바꾼다 |
| 삭제됨 | `friendships` 행 삭제 |
| 차단됨 | `friend_blocks` 행 존재(한 방향). 친구였으면 `friendships` 행도 삭제 |

## 2. 친구 코드 — FriendCode

서버 `friend_codes`.

| 필드 | 타입 | 규칙 |
| --- | --- | --- |
| code | String(8) PK | 문자 집합 `23456789ABCDEFGHJKMNPQRSTUVWXYZ`, 대문자로 저장. 무효가 된 뒤에도 행을 지우지 않아 재사용하지 않는다(research R4). |
| userId | Id FK `users` ON DELETE CASCADE | |
| issuedAt, revokedAt | Instant, Instant? | `revokedAt IS NULL`인 행이 사용자당 최대 하나(partial unique index `(user_id) WHERE revoked_at IS NULL`). |

상태: 없음 → 유효(첫 `GET /me/friends`) → 무효(`POST /me/friend-code:reissue`로 새 코드 발급과 같은 트랜잭션). 계정 삭제 이벤트에서 행을 지운다(R11). 이때는 재사용 금지보다 개인 데이터 삭제를 우선한다.

입력 정규화: 앞뒤 공백·중간 공백·하이픈 제거, 대문자 변환, 8자가 아니거나 집합 밖 문자가 있으면 400 `VALIDATION_FAILED`(조회 실패 횟수에 넣지 않는다).

## 3. 친구 요청 — FriendRequest

서버 `friend_requests`.

| 필드 | 타입 | 규칙 |
| --- | --- | --- |
| id | Id PK | 서버 발급 |
| requesterId, addresseeId | Id FK `users` ON DELETE CASCADE | 서로 다르다(CHECK). |
| status | `PENDING/ACCEPTED/REJECTED/EXPIRED/CANCELLED` | |
| createdAt, expiresAt | Instant | `expiresAt = createdAt + 30일`(초안 값). 거절돼도 바꾸지 않는다. |
| respondedAt | Instant? | 수락·거절·취소 시각 |

- partial unique index `(requester_id, addressee_id) WHERE status IN ('PENDING','REJECTED')`. 새 요청을 넣기 전에 같은 쌍의 만료된 `PENDING`/`REJECTED`를 `EXPIRED`로 바꾼다(research R7 잠금 안에서).
- 받은 요청 목록: `addressee = me AND status = PENDING AND expires_at > now`.
- 보낸 요청 목록: `requester = me AND status IN (PENDING, REJECTED) AND expires_at > now`. 응답에는 `REJECTED`도 `PENDING`으로 내려 준다.
- 전이:
  - `PENDING → ACCEPTED`: 받은 사람 수락, 또는 맞요청(research R7).
  - `PENDING → REJECTED`: 받은 사람 거절, 또는 받은 사람이 보낸 사람을 차단.
  - `PENDING → CANCELLED`: 보낸 사람이 받은 사람을 차단.
  - `PENDING/REJECTED → EXPIRED`: `expires_at` 경과 뒤 같은 쌍의 새 요청 직전, 또는 일 1회 정리 job(`FriendRequestExpiryJob`, 만료 30일 지난 `EXPIRED`·`CANCELLED`·`REJECTED` 행 삭제).
  - 최종 상태(`ACCEPTED/EXPIRED/CANCELLED`)에서 되돌리지 않는다.
- 생성 순서(한 트랜잭션, 쌍 advisory lock): 코드 조회 → 자기 코드 → 내가 상대를 차단 → 이미 친구 → 같은 방향 살아 있는 요청(만료 전 `PENDING`·`REJECTED`) → 상대가 나를 차단 → 반대 방향 `PENDING`(맞요청이면 수락으로 처리) → 내 친구 수 상한 → 24시간 요청 건수(research R12) → insert. 상대가 나를 차단한 검사를 살아 있는 요청 뒤에 두어, 받은 요청에서 차단당한 사람도 만료 전까지는 거절과 똑같이 "이미 요청을 보냈어요"를 본다(research R8). 각 단계의 응답 code는 research R8.

## 4. 친구 관계 — Friendship

서버 `friendships`.

| 필드 | 타입 | 규칙 |
| --- | --- | --- |
| userA, userB | Id FK `users` ON DELETE CASCADE | PK `(user_a, user_b)`, CHECK `user_a < user_b`. `user_b`에 index. |
| createdAt | Instant | 수락 시각 |
| sourceRequestId | Id? | 만든 요청. 감사용 |

- 친구 수 = `user_a = me OR user_b = me`인 행 수. 상한 50(초안 값). 보낸·받은 요청은 세지 않는다.
- 삭제(`DELETE /me/friends/{peerId}`)와 차단은 행을 지운다. 상대에게 알리지 않는다.

## 5. 차단 — FriendBlock

서버 `friend_blocks`.

| 필드 | 타입 | 규칙 |
| --- | --- | --- |
| blockerId, blockedId | Id FK `users` ON DELETE CASCADE | PK `(blocker_id, blocked_id)`, 서로 다르다. `blocked_id`에 index. |
| createdAt | Instant | |

- 차단은 친구, 받은 요청을 보낸 사람 모두에게 할 수 있다(spec FR-004). 차단할 때 같은 트랜잭션에서 친구 관계를 지우고 두 사람 사이의 `PENDING` 요청을 research R8대로 정리한다.
- 해제는 행 삭제다. 친구 관계와 요청은 되살리지 않는다(spec FR-005).
- 차단 목록은 차단한 사람만 조회한다. 차단당한 사람에게 차단 여부를 알려 주는 API는 없다.
- 알림·요청 검사는 양방향을 본다. A가 B를 차단했으면 A→B, B→A 모두 요청과 알림이 막힌다.

## 6. 친구 알림 묶음 — FriendRunDaily / FriendRunCheck

서버 `friend_run_daily`: 달린 사람·날짜당 한 번 보냈다는 기록.

| 필드 | 타입 | 규칙 |
| --- | --- | --- |
| userId, localDate | Id FK `users` ON DELETE CASCADE, LocalDate | PK. `localDate`는 run의 `start_snapshot.localDate`(001 FR-025, 시작 당시 시간대 기준) |
| runId | Id FK `runs` ON DELETE CASCADE | 알림을 보낸 run |
| sentAt, recipientCount | Instant, Int | 수신자 0명이어도 행을 만든다 |
| today | Boolean | "오늘" 문구를 썼는지 |

서버 `friend_run_checks`: run 하나를 한 번만 판정했다는 기록(research R2).

| 필드 | 타입 | 규칙 |
| --- | --- | --- |
| runId | Id PK FK `runs` ON DELETE CASCADE | |
| userId, localDate | Id, LocalDate | |
| outcome | `SENT/SKIPPED_LATE/SKIPPED_SHORT/SKIPPED_PRIVATE/SKIPPED_DAY_USED` | |
| checkedAt | Instant | 판정 시각(= 서버 반영 뒤 처리 시각) |
| endedAt, movingMs | Instant, Long | 판정 근거 복사 |

- `endedAt`이 없는 TRACKING 반영은 행을 만들지 않는다.
- 판정 규칙과 순서는 research R2. 같은 runId 이벤트가 다시 오면 PK 충돌로 끝낸다.
- 운영 확인: SC-003은 `friend_run_daily` PK가 보장한다. SC-002는 `checkedAt - runs.updated_at`(반영 뒤 판정까지)과 FCM 응답 시각 로그로 본다.

## 7. 친구 알림 설정 — 001 UserProfile 1.2.0

001 `user_profiles`에 더하는 선택 필드다(001 공통 계약 1.2.0 minor. 001 research 11절 규칙대로 OpenAPI `required`에 넣지 않는다). 001 `data-model.md` 2절, `openapi.yaml` `UserProfile`, 서버 `ProfileFields`·`ProfileService`, 앱 `UserProfile`·Room·DTO를 함께 고친다.

| 필드 | 타입 | 규칙 |
| --- | --- | --- |
| friendNotificationPublic | Boolean | 기존 필드(1.0.0). "내 달리기 알리기". 기본 false |
| friendNotificationReceive | Boolean | (1.2.0) "친구 달리기 알림 받기". 서버 열 `friend_notification_receive boolean NOT NULL DEFAULT true`. 1.1.0 클라이언트가 보내지 않으면 유지 |
| friendSharePromptedAt | Instant? | (1.2.0) 첫 친구 질문에 답한 시각. 열 `friend_share_prompted_at timestamptz`. 한 번 채우면 null로 되돌리지 않는다(서버가 명시적 null을 무시) |

- 저장은 001 `PATCH /me/profile`의 필드별 last-write와 profile outbox를 그대로 쓴다. 다른 기기에서 같은 값이 보인다(spec FR-021).
- 서버 알림 판정은 판정 시각의 `friendNotificationPublic`(달린 사람)과 `friendNotificationReceive`(받는 사람)를 읽는다.

## 8. 앱 Room 표 (DB version 14 → 15, AutoMigration)

사용자별 DB라 `userId` 열을 두지 않는다. 모두 서버 응답 캐시이고 outbox가 없다(research R10). `GET /me/friends` 응답으로 한 트랜잭션에서 통째로 바꾼다.

| 표 | 열 | 비고 |
| --- | --- | --- |
| `friend_code` | `id`(=1 고정) PK, `code`, `shareUrl`, `issuedAt`, `fetchedAt` | |
| `friends` | `peerId` PK, `nickname`, `since` | `nickname` 오름차순 표시 |
| `friend_requests` | `requestId` PK, `direction`(`INCOMING/OUTGOING`), `peerId`, `nickname`, `requestedAt`, `expiresAt` | 보낸 요청은 거절돼도 `OUTGOING`으로 남는다 |
| `friend_blocks` | `peerId` PK, `nickname`, `blockedAt` | 설정 > 친구 > 차단 목록 |
| `friend_sync_state` | `id`(=1) PK, `lastSyncedAt`, `friendLimit` | 오프라인 표시용 |

`user_profiles`에는 7절의 두 열을 더한다. 마이그레이션은 기본값이 있어 AutoMigration으로 충분하다.

앱 전용 보관(Room 아님): `PendingFriendCodeStore`(DataStore). `{code, receivedAt, source: APP_LINK/SCHEME/INSTALL_REFERRER}`. 로그인·온보딩 완료 뒤 요청 화면을 열고 지운다. 7일(초안 값) 지나면 버린다.

## 9. 001과의 관계

- 읽기: 001 User(`nickname`, `status`, `accountHint`), UserProfile(위 3개 필드), RunRecord(`endedAt`, `tracking.movingMs`), RunStartSnapshot(`zoneId`, `localDate`), PermissionState(`deviceId`, `notification`, `notificationApplicable`), 서버 이벤트 `RunAreaApplied`·`AccountDeletionRequested`.
- 쓰기: 001 UserProfile 7절 필드만. 그 밖의 001 엔티티는 쓰지 않는다.
- 계정 삭제: research R11.
- 012는 2026-10-22 clarify로 FCM token을 저장하지 않기로 해서(012 research R13) 014가 읽는 012 엔티티는 없다.

## 10. push 기기 — PushDevice (Phase 6)

서버 `push_devices`. 012 초안에 있던 표를 014가 소유한다(research R3, 2026-10-26). migration은 Phase 6 구현 시점의 dev 마지막 정수 다음 번호로 따로 만든다(V27 `friends`와 섞지 않는다).

| 필드 | 타입 | 규칙 |
| --- | --- | --- |
| userId, deviceId | Id FK `users` ON DELETE CASCADE, Id | PK `(user_id, device_id)`. deviceId는 001 `PermissionState.deviceId`(앱 설치 단위) |
| platform | `ANDROID` | |
| fcmToken | String(1~4096) | unique. 같은 token이 다른 계정에 있으면 등록 때 그 행을 지운다. 로그·응답에 원문을 남기지 않는다 |
| appVersion | String | |
| registeredAt, lastSeenAt | Instant, Instant | 등록할 때마다 `lastSeenAt` 갱신 |

- 지우는 때: 로그아웃(`DELETE /me/push-devices/{deviceId}`), FCM `UNREGISTERED`·`INVALID_ARGUMENT` 응답, 계정 삭제 요청(research R11).
- 받는 사람 조회: `FriendRecipientQuery`가 고른 사용자의 모든 행. 한 사람이 기기 여러 대면 기기마다 보낸다.
