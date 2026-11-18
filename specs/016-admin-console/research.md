> 2026-11-13(S15P31E104-550): 014 친구 기능을 제거했다. 아래 친구 관련 결정·완료 작업은 당시 기록이다. 친구 탭·설정·MVP2 플래그·집계는 없어졌고, FCM 기기 등록·발송은 018 주간 리포트용 공용 push 패키지에 남긴다.

# Research: 내부망 전용 어드민 콘솔과 로그·지표 관측

spec의 요구를 지금 레포 구조(origin/dev, 2026-10-27) 위에서 어떻게 만들지 정한 기록이다. 숫자는 모두 초안 값이고 운영하면서 바꿀 수 있다.

## R1. 접근 경계: tailnet 전용 publish + `tailscale serve`

- **Decision**:
  - 어드민 웹 컨테이너는 `127.0.0.1:3100`에만 publish하고, 호스트에서 `tailscale serve --bg --https=443 http://127.0.0.1:3100`으로 tailnet에만 HTTPS로 연다. 주소는 `https://k15e104.tail27f35d.ts.net/admin`이다.
  - Grafana는 기존 Jenkins처럼 Tailscale IP에만 publish한다(`100.117.255.125:3001`). Loki·Prometheus·exporter는 publish하지 않고 docker 네트워크 안에서만 쓴다.
  - 공개 nginx 세 설정(`learnrun-http.conf`, `learnrun.conf`, `learnrun-domain.conf`)에 `location ^~ /api/v1/admin/ { return 404; }`를 `/api/`보다 먼저 둔다.
  - 어드민 웹은 브라우저가 아니라 Next 서버에서 `http://server:8080`(docker 네트워크 `learnrun_default`)으로 운영자 API를 부른다. 브라우저에는 운영자 API 주소가 나가지 않는다.
  - 2026-10-28: 어드민 웹 컨테이너는 관측 compose 기본 네트워크(`learnrun-observability_default`)에도 external로 붙어 `loki:3100`·`prometheus:9090`을 읽는다. Loki·Prometheus는 여전히 publish하지 않는다(R13).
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

- **Decision**: 기본 숫자(가입자, 탈퇴 대기, 활성 유저, 러닝 수)는 `AdminDashboardService`의 SQL로 센다. 한국 시간 기준이며, 활성 유저는 `runs.started_at`을 `Asia/Seoul` 날짜로 바꿔 그 기간에 들어가는 유저다(spec FR-017). 012 지표는 `classpath:engagement/metrics.sql`을 `-- [SC-...]` 머리줄로 나누고 `:'from'::date`·`:'to'::date`를 바인딩 변수로 바꿔 실행한다. 기간은 최근 4주(오늘 포함 28일)다. 화면에는 SC-003-a 정시 도착 비율, SC-003-b·c·d 위반 건수, SC-004 `lift_pct`, SC-005 `continued_pct`를 보인다. 지표마다 따로 실행하고 실패하면 그 칸만 `status=ERROR`, `value=null`로 둔다(FR-019).
- **Rationale**: 012와 정의가 같아야 한다(FR-018). SQL을 복사하면 둘이 어긋난다. `EngagementMetricsSqlTest`가 이미 이 파일을 실행해 본다.
- **Alternatives considered**: Grafana PostgreSQL datasource로 같은 SQL을 돌리는 방법은 Grafana가 운영 DB 읽기 계정을 가져야 하고 감사 로그 밖에서 유저 데이터를 볼 수 있게 된다.

## R8. 관측 스택 구성과 버전

- **Decision**: `infra/observability/compose.yaml`(project `observability`)로 띄우고, `learnrun_default` 네트워크에 external로 붙는다.

