> 2026-11-13(S15P31E104-550): 014 친구 기능을 제거했다. 아래 친구 관련 결정·완료 작업은 당시 기록이다. 친구 탭·설정·MVP2 플래그·집계는 없어졌고, FCM 기기 등록·발송은 018 주간 리포트용 공용 push 패키지에 남긴다.

Epic: S15P31E104-287

# Tasks: 내부망 전용 어드민 콘솔과 로그·지표 관측

**Input**: `specs/016-admin-console/`의 spec.md, plan.md, research.md, data-model.md, contracts/, quickstart.md

**Prerequisites**: 001 인증(`GoogleIdTokenVerifier`, `AuthChallengeService`, `SessionService`, `AccountDeletionService`), 012 `engagement/metrics.sql`, `web/` 골격(Next.js 16, 디자인 토큰), `infra/` 개발 서버 구성(Tailscale, nginx, Docker 기본 publish 127.0.0.1)

**Tests**: 서버는 운영자 인증·감사·조치·지표를 통합 테스트(embedded PostgreSQL)와 OpenAPI 계약 테스트로 확인한다. 웹은 `pnpm lint`·`typecheck`·`format:check`·`build`를 통과시킨다. 인프라는 설정 검사 명령과 quickstart 수동 확인으로 끝낸다. 테스트 task는 같은 phase의 구현 task 바로 뒤에 두고 같은 MR에서 끝낸다.

## Format: `[ID] [P?] [Story] Description`

- **[P]**: 다른 파일을 건드리고 앞 task에 의존하지 않아 병렬로 할 수 있다
- **[Story]**: User Story phase의 task에만 붙인다(US1~US5)
- 경로는 plan의 Project Structure를 따른다

---

## Phase 1: Setup (S15P31E104-288)

**Purpose**: 표·설정·공개 경로 차단·디자인 토큰처럼 모든 phase가 기대는 바탕

- [x] T001 migration 작성: `operator_sessions`(PK id, `subject_hash` NOT NULL, `email`, `created_at`, `expires_at` CHECK `> created_at`, `revoked_at`, index `subject_hash`), `admin_audit_log`(data-model 2절의 열·CHECK 세 개·index 세 개, `target_user_id` FK 없음). 번호는 dev 마지막 정수 다음(작성 시점 V31) (server/src/main/resources/db/migration/V31__admin_console.sql)
- [x] T002 [P] migration 테스트: 두 표와 index 존재, 조치 kind에 reason NULL 거절, SEARCH에 target 거절, FAILED에 failure_code NULL 거절, users 삭제 뒤에도 감사 행 유지 (server/src/test/java/com/learnrun/admin/AdminMigrationEmbeddedPostgresTest.java)
- [x] T003 [P] 설정 추가: `learnrun.operator.subjects`(콤마 env `LEARNRUN_OPERATOR_SUBJECTS`, 기본 빈 목록)·`session-ttl=8h`, `learnrun.admin.grafana-url`·`jenkins-url`·`build-commit`, 각각 `OperatorProperties`·`AdminProperties` record와 `@EnableConfigurationProperties`. `server.env.example`에 두 env를 주석과 함께 추가 (server/src/main/resources/application.yml, server/src/main/java/com/learnrun/admin/auth/OperatorProperties.java, server/src/main/java/com/learnrun/admin/AdminProperties.java, infra/dev-server/server.env.example)
- [x] T004 [P] 공개 nginx 443 설정 두 개에 `location ^~ /api/v1/admin/ { return 404; }`를 `/api/` location보다 앞에 추가하고 이유 주석 (infra/nginx/learnrun.conf, infra/nginx/learnrun-domain.conf). `learnrun-http.conf`는 HTTPS 리다이렉트만 해서 고치지 않는다
- [x] T005 [P] 어드민 화면용 디자인 값 추가: 데스크톱 셸(사이드바 폭, 콘텐츠 최대 폭), 표(행 높이, 헤더 배경, 구분선 색), 배지 상태 색 매핑(정상·탈퇴 대기·성공·실패)을 `DESIGN.md`에 먼저 적고 같은 값을 `@theme`에 옮긴다. `docs/design/screens.md`에 "016 어드민은 Figma 시안 없이 토큰 기반"을 적는다 (DESIGN.md, web/app/globals.css, docs/design/screens.md)

- [x] T046 dev에 `V31__weight_records.sql`(011)이 먼저 들어와 어드민 migration을 `V32__admin_console.sql`로 옮기고 migration 테스트의 버전을 맞춘다 (T001 변경) (server/src/main/resources/db/migration/V32__admin_console.sql, server/src/test/java/com/learnrun/admin/AdminMigrationEmbeddedPostgresTest.java)

**Checkpoint**: `./gradlew test`가 통과하고 `nginx -t`가 통과한다.

---

## Phase 2: Foundational (S15P31E104-289)

**Purpose**: 운영자 로그인·권한·감사 로그와 어드민 웹 셸. 모든 User Story가 여기에 기댄다(US2는 예외, 아래 Dependencies).

**⚠️ CRITICAL**: 이 phase가 끝나야 US1·US3·US4를 시작한다.

