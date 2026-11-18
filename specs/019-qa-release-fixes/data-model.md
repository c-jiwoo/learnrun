# Data Model: 019 출시 기준 QA 지적사항 반영

## 서버 (PostgreSQL, Flyway)

마이그레이션 번호는 phase 머지 순서대로 다음 빈 번호를 쓴다. 2026-11-13 U5 기준으로 V50 운영자 푸시(U8), V51 친구 표 삭제(dev, S15P31E104-550), V52 닉네임(U1), V53 체중 진입 지점, V54 프로필 사진(U5)이다.

### V52 닉네임 규칙 (US1)

| 표 | 바뀌는 것 |
| --- | --- |
| `users` | `nickname_key text NOT NULL` 추가 = `lower(normalize(nickname, NFC))`. 기존 행은 R3 규칙으로 정리한 뒤 채운다. `UNIQUE (nickname_key)`. `CHECK (nickname ~ '^[가-힣A-Za-z0-9]{2,12}$')` |

- 정리 순서: 허용 밖 글자 삭제 → 2자 미만이면 `러너` → `created_at`, `id` 순서로 겹치는 두 번째부터 뒤에 `2`, `3`…을 붙이고 12자를 넘으면 앞을 자른다.
- 바뀐 닉네임은 `nickname_migration_v52_backup`(`user_id` PK·FK `users(id) ON DELETE CASCADE`, `old_nickname`, `new_nickname`, `changed_at`)에 남긴다. 문의가 오면 이전 닉네임을 찾아볼 수 있게 하려는 것이고, 데이터 초기화 대상이 아니며 탈퇴로 계정이 지워지면 함께 지워진다. 겹침 확인 루프가 행마다 전수 스캔하지 않도록 `lower(nickname)` 임시 인덱스를 썼다가 지운다.
- 가입·프로필 수정은 `Nicknames.normalize()`가 글자 규칙을 검사하고, 유일 인덱스 위반을 409 `NICKNAME_TAKEN`으로 바꾼다.

### V54 프로필 사진 (US5)

| 컬럼 | 타입 | 설명 |
| --- | --- | --- |
| `user_id` | uuid PK, FK `users(id) ON DELETE CASCADE` | 사용자당 하나 |
| `content_type` | text, `CHECK (content_type = 'image/jpeg')` | 앱이 JPEG로 줄여 올린다 |
| `bytes` | bytea, `CHECK (octet_length(bytes) <= 524288)` | 512KB 이하 |
| `etag` | text NOT NULL | bytes의 SHA-256 앞 16자 |
| `updated_at` | timestamptz NOT NULL | |

- 데이터 초기화(`AccountResetService.USER_TABLES`)에 넣지 않는다.
- 사진 주소는 `UserView`(`ProfileView.user`)에 `avatarUrl: string|null`(`/api/v1/me/avatar?v={etag}`)로 붙인다. 본인만 본다.
- ~~친구 항목에 `avatarUrl`~~: 폐기(친구 기능 제거, 014 폐기 S15P31E104-550, 2026-11-13).
- 사진을 바꾸거나 지우면 `user_profiles.revision`을 올리고 change log에 PROFILE을 남긴다. 계정 행이 지워지면 cascade로 지운다.

### V53 체중 진입 지점 (US5)

| 표 | 바뀌는 것 |
| --- | --- |
| `weight_records` | `entry_point` CHECK에 `PROFILE` 추가 |

### V50 운영자 감사 종류 (US8)

| 표 | 바뀌는 것 |
| --- | --- |
| `admin_audit_logs` | `kind` CHECK에 `SEND_WEEKLY_REPORT`, `SEND_TEST_PUSH` 추가, 사유 필수 CHECK 대상에도 추가 |

## 앱

### Room

- 28 → 29: `users`에 `avatar_url text`(nullable) 추가. AutoMigration(27 → 28은 dev의 친구 표 삭제). ~~친구 캐시 표(`friends`, `friend_requests`)에 `avatar_url text` 추가~~: 폐기(친구 기능 제거, 014 폐기 S15P31E104-550, 2026-11-13).
- `weather_cache`는 이미 `fetchedAt`이 있어 바꾸지 않는다.

### 도메인 모델

| 모델 | 바뀌는 것 |
| --- | --- |
| `User` | `NICKNAME_PATTERN`, `validate()`에 글자 규칙, 오류 `NicknameError.CHARSET`·`TAKEN` |
| `WeightEntryPoint` | `PROFILE` 추가 |
| `WindForecast.Loaded` | `fetchedAt: Instant`, `stale: Boolean` |
| `RunSessionSnapshot` | `stoppedForMs: Long` (첫 측정 남은 초 표시용). `movingMs`는 멈춤 동안 늘지 않는다 |
| `ProfileBodyForm` | `weightKg: String` 추가(저장은 011 체중 기록) |
| `User` | `avatarUrl: String?`(본인 사진 주소) |
| ~~`Friend`·`FriendRequestItem`~~ | ~~`avatarUrl: String?`~~ 폐기(친구 기능 제거, 014 폐기 S15P31E104-550, 2026-11-13) |
| ~~`AddFriendState`~~ | ~~`alreadySent: Boolean`~~ 폐기(친구 기능 제거, 014 폐기 S15P31E104-550, 2026-11-13) |

### 입력 필터 (`core/domain` `InputFilters`)

| 칸 | 최대 | 허용 | 입력 중 막는 것 | 저장 때 검사 |
| --- | --- | --- | --- | --- |
| 닉네임 | 12자 | 가-힣, A-Za-z, 0-9, 조합 중 자모 | 그 밖의 글자, 13번째 글자 | 2자 이상, 홑자모 없음, 중복 |
| 키 | 휠 | 100.0~250.0, 0.1 | — | — |
| 몸무게 | 휠 | 30.0~200.0, 0.1 | — | — |
| 시간 목표(분) | 3자리 | 숫자 | 120 초과 | 10 이상, 5분 단위(포커스 해제 때 맞춤) |
| 거리 목표(km) | 6자 | 숫자, 점 하나, 소수 3자리 | 42.195 초과 | 1 이상, 0.5 단위(포커스 해제 때 맞춤) |
| 기록 목표 시간(분·초) | 3·2자리 | 숫자 | 분 632 초과, 초 59 초과 | 페이스 2~15분/km |
| 알림 시각 직접 입력 | 2·2자리 | 숫자 | 시 0·13 이상, 분 60 이상 | — |
| 체중 기록 날짜·시각 | 휠 | — | — | — |
| 친구 코드 | 8자 | A-Z, 0-9 | 그 밖의 글자 | 8자 |
