# 014 FCM data message 계약 1.0.0

012 [FCM data message 계약](../../012-streak-xp-notifications/contracts/fcm-messages.md) 1.0.0에 메시지 종류 세 개를 더한다. 전송(Firebase Admin SDK HTTP v1, `message.token` 단건, data-only), 공통 key(`schema`, `type`, `sentAt`), 실패 처리(`UNREGISTERED`·`INVALID_ARGUMENT`면 `push_devices` 행 삭제, `UNAVAILABLE`·`INTERNAL` 최대 3회 backoff), `push.provider=log`는 012를 그대로 따른다. 받는 사람 계정의 모든 push device로 보낸다.

## 012와 다른 점

- 사용자에게 보이는 알림이므로 `android.priority`는 `high`다. 앱은 메시지를 받으면 반드시 알림을 띄우거나(조건 통과) 조용히 버린다(조건 실패). high priority로 받고 알림을 띄우지 않는 경우가 쌓이면 FCM이 우선순위를 낮추므로, 서버는 수신 설정이 꺼진 사람에게는 보내지 않는다(research R2).
- 012의 "닉네임·시간을 넣지 않는다" 규칙의 예외로 `nickname`과 `minutes`만 넣는다. 알림 본문이 곧 이 두 값이기 때문이다(spec FR-012). 거리·페이스·통과 여부·위치·경로·스테이지·체감 강도·userId·runId·peerId는 넣지 않는다.
- 문구는 보내지 않고 `phraseKey`만 보낸다. 앱이 `FriendPhrases` 원형에 값을 채운다(research R3·R13).
- 모든 014 메시지에 받는 사람의 `accountHint`(001 계약 1.1.0)를 넣는다. 앱은 현재 로그인 계정의 값과 다르면 버린다.

## 공통 추가 key

| key | 값 | 설명 |
| --- | --- | --- |
| `accountHint` | 16자 hex | 받는 사람 계정의 값 |
| `phraseKey` | 아래 표 | 앱이 고를 문구 |
| `nickname` | 문자열 | 보낸 사람(달린 사람·요청한 사람·수락한 사람)의 보내는 시점 닉네임 |

## 메시지 종류

### FRIEND_RUN_FINISHED

| 항목 | 값 |
| --- | --- |
| 보내는 때 | research R2 판정이 `SENT`이고 `friend_run_daily` 커밋 뒤, 수신자 조건을 통과한 친구마다 |
| priority / ttl / collapse | `high` / 6시간 / `friend_run_{runnerHash}`(달린 사람 userId의 SHA-256 앞 12자. userId 원문을 넣지 않는다) |
| 추가 key | `phraseKey`: `friend.run_finished.today` 또는 `friend.run_finished`, `minutes`: 분(문자열 정수, 5 이상) |

ttl 6시간은 기기가 오래 꺼져 있다가 켜졌을 때 지난 알림이 뒤늦게 뜨지 않게 하는 값이다. "오늘" 문구가 다음 날 보이는 일을 줄인다.

```json
{
  "message": {
    "token": "<fcm token>",
    "android": {"priority": "high", "ttl": "21600s", "collapse_key": "friend_run_3f9a1c2b7d10"},
    "data": {
      "schema": "1", "type": "FRIEND_RUN_FINISHED", "sentAt": "2026-10-23T09:12:00Z",
      "accountHint": "9c1e0b7a42d3f6e8", "phraseKey": "friend.run_finished.today",
      "nickname": "민지", "minutes": "32"
    }
  }
}
```

### FRIEND_REQUEST_RECEIVED

| 항목 | 값 |
| --- | --- |
| 보내는 때 | `POST /me/friend-requests`가 새 요청(result=REQUESTED)을 커밋한 뒤, 받는 사람에게 |
| priority / ttl / collapse | `high` / 1일 / `friend_request` |
| 추가 key | `phraseKey`: `friend.request_received` |

### FRIEND_REQUEST_ACCEPTED

| 항목 | 값 |
| --- | --- |
| 보내는 때 | 요청 수락(`:accept`) 또는 맞요청 수락(result=BECAME_FRIENDS)을 커밋한 뒤, 원래 요청을 보낸 사람에게 |
| priority / ttl / collapse | `high` / 1일 / `friend_accepted` |
| 추가 key | `phraseKey`: `friend.request_accepted` |

거절·삭제·차단·차단 해제·만료는 어떤 메시지도 보내지 않는다(spec FR-004).

## 앱 수신 처리

`LearnRunMessagingService.onMessageReceived`가 `type`이 `FRIEND_`로 시작하면 `FriendPushHandler.handle(data)`로 넘긴다. handler는 네트워크 호출 없이 아래를 순서대로 확인한다.

1. `schema`가 `"1"`이 아니거나 모르는 `type`·`phraseKey`면 버린다.
2. 로그인 계정이 없거나 `accountHint`가 다르면 버린다.
3. `FRIEND_RUN_FINISHED`인데 로컬 profile의 `friendNotificationReceive=false`면 버린다(다른 기기에서 막 끈 경우).
4. `PermissionState.notification`이 허용이 아니면 버린다.
5. `friends` 채널(중요도 DEFAULT, 이름 "친구 소식")로 알림을 띄운다. 알림 id는 type·collapse 기준으로 같은 친구의 알림을 덮어쓴다. 탭하면 `MainActivity`에 `destination=friends`를 넘겨 친구 탭을 연다. 친구의 기록·상세 화면으로 가는 경로는 없다(spec FR-016).
6. `FRIEND_REQUEST_*`는 알림 표시와 별도로 expedited work `friends-refresh`(unique, REPLACE)를 걸어 `GET /me/friends`로 Room을 갱신한다.

알림 채널은 앱 시작 때 만든다. 사용자가 OS 설정에서 `friends` 채널만 끈 경우 앱은 그 상태를 읽어 설정 화면의 수신 항목 옆에 "알림 권한이 없어 받을 수 없어요"와 같은 안내를 보여 준다(spec FR-022).
