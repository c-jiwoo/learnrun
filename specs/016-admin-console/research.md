# Research: 내부망 전용 어드민 콘솔과 로그·지표 관측

spec의 요구를 지금 레포 구조(origin/dev, 2026-10-27) 위에서 어떻게 만들지 정한 기록이다. 숫자는 모두 초안 값이고 운영하면서 바꿀 수 있다.

## R1. 접근 경계: tailnet 전용 publish + `tailscale serve`

- **Decision**:
  - 어드민 웹 컨테이너는 `127.0.0.1:3100`에만 publish하고, 호스트에서 `tailscale serve --bg --https=443 http://127.0.0.1:3100`으로 tailnet에만 HTTPS로 연다. 주소는 `https://k15e104.tail27f35d.ts.net/admin`이다.
  - Grafana는 기존 Jenkins처럼 Tailscale IP에만 publish한다(`100.117.255.125:3001`). Loki·Prometheus·exporter는 publish하지 않고 docker 네트워크 안에서만 쓴다.
  - 공개 nginx 세 설정(`learnrun-http.conf`, `learnrun.conf`, `learnrun-domain.conf`)에 `location ^~ /api/v1/admin/ { return 404; }`를 `/api/`보다 먼저 둔다.
  - 어드민 웹은 브라우저가 아니라 Next 서버에서 `http://server:8080`(docker 네트워크 `learnrun_default`)으로 운영자 API를 부른다. 브라우저에는 운영자 API 주소가 나가지 않는다.
- **Rationale**: `infra/README.md`의 기존 경계(ufw는 public 22·80·443만, Docker 기본 publish 주소 127.0.0.1, 관리 포트는 Tailscale IP)를 그대로 따른다. 쿠키가 `Secure`라 어드민 웹에는 HTTPS가 필요하고, 운영자 신원 헤더(`Tailscale-User-Login`, R2)도 `tailscale serve`를 거쳐야 붙는다. `tailscale serve`는 tailnet 인증서를 자동으로 붙이고 tailnet 밖에서는 이름도 풀리지 않는다.
- **Alternatives considered**: 어드민 웹을 Tailscale IP에 http로 publish하면 Secure 쿠키를 쓸 수 없고 운영자 신원 헤더도 붙지 않는다. 공개 nginx에 `allow 100.64.0.0/10; deny all;`로 붙이는 방법은 공개 443을 거치므로 설정 실수 한 번에 밖으로 열린다. Tailscale Funnel은 공개 노출이라 제외했다.

## R2. 운영자 인증: tailnet 신원 + 허용 목록 + 운영자 JWT

2026-10-28에 Google ID token 로그인에서 tailnet 신원으로 바꿨다(tasks T054~T057). 운영자 JWT·세션·감사 구조는 그대로 두고 세션을 받는 입구만 바꿨다.

