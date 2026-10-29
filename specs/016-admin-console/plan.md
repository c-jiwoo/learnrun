# Implementation Plan: 내부망 전용 어드민 콘솔과 로그·지표 관측

**Branch**: `016-admin-console/spec` | **Date**: 2026-10-27 | **Spec**: [spec.md](spec.md)

**Input**: Feature specification from `/specs/016-admin-console/spec.md`

## Summary

tailnet에서만 열리는 운영자 웹(`web/`의 `(console)/admin`)과 운영자 API(`/api/v1/admin/**`), 그리고 Loki·Alloy·Prometheus·Grafana 관측 스택을 만든다. 운영자는 tailnet 신원(`tailscale serve`가 붙이는 `Tailscale-User-Login`)과 서버 허용 목록으로 운영자 JWT를 받고(research R2), 어드민 웹 서버가 httpOnly 쿠키로 들고 docker 네트워크 안에서 API를 부른다(R3). 공개 nginx는 운영자 API 경로를 404로 막는다(R1). 유저 조회와 조치는 모두 같은 트랜잭션의 감사 로그로 남기고(R5), 조치는 001의 세션·탈퇴 서비스를 그대로 쓴다(R6). 현황 지표는 012 `metrics.sql`을 그대로 실행한다(R7). 2026-10-28 변경으로 서버 로그·지표도 어드민 웹 "로그"·"지표" 화면에서 본다. 어드민 웹 서버가 관측 네트워크로 Loki·Prometheus HTTP API를 읽기만 하고, Grafana는 알림 발송용으로 남긴다(R13).

## Technical Context

**Language/Version**: 서버 Java 21 / Spring Boot 3.x(기존 `server/`), 웹 TypeScript 5 / Next.js 16.4 / React 19.3(기존 `web/`), 인프라 Docker Compose·nginx·Tailscale

**Primary Dependencies**: 서버에 `spring-boot-starter-actuator`, `micrometer-registry-prometheus`를 더한다. 웹은 새 런타임 의존성이 없다(차트는 SVG 공용 컴포넌트, R13). 관측은 Loki 3.5, Alloy 1.9, Prometheus 3.4, Grafana 12.0, node-exporter, cAdvisor, postgres-exporter(R8)

**Storage**: PostgreSQL 16(기존). 새 표 `operator_sessions`, `admin_audit_log`(data-model). Loki·Prometheus·Grafana는 각자 docker volume

**Testing**: 서버 JUnit 5 + Testcontainers/embedded PostgreSQL(`support/ApiIntegrationTest` 등), `OpenApiContractValidator.forSpec("016-admin-console")`로 계약 검사. 웹은 `pnpm lint`·`typecheck`·`format:check`·`build`(web README 기준)와, 로그·지표 조회문 조립·결과 변환 같은 순수 함수만 `pnpm test`(Node 내장 `node:test`, 새 의존성 없음)로 확인한다(R13). 인프라는 `docker compose config`, `promtool check config`, `nginx -t`, quickstart 수동 확인

**Target Platform**: EC2 Ubuntu 개발 서버(`k15e104`), 데스크톱 브라우저(1280px 이상)

**Project Type**: 기존 monorepo의 web-service(서버) + web app(웹) + infra

**Performance Goals**: 유저 검색·상세 응답 1초 안(SC-003의 30초 안 도달), 로그 수집 지연 1분 안(FR-011), 알림 10분 안(SC-007)

**Constraints**: tailnet 밖 노출 0(SC-001), 생년월일·좌표·subject 원본 노출 0(SC-005), 관측 스택 메모리 상한 합 약 1.3GB(R8, SC-008), 운영자 세션 8시간

**Scale/Scope**: 운영자 몇 명, 유저 수천 명 이하, 어드민 화면 9개(로그인, 첫 화면, 유저 목록, 유저 상세, 감사 로그, 로그, 지표, 시스템 정보, 404/권한 없음)

## Constitution Check

*GATE: Must pass before Phase 0 research. Re-check after Phase 1 design.*

헌법 1.0.0 기준으로 조사 전과 설계 후를 평가했다.

| 원칙·게이트 | 조사 전 | 설계 후 | 근거 |
| --- | --- | --- | --- |
| I. 컨텍스트 확인 | PASS | PASS | `AGENTS.md`, `CLAUDE.md`, 헌법, `docs/conventions/jira.md`, `infra/README.md`, `web/README.md`, 010 research R11, 001 인증·탈퇴 코드, 012 `metrics.sql`을 읽었다. `docs/design/screens.md`에 어드민 노드가 없음을 확인했다(Figma 시안 없이 토큰 기반, spec Assumptions). |
| II. spec·Jira 우선 | PASS | PASS | 상황 D(새 기능)로 `/speckit-specify`부터 시작했다. Jira Epic·phase 이슈는 `/speckit-tasks` 뒤 `/speckit-jira`로 만든다. |
| III. 브랜치·통합 | PASS | PASS | `origin/dev`에서 만든 `016-admin-console/spec`에서 문서만 바꾼다. |
| IV. 이름·커밋·MR 단위 | PASS | PASS | spec 브랜치 커밋은 `docs: ...`. 구현은 phase 브랜치(`016-admin-console/p1`, `u1` …)와 phase별 MR이다. |
| V. 한국 개발자의 글 | PASS | PASS | 한국어로 쓰고 식별자·경로·enum은 영어 그대로 둔다. |
| 화면 규칙(AGENTS.md) | PASS | PASS | 어드민 공용 UI(사이드바·표·배지·입력·페이지네이션)는 `DESIGN.md`에 먼저 추가하고 `web/app/globals.css` 토큰과 `web/components/ui`로 쓴다. 화면 코드에 hex·임의 크기를 쓰지 않는다. |
| 보안 경계(infra/README) | PASS | PASS | 관리 포트는 Tailscale IP 또는 127.0.0.1 + `tailscale serve`에만 연다. 공개 nginx에 새 경로를 열지 않고 오히려 막는다. 비밀값은 서버 env 파일에만 둔다. |