- [x] T006 `GoogleIdentity`에 nullable `email`을 더하고 기존 2인자 생성자를 유지한다. `GoogleIdTokenVerifier.verify`가 `email` claim을 채운다. `toString`에 email을 넣지 않는다 (server/src/main/java/com/learnrun/auth/GoogleIdentity.java, server/src/main/java/com/learnrun/auth/GoogleIdTokenVerifier.java)
- [x] T007 `OperatorTokenService`: 기존 `JwtProperties` 서명 키로 HS256, `token_use=operator`, `sub`=subject SHA-256 hex, `sid`=세션 id, `exp`=`session-ttl` 발급·검증. 앱 `JwtService`의 access·refresh decoder가 이 토큰을 거절하고, 이 decoder가 앱 토큰을 거절한다 (server/src/main/java/com/learnrun/admin/auth/OperatorTokenService.java, server/src/main/java/com/learnrun/admin/auth/OperatorClaims.java)
- [x] T008 `OperatorSessionService`: `signIn(GoogleIdentity)`(허용 목록 확인 → `operator_sessions` 행 → 토큰), `logout(sid)`, `authenticate(token)`(서명·만료·폐기·허용 목록을 매 요청 확인, 허용 목록은 subject 해시끼리 비교). 거절된 로그인은 `operator sign-in rejected subjectHash=...`만 로그에 남긴다 (server/src/main/java/com/learnrun/admin/auth/OperatorSessionService.java, server/src/main/java/com/learnrun/admin/auth/AuthenticatedOperator.java)
- [x] T009 `AdminSecurityConfig`(`@Order(1)`, `securityMatcher("/api/v1/admin/**")`, stateless, `/api/v1/admin/auth/google` permitAll, 나머지 `ROLE_OPERATOR`), `OperatorAuthenticationFilter`(Bearer → `OperatorSessionService.authenticate`, 실패 시 `401 OPERATOR_UNAUTHENTICATED`를 001 Error 형식으로), `OperatorAuthController`(`POST /admin/auth/google`은 `AuthChallengeService.consume` 뒤 `signIn`, `POST /admin/auth/logout`, `GET /admin/me`), 오류 code 상수 (server/src/main/java/com/learnrun/admin/auth/AdminSecurityConfig.java, server/src/main/java/com/learnrun/admin/auth/OperatorAuthenticationFilter.java, server/src/main/java/com/learnrun/admin/auth/OperatorAuthController.java, server/src/main/java/com/learnrun/admin/AdminErrorCodes.java)
- [x] T010 운영자 인증 통합·계약 테스트: 허용 목록 계정 200과 토큰, 허용 목록 밖 403 `OPERATOR_FORBIDDEN`, nonce 재사용 거절, 앱 access token으로 `/admin/me` 401, 운영자 토큰으로 앱 `/me` 401, 만료(주입 Clock 8시간+1분)·로그아웃·허용 목록 제거 뒤 401, 허용 목록 비었을 때 모두 거절, 응답이 contracts/openapi.yaml을 통과 (server/src/test/java/com/learnrun/admin/auth/OperatorAuthIntegrationTest.java)
- [x] T011 `AdminAuditService`: `record(operator, kind, targetUserId, reason)`는 호출한 트랜잭션 안에서 쓰고(실패하면 전체 롤백), `recordFailure(...)`는 `REQUIRES_NEW`로 `FAILED` 행을 남긴다. traceId는 `TraceIds` MDC에서 읽는다. `AdminRetentionJob`이 매일 1년 지난 감사 행과 만료 7일 지난 운영자 세션을 지운다 (server/src/main/java/com/learnrun/admin/audit/AdminAuditService.java, server/src/main/java/com/learnrun/admin/audit/AuditKind.java, server/src/main/java/com/learnrun/admin/AdminRetentionJob.java)
- [x] T012 [P] 감사 서비스 테스트: 같은 트랜잭션 롤백 시 감사 행도 없음, `recordFailure`는 바깥 롤백과 무관하게 남음, 보관 job 경계(1년 ±1분) (server/src/test/java/com/learnrun/admin/audit/AdminAuditServiceTest.java)
- [x] T013 [P] 웹 설정: Next 16 문서(`node_modules/next/dist/docs/`)에서 proxy·cookies·Server Actions·standalone 출력을 먼저 확인한다. `next.config.ts`에 `output: "standalone"`, `experimental.serverActions.allowedOrigins`에 env `ADMIN_ALLOWED_ORIGIN`(tailnet 호스트, research R3), `.env.example`에 `ADMIN_CONSOLE_ENABLED`·`ADMIN_API_BASE_URL`·`ADMIN_ALLOWED_ORIGIN`·`NEXT_PUBLIC_GOOGLE_WEB_CLIENT_ID`, `proxy.ts`는 `ADMIN_CONSOLE_ENABLED !== "true"`면 `/admin` 전체 404, 켜져 있으면 `lr_admin` 쿠키 없는 `/admin/**`(login 제외)를 `/admin/login`으로 보낸다 (web/next.config.ts, web/.env.example, web/proxy.ts)
- [x] T014 웹 서버 전용 API 클라이언트와 세션: `import "server-only"`, `adminFetch`는 쿠키 토큰을 Bearer로 붙여 `ADMIN_API_BASE_URL`을 부르고 401이면 쿠키를 지우고 `/admin/login`으로 redirect한다. `features/admin/session.ts`(쿠키 읽기·쓰기, research R3 속성). 로그인 Route Handler(`POST`: challenge 발급, `PUT`: idToken 교환 뒤 쿠키, `DELETE`: 로그아웃. 세 메서드 모두 `Origin`이 `ADMIN_ALLOWED_ORIGIN`과 다르면 403) (web/features/admin/api/admin-fetch.ts, web/features/admin/session.ts, web/app/(console)/admin/api/session/route.ts)
- [x] T015 [P] 공용 UI 추가: `SidebarNav`, `DataTable`(헤더·행·빈 상태 슬롯), `Badge`(tone), `TextField`, `Pagination`, `EmptyState`, `ErrorState`, `PageHeader`. T005 토큰만 쓰고 hex·임의 크기 없음. `index.ts`에 export (web/components/ui/)
- [x] T016 어드민 셸과 로그인 화면: `(console)/admin/layout.tsx`(사이드바: 현황·유저·감사 로그·시스템, 운영자 email, 로그아웃), `login/page.tsx`(Google Identity Services 버튼에 challenge nonce 전달, 권한 없음·만료 안내), `not-found.tsx`, 빈 첫 화면 placeholder. 사이드바가 있는 화면은 `(shell)` route group으로 묶고 로그인 화면은 밖에 둔다 (web/app/(console)/admin/layout.tsx, web/app/(console)/admin/(shell)/layout.tsx, web/app/(console)/admin/(shell)/page.tsx, web/app/(console)/admin/login/page.tsx, web/features/admin/shell/, web/features/admin/login/)
- [x] T017 [P] tailnet 배포: `web/Dockerfile`(pnpm, standalone, node 22 slim, non-root), `infra/admin-web/compose.yaml`(`127.0.0.1:3100:3000`, `mem_limit: 256m`, `learnrun_default` external 네트워크, `ADMIN_API_BASE_URL=http://server:8080`, `ADMIN_CONSOLE_ENABLED=true`, `ADMIN_ALLOWED_ORIGIN=https://k15e104.tail27f35d.ts.net`, env 파일), `admin-web.env.example` (web/Dockerfile, web/.dockerignore, infra/admin-web/compose.yaml, infra/admin-web/admin-web.env.example)

- [x] T047 P1 머지 2분 뒤 011 U7이 `V32__training_schemas.sql`을 dev에 넣어 V32가 두 개가 됐다. 개발 DB에는 둘 다 아직 적용되지 않아 어드민 migration을 `V33__admin_console.sql`로 옮기고 migration 테스트 버전을 맞춘다 (T001 변경) (server/src/main/resources/db/migration/V33__admin_console.sql, server/src/test/java/com/learnrun/admin/AdminMigrationEmbeddedPostgresTest.java)

- [x] T048 P2 리뷰 반영: Google ID token 검증을 트랜잭션 밖으로 빼고 challenge 소비·세션 생성만 `OperatorSessionService.signIn`에서 묶는다(T009 변경). 세션 Route Handler는 잘못된 본문 400·서버 연결 실패 502, 쿠키를 지우는 `expired` GET은 `Sec-Fetch-Site`가 다른 사이트면 403(T014 변경) (server/src/main/java/com/learnrun/admin/auth/OperatorAuthController.java, server/src/main/java/com/learnrun/admin/auth/OperatorSessionService.java, web/app/(console)/admin/api/session/route.ts, web/app/(console)/admin/api/session/expired/route.ts)