- **Decision**:
  - 로그인 흐름: 운영자가 `tailscale serve`를 거쳐 어드민 웹에 들어오면 tailscale이 요청에 `Tailscale-User-Login`(tailnet 로그인 이메일)을 붙인다. 쿠키가 없는 요청은 어드민 웹의 `GET /admin/api/session`으로 가고, 이 Route Handler가 그 헤더 값을 `POST /api/v1/admin/auth/tailnet {login}`으로 서버에 넘겨 운영자 JWT를 받는다. 로그인 화면과 버튼은 없다.
  - 서버는 요청의 `X-Admin-Web-Secret` 헤더가 `learnrun.operator.web-secret`과 같을 때만(상수 시간 비교) 이 요청을 받는다. 값이 비었거나 다르면 `401 OPERATOR_UNAUTHENTICATED`다. login을 소문자로 바꿔 `learnrun.operator.logins`에 있을 때만 운영자 JWT를 발급하고, 없으면 `403 OPERATOR_FORBIDDEN`이다.
  - 운영자 JWT: 기존 서명 키로 HS256, `iss=learnrun`, `token_use=operator`, `sub`=login(소문자)의 SHA-256 hex, `sid`=`operator_sessions.id`, `exp`=8시간. `token_use`가 달라 앱 access token 자리에 쓸 수 없고 그 반대도 안 된다.
  - 요청마다 `OperatorAuthenticationFilter`가 서명·만료, `operator_sessions` 폐기 여부, 허용 목록 포함 여부를 모두 본다. 허용 목록에서 빠지면 세션이 남아 있어도 다음 요청부터 401이다(FR-003).
  - 운영자 API는 `securityMatcher("/api/v1/admin/**")`인 별도 `SecurityFilterChain`(`@Order(1)`)에 둔다. `/api/v1/admin/auth/tailnet`만 permitAll이고 나머지는 `ROLE_OPERATOR`가 필요하다. 앱 chain의 `JwtAuthenticationFilter`는 이 경로에 붙지 않는다.
  - 헤더를 믿을 수 있는 근거: 어드민 웹은 `127.0.0.1:3100`에만 publish하고 tailnet에서는 `tailscale serve`로만 열린다(R1). `tailscale serve`는 클라이언트가 보낸 `Tailscale-User-*` 헤더를 지우고 자기 값을 붙인다. 운영자 API는 공개 nginx에서 404이고(R1), 서버는 공유 비밀값 없이는 로그인을 받지 않는다. docker 네트워크 안의 다른 컨테이너가 어드민 웹 포트에 헤더를 위조해 보낼 수는 있으므로, 그 네트워크에는 신뢰하는 컨테이너만 둔다.
  - 로컬 개발: tailscale이 없으므로 `NODE_ENV`가 production이 아닐 때만 env `ADMIN_DEV_OPERATOR_LOGIN`을 헤더 대신 쓴다.
  - 본인 계정 조치 금지: 운영자와 앱 계정을 이을 식별자가 없어 두지 않는다(spec FR-024). 운영자 세션은 앱 세션과 별개라 조치가 운영 세션을 끊지 않는다.
  - **010과의 관계**: 010 research R11·tasks T057은 앱 Google 로그인 계정(앱 access token)에 `ROLE_OPERATOR`를 붙여 `/api/v1/admin/feedback/**`를 보호하는 초안이다. 016 chain이 `/api/v1/admin/**` 전체를 잡으므로 둘이 같이 있을 수 없다. 010 US4는 따로 인증 설정(T057 `OperatorAuthorityConfig`)을 만들지 않고 016 운영자 JWT·`AdminSecurityConfig`·`AdminAuditService`를 쓴다. 이렇게 되면 010 T052의 "`ROLE_OPERATOR` 없으면 403"은 "운영자 토큰 없음·앱 토큰이면 401 `OPERATOR_UNAUTHENTICATED`"로 바뀐다. 010 문서는 010 담당이 고친다(016 T045). 010 운영 API도 공개 nginx에서 막히므로 tailnet의 어드민 웹 화면으로만 쓴다. 허용 목록 설정 이름도 `operator.subjects`에서 `operator.logins`로 바뀐다.
- **Rationale**: tailnet 가입이 이미 사람별 관문이라 Google 로그인을 한 번 더 받으면 OAuth 원본 등록, subject 확인 같은 준비만 늘고 막는 위협은 같다. tailnet 로그인 이메일로 사람별 감사 이력이 남고, 새 비밀번호 저장소도 생기지 않는다. 앱 가입 여부와 관계없이 허용 목록만으로 운영자를 정한다(FR-006).
- **Alternatives considered**: 처음 구현한 Google ID token 로그인(001 P9 Web client)은 동작하지만 운영자마다 Google subject를 따로 확인해야 하고 Google Cloud 원본 설정이 필요했다. 서버가 어드민 웹이 넘긴 login을 그냥 믿는 방법은 공유 비밀값으로 막았다. 아이디·비밀번호는 비밀번호 저장과 무차별 대입 방어가 새로 필요하다. 정적 API key만 쓰면 사람별 이력이 남지 않는다.

## R3. 어드민 웹 세션: httpOnly 쿠키, Next 서버에서만 API 호출