| 구성 | 이미지 | 메모리 상한 | 역할 |
| --- | --- | --- | --- |
| Loki | `grafana/loki:3.5.0` | 256m | 단일 바이너리, filesystem 저장, `retention_period: 336h`(14일), compactor 삭제 |
| Alloy | `grafana/alloy:v1.9.1` | 192m | `discovery.docker`로 API 서버 컨테이너(`learnrun-server-1`, 후보 `learnrun-server-candidate`) 로그만 Loki로. level·traceId를 뽑아 level은 label, traceId는 structured metadata로. Jenkins·PostgreSQL 로그는 마스킹이 없어 수집하지 않는다(FR-011) |
| Prometheus | `prom/prometheus:v3.4.1` | 384m | `--storage.tsdb.retention.time=15d`, scrape 30초 |
| Grafana | `grafana/grafana:12.0.2` | 512m(2026-10-28 256m→384m, 2026-10-29 384m→512m) | datasource·dashboard·alert를 provisioning으로 관리, anonymous 끔, admin 비밀번호는 env |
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
## R13. 로그·지표를 어드민 웹 안에서 본다(2026-10-28, US2 변경)

운영자가 Grafana에 따로 로그인하지 않고 어드민 웹 "로그"·"지표" 화면에서 본다. Grafana는 알림 발송(R10)과 세부 조사용으로 남긴다(tasks T060~T068).

- **Decision: 조회 경로**
  - 어드민 웹 Next 서버(Server Component, `import "server-only"`)만 Loki·Prometheus HTTP API를 부른다. 주소는 env `LOKI_URL`(기본 `http://loki:3100`)·`PROMETHEUS_URL`(기본 `http://prometheus:9090`)이고 `NEXT_PUBLIC_`을 붙이지 않아 브라우저 번들에 들어가지 않는다. 브라우저는 조회 결과를 그린 HTML만 받는다. 조회문(LogQL·PromQL)도 서버 코드에만 있다.
  - 쓰는 API는 읽기 전용 GET 넷이다: Loki `/loki/api/v1/query_range`(로그 줄·수준별 건수), Prometheus `/api/v1/query`·`/api/v1/query_range`(지표), `/api/v1/rules?type=alert`(알림 상태). 요청마다 10초 timeout을 둔다.
  - 네트워크: `infra/admin-web/compose.yaml`이 `learnrun_default`에 더해 관측 compose 기본 네트워크 `learnrun-observability_default`에 external로 붙는다. Loki·Prometheus 포트는 계속 publish하지 않는다. 관측 스택을 먼저 띄워야 어드민 웹이 뜬다.
  - R2의 신뢰 경계("어드민 웹 포트에 닿는 네트워크에는 신뢰하는 컨테이너만 둔다")는 관측 네트워크에도 적용된다. 관측 네트워크에는 레포가 버전을 고정한 Loki·Alloy·Grafana·Prometheus·exporter만 있다. 다른 컨테이너를 이 네트워크에 붙이지 않는다.
- **Decision: 인증·감사**
  - 로그·지표 화면은 셸(사이드바)과 별개로, 저장소를 조회하기 전에 `adminFetch("/me")`로 운영자 세션을 서버에서 확인한다. proxy는 쿠키가 있는지만 보므로 이 확인 없이 Loki를 부르면 위조 쿠키로도 로그가 보인다. 401이면 다른 화면과 같이 다시 들어가기로 보낸다(spec FR-031).
  - 감사 로그는 남기지 않는다(spec Clarifications 2026-10-28). 감사 대상은 유저 데이터 열람·조치이고, 로그는 수집 전에 마스킹되며 유저는 `userHash`(salt를 모르면 되돌릴 수 없음)로만 나온다. 감사 종류를 늘리면 migration CHECK·계약·감사 화면이 함께 바뀌는데 막는 위험이 없다.