- [x] T054 운영자 로그인을 tailnet 신원으로 바꾼다(research R2 2026-10-28): `OperatorProperties`를 `logins`(소문자·빈 값 버림)·`webSecret`·`sessionTtl`로, `OperatorSessionService.signIn(login)`(허용 목록·세션·토큰, 거절은 `loginHash`만 로그), `POST /admin/auth/tailnet`(`X-Admin-Web-Secret` 상수 시간 비교, 비었거나 다르면 401), `AdminSecurityConfig` permitAll 경로 교체, `OperatorSignInRequest`를 `{login}`으로. `application.yml`·`server.env.example`은 `LEARNRUN_OPERATOR_LOGINS`·`LEARNRUN_OPERATOR_WEB_SECRET` (T008·T009 변경) (server/src/main/java/com/learnrun/admin/auth/, server/src/main/resources/application.yml, infra/dev-server/server.env.example) (S15P31E104-295)
- [x] T055 운영자 인증 테스트를 tailnet 로그인으로 바꾼다: 허용 login 200(대소문자 무시)과 `subject_hash`=login SHA-256, 허용 목록 밖 403, 비밀값 없음·다름 401, 앱 토큰 401, 운영자 토큰으로 앱 401, 만료·로그아웃·허용 목록 제거 401, `OperatorPropertiesTest`, 계약 통과 (T010 변경) (server/src/test/java/com/learnrun/admin/AdminApiTest.java, server/src/test/java/com/learnrun/admin/auth/, server/src/test/resources/application-test.yml) (S15P31E104-295)
- [x] T056 본인 계정 조치 금지(`SELF_ACTION_FORBIDDEN`)를 뺀다. 운영자와 앱 계정을 이을 식별자가 없다(spec FR-024) (T037·T038 변경) (server/src/main/java/com/learnrun/admin/users/AdminUserActionService.java, server/src/main/java/com/learnrun/admin/AdminErrorCodes.java, server/src/test/java/com/learnrun/admin/users/AdminUserActionIntegrationTest.java) (S15P31E104-295)
- [x] T057 어드민 웹 로그인을 tailnet 신원으로 바꾼다: `GET /admin/api/session`이 `Tailscale-User-Login`(production이 아니면 `ADMIN_DEV_OPERATOR_LOGIN`)과 `ADMIN_WEB_SECRET`으로 서버 로그인 뒤 쿠키를 쓰고 `/admin`으로, 실패하면 `/admin/login?error=...`로 보낸다. `proxy.ts`는 쿠키 없는 요청을 이 경로로 rewrite한다. 로그인 화면은 Google 버튼 대신 안내(만료·권한 없음·신원 없음·서버 연결 실패·로그아웃)와 "다시 들어가기"만 둔다. Google 스크립트·타입, `NEXT_PUBLIC_GOOGLE_WEB_CLIENT_ID`를 지우고 `.env.example`·Dockerfile·compose·`admin-web.env.example`을 맞춘다 (T013·T014·T016·T017 변경) (web/app/(console)/admin/api/session/route.ts, web/proxy.ts, web/features/admin/login/, web/features/admin/shell/logout-button.tsx, web/.env.example, web/Dockerfile, infra/admin-web/) (S15P31E104-295)

**Checkpoint**: 로컬에서 허용 목록의 login으로 들어가면 빈 첫 화면과 사이드바가 보이고, 허용 목록 밖 계정은 안내 화면에 머문다. 웹 검사 네 개가 통과한다.

---

## Phase 3: User Story 1 - 운영자가 내부망에서 로그인해 유저를 찾아본다 (Priority: P1) 🎯 MVP (S15P31E104-290)

**Goal**: 운영자가 유저를 검색하고 상세를 보며, 조회가 감사 로그에 남는다.

**Independent Test**: quickstart 4·5-1~3. 운영자 계정과 일반 계정으로 검색·상세 접근을 비교하고, 상세에 생년월일·좌표·subject가 없으며 감사 행이 남는다.

- [x] T018 [US1] `AdminUserQuery`: 검색(q가 UUID면 id 일치, 아니면 `nickname ILIKE`(와일드카드 escape), status 필터, `created_at DESC`, 21개 읽어 `hasNext`), 상세(data-model 4절 출처별 SQL. 동의는 kind별 최신, 거리는 `completed IS TRUE`의 `tracking->>'distanceMeters'` 합, 현재 연속 기록은 마지막 닫힌 주부터 연속 성공 주 수) (server/src/main/java/com/learnrun/admin/users/AdminUserQuery.java, server/src/main/java/com/learnrun/admin/users/UserDetailView.java, server/src/main/java/com/learnrun/admin/users/UserRowView.java)
- [x] T019 [US1] `AdminUserService`·`AdminUserController`: `GET /admin/users`(SEARCH 감사, 검색어 미기록, q 1자면 400), `GET /admin/users/{userId}`(VIEW_USER 감사와 조회를 한 트랜잭션, 없으면 404 `USER_NOT_FOUND`) (server/src/main/java/com/learnrun/admin/users/AdminUserService.java, server/src/main/java/com/learnrun/admin/users/AdminUserController.java)
- [x] T020 [US1] 유저 조회 통합·계약 테스트: 닉네임 부분 일치·대소문자·`%` escape, UUID 일치, status 필터, 20개 경계 `hasNext`, 상세 각 필드(seed한 동의·스테이지·러닝·연속 기록·XP·친구), 응답 본문에 `birth`·`provider`·`routePoints`·`latitude` 문자열 없음, 감사 행(SEARCH는 target NULL, VIEW_USER는 target), 감사 쓰기 실패 시 500·결과 없음, 계약 통과 (server/src/test/java/com/learnrun/admin/users/AdminUserIntegrationTest.java)
- [x] T021 [P] [US1] 유저 목록 화면: 검색 입력(2자 미만 안내), 상태 필터, `DataTable`(닉네임·가입일 KST·상태 배지), `Pagination`, 불러오는 중·빈 결과("찾는 유저가 없어요")·오류 상태. 검색 조건은 URL query로 둔다 (web/app/(console)/admin/(shell)/users/page.tsx, web/features/admin/users/)
- [x] T022 [US1] 유저 상세 화면: 계정(가입일·상태·탈퇴 대기면 요청일·삭제 예정일), 동의 표, 스테이지, 러닝 요약(km 소수 1자리), 연속 기록·XP, 친구 수 카드. 없는 유저는 404 화면 (web/app/(console)/admin/(shell)/users/[userId]/page.tsx, web/features/admin/users/user-detail.tsx)