- **Decision**: 어드민 웹은 운영자 JWT를 `lr_admin` 쿠키(httpOnly, Secure, SameSite=Strict, Path=/admin, Max-Age 8시간)에만 둔다. Server Component와 Route Handler가 쿠키를 읽어 `Authorization: Bearer`로 서버를 부른다. 서버가 401을 주면 쿠키를 지우고 `/admin/login?expired=1`(다시 들어가기 안내)로 보낸다. 조치(POST)는 Server Action으로 보내 Next의 origin 검사를 받는다. `tailscale serve`가 앱에 넘기는 `Host`가 `127.0.0.1:3100`일 수 있어 브라우저 `Origin`(`https://k15e104.tail27f35d.ts.net`)과 어긋나면 모든 Server Action이 거절된다. 그래서 `next.config.ts`의 `experimental.serverActions.allowedOrigins`에 env `ADMIN_ALLOWED_ORIGIN`(tailnet 호스트)만 넣고, 검사를 끄지 않는다. 같은 이유로 로그아웃(`DELETE /admin/api/session`)도 `Origin`이 이 값과 같은지 직접 확인한다. 로그인(`GET`)은 요청한 사람 자신의 tailnet 신원으로만 세션을 만들므로 다른 사이트에서 열려도 해가 없어 막지 않는다.
- **Rationale**: 토큰이 브라우저 JS에 닿지 않고, 운영자 API 주소도 브라우저에 나가지 않는다(R1). SameSite=Strict와 Server Action origin 검사로 CSRF를 막는다.
- **Alternatives considered**: 브라우저에서 바로 운영자 API를 부르는 SPA 방식은 공개 nginx에서 막은 경로를 tailnet 쪽에 따로 열어야 하고 토큰을 JS가 들고 있어야 한다.

## R4. 어드민 웹 위치와 공개 웹과의 분리

- **Decision**: `web/app/(console)/admin/**` route group에 둔다. 화면 코드는 `web/features/admin/**`에 둔다. `ADMIN_CONSOLE_ENABLED=true`인 빌드·실행에서만 `/admin`이 열리고, 아니면 `web/proxy.ts`가 `/admin` 전체를 404로 돌린다. tailnet용 이미지는 `web/Dockerfile`(Next `output: "standalone"`)로 만들고 `infra/admin-web/compose.yaml`로 띄운다.
- **Rationale**: 디자인 토큰과 공용 UI를 공개 웹과 같이 쓴다(web README의 `(console)` 예시와 같다). 공개 웹을 나중에 배포해도 env 하나로 어드민이 꺼진다.
- **Alternatives considered**: `admin-web/` 새 앱은 토큰·공용 UI를 복사해야 한다.
- **주의**: `web/AGENTS.md`대로 Next 16 문서(`node_modules/next/dist/docs/`)를 먼저 읽고 쓴다. Next 16에서 `middleware`는 `proxy`로 바뀌었다.

## R5. 감사 로그: 같은 트랜잭션에 append-only 기록

- **Decision**: `admin_audit_log` 표에 추가만 한다. 유저 상세 조회와 조치는 결과를 만드는 트랜잭션 안에서 감사 행을 먼저 쓰고, 쓰지 못하면 전체가 실패한다(FR-025). 조치 실패는 별도 트랜잭션(`REQUIRES_NEW`)으로 `FAILED` 행을 남긴다. 검색은 `SEARCH` 종류로 검색 사실만 남기고 검색어는 남기지 않는다(FR-010). `target_user_id`는 FK를 걸지 않아 유저가 지워져도 행이 남는다(FR-026). DB 권한 분리 대신 애플리케이션에 수정·삭제 경로를 만들지 않고, 1년 지난 행은 기존 `SchedulingConfig` 아래 일일 job으로 지운다.
- **Rationale**: 기록 없는 열람을 0건으로 만드는 가장 단순한 방법이다.
- **Alternatives considered**: 로그(Loki)에만 남기면 보관 기간이 14일이고 지워질 수 있다.

## R6. 유저 조치는 기존 서비스를 그대로 쓴다

- **Decision**:
  - 세션 강제 만료: `SessionService.revokeAll(userId, now)`. access token은 요청마다 `auth_sessions`를 확인하므로(`AccountSessionReader`) 바로 무효가 된다.
  - 탈퇴 처리: `AccountDeletionService`에 `requestByOperator(userId)`를 더한다. challenge 확인만 빼고 `confirm`과 같은 상태 전환·`RETENTION`·`revokeAll`·`AccountDeletionRequested` 이벤트를 쓴다. 두 경로가 같은 private 메서드를 쓰게 정리한다. 상태 전환은 지금 코드처럼 조건부 UPDATE(`... WHERE id = ? AND status = 'ACTIVE'`)로 하고, 영향 행이 0이면 세션 폐기·이벤트 발행 없이 `409 ALREADY_DELETION_PENDING`이다. 먼저 읽고 쓰지 않으므로 두 운영자가 동시에 눌러도 한 요청만 1행을 바꾼다. 001 `confirm` 경로는 지금 영향 행 수를 보지 않으니 같은 메서드로 옮기면서 같이 막는다.
  - 운영자 본인 보호는 두지 않는다. 운영자를 tailnet 신원으로 정한 뒤로는 앱 계정과 이을 식별자가 없다(R2, 2026-10-28 T056으로 제거).
