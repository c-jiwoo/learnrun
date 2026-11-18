> 2026-11-13(S15P31E104-550): 친구 기능 제거로 `friendCount`, 친구 요청 수집 정보, 친구 요청·친구 맺기 활동을 응답에서 뺐다. 기기 등록 정보는 공용 `push_devices`에서 계속 읽는다.

# Data Model: 내부망 전용 어드민 콘솔

새 표는 두 개(`operator_sessions`, `admin_audit_log`)다. 유저 요약과 현황 지표는 기존 표에서 읽기만 하고 저장하지 않는다. migration 번호는 dev 마지막 정수 다음으로 한다. 011이 V31·V32를 먼저 써서 `V33__admin_console.sql`이다(tasks T046·T047).

## 1. operator_sessions

운영자 로그인 결과. 앱 `auth_sessions`와 따로 둔다.

| 열 | 타입 | 제약 | 설명 |
| --- | --- | --- | --- |
| `id` | uuid | PK | 운영자 JWT `sid` |
| `subject_hash` | text | NOT NULL | 운영자 tailnet 로그인 이메일(소문자)의 SHA-256 hex. 열 이름은 Google subject를 쓰던 때 그대로 둔다(research R2) |
| `email` | text | NULL | tailnet 로그인 이메일(소문자). 감사 로그 표시용 |
| `created_at` | timestamptz | NOT NULL | |
| `expires_at` | timestamptz | NOT NULL, `> created_at` | 발급 + 8시간 |
| `revoked_at` | timestamptz | NULL | 로그아웃 시각 |

- index: `(subject_hash)`.
- 만료 뒤 7일이 지난 행은 일일 job이 지운다. 감사 로그는 세션이 아니라 `operator_subject_hash`·`operator_email`을 복사해 두므로 영향이 없다.
- 상태: `ACTIVE`(revoked_at IS NULL AND expires_at > now) → `REVOKED`(로그아웃) 또는 `EXPIRED`. 되돌리지 않는다.

## 2. admin_audit_log

추가만 하는 감사 기록이다. 애플리케이션에 UPDATE·DELETE 경로가 없다(보관 기간 정리 job만 예외).

| 열 | 타입 | 제약 | 설명 |
| --- | --- | --- | --- |
| `id` | uuid | PK | |
| `occurred_at` | timestamptz | NOT NULL | |
| `operator_subject_hash` | text | NOT NULL | |
| `operator_email` | text | NULL | |
| `kind` | text | NOT NULL, CHECK IN (`SEARCH`, `VIEW_USER`, `REVOKE_SESSIONS`, `REQUEST_DELETION`) | |
| `target_user_id` | uuid | NULL, FK 없음 | `SEARCH`면 NULL. 유저가 지워져도 남긴다 |
| `reason` | text | NULL, 1~200자 | 조치(`REVOKE_SESSIONS`, `REQUEST_DELETION`)는 NOT NULL(CHECK) |
| `outcome` | text | NOT NULL, CHECK IN (`SUCCEEDED`, `FAILED`) | |
| `failure_code` | text | NULL | `FAILED`일 때 오류 code |
| `trace_id` | text | NULL | 같은 요청의 서버 로그를 찾는 데 쓴다 |

- CHECK: `kind IN ('REVOKE_SESSIONS','REQUEST_DELETION')`이면 `reason IS NOT NULL`. `kind = 'SEARCH'`면 `target_user_id IS NULL`. `outcome = 'FAILED'`면 `failure_code IS NOT NULL`.
- index: `(occurred_at DESC)`, `(target_user_id, occurred_at DESC)`, `(operator_subject_hash, occurred_at DESC)`.
- 보관: `occurred_at`이 1년 지난 행은 일일 job이 지운다(FR-026).

## 3. 운영자 허용 목록 (설정)

```yaml
learnrun:
  operator:
    # tailnet 로그인 이메일 목록(쉼표, 대소문자 무시). 비어 있으면 아무도 운영자가 아니다.
    logins: ${LEARNRUN_OPERATOR_LOGINS:}
    # 어드민 웹 서버만 아는 공유 비밀값. 비어 있으면 운영자 로그인을 모두 거절한다.
    web-secret: ${LEARNRUN_OPERATOR_WEB_SECRET:}
    session-ttl: 8h
  admin:
    grafana-url: ${LEARNRUN_ADMIN_GRAFANA_URL:http://k15e104:3001}
    jenkins-url: ${LEARNRUN_ADMIN_JENKINS_URL:http://k15e104:8081/jenkins/}
    build-commit: ${LEARNRUN_BUILD_COMMIT:unknown}
```

## 4. 유저 요약 (읽기 전용)

`GET /api/v1/admin/users/{userId}` 응답을 만드는 출처다. 어떤 값도 새로 저장하지 않는다.

| 필드 | 출처 |
| --- | --- |
| `userId`, `nickname`, `createdAt`, `status`, `deletionRequestedAt`, `purgeAt` | `users` |
| `consents[]` (`kind`, `textVersion`, `agreedAt`, `withdrawnAt`) | `consent_records`의 kind별 최신 행 |
| `stage` (`currentStageNumber`, `axis`, `reachedAt`) | `stage_states`. 없으면 null(온보딩 전) |
| `runs` (`count`, `completedCount`, `totalDistanceMeters`, `lastStartedAt`) | `runs`. 거리는 `(tracking->>'distanceMeters')::double precision`의 합, `completed IS TRUE`만 |
| `engagement` (`currentStreak`, `bestStreak`, `totalXp`) | 현재 연속 기록은 `streak_weeks`에서 마지막 닫힌 주부터 거꾸로 이어진 `success IS TRUE` 주 수, 최고는 `streak_best`, XP는 `xp_awards.amount` 합 |

내보내지 않는 것(FR-009): `users.provider_subject`, `age_verified_on`, `user_profiles.birth_year`, `runs.tracking`의 `routePoints` 등 좌표, 토큰·세션 hash.

유저 목록 행은 `userId`, `nickname`, `createdAt`, `status`만 가진다.

## 5. 현황 지표 (읽기 전용)

```text
DashboardMetric { key, label, unit, from, to, value: number|null, status: OK|ERROR, computedAt }
```

| key | 정의 |
| --- | --- |
| `users.active` | `users.status='ACTIVE'` 수 |
| `users.deletionPending` | `users.status='DELETION_PENDING'` 수 |
| `users.activeToday` / `users.active7d` | `runs.started_at`의 한국 시간 날짜가 기간 안인 서로 다른 유저 수 |
| `runs.today` / `runs.7d` | 기간 안에 시작한 `runs` 수 |
| `sc003.onTimePct` | metrics.sql `[SC-003-a]` 전체 `on_time`/`sent` 비율 |
| `sc003.violations` | `[SC-003-b]`·`[SC-003-c]`·`[SC-003-d]` 행 수 합(0이어야 한다) |
| `sc004.liftPct` | `[SC-004]` `lift_pct` |
| `sc005.continuedPct` | `[SC-005]` `continued_pct` |

012 지표의 기간은 오늘(한국 시간) 포함 최근 28일이다. `label`(화면 이름)과 `unit`(`count`·`percent`)은 서버가 정해 내려 주고 웹은 그대로 그린다.