- [x] T049 [US1] U1 리뷰 반영: 현재 연속 기록은 유저 시간대의 이번 주 월요일을 기준으로, 이번 주 성공이면 이번 주부터 아니면 지난주부터 이어진 주만 센다(지난주 행이 없으면 0). 경계 단위 테스트를 더하고, 검색 page는 0~10000만 받고 offset은 long으로 계산한다 (T018·T019 변경) (server/src/main/java/com/learnrun/admin/users/AdminUserQuery.java, server/src/main/java/com/learnrun/admin/users/AdminUserService.java, server/src/test/java/com/learnrun/admin/users/CurrentStreakTest.java)

**Checkpoint**: US1만으로 문의 대응용 조회가 된다.

---

## Phase 4: User Story 2 - 운영자가 서버 로그와 지표를 본다 (Priority: P2) (S15P31E104-291)

**Goal**: tailnet에서 로그 검색, 기본 지표, 알림을 쓴다. 2026-10-28부터 로그·지표는 어드민 웹 화면에서 보고 Grafana는 알림 발송에 쓴다.

**Independent Test**: quickstart 6. 어드민 웹 없이 관측 스택만으로 traceId 로그 검색·대시보드·알림을 확인한다.

- [x] T023 [US2] 서버 지표·로그: `spring-boot-starter-actuator`·`micrometer-registry-prometheus` 추가와 `gradle.lockfile` 갱신, `management.server.port=8081`·노출 `health,info,prometheus`, 앱 `SecurityConfig`에 관리 포트 요청만 잡는 permitAll chain(`@Order(0)`, `local.management.port`와 요청 포트 비교. `EndpointRequest`는 별도 관리 포트 요청을 잡지 못했다), 테스트는 관리 포트 0, `logging.pattern.correlation`으로 traceId 출력 (server/build.gradle.kts, server/gradle.lockfile, server/src/main/resources/application.yml, server/src/main/java/com/learnrun/auth/SecurityConfig.java)
- [x] T024 [P] [US2] 관리 포트 테스트: 관리 포트 `/actuator/prometheus`에 `http_server_requests_seconds`가 있고 uri tag에 UUID가 없음, 8080의 `/actuator/**`는 404, 로그 한 줄에 traceId가 들어가고 마스킹이 유지됨 (server/src/test/java/com/learnrun/admin/ManagementEndpointTest.java) — 최종: 앱 포트 `/actuator/**`는 앱 보안 chain이 먼저 끊어 401이고, 로그 줄·마스킹 검증은 dev의 JSON 로그(S15P31E104-285)와 `LogRedactionTest`가 맡는다(T050·T051)
- [x] T025 [US2] 관측 compose와 env 예시: research R8 표의 이미지·`mem_limit`, Grafana만 `100.117.255.125:3001` publish, 나머지 publish 없음, `learnrun_default` external, volume, `restart: unless-stopped`, `collect`·`store` profile (infra/observability/compose.yaml, infra/observability/observability.env.example)
- [x] T026 [P] [US2] Loki·Alloy 설정: Loki 단일 바이너리 filesystem, `retention_period: 336h`, compactor 삭제 켜기. Alloy는 `discovery.docker`에서 API 서버 컨테이너(`learnrun-server-1`, `learnrun-server-candidate`)만(Jenkins·PostgreSQL 제외, FR-011), `container` label, `level` label 추출, traceId는 structured metadata (infra/observability/loki/config.yaml, infra/observability/alloy/config.alloy)
- [x] T027 [P] [US2] Prometheus 설정: R8 scrape 대상 다섯 개, scrape 30초, retention 15일. postgres-exporter용 `pg_monitor` 역할 생성 SQL을 README 절차로 남긴다 (infra/observability/prometheus/prometheus.yml)
- [x] T028 [US2] Grafana provisioning(p95용으로 서버 `management.metrics.distribution.percentiles-histogram.http.server.requests=true` 추가): Loki·Prometheus datasource, 대시보드 4개(API: 요청 수·p95·5xx 비율 / Host: CPU·메모리·디스크·컨테이너별 메모리 / PostgreSQL: up·연결 수 / Logs: ERROR 추이·traceId 검색 변수) JSON (infra/observability/grafana/provisioning/datasources/datasources.yaml, infra/observability/grafana/provisioning/dashboards/dashboards.yaml, infra/observability/grafana/dashboards/)
- [x] T029 [US2] 알림 provisioning: Mattermost contact point(`$__env{MATTERMOST_WEBHOOK_URL}`), research R10 규칙 세 개, 회복 알림, 반복 4시간 (infra/observability/grafana/provisioning/alerting/)

- [x] T050 [US2] U2 리뷰 반영: `infra/README.md`에 `pg_monitor` 읽기 계정 생성 절차(T027 변경), 5xx 알림의 최소 요청 조건을 "5분 동안 5건 이상"으로 낮추고 summary에 적음(T029 변경), 관리 포트 테스트에 경로 변수가 있는 테스트 전용 endpoint로 `uri` 템플릿과 UUID 미포함을 확인하고 앱 포트 `/actuator/prometheus`는 401(앱 보안 chain이 먼저 끊는다), traceId 줄 마스킹 단언(T024 변경. 이 단언은 T051에서 dev의 JSON 로그로 바뀌며 빠졌다) (infra/README.md, infra/observability/grafana/provisioning/alerting/rules.yaml, server/src/test/java/com/learnrun/admin/ManagementEndpointTest.java)

- [x] T051 [US2] dev에 먼저 들어온 로그 검색 구성(S15P31E104-285: Alloy가 docker socket 없이 json-file 로그를 읽고, 서버는 JSON 로그·`requestId`·`userHash`, Loki 14일)과 합친다. 로그 쪽(Loki·Alloy·Grafana Loki 데이터소스, 로그 형식)은 dev 것을 쓰고 016의 Loki·Alloy 설정과 traceId 로그 패턴은 뺀다. 같은 compose에 Prometheus·node-exporter·postgres-exporter(별도 env 파일)를 더하고, cAdvisor는 privileged·docker 경로가 필요해 dev의 "docker socket 쓰지 않음" 결정과 맞지 않아 뺀다. Logs 대시보드는 `{service=~"server.*"} | json | requestId`로 바꾼다 (T025·T026·T027·T028 변경) (infra/observability/compose.yaml, infra/observability/prometheus/prometheus.yml, infra/observability/grafana/, infra/README.md, server/src/main/resources/application.yml)

2026-10-28 변경: 운영자가 Grafana에 따로 들어가지 않고 어드민 웹 "로그"·"지표" 화면에서 본다(spec Clarifications 2026-10-28, FR-030~FR-032, research R13, contracts/observability.md). 이 묶음은 Phase 2(운영자 세션·셸) 뒤에 한다. ID는 016 브랜치 `016-admin-console/p7`(MR !256)이 쓴 T058·T059 다음부터다.