- **Decision: 로그 조회문 조립(LogQL 주입 방지)**
  - 운영자는 조회문을 직접 쓰지 못하고 정해진 칸만 채운다. 서버가 `{service="<서비스>", level="<수준>"} [| json | requestId="..."] [|~ "(?i)<검색어>"]`를 조립한다.
  - 서비스(`server`·`server-candidate`), 수준(`ERROR`·`WARN`·`INFO`·`DEBUG`·`TRACE`)은 허용 목록 값만 받는다. `requestId`는 서버 규칙과 같은 `[A-Za-z0-9._-]{1,64}`, `userHash`는 `[0-9a-f]{16}`만 받고 아니면 조회하지 않고 형식 안내를 보인다.
  - 검색어는 200자 이하, 줄바꿈 등 제어 문자는 거절한다. 정규식 메타 문자를 escape한 뒤(대소문자 무시 `(?i)`) LogQL 문자열 규칙대로 `\`와 `"`를 escape한다. 문자열 밖으로 나갈 수 있는 문자가 없으므로 파이프·selector를 덧붙일 수 없다. 단위 테스트가 따옴표·역슬래시·`}`·`|`·백틱을 넣어 확인한다.
  - `requestId`·`userHash` 칸이 없으면 `| json`을 붙이지 않는다(JSON이 아닌 줄의 파싱 오류를 피한다). 줄의 JSON 해석은 어드민 웹 서버가 한다.
- **Decision: 기간·페이지**
  - 기간은 15분·1시간(기본)·6시간·24시간·사용자 지정(KST `datetime-local` 두 칸)이다. 시작이 지금 - 14일(Loki `retention_period`·`max_query_lookback`)보다 앞서거나 끝보다 늦으면 조회하지 않고 안내한다.
  - 최신순(`direction=backward`) 100줄씩이고 "더 보기"는 마지막 줄의 나노초 시각을 `before`로 넘겨 그 시각 전까지 다시 읽는다. Loki의 `end`는 그 시각을 포함하지 않아 같은 나노초에 찍힌 줄이 있으면 빠질 수 있다(서버 로그 시각은 밀리초라 같은 밀리초 줄이 100줄 경계에 걸릴 때만 생긴다). 운영자가 범위를 좁혀 다시 찾을 수 있어 받아들인다.
  - 화면: 표(시각 KST·수준 배지·logger·메시지), 메시지 칸의 `<details>`를 펼치면 JSON 전체. 기존 `DataTable`을 그대로 쓰고 클라이언트 JS 없이 동작한다.
- **Decision: 화면 마스킹**
  - 서버 `LogRedactor`와 Alloy가 이미 거른다. 어드민 웹은 그 앞에서 찍힌 평문 줄에 대비해 화면에 내보내기 전에 JWT 모양(`eyJ….….…`)과 `Bearer <값>`만 `[REDACTED]`로 한 번 더 바꾼다(Alloy 규칙과 같은 패턴). 그 밖의 규칙을 복사하지 않는다(원본은 `LogRedactor` 하나).
- **Decision: 지표 화면**
  - 기간은 1시간·6시간·24시간(기본)·7일이다. 보관 15일 안이다. step은 기간을 약 120칸으로 나눈 값(최소 30초 = scrape 간격)이다.
  - 패널(Grafana 대시보드 4개의 핵심): API 요청/분, 5xx 비율, 응답 시간 p50·p95 / CPU 사용률, 메모리 사용률, 루트 디스크 사용률 / PostgreSQL 연결 수, DB 크기 / 수준별 로그 수(Loki `count_over_time`). 조회문은 Grafana 대시보드 JSON과 같다. 지금 값은 각 시계열의 마지막 값을 숫자로 함께 보인다.
  - 패널마다 따로 조회하고, 하나가 실패하면 그 패널만 "불러오지 못했어요"다(FR-019·FR-032와 같은 원칙). Prometheus·Loki에 아예 닿지 못하면 화면 위에 "지표 서버에 연결할 수 없어요"·"로그 서버에 연결할 수 없어요"를 한 번 보인다.
- **Decision: 알림 상태는 Prometheus 규칙에서 읽는다**
  - Grafana 알림 규칙 세 개(R10)와 같은 조건·지속 시간을 `infra/observability/prometheus/rules/alerts.yml`에 Prometheus alerting rule로 두고 `rule_files`로 읽는다. Prometheus에는 Alertmanager를 붙이지 않아 발송은 하지 않고 상태(`inactive`·`pending`·`firing`)만 계산한다. 어드민 웹은 `/api/v1/rules?type=alert`를 읽어 "정상·대기·발생"으로 보인다. Mattermost 발송은 계속 Grafana가 한다.
  - 두 파일의 조건이 어긋나지 않게 각 파일 머리에 서로를 적고, 바꿀 때 같은 MR에서 둘 다 고친다.