## Project Structure

### Documentation (this feature)

```text
specs/016-admin-console/
├── plan.md
├── research.md
├── data-model.md
├── quickstart.md
├── contracts/
│   └── openapi.yaml
├── checklists/
│   └── requirements.md
└── tasks.md             # /speckit-tasks
```

### Source Code (repository root)

```text
server/
├── build.gradle.kts                         # actuator, micrometer-registry-prometheus
├── Dockerfile                               # ARG GIT_COMMIT → LEARNRUN_BUILD_COMMIT
└── src/
    ├── main/java/com/learnrun/
    │   ├── admin/
    │   │   ├── auth/        # OperatorProperties, OperatorTokenService, OperatorSessionService,
    │   │   │                # OperatorAuthenticationFilter, AdminSecurityConfig, OperatorAuthController
    │   │   ├── audit/       # AdminAuditLog, AdminAuditService, AuditRetentionJob, AuditController
    │   │   ├── users/       # AdminUserQuery, AdminUserService, AdminUserController
    │   │   ├── dashboard/   # AdminDashboardService, MetricsSqlScript, DashboardController
    │   │   └── system/      # SystemInfoController
    │   ├── auth/            # GoogleIdentity(email 추가), GoogleIdTokenVerifier, SecurityConfig(actuator)
    │   └── profile/         # AccountDeletionService.requestByOperator
    ├── main/resources/
    │   ├── application.yml  # learnrun.operator.*, learnrun.admin.*, management.*
    │   └── db/migration/V31__admin_console.sql
    └── test/java/com/learnrun/admin/...

web/
├── Dockerfile                               # standalone 이미지
├── next.config.ts                           # output: "standalone"
├── proxy.ts                                 # ADMIN_CONSOLE_ENABLED, /admin 로그인 확인
├── app/(console)/admin/
│   ├── layout.tsx                           # 사이드바 셸
│   ├── page.tsx                             # 첫 화면
│   ├── login/page.tsx
│   ├── users/page.tsx, users/[userId]/page.tsx
│   ├── audit-logs/page.tsx
│   ├── logs/page.tsx                        # 로그 검색(R13)
│   ├── metrics/page.tsx                     # 지표·알림 상태(R13)
│   ├── system/page.tsx
│   └── api/session/route.ts                 # 로그인·로그아웃 쿠키
├── features/admin/                          # 화면 컴포넌트, 서버 API 클라이언트(admin-api.ts), server actions
│   └── observability/                       # Loki·Prometheus 서버 전용 클라이언트, LogQL 조립·결과 변환(순수 함수 + *.test.ts)
└── components/ui/                           # Table, Badge, TextField, Pagination, SidebarNav, EmptyState, LineChart 추가

infra/
├── nginx/*.conf                             # /api/v1/admin/ 404
├── admin-web/compose.yaml                    # learnrun_default + 관측 네트워크(learnrun-observability_default) external
├── observability/
│   ├── compose.yaml, observability.env.example
│   ├── loki/config.yaml, alloy/config.alloy, prometheus/prometheus.yml, prometheus/rules/alerts.yml
│   └── grafana/provisioning/{datasources,dashboards,alerting}/, grafana/dashboards/*.json
├── dev-server/compose.yaml                  # 관리 포트 8081은 publish 안 함(변경 없음 확인)
└── README.md                                # 관측·어드민 운영 절차

Jenkinsfile                                  # --build-arg GIT_COMMIT, web 빌드 단계
DESIGN.md                                    # 어드민 컴포넌트·밀도 토큰
docs/design/screens.md                       # 어드민은 시안 없음
```

**Structure Decision**: 기존 monorepo(`server/`, `web/`, `infra/`)에 더한다. 서버는 기능 package(`com.learnrun.admin`) 하나로 모으고 001 auth·profile에는 필요한 진입점만 더한다. 웹은 web README의 route group 규칙(`app/(console)`, `features/admin`)을 따른다.

## Phase 구성(tasks 기준)

| Phase | 내용 | 독립 확인 |
| --- | --- | --- |
| 1 Setup | 의존성, 설정 기본값, migration, nginx 차단, DESIGN.md 어드민 토큰 | `./gradlew test`, `nginx -t` |
| 2 Foundational | 운영자 인증(서버), 감사 로그 서비스, 어드민 웹 셸·로그인·배포 | 운영자 로그인 뒤 빈 첫 화면 |
| 3 US1 (P1) | 유저 검색·상세 + 감사 | quickstart 5-1~3 |
| 4 US2 (P2) | 관측 스택·서버 지표·알림, 어드민 웹 로그·지표 화면(2026-10-28 변경) | quickstart 6 |
| 5 US3 (P3) | 현황 지표·시스템 정보 | quickstart 5-2, 5-7 |
| 6 US4 (P3) | 세션 만료·탈퇴 처리·감사 로그 화면 | quickstart 5-4~6 |
| 7 Polish | README·Jenkins 웹 빌드·접근 경계 점검 | quickstart 4 |

US2의 관측 스택(T023~T029)은 서버 관리 포트만 필요하고 운영자 인증과 무관해서 Phase 2와 나란히 진행할 수 있다. 2026-10-28에 더한 어드민 웹 로그·지표 화면(T060~T068)은 Phase 2의 운영자 세션·셸 뒤에 한다.

## Complexity Tracking

없음. 헌법 위반이 없다.