- [x] T060 [US2] spec·plan·research(R13)·contracts(`observability.md`)·quickstart 7을 로그·지표 어드민 화면으로 고친다 (T028 변경) (specs/016-admin-console/) (S15P31E104-305)
- [x] T061 [US2] 로그 조회 순수 모듈과 단위 테스트: 입력 검사(서비스·수준 허용 목록, requestId·userHash 형식, 검색어 길이·제어 문자, 기간 14일·시작<끝, KST 사용자 지정), LogQL 조립과 escape(따옴표·역슬래시·`}`·`|`·백틱), Loki 응답 → 줄 변환(JSON·평문·정렬), 화면 마스킹(JWT·Bearer). `pnpm test`(node:test) 추가 (T028 변경) (web/features/admin/observability/logs-query.ts, web/features/admin/observability/logs-query.test.ts, web/features/admin/observability/redact.ts, web/package.json, web/tsconfig.json) (S15P31E104-305)
- [x] T062 [US2] 지표 순수 모듈과 단위 테스트: 기간·step 계산, 패널 PromQL 목록(Grafana 대시보드와 같은 식), matrix 결과 → 계열(NaN·Inf 제외, 마지막 값), Loki 수준별 건수 매핑, rules 응답 → 알림 상태(정상·대기·발생, 없는 규칙) (T028·T029 변경) (web/features/admin/observability/metrics-query.ts, web/features/admin/observability/metrics-query.test.ts) (S15P31E104-305)
- [x] T063 [US2] 서버 전용 Loki·Prometheus 클라이언트: `server-only`, env `LOKI_URL`·`PROMETHEUS_URL`(기본 compose 주소), GET만, 10초 timeout, 연결 실패·5xx·`status != success`는 `ObservabilityUnavailableError`, 조회 전 `adminFetch("/me")`로 운영자 확인. `.env.example`에 두 env (web/features/admin/observability/loki-client.ts, web/features/admin/observability/prometheus-client.ts, web/features/admin/observability/require-operator.ts, web/.env.example) (S15P31E104-305)
- [x] T064 [US2] Prometheus 알림 규칙: Grafana 규칙 세 개와 같은 조건·지속 시간의 alerting rule(발송 없음), `prometheus.yml`의 `rule_files`, 두 파일 머리에 서로를 적는다 (T029 변경) (infra/observability/prometheus/rules/alerts.yml, infra/observability/prometheus/prometheus.yml, infra/observability/grafana/provisioning/alerting/rules.yaml) (S15P31E104-305)
- [x] T065 [US2] 차트 공용 UI: DESIGN.md "웹 어드민"에 차트(높이·계열 색 순서·수준 색)와 로그 JSON 글꼴 토큰을 먼저 적고 `globals.css`에 옮긴 뒤, SVG `LineChart`(Server Component, 범례·점 툴팁·빈 데이터·y축 최대값)를 만든다 (T005·T015 변경) (DESIGN.md, web/app/globals.css, web/components/ui/line-chart.tsx, web/components/ui/index.ts) (S15P31E104-305)
- [x] T066 [US2] 로그 화면: 필터 한 줄(기간·사용자 지정·서비스·수준·추적 ID·유저 해시·검색어, URL query), `DataTable`(시각 KST·수준 배지·logger·메시지, 펼치면 JSON), "더 보기", 불러오는 중·빈 결과·형식 오류·"로그 서버에 연결할 수 없어요" (web/app/(console)/admin/(shell)/logs/page.tsx, web/features/admin/logs/) (S15P31E104-305)
- [x] T067 [US2] 지표 화면: 기간 선택, 알림 상태 카드 세 개, 패널(요청/분·5xx 비율·응답 시간 p50·p95, CPU·메모리·디스크, DB 연결·크기, 수준별 로그 수)과 지금 값, 패널별 실패·"지표 서버에 연결할 수 없어요" (web/app/(console)/admin/(shell)/metrics/page.tsx, web/features/admin/metrics/) (S15P31E104-305)
- [x] T068 [US2] 메뉴에 "로그"·"지표"를 더하고 시스템 화면 Grafana 바로가기를 알림 설정용 보조 링크로 낮춘다. `infra/admin-web/compose.yaml`이 관측 네트워크(`learnrun-observability_default`)에 external로 붙고 `LOKI_URL`·`PROMETHEUS_URL`을 넘긴다. `infra/README.md`·`infra/observability/README.md`·`docs/design/screens.md`를 맞춘다 (T016·T017·T035 변경) (web/features/admin/shell/admin-shell.tsx, web/features/admin/system/system-page.tsx, infra/admin-web/compose.yaml, infra/README.md, infra/observability/README.md, docs/design/screens.md) (S15P31E104-305)

**Checkpoint**: `docker compose config`, `promtool check config`, `alloy fmt`가 통과하고 quickstart 6이 된다. 어드민 웹은 `pnpm test`·`lint`·`typecheck`·`format:check`·`build`가 통과하고 quickstart 7이 된다.

---

## Phase 5: User Story 3 - 운영자가 서비스 현황을 한 화면에서 본다 (Priority: P3) (S15P31E104-292)

**Goal**: 첫 화면 현황 지표와 시스템 정보.

**Independent Test**: quickstart 5-2·5-7. seed 데이터로 지표 값이 직접 센 값과 같고, 시스템 정보 커밋이 배포 커밋과 같다.

- [x] T030 [US3] `MetricsSqlScript`: `classpath:engagement/metrics.sql`을 `-- [SC-...]` 머리줄로 나누고 `:'from'::date`·`:'to'::date`를 named parameter로 바꾼다. 012 파일은 고치지 않는다 (server/src/main/java/com/learnrun/admin/dashboard/MetricsSqlScript.java)
- [x] T031 [US3] `AdminDashboardService`·`DashboardController`: data-model 5절 지표(`key`·`label`·`unit` 포함)를 하나씩 따로 계산(실패 시 그 지표만 ERROR, 로그 남김), 날짜는 `Asia/Seoul`, 012 지표는 최근 28일 (server/src/main/java/com/learnrun/admin/dashboard/AdminDashboardService.java, server/src/main/java/com/learnrun/admin/dashboard/DashboardController.java)
- [x] T032 [US3] 현황 테스트: `MetricsSqlScript`가 SC-003-a~d·SC-004·SC-005 여섯 조각을 찾음, seed 데이터에서 각 값이 기대값과 같음(KST 자정 경계 포함), 한 지표 SQL을 깨뜨려도 나머지 OK, 계약 통과 (server/src/test/java/com/learnrun/admin/dashboard/AdminDashboardIntegrationTest.java)
- [x] T033 [US3] 시스템 정보: Dockerfile `ARG GIT_COMMIT`→`ENV LEARNRUN_BUILD_COMMIT`, Jenkinsfile 배포 단계 `docker build --build-arg GIT_COMMIT=${GIT_COMMIT}`, `SystemInfoController`(`GET /admin/system`, 기동 시각은 `ApplicationReadyEvent`)와 테스트 (server/Dockerfile, Jenkinsfile, server/src/main/java/com/learnrun/admin/system/SystemInfoController.java, server/src/test/java/com/learnrun/admin/system/SystemInfoControllerTest.java)
- [x] T034 [P] [US3] 첫 화면: 지표 카드(숫자는 `font-number`, 단위·기간 표기, ERROR면 "불러오지 못했어요"), 012 지표 영역에 목표값(SC-004 ≥ 20%, SC-005 ≥ 70%, 위반 0건) 함께 표시 (web/app/(console)/admin/(shell)/page.tsx, web/features/admin/dashboard/)
- [x] T035 [P] [US3] 시스템 정보 화면: 커밋(짧은 해시와 복사), 기동 시각 KST, Grafana·Jenkins 바로가기 (web/app/(console)/admin/(shell)/system/page.tsx, web/features/admin/system/)

