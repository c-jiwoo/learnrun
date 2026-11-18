# API 변경: 019

019는 자기 openapi를 따로 두지 않고 기존 계약을 개정한다. 실제 yaml 수정은 각 phase task에서 한다.

## 001 공통 계약 1.7.0 → 1.8.0 (`specs/001-foundation/contracts/openapi.yaml`)

| 변경 | 내용 |
| --- | --- |
| `GET /nicknames/availability?nickname=` | 인증 없음, IP당 분당 30회. `200 {available: boolean, reason: "TAKEN"\|"INVALID"\|null}`. 인증 없이 닉네임 존재 여부를 알 수 있지만, 분당 30회로 제한하고 닉네임은 공개 정보라 허용한다 |
| `Signup.nickname`, `ProfilePatch.nickname` | `pattern: '^[가-힣A-Za-z0-9]{2,12}$'` |
| `POST /auth/google`, `PATCH /me/profile` | 409 `NICKNAME_TAKEN` 추가 |
| `PUT /me/avatar` | body `image/jpeg`(≤512KB, multipart 아님). `200 {avatarUrl}`. 413 `AVATAR_TOO_LARGE`, 415 `AVATAR_TYPE` |
| `DELETE /me/avatar` | `204`(사진이 없어도 204) |
| `GET /me/avatar` | 인증. 본인 사진만. `200 image/jpeg` + `ETag`, `Cache-Control: private, max-age=86400`; `304`; 사진 없으면 `404` |
| ~~`GET /users/{userId}/avatar`~~ | 만들지 않음. 친구 기능 제거(팀 결정, 2026-11-13)로 본인 전용 `GET /me/avatar`로 바꿨다 |
| `User` | `avatarUrl: string, nullable`(`/api/v1/me/avatar?v={etag}`) |

`OpenApiContractValidatorTest`의 버전 기대값을 1.8.0으로 바꾼다.

## 011 기록 계약 1.0.0 → 1.1.0

| 변경 | 내용 |
| --- | --- |
| `WeightEntryPoint` | enum에 `PROFILE` 추가 |

## 014 친구 계약 1.0.0 → 1.1.0 (보류: 친구 기능 제거(팀 결정, 2026-11-13))

| 변경 | 내용 |
| --- | --- |
| `Friend`, `FriendRequestItem`, `BlockItem` | `avatarUrl: string, nullable` |

## 016 어드민 계약 1.1.0 → 1.2.0

| 변경 | 내용 |
| --- | --- |
| `POST /admin/users/{userId}:send-weekly-report` | body `{reason}`(1~200자). `200 {result: SENT\|NO_DEVICE\|RECEIVE_OFF\|NO_RUNS\|NO_CONSENT\|NOT_ACTIVE\|PUSH_DISABLED, weekStart}` |
| `POST /admin/users/{userId}:send-test-push` | body `{type: WEEKLY_REPORT_READY, reason}`(친구 알림 종류는 014 친구 기능을 지우면서 뺐다). `200 {result: SENT\|NO_DEVICE\|RECEIVE_OFF\|NOT_ACTIVE\|PUSH_DISABLED}` |
| `AuditKind` | `SEND_WEEKLY_REPORT`, `SEND_TEST_PUSH` |

`PUSH_DISABLED`는 서버 푸시 provider가 `log`일 때다. 운영자가 "서버에서 푸시가 꺼져 있어요"를 바로 알 수 있게 한다.
