# FCM data message 계약 1.0.0

012는 사용자에게 보이는 알림을 FCM으로 보내지 않는다. 달리기 독려 알림은 앱 로컬 알람이 만든다([research.md](../research.md) R6). FCM은 기기 사이 상태를 맞추는 data-only message에만 쓴다. 014(MVP2)의 친구 알림은 같은 token을 쓰되 payload는 014가 정한다.

## 공통 규칙

- 전송: Firebase Admin SDK HTTP v1, `message.token` 단건 전송. `notification` 블록을 넣지 않는다(data-only).
- `data`는 문자열 map이다. 모든 메시지에 아래 공통 key가 있다.

| key | 값 | 설명 |
| --- | --- | --- |
| `schema` | `"1"` | payload 계약 major 버전. 앱은 모르는 값이면 무시하고 다음 동기화에 맡긴다. |
| `type` | 아래 표 | 메시지 종류. 모르는 type은 무시한다. |
| `sentAt` | RFC3339 UTC | 서버 전송 시각. |

- 금지: 닉네임, 이메일, userId, 건강 수치, 거리·시간, 알림 문구를 넣지 않는다. 앱은 메시지를 "다시 동기화하라"는 신호로만 쓰고 실제 값은 인증된 API로 가져온다.
- `collapseKey`(Android `collapse_key`)를 type별로 둬서 쌓인 메시지는 마지막 하나만 전달되게 한다. `ttl`은 아래 표.
- 실패 처리: `UNREGISTERED`·`INVALID_ARGUMENT`(token 형식)는 `push_devices` 행 삭제. `UNAVAILABLE`·`INTERNAL`은 지수 backoff로 최대 3회. `QUOTA_EXCEEDED`는 재시도하지 않고 로그만 남긴다. 실패해도 원래 API 요청은 성공으로 끝난다.

## 메시지 종류

### ENGAGEMENT_SETTINGS_CHANGED

| 항목 | 값 |
| --- | --- |
| 보내는 때 | `PUT /me/notification-settings` 성공 뒤, 요청한 기기를 뺀 그 계정의 모든 push device |
| priority / ttl / collapse | `normal` / 1일 / `engagement_settings` |
| 추가 key | `revision`: 저장된 설정 revision(문자열 정수) |

앱 동작: 로컬 설정 revision이 `revision`보다 작으면 `GET /me/notification-settings`를 부르고 Room을 갱신한 뒤 `ReminderScheduler.reschedule()`. 이 기기가 `notificationDeviceId`가 아니면 예약을 취소한다. 로그인 계정이 없으면 무시한다.

```json
{
  "message": {
    "token": "<fcm token>",
    "android": {"priority": "normal", "ttl": "86400s", "collapse_key": "engagement_settings"},
    "data": {"schema": "1", "type": "ENGAGEMENT_SETTINGS_CHANGED", "sentAt": "2026-10-19T10:00:00Z", "revision": "7"}
  }
}
```

### ACCOUNT_DELETED

| 항목 | 값 |
| --- | --- |
| 보내는 때 | 계정 삭제 확정(001 `DELETE /me`) 트랜잭션 커밋 직후, session 폐기와 `push_devices` 삭제 전에 그 계정의 모든 push device |
| priority / ttl / collapse | `high` / 7일 / `account_deleted` |
| 추가 key | `accountHint`: 서버가 계정마다 만든 무작위 값의 SHA-256 앞 16자. 앱은 로그인할 때 받은 같은 값과 비교한다. |

앱 동작: 현재 로그인 계정의 `accountHint`와 같으면 알람 취소, 알림 채널의 표시 중 알림 제거, 001 로컬 데이터 정리 절차 시작. 다르면 무시한다(같은 기기에서 다른 계정으로 바꿔 로그인한 경우). `accountHint`는 001 계약 1.1.0 로그인 응답에 있는 값이다. 메시지를 받지 못한 기기는 [research.md](../research.md) R15대로 다음 API 호출의 401/403에서 같은 정리를 한다.

## 앱 수신 처리

`LearnRunMessagingService.onMessageReceived`는 type별로 짧은 작업만 하고 네트워크 호출은 WorkManager expedited work(`engagement-push-sync`, unique, KEEP)로 넘긴다. `onNewToken`은 `PushTokenRegistrar`가 outbox 없이 즉시 `PUT /me/push-devices/{deviceId}`를 시도하고 실패하면 다음 앱 시작 때 다시 보낸다.

## 확인 필요

Firebase 프로젝트·service account 발급 주체는 **확인 필요(후속)**. 그 전에는 서버 `push.provider=log`로 위 payload를 로그로만 남기고 실제 전송하지 않는다([research.md](../research.md) R13).