- **Rationale**: 탈퇴 결과가 001에서 유저가 직접 탈퇴한 것과 같아야 한다(FR-022). 친구 정리 같은 소비자도 같은 이벤트를 받는다.

## R7. 현황 지표: 012 `metrics.sql`을 그대로 실행

- **Decision**: 기본 숫자(가입자, 탈퇴 대기, 활성 유저, 달리기 수)는 `AdminDashboardService`의 SQL로 센다. 한국 시간 기준이며, 활성 유저는 `runs.started_at`을 `Asia/Seoul` 날짜로 바꿔 그 기간에 들어가는 유저다(spec FR-017). 012 지표는 `classpath:engagement/metrics.sql`을 `-- [SC-...]` 머리줄로 나누고 `:'from'::date`·`:'to'::date`를 바인딩 변수로 바꿔 실행한다. 기간은 최근 4주(오늘 포함 28일)다. 화면에는 SC-003-a 정시 도착 비율, SC-003-b·c·d 위반 건수, SC-004 `lift_pct`, SC-005 `continued_pct`를 보인다. 지표마다 따로 실행하고 실패하면 그 칸만 `status=ERROR`, `value=null`로 둔다(FR-019).
- **Rationale**: 012와 정의가 같아야 한다(FR-018). SQL을 복사하면 둘이 어긋난다. `EngagementMetricsSqlTest`가 이미 이 파일을 실행해 본다.
- **Alternatives considered**: Grafana PostgreSQL datasource로 같은 SQL을 돌리는 방법은 Grafana가 운영 DB 읽기 계정을 가져야 하고 감사 로그 밖에서 유저 데이터를 볼 수 있게 된다.

## R8. 관측 스택 구성과 버전

- **Decision**: `infra/observability/compose.yaml`(project `observability`)로 띄우고, `learnrun_default` 네트워크에 external로 붙는다.

| 구성 | 이미지 | 메모리 상한 | 역할 |
| --- | --- | --- | --- |
| Loki | `grafana/loki:3.5.0` | 256m | 단일 바이너리, filesystem 저장, `retention_period: 336h`(14일), compactor 삭제 |
| Alloy | `grafana/alloy:v1.9.1` | 192m | `discovery.docker`로 API 서버 컨테이너(`learnrun-server-1`, 후보 `learnrun-server-candidate`) 로그만 Loki로. level·traceId를 뽑아 level은 label, traceId는 structured metadata로. Jenkins·PostgreSQL 로그는 마스킹이 없어 수집하지 않는다(FR-011) |
| Prometheus | `prom/prometheus:v3.4.1` | 384m | `--storage.tsdb.retention.time=15d`, scrape 30초 |
| Grafana | `grafana/grafana:12.0.2` | 384m(2026-10-28 256m에서 올림) | datasource·dashboard·alert를 provisioning으로 관리, anonymous 끔, admin 비밀번호는 env |
| node-exporter | `prom/node-exporter:v1.9.1` | 64m | 호스트 CPU·메모리·디스크 |
| cAdvisor | `gcr.io/cadvisor/cadvisor:v0.52.1` | 128m | 컨테이너별 자원 |
| postgres-exporter | `quay.io/prometheuscommunity/postgres-exporter:v0.17.1` | 64m | DB 상태. 읽기 전용 `pg_monitor` 역할 계정을 쓴다 |