- [x] T052 [US3] U3 리뷰 반영: 현황 지표 쿼리마다 10초 타임아웃(서비스 전용 JdbcTemplate)과 결과 1분 캐시, 401·SC-003 값(제시간 비율·위반 수)·캐시 테스트 추가(T031·T032 변경). 커밋 복사는 실패하면 안내하고 전체 커밋을 선택 가능한 글자로 보여 준다(T035 변경) (server/src/main/java/com/learnrun/admin/dashboard/AdminDashboardService.java, server/src/test/java/com/learnrun/admin/dashboard/AdminDashboardIntegrationTest.java, web/features/admin/system/)

**Checkpoint**: 첫 화면과 시스템 정보가 동작한다.

---

## Phase 6: User Story 4 - 운영자가 유저 세션을 끊거나 탈퇴 처리하고 기록을 남긴다 (Priority: P3) (S15P31E104-293)

**Goal**: 세션 강제 만료·탈퇴 처리와 감사 로그 화면.

**Independent Test**: quickstart 5-4~6. 시험 유저에게 두 조치를 하고 앱 재로그인·탈퇴 대기·감사 로그를 확인한다.

- [x] T036 [US4] `AccountDeletionService.requestByOperator(userId)`: `confirm`의 상태 전환·`RETENTION`·`revokeAll`·`AccountDeletionRequested` 이벤트를 private 메서드로 빼서 두 경로가 같이 쓴다. 상태 전환은 조건부 UPDATE(`WHERE status = 'ACTIVE'`)이고 영향 행이 0이면 세션 폐기·이벤트 없이 예외(research R6). 기존 탈퇴 테스트가 그대로 통과해야 한다 (server/src/main/java/com/learnrun/profile/AccountDeletionService.java)
- [x] T037 [US4] `AdminUserActionService`·컨트롤러: `POST /admin/users/{id}:revoke-sessions`(`SessionService.revokeAll`, 폐기 수 반환), `POST /admin/users/{id}:request-deletion`(닉네임 확인 422, 탈퇴 대기 409, 본인 409 `SELF_ACTION_FORBIDDEN`는 `operator_sessions.subject_hash`와 `sha256(users.provider_subject)` 비교). 성공은 같은 트랜잭션에 감사, 실패는 `recordFailure` (server/src/main/java/com/learnrun/admin/users/AdminUserActionService.java, server/src/main/java/com/learnrun/admin/users/AdminUserController.java)
- [x] T038 [US4] 조치 통합 테스트: 두 세션 폐기 뒤 앱 refresh 401, 탈퇴 처리 뒤 `purgeAt` = 요청 + 30일·세션 폐기·`DeletionEventCollector`에 이벤트, 동시 탈퇴 두 요청 중 하나만 성공·둘 다 감사, 본인·탈퇴 대기·닉네임 불일치·없는 유저는 FAILED 감사, 사유 누락/201자는 400이고 감사 없음(감사 행은 조치 사유가 필수라 요청이 성립하지 않으면 남기지 않는다), 계약 통과 (server/src/test/java/com/learnrun/admin/users/AdminUserActionIntegrationTest.java)
- [x] T039 [US4] `AuditController`: `GET /admin/audit-logs`(KST 날짜 범위, operator email·userId·kind 필터, 최신순 50개), 테스트 포함 (server/src/main/java/com/learnrun/admin/audit/AuditController.java, server/src/main/java/com/learnrun/admin/audit/AdminAuditQuery.java, server/src/test/java/com/learnrun/admin/audit/AuditControllerIntegrationTest.java)
- [x] T040 [US4] 유저 상세 조치 UI: Server Action 두 개, 확인 다이얼로그(사유 필수 200자, 탈퇴는 닉네임 재입력), 탈퇴 대기면 탈퇴 버튼 비활성과 삭제 예정일, 결과·오류 안내 후 상세 새로 고침 (web/features/admin/users/actions.ts, web/features/admin/users/user-actions.tsx, web/components/ui/dialog.tsx, DESIGN.md `adminDialog`)
- [x] T041 [P] [US4] 감사 로그 화면: 기간·운영자·유저 ID·종류 필터(URL query), `DataTable`(시각 KST·운영자·종류 배지·대상 유저 링크·사유·결과·traceId), `Pagination` (web/app/(console)/admin/(shell)/audit-logs/page.tsx, web/features/admin/audit/)

- [x] T053 [US4] U4 리뷰 반영: 조치가 실패하면 다이얼로그를 닫지 않고 그 안에 이유를 보이며 입력을 남긴다(form action 대신 onSubmit에서 보내 자동 초기화를 피한다). 성공했을 때만 닫고 결과를 화면에 보인다 (T040 변경) (web/features/admin/users/user-actions.tsx)

**Checkpoint**: 모든 User Story가 독립적으로 동작한다.

---

## Phase 7: Polish & Cross-Cutting Concerns (S15P31E104-294)