- **Decision: 차트**
  - web에는 차트 라이브러리가 없다. 선 차트 하나만 필요해서 라이브러리를 더하지 않고 SVG로 그리는 `components/ui/line-chart.tsx`를 만든다. Server Component라 클라이언트 JS가 없고, 색·글자·간격은 DESIGN.md 토큰 클래스만 쓴다. 점마다 SVG `<title>`로 시각·값 툴팁을 붙이고, 2개 이상 시계열이면 범례를 둔다.
  - 계열 색: 범주형은 `primary-start` → `warning-text` → `success` 순서로 고정한다(dataviz 검증 스크립트로 색약 구분 통과). 로그 수준은 상태 색(ERROR `danger-end`, WARN `warning`, INFO `primary-start`, 그 밖 `text-disabled`)을 쓴다.
- **Decision: 메뉴·시스템 화면**
  - 사이드바: 현황·유저·감사 로그·로그·지표·시스템. 시스템 화면은 로그·지표 화면 링크를 앞에 두고, Grafana 바로가기는 "알림 설정·세부 조사용" 보조 링크로 낮춘다. 서버 `SystemInfo.grafanaUrl`은 그대로 쓴다(계약 변경 없음).
- **Decision: 테스트**
  - 조회문 조립·입력 검사·기간 계산·결과 변환·화면 마스킹은 import 없는 순수 TypeScript 모듈로 두고 Node 내장 `node:test`(Node 22.6+ type stripping)로 `pnpm test`에서 돌린다. 새 devDependency가 없다. 화면은 `pnpm build`와 로컬 확인으로 본다.
- **Rationale**: 운영자 관문이 어드민 웹 하나가 되고(운영자 세션·tailnet 신원), Grafana 관리자 계정을 운영자마다 나눠 줄 필요가 없다. 조회는 서버 쪽 고정 조회문이라 저장소를 브라우저나 tailnet에 열지 않아도 된다. 알림 상태를 Prometheus에서 읽으면 어드민 웹이 Grafana 비밀값(서비스 계정 토큰)을 들고 있지 않아도 된다.
- **Alternatives considered**: Grafana 패널을 iframe으로 넣으면 Grafana 익명 접근이나 운영자별 Grafana 로그인이 필요하다. Grafana 알림 API(`/api/prometheus/grafana/api/v1/rules`)로 상태를 읽으면 발송 기준과 같은 값이지만 서비스 계정 토큰을 만들어 어드민 웹에 넣어야 하고 Grafana가 멈추면 상태도 못 본다. Grafana 규칙을 Prometheus `ALERTS`를 보게 바꾸면 정의는 하나가 되지만 동작 중인 발송 규칙(T029)을 다시 검증해야 해서 이번에는 미룬다. uPlot·Recharts 같은 차트 라이브러리는 클라이언트 번들과 색 지정(JS 문자열 hex)이 필요하다. 브라우저가 Loki·Prometheus를 직접 부르는 방식은 두 포트를 tailnet에 열어야 하고 임의 조회를 막을 수 없다.

## R14. 유저별 수집 정보·활동·로그(2026-10-29, US5)