- scrape 대상: `server:8081/actuator/prometheus`, `node-exporter:9100`, `cadvisor:8080`, `postgres-exporter:9187`, Jenkins `100.117.255.125:8081/jenkins/prometheus/`.
- 메모리 상한 합은 약 1.3GB지만 평소 사용량은 그 절반 정도로 본다. SC-008을 넘으면 R11처럼 다른 장비로 옮긴다.
- **2026-10-27 변경**: 로그 수집은 먼저 dev에 들어온 S15P31E104-285 구성을 따른다. Alloy는 `discovery.docker`(docker socket) 대신 Docker json-file 로그 파일을 읽기 전용으로 읽고 `learnrun_service` 라벨이 붙은 컨테이너만 보낸다. 서버 로그는 `json-logs` 프로필의 한 줄 JSON이고 요청 식별자는 `requestId`(응답 `X-Request-Id`·오류 `traceId`와 같음)다. 같은 이유로 cAdvisor(privileged, docker 경로 mount)는 넣지 않는다. 버전은 dev 구성(Loki 3.7.9, Alloy 1.21.2, Grafana 13.2.4)을 따른다(tasks T051).
- **Rationale**: Promtail은 지원이 끝나 Alloy가 후속이다. Loki 단일 바이너리와 filesystem 저장이 이 규모(로그 하루 수백 MB 이하)에 맞다.
- **Alternatives considered**: ELK는 메모리가 GB 단위라 이 EC2에 못 올린다. Grafana Cloud는 로그가 외부로 나간다.

## R9. 서버 지표·로그 형식

- **Decision**:
  - `spring-boot-starter-actuator`와 `micrometer-registry-prometheus`를 추가한다. `management.server.port=8081`로 관리 포트를 따로 두고 `health,info,prometheus`만 노출한다. compose에서 8081은 publish하지 않는다(FR-016). 관리 포트 요청은 `EndpointRequest.toAnyEndpoint()` permitAll로 둔다. 8080에는 actuator가 없다.
  - `http.server.requests` 지표의 `uri` tag는 템플릿 경로라 유저 ID가 지표에 들어가지 않는다.
  - 로그 형식은 S15P31E104-285가 정했다. EC2는 JSON structured logging이고 마스킹은 `RedactingJsonMembersCustomizer`가 같은 `LogRedactor`로 한다. 처음 초안(텍스트 패턴에 `[traceId]`)은 쓰지 않는다(tasks T051).
  - 서버 이미지에 커밋을 넣는다. Dockerfile에 `ARG GIT_COMMIT` → `ENV LEARNRUN_BUILD_COMMIT`을 두고 Jenkinsfile 배포 단계가 `--build-arg GIT_COMMIT=$GIT_COMMIT`을 넘긴다.
- **Rationale**: 마스킹(001 FR)이 관측 도구에서도 유지돼야 한다(US2 시나리오 2).

## R10. 알림

- **Decision**: Grafana unified alerting을 provisioning으로 둔다. contact point는 Mattermost webhook(`$__env{MATTERMOST_WEBHOOK_URL}`, CI와 같은 채널)이다. 규칙은 세 개다.
  - `up{job="learnrun-server"} == 0`이 5분
  - 5xx 비율 > 5%가 5분(요청 수가 분당 10건 미만이면 계산하지 않는다)
  - 루트 파일시스템 사용률 ≥ 85%가 10분
  - 회복 알림을 켜고, 반복 알림은 4시간 간격이다.
- **Rationale**: SC-007(10분 안 알림)을 맞추는 가장 단순한 구성이다. 팀이 이미 CI 알림을 Mattermost로 받는다.

## R11. 자원이 모자라면

- **Decision**: 처음에는 EC2 한 대에 둔다. Jenkins 빌드 중 남은 메모리가 1GB 아래로 떨어지는 시간이 하루 10분을 넘으면(SC-008, watchdog 로그로 확인) Loki·Prometheus·Grafana를 다른 tailnet 장비로 옮긴다. EC2에는 Alloy·exporter만 남기고 원격 Loki·Prometheus(remote_write)로 보낸다. compose를 `collect`(Alloy·exporter)와 `store`(Loki·Prometheus·Grafana) 두 profile로 나눠 두면 옮길 때 설정을 거의 바꾸지 않는다.

## R12. 010 문서를 016 운영자 인증에 맞추는 제안(T045, 2026-10-28)

010 코드는 이미 016 인증을 쓴다. `/api/v1/admin/feedback/**`는 016 `AdminSecurityConfig`(`@Order(1)`, `/api/v1/admin/**`)가 잡고, `FeedbackSettingsController`·`FeedbackReviewService`는 `AuthenticatedOperator.subjectHash()`를 수행자 해시로 쓴다. `OperatorAuthorityIntegrationTest`·`FeedbackOperatorFixture`도 `learnrun.operator.logins`(`operator@example.com`)로 바뀌어 있다. 남은 것은 010 문서가 아직 R2 이전 방식(Google 로그인, `learnrun.operator.subjects`)을 적고 있는 부분이다. 010 담당이 아래처럼 고치고 MR 링크를 tasks T045 줄에 적는다. 016 쪽에서는 010 파일을 고치지 않는다.