- [x] T042 [P] 운영 문서: `infra/README.md`에 관측 스택·어드민 웹 행 추가, 처음 한 번 절차(observability env, `pg_monitor` 계정, `tailscale serve`, 운영자 login 추가와 공유 비밀값 만들기), 메모리 확인과 R11 이전 절차 (infra/README.md)
- [x] T043 [P] Jenkins 웹 검사: `web/` 변경 시 `pnpm install --frozen-lockfile && pnpm lint && pnpm typecheck && pnpm format:check && pnpm build` 단계 추가, web README의 "Jenkins는 아직 web/을 빌드하지 않는다" 문구 수정 (Jenkinsfile, web/README.md)
- [x] T044 quickstart 전체를 개발 서버에서 돌리고 결과(접근 경계 curl, 알림 수신, `docker stats`)를 quickstart 끝에 날짜와 함께 기록. 실패 항목은 새 체크박스로 추가 (specs/016-admin-console/quickstart.md)
- [x] T045 [P] 010 담당과 운영자 인증 정리: 010 research R11·tasks T052·T057·contracts가 016 운영자 JWT(`AdminSecurityConfig`)를 쓰도록 바꾸는 내용을 정리해 010 담당에게 전달하고, 010 문서 수정 MR 링크를 이 줄에 적는다. 010 US4 구현 전에 끝낸다 (specs/016-admin-console/research.md) — 010 문서 수정 MR: https://lab.ssafy.com/s15-final/S15P31E104/-/merge_requests/290
- [x] T058 Jenkins 지표가 `down`(2026-10-28 EC2, `context deadline exceeded`)인 것을 고친다. Prometheus 컨테이너가 docker bridge에서 Tailscale IP:8081로 보내는 연결을 ufw(`default deny incoming`, `tailscale0`만 허용)가 버린다. 관측 compose 기본 네트워크 bridge 이름을 `br-observability`로 고정하고 ufw에 그 bridge에서 `100.117.255.125:8081`만 여는 규칙을 문서로 남긴다(FR-012, T027 변경) (infra/observability/compose.yaml, infra/observability/prometheus/prometheus.yml, infra/README.md)
  - 2026-10-28 리뷰 반영: `br-observability`는 16자라 리눅스 인터페이스 이름 한도(15자)를 넘어 bridge 이름 고정을 빼고, ufw를 docker 대역(`172.16.0.0/12`)에서 `100.117.255.125:8081`만 여는 규칙으로 바꿨다. Prometheus가 어느 docker 네트워크로 나가도 걸린다.
- [x] T059 quickstart를 지금 구현과 맞춘다: 본인 계정 409 제거(T056), Loki 검색을 `{service="server"} | json | requestId="<값>"`으로(T051), 배포 명령에 `admin-web.env`·`postgres-exporter.env`·운영자 login·공유 비밀값 순서 반영(T042와 같은 절차) (specs/016-admin-console/quickstart.md)
- [x] T069 Grafana 메모리 한도를 256m에서 384m로 올리고 기동 때 내장 플러그인 설치를 끈다(`GF_PLUGINS_PREINSTALL_DISABLED`). 256m에서 기동 중 두 번 OOM 재시작했다(2026-10-28, research R8 값 변경) (T025 변경) (infra/observability/compose.yaml)
- [x] T087 Grafana 메모리 한도를 384m에서 512m로 올린다. T044 개발 서버 확인에서 평소 사용량이 318/384MiB(83%)였다. 개발 서버에는 `docker update --memory 512m --memory-swap 1024m`로 먼저 적용했다(2026-10-29, research R8 값 변경) (T069 변경) (infra/observability/compose.yaml, infra/README.md)
- [x] T088 quickstart 5-7의 커밋 확인 방법을 서버 컨테이너 env `LEARNRUN_BUILD_COMMIT`로 고친다. T044 개발 서버 확인에서 이미지 태그가 `current`라 `.Config.Image`로는 커밋이 보이지 않았다(2026-10-29) (T059 변경) (specs/016-admin-console/quickstart.md)
- [x] T089 quickstart 6-2의 기대값을 "401(인증 먼저) + `X-Request-Id`로 Loki 조회"로 고친다. 앱 `SecurityConfig`는 열어 둔 경로 밖을 모두 인증 요구로 막아 없는 경로도 404 전에 401이 된다. T044 개발 서버 확인에서 확인했다(2026-10-29) (T059 변경) (specs/016-admin-console/quickstart.md)

---

## Phase 8: User Story 5 - 운영자가 유저 한 명의 수집 정보·활동·로그를 본다 (Priority: P2) (S15P31E104-339)

**Goal**: 앱 API 요청 access 로그, 유저 상세의 로그 바로가기·수집 정보·활동 타임라인(research R14).

**Independent Test**: spec US5 Independent Test. 시험 유저로 앱 요청을 보낸 뒤 유저 상세에서 수집 정보·타임라인·로그 바로가기를 확인한다.