- **문제**: 로그 화면에 운영자 요청·배치 작업 로그만 보인다. 서버에 요청 단위 로그가 없어 `UserLogContextFilter`가 MDC에 `userHash`를 넣어도 그 요청 안에서 찍히는 줄이 거의 없다. 유저 상세는 `userHash`를 보여 주지 않아 로그 화면의 유저 해시 필터를 쓸 수 없다.
- **access 로그**: `UserLogContextFilter` 다음 순서의 `OncePerRequestFilter`(`AccessLogFilter`, logger `com.learnrun.access`)가 응답 뒤에 INFO 한 줄을 남긴다. 메시지는 `GET /api/v1/runs/{runId} 200 12ms`이고 같은 값을 logstash `StructuredArguments`로 `method`·`route`·`status`·`durationMs` 필드에 넣는다. route는 `HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE`를 쓰고 없으면 `UNMATCHED`다. 원문 경로·query·본문·헤더는 넣지 않는다. `requestId`·`userHash`는 MDC에서 온다. `/actuator/**`는 건너뛴다. Loki 라벨은 늘리지 않는다(값 종류가 많다).
- **로그 바로가기**: 서버가 `UserIdHasher`로 유저 상세 응답에 `logUserHash`를 넣는다. salt가 비어 기동마다 바뀌는 경우를 알리려고 `logUserHashStable`(boolean)을 같이 준다. 해시는 운영자에게 이미 로그 화면에서 보이는 값이라 새로 드러나는 정보는 없다.
- **유저별 로그(2026-10-29 변경)**: 유저 상세 로그 섹션은 어드민 웹 서버가 `planLogQuery({service: server, range: 24h, userHash})`를 limit 50으로 Loki에 묻는다. 상세 조회(`adminFetch`)가 운영자 세션 확인을 겸한다(FR-031). 로그 화면의 `userId` 필터는 UUID 형식 검사 뒤 `GET /admin/users/{userId}`로 `logUserHash`를 받아 userHash 조건으로 바꾼다. 해시를 따로 주는 API를 새로 만들지 않은 이유는, 유저 ID로 로그를 거르는 것도 유저 열람이라 `VIEW_USER` 감사가 그대로 맞기 때문이다. 로그 줄을 펼치면 그 줄의 userHash로 거르는 링크를 둔다.
- **수집 정보**: 상세 응답의 `collected` 배열(`kind`, `count`, `lastCollectedAt`)이다. 종류: `AUTH_SESSION`(활성 수·마지막 발급), `RUN`, `CHECK_IN`, `MEASUREMENT`, `WEIGHT_RECORD`, `FEEDBACK_REQUEST`, `FRIEND_REQUEST`(보냄+받음), `GOAL_CHANGE`, `XP_AWARD`. 기기는 `devices` 배열(`platform`, `appVersion`, `registeredAt`, `lastSeenAt`)로 따로 주고 `fcm_token`은 읽지 않는다. 상세 조회 한 번(`VIEW_USER`)에 같이 나간다.
- **타임라인**: `GET /admin/users/{userId}/activity?page=` 50건. 테이블마다 `(occurred_at, kind, summary, ref_id)`를 고르는 `UNION ALL`을 `ORDER BY occurred_at DESC, kind, sort_key LIMIT 51 OFFSET`(sort_key는 원천 행 id, 응답에는 넣지 않는다)으로 자른다. 원천: `users`(가입·탈퇴 요청), `auth_sessions`(family 첫 발급=로그인. `revoked_at`은 refresh rotation마다 찍혀 세션 폐기로 보이지 않으므로 넣지 않는다), `consent_records`(동의·철회), `runs`(시작, kind·mode), `measurement_results`, `check_ins`(runs 조인), `weight_records`(source만), `feedback_requests`(요청·상태), `friend_requests`(보냄·받음, detail에 현재 상태), `friendships`, `goal_change_reservations`(field만), `push_devices`(등록). summary에는 값 원본(체중, 통증 부위, 페이스, 좌표)을 넣지 않는다. 각 원천 테이블은 이미 `user_id` 인덱스가 있어 유저 한 명 범위에서는 따로 인덱스를 추가하지 않는다.
- **감사**: `AuditKind.VIEW_ACTIVITY` 추가. `admin_audit_log.kind` CHECK를 바꾸는 `V38__admin_audit_view_activity.sql`. 타임라인 조회는 `record`(같은 트랜잭션)로 남겨 기록이 실패하면 결과도 나가지 않는다.
- **대안**: 앱 쪽 이벤트 테이블을 새로 만들어 모든 서비스에서 쓰는 방법은 모든 spec 코드를 건드려야 해서 뺐다. DB 원천에서 읽으면 과거 기록도 바로 보인다.