| 010 파일 | 지금 | 바꿀 내용 |
| --- | --- | --- |
| research.md R11 Decision | "016의 Google 로그인·독립 운영자 세션·`learnrun.operator.subjects` 허용 목록·`ROLE_OPERATOR`를 재사용한다" | "016의 tailnet 로그인(`POST /api/v1/admin/auth/tailnet`, 016 research R2)으로 받은 운영자 JWT(`token_use=operator`, 8시간)·`learnrun.operator.logins` 허용 목록·`ROLE_OPERATOR`를 재사용한다. 경로는 016 `AdminSecurityConfig`가 잡으므로 010은 인증 설정을 따로 두지 않는다" |
| research.md R11 Alternatives | (판정·감춤 이력) "수행자 해시" | "수행자 해시는 tailnet login(소문자)의 SHA-256 hex(016 `operator_sessions.subject_hash`와 같은 값)"를 덧붙인다 |
| tasks.md T052 | 이미 "016 계약에 따라 401" | 그대로 둔다. 필요하면 "앱 토큰·토큰 없음 401 `OPERATOR_UNAUTHENTICATED`"로 오류 코드를 적는다 |
| tasks.md T057 | "016의 독립 운영자 세션·`learnrun.operator.subjects`·`ROLE_OPERATOR`를 재사용" | "`learnrun.operator.subjects`" → "`learnrun.operator.logins`(016 T054)". 완료 task라 문구만 고치고 체크는 그대로 둔다 |
| tasks.md 202행 근처 메모 | "016의 독립 운영자 세션과 허용 목록을 재사용" | 그대로 두거나 "(016 research R2, tailnet 신원)"을 덧붙인다 |
| contracts/openapi.yaml `info.description` | "운영자 경로는 ROLE_OPERATOR만 접근한다" | "운영자 경로(`/admin/feedback/**`)는 016 운영자 토큰(016 contracts `operatorAuth`)만 받는다. 앱 access token이면 401 `OPERATOR_UNAUTHENTICATED`" |
| contracts/openapi.yaml `/admin/feedback/*` 세 경로 | 전역 `security: bearerAuth`(앱 토큰)를 그대로 받음 | 각 operation에 `security: [{operatorAuth: []}]`를 두고 `components.securitySchemes`에 `operatorAuth: {type: http, scheme: bearer, bearerFormat: JWT, description: 'token_use=operator, 8시간(016)'}`를 더한다 |
| quickstart.md "US4 서버 자동 검증과 운영자 설정" | "`/api/v1/admin/auth/google`로 발급", "`learnrun.operator.subjects`·`LEARNRUN_OPERATOR_SUBJECTS`·`<Google-subject>`", "원문 subject 대신 SHA-256" | "016 어드민 웹이 tailnet 신원으로 `/api/v1/admin/auth/tailnet`에서 받은 운영자 토큰", "`learnrun.operator.logins`·`LEARNRUN_OPERATOR_LOGINS=<tailnet login 이메일>`(서버와 어드민 웹은 `LEARNRUN_OPERATOR_WEB_SECRET`=`ADMIN_WEB_SECRET` 공유 비밀값도 필요)", "원문 login 대신 SHA-256" |

- 운영 경로: 010 운영 API는 공개 nginx에서 404이고 운영자 토큰은 어드민 웹 쿠키(`lr_admin`, httpOnly)에만 있다. 지금 어드민 웹에는 010 화면이 없어서, 운영자가 010 기능(일시 중지·표본·판정)을 쓰려면 어드민 웹에 화면을 더하거나(010 또는 016 후속 task) EC2 안에서 공유 비밀값으로 `/api/v1/admin/auth/tailnet`을 직접 불러 토큰을 받아야 한다. 뒤의 방법은 tailnet 신원 확인을 건너뛰므로 운영 절차로 두지 않는 것을 권한다. 010 담당과 어느 쪽으로 할지 정한다.
- 개발 DB의 `feedback_settings_history` 등에 R2 이전(Google subject 해시)으로 남은 수행자 해시는 tailnet login 해시와 이어지지 않는다. 개발 데이터라 그대로 둔다.