- [x] T070 [P] [US5] `AccessLogFilter`: 요청마다 응답 뒤 INFO 한 줄(method·route 틀·status·durationMs, MDC requestId·userHash). `/actuator/**` 제외, 원문 경로·query·본문·헤더 없음. `UserLogContextConfig`에서 `UserLogContextFilter` 다음 순서로 등록 (server/src/main/java/com/learnrun/shared/logging/AccessLogFilter.java, server/src/main/java/com/learnrun/auth/UserLogContextConfig.java)
- [x] T071 [US5] T070 테스트: 인증 요청이면 route 틀·status·userHash가 남고, 원문 path 변수·query 값이 남지 않으며, actuator는 남지 않는다 (server/src/test/java/com/learnrun/shared/logging/AccessLogFilterTest.java)
- [x] T072 [P] [US5] `V38__admin_audit_view_activity.sql`: `admin_audit_log.kind` CHECK에 `VIEW_ACTIVITY` 추가, `AuditKind.VIEW_ACTIVITY` (server/src/main/resources/db/migration/V38__admin_audit_view_activity.sql, server/src/main/java/com/learnrun/admin/audit/AuditKind.java)
- [x] T073 [US5] 유저 상세에 `logUserHash`·`logUserHashStable`·`collected`·`devices` 추가. push 토큰·값 원본은 읽지 않는다 (server/src/main/java/com/learnrun/admin/users/AdminUserQuery.java, server/src/main/java/com/learnrun/admin/users/UserDetailView.java, server/src/main/java/com/learnrun/admin/users/AdminUserService.java)
- [x] T074 [US5] 활동 타임라인 `GET /admin/users/{userId}/activity?page=`: 원천 테이블 UNION ALL, 최신순 50건, `VIEW_ACTIVITY` 감사(같은 트랜잭션), 없는 유저 404 (server/src/main/java/com/learnrun/admin/users/AdminActivityQuery.java, server/src/main/java/com/learnrun/admin/users/AdminUserController.java, server/src/main/java/com/learnrun/admin/users/AdminUserService.java)
- [x] T075 [US5] 계약: openapi에 UserDetail 새 필드, `ActivityPage`·`ActivityEvent`, `/admin/users/{userId}/activity`, AuditKind `VIEW_ACTIVITY` (specs/016-admin-console/contracts/openapi.yaml)
- [x] T076 [US5] T073·T074 통합 테스트: 수집 정보 건수가 직접 센 값과 같고, 응답에 fcm 토큰·체중 값이 없으며, 타임라인이 최신순·페이지 경계를 지키고, 조회마다 `VIEW_ACTIVITY`가 남는다 (server/src/test/java/com/learnrun/admin/users/AdminUserActivityIntegrationTest.java)
- [x] T077 [US5] 유저 상세 화면: "로그" 섹션(유저 해시, "이 유저 로그 보기" → `/admin/logs?range=24h&userHash=`, salt 고정 안 됐으면 안내), "수집 정보" 표, "기기" 표 (web/features/admin/users/user-detail.tsx, web/features/admin/users/types.ts)
- [x] T078 [US5] 활동 타임라인 화면: 유저 상세 아래 표(시각·종류 배지·설명), 페이지 이동, 불러오는 중·빈 결과·오류 상태 (web/features/admin/users/user-activity.tsx, web/app/(console)/admin/(shell)/users/[userId]/page.tsx)
- [x] T079 [P] [US5] 문서: `infra/observability/README.md`에 access 로그 필드와 LogQL 예시, 감사 로그 화면의 종류 필터에 `VIEW_ACTIVITY` 라벨 (infra/observability/README.md, web/features/admin/audit/audit-page.tsx)
- [x] T080 [US5] U5 리뷰 반영: spec US5 시나리오 4에서 세션 폐기를 빼고 이유를 적는다. research R14의 정렬 키(`sort_key`)·친구 요청 항목을 구현과 맞춘다 (T074 변경) (specs/016-admin-console/spec.md, specs/016-admin-console/research.md)
- [x] T081 [US5] U5 리뷰 반영: 활동 조회가 실패해도 유저 상세는 그대로 두고 활동 섹션에만 오류를 보인다. 표 rowKey를 페이지·순번으로 바꿔 겹치지 않게 한다 (T078 변경) (web/features/admin/users/user-activity.tsx)
- [x] T082 [US5] spec Clarifications·US5 시나리오 2·FR-034, research R14에 유저 상세 최근 로그와 로그 화면 유저 ID 필터를 적는다 (T075 변경) (specs/016-admin-console/spec.md, specs/016-admin-console/research.md) (S15P31E104-344)
- [x] T083 [US5] 로그 조회 모듈에 `userId` 필터(UUID 형식 검사, URL query 유지)와 단위 테스트 (T061 변경) (web/features/admin/observability/logs-query.ts, web/features/admin/observability/logs-query.test.ts) (S15P31E104-344)
- [x] T084 [US5] 로그 화면: "유저 ID" 칸, 유저 ID면 유저 상세 API로 해시를 받아 거르고(없는 유저는 안내) 유저 상세 링크를 보인다. 펼친 줄에 "이 유저 로그만 보기" (T066 변경) (web/features/admin/logs/logs-page.tsx) (S15P31E104-344)
- [x] T085 [US5] 유저 상세 로그 섹션에 최근 24시간 로그 50줄(시각·수준·메시지) 표, Loki 오류는 섹션 안 안내 (T077 변경) (web/features/admin/users/user-logs.tsx, web/features/admin/users/user-detail.tsx) (S15P31E104-344)
- [x] T086 [US5] U5 변경 리뷰 반영: 유저 ID로 거른 뒤 더 보기·처음으로 링크는 받은 해시로 넘겨 유저 조회·VIEW_USER 감사가 페이지마다 반복되지 않게 하고, salt가 고정되지 않았으면 로그 화면에도 안내한다 (T084 변경) (web/features/admin/logs/logs-page.tsx) (S15P31E104-344)

**Checkpoint**: 유저 상세에서 그 유저의 수집 정보·활동·API 요청 로그를 서버·DB 접속 없이 본다.

---

## Dependencies & Execution Order

### Phase Dependencies

- **Setup(Phase 1)** → **Foundational(Phase 2)** → US1·US3·US4
- **US2(Phase 4)**: 관측 스택(T023~T029, T050·T051)은 Setup만 있으면 된다. 운영자 인증과 무관해 Phase 2와 나란히 할 수 있다. 어드민 웹 로그·지표 화면(T060~T068)은 Phase 2 뒤다
- **US3(Phase 5)**: Foundational 뒤. US1과 독립
- **US4(Phase 6)**: Foundational 뒤. 화면 T040은 US1 상세 화면(T022) 뒤
- **US5(Phase 8)**: US1(유저 상세 T018~T022) 뒤. access 로그(T070·T071)는 다른 task와 독립
- **Polish(Phase 7)**: 원하는 User Story가 끝난 뒤. T044는 전부 끝난 뒤

### 다른 spec 연동(통합 때 확인할 것)

- **001 인증·탈퇴**: `GoogleIdentity`(T006)와 `AccountDeletionService`(T036)는 001 코드다. 동작을 바꾸지 않는 추가만 하고 001 담당(본인)에게 기록한다. `LEARNRUN_GOOGLE_CLIENT_IDS`에 Web client id가 있어야 한다(001 P9 T183).
- **010 운영자 기능**: 016 `AdminSecurityConfig`가 `/api/v1/admin/**` 전체를 운영자 JWT로 잡는다. 010 T057(앱 토큰 + `ROLE_OPERATOR`)과 같이 둘 수 없어서 010 US4는 016 Phase 2(T009) 뒤에 016 인증·감사를 그대로 쓴다. 010 T052의 403 기대는 401로 바뀐다. 010 문서 수정은 010 담당이 하고 T045로 챙긴다(research R2).
- **012 지표**: `metrics.sql`을 읽기만 한다. 012가 파일 머리줄 형식(`-- [SC-...]`)을 바꾸면 T030 테스트가 깨진다.
- **Flyway 번호**: 작성 시점 dev 마지막은 V30이었다. 2026-10-27 011이 `V31__weight_records.sql`을 먼저 넣어 V32로 옮겼고(T046), P1 머지 직후 011 U7이 `V32__training_schemas.sql`을 넣어 다시 V33으로 옮겼다(T047). 다른 spec이 V33을 먼저 넣으면 다음 번호로 올린다.
- **인프라**: nginx(T004)·Jenkinsfile(T033, T043)은 공용 설정이라 MR에 적고 팀에 알린다.

### Within Each User Story

- 서버 저장·쿼리 → 서비스·컨트롤러 → 통합 테스트 → 화면 순서다.

## Parallel Example: User Story 1

```text
# 서버 T018~T020이 끝나면 화면 둘은 나란히
T021 유저 목록 화면
T022 유저 상세 화면(같은 features/admin/users 폴더라 파일만 나눈다)
```

## Parallel Example: User Story 2

```text
T026 Loki·Alloy 설정
T027 Prometheus 설정
T024 관리 포트 테스트
```

## Implementation Strategy

### MVP First

1. Phase 1 → Phase 2 → Phase 3(US1)
2. quickstart 4·5-1~3으로 확인한 뒤 배포한다.

### Incremental Delivery

1. US1(조회) → US2(관측) → US3(현황) → US4(조치)
2. phase 하나가 MR 하나다. phase마다 dev에 합치고 개발 서버에서 확인한다.
