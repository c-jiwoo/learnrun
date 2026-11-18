# Quickstart: 내부망 전용 어드민 콘솔과 관측

구현을 끝까지 확인하는 순서다. API 형식은 [contracts/openapi.yaml](contracts/openapi.yaml), 표는 [data-model.md](data-model.md)를 본다.

## 준비

- tailnet에 연결된 노트북. `tailscale status`에 `k15e104`가 보여야 한다.
- 운영자로 쓸 tailnet 계정의 로그인 이메일. `tailscale status --json | jq -r '.User[].LoginName'`으로 tailnet 계정 목록을 본다. 허용 목록 밖 계정으로 들어가면 서버 로그에는 `operator sign-in rejected loginHash=...`만 남는다.
- 서버 `infra/dev-server/server.env`에 다음을 넣는다.
  - `LEARNRUN_OPERATOR_LOGINS=<login1>,<login2>`
  - `LEARNRUN_OPERATOR_WEB_SECRET=<임의 값>`(`openssl rand -hex 32`). `infra/admin-web/admin-web.env`의 `ADMIN_WEB_SECRET`과 같은 값이다.

## 1. 로컬 서버 테스트

```bash
cd server
./gradlew spotlessCheck test --tests 'com.learnrun.admin.*'
```

- 운영자 인증: 공유 비밀값 없음·다름 401, 허용 목록 밖 계정 403, 대소문자만 다른 login 허용, 앱 access token으로 운영자 API 401, 운영자 JWT로 앱 API 401, 로그아웃 뒤 401, 허용 목록에서 뺀 뒤 401
- 감사 로그: 상세 조회 1건, 조치 성공·실패 각 1건, 감사 기록 실패 시 조치 롤백
- 조치: 세션 강제 만료 뒤 앱 refresh 401, 탈퇴 처리 뒤 `DELETION_PENDING`·`purgeAt` = 요청 + 30일, 이미 탈퇴 대기 409(본인 계정 금지는 없다. T056)
- 계약: 모든 응답이 contracts/openapi.yaml을 통과하고 `birth`, `provider`, `routePoints` 문자열이 응답에 없다

## 2. 로컬 어드민 웹

```bash
cd web
cp .env.example .env.local   # ADMIN_CONSOLE_ENABLED=true, ADMIN_API_BASE_URL=http://localhost:8080, ADMIN_ALLOWED_ORIGIN=localhost:3000, ADMIN_WEB_SECRET=<서버와 같은 값>, ADMIN_DEV_OPERATOR_LOGIN=<허용 목록의 login>
pnpm install && pnpm dev     # http://localhost:3000/admin
pnpm lint && pnpm typecheck && pnpm format:check && pnpm build
```

- `ADMIN_CONSOLE_ENABLED`를 빼고 띄우면 `/admin`이 404인지 본다.
- 쿠키 없이 `/admin/users`에 들어가면 `ADMIN_DEV_OPERATOR_LOGIN`으로 바로 들어가진다. 값을 비우면 "tailnet 계정을 확인하지 못했어요" 안내가 나온다.

## 3. 개발 서버 배포

절차와 명령은 `infra/README.md`가 원본이다. 순서만 적는다.

1. `git pull` 뒤 `sudo nginx -t && sudo systemctl reload nginx`(`/api/v1/admin/` 404 반영).
2. "로그 검색(observability)" → "지표·알림(016 US2)": `LEARNRUN_LOG_USER_HASH_SALT`, `observability.env`(Grafana 비밀번호·Mattermost webhook), `pg_monitor` 계정과 `postgres-exporter.env`, `infra/observability`에서 `docker compose up -d`(project 이름은 compose의 `learnrun-observability`. `-p`를 붙이지 않는다).
3. "Jenkins 지표(ufw)": docker 대역(`172.16.0.0/12`)에서 Jenkins 8081을 여는 ufw 규칙.
4. "어드민 웹(016)": 공유 비밀값(`LEARNRUN_OPERATOR_WEB_SECRET` = `ADMIN_WEB_SECRET`), `LEARNRUN_OPERATOR_LOGINS`, 서버 재기동, `docker compose --env-file admin-web.env up -d --build`, `sudo tailscale serve --bg --https=443 http://127.0.0.1:3100`.

## 4. 접근 경계 확인 (SC-001, SC-002)

```bash
# tailnet 밖(휴대폰 데이터 등)
curl -s -o /dev/null -w '%{http_code}\n' https://learn-run.run/api/v1/admin/me          # 404
curl -s -o /dev/null -w '%{http_code}\n' https://k15e104.p.ssafy.io/api/v1/admin/me     # 404
curl -m 5 http://13.125.35.141:3001/ ; curl -m 5 http://13.125.35.141:3100/            # 연결 안 됨

# tailnet 안
curl -s -o /dev/null -w '%{http_code}\n' https://k15e104.tail27f35d.ts.net/admin/login  # 200
```

## 5. 어드민 시나리오 (US1·US3·US4)

1. 허용 목록 밖 tailnet 계정 기기에서 `https://k15e104.tail27f35d.ts.net/admin` → "운영자 권한이 없어요".
2. 허용 목록의 tailnet 계정 기기에서 같은 주소 → 로그인 화면 없이 첫 화면 지표가 보이고, 사이드바에 tailnet 로그인 이메일이 보이고, 실패한 지표 칸만 "불러오지 못했어요"다.
3. 시험 유저 닉네임 2자로 검색 → 상세 → 생년월일·좌표가 없는지 본다.
4. 시험 유저 앱을 두 기기에서 로그인해 둔 뒤 세션 강제 만료 → 두 기기 모두 재로그인. 조치 버튼이 "Invalid Server Actions request" 없이 동작하는지(tailscale serve 뒤 origin 검사, research R3)도 여기서 본다.
5. 탈퇴 처리(사유·닉네임 입력) → 상세가 탈퇴 대기와 삭제 예정일을 보여 준다.
6. 감사 로그에서 대상 유저로 거른다 → 조회·세션 만료·탈퇴 처리가 사유와 함께 보인다.
7. 시스템 정보의 커밋이 서버 컨테이너 env `LEARNRUN_BUILD_COMMIT` 값과 같다. 이미지 태그는 `current`라 커밋이 보이지 않는다. `docker inspect learnrun-server-1 -f '{{range .Config.Env}}{{println .}}{{end}}' | grep LEARNRUN_BUILD_COMMIT`로 본다.

## 6. 관측 시나리오 (US2)

1. `http://k15e104:3001`에 Grafana 관리자 계정으로 로그인한다.
2. 앱 API의 없는 경로(예: `GET /api/v1/does-not-exist`)에 토큰 없이 요청한다. 앱 `SecurityConfig`가 열어 둔 경로 밖은 인증을 먼저 요구하므로 404가 아니라 401이 온다. 응답 `traceId`(= 응답 헤더 `X-Request-Id`)를 복사한다. Explore → Loki에서 `{service="server"} | json | requestId="<값>"`로 1분 안에 찾는다(T051).
3. 대시보드 "Learn Run / API", "Host", "PostgreSQL", "Logs"에 최근 24시간 값이 있고, Prometheus targets 다섯 개(learnrun-server·node·postgres·jenkins·prometheus)가 모두 `up`이다.
4. Alerting에서 서버 다운 규칙의 임계를 잠깐 낮추거나 `docker stop learnrun-server-1`(개발 서버, 팀에 알리고)로 Mattermost 알림과 회복 알림을 확인한다.
5. `docker stats --no-stream`에서 관측 컨테이너가 각 mem limit 안에 있다.

## 7. 어드민 웹 로그·지표 (US2 변경, 2026-10-28)

로컬(저장소 없이 화면만): `web/.env.local`의 `LOKI_URL`·`PROMETHEUS_URL`을 비워 두거나 닿지 않는 주소로 두고 `pnpm dev` → `/admin/logs`·`/admin/metrics`가 "로그 서버에 연결할 수 없어요"·"지표 서버에 연결할 수 없어요"를 보이고, `/admin/users`는 그대로 동작한다. 순수 함수는 `pnpm test`로 본다.

개발 서버(관측 스택과 어드민 웹이 떠 있을 때):

1. `docker network inspect learnrun-observability_default -f '{{range .Containers}}{{.Name}} {{end}}'`에 `admin-web-admin-web-1`이 있다. EC2에서 `ss -ltnp | grep -E ':(3100|9090)\b'`에 Loki·Prometheus가 없다(어드민 웹 `127.0.0.1:3100`만).
2. 앱 API에 일부러 404 요청을 보내고 응답 `X-Request-Id`를 복사한다. 어드민 웹 "로그"에서 그 값을 추적 ID 칸에 넣으면 1분 안에 그 요청 줄이 나오고, 줄을 펼치면 JSON 전체가 보인다.
3. 수준 ERROR, 기간 24시간으로 거른다. 100줄이 넘으면 "더 보기"로 이어진다.
4. 검색어에 `"} | line_format "x`처럼 따옴표·괄호를 넣어도 오류 없이 "조건에 맞는 로그가 없어요"이거나 그 글자가 든 줄만 나온다. 추적 ID에 공백을 넣으면 형식 안내가 나온다.
5. "지표"에서 요청/분·5xx 비율·응답 시간·CPU·메모리·디스크·DB 연결·DB 크기·수준별 로그 수 차트가 최근 24시간으로 보이고, 알림 세 개가 "정상"이다. `docker stop learnrun-server-1`(팀에 알리고) 뒤 몇 분 안에 "API 서버 응답 없음"이 대기 → 발생으로 바뀐다(Grafana 알림 수신은 6-4).
6. `docker stop learnrun-observability-loki-1` 뒤 "로그"가 "로그 서버에 연결할 수 없어요", 지표 화면의 수준별 로그 수 패널만 "불러오지 못했어요"이고 다른 패널·유저 화면은 그대로다. 다시 `docker start`.
7. 쿠키를 지우고(또는 다른 브라우저 프로필로) `/admin/logs`를 열면 tailnet 로그인부터 거친다. 운영자 허용 목록에서 빠진 계정은 로그가 보이지 않는다.
## 결과

### 2026-10-28 11:20 KST, 개발 서버(관측 스택 기동)

- `infra/observability`를 띄우고 `observability.env`·`postgres-exporter.env`(`learnrun_monitor`, `pg_monitor`)·`LEARNRUN_LOG_USER_HASH_SALT`를 채웠다. 서버를 json-logs·`learnrun_service` 라벨로 다시 띄웠다.
- Loki: `{service="server"}` 로그가 들어온다.
- Grafana: 대시보드 4개(API·Host·Logs·PostgreSQL), 알림 규칙 3개가 provisioning됐다. 첫 기동 때 메모리 한도 256MB를 넘어 한 번 OOM 재시작했고, 한도는 그대로 두기로 했다.
- Prometheus targets: learnrun-server·node·postgres·prometheus `up`, jenkins `down`(`context deadline exceeded`). 원인은 docker bridge → Tailscale IP:8081 연결을 ufw가 버리는 것이고 T058로 고쳤다. EC2에서 `infra/README.md` "Jenkins 지표(ufw)"를 적용한 뒤 다시 확인한다.
- 어드민 웹 컨테이너는 `127.0.0.1:3100`에 떠 있다. `tailscale serve` 상태, 4~6절(접근 경계·어드민 시나리오·알림 수신·`docker stats`)은 아직 확인하지 않았다(T044).

## 2026-10-29 개발 서버 실행 결과(원격)

2026-10-29 16:55~17:00 KST에 노트북(tailnet 연결)에서 원격으로 확인했다. 데이터·설정은 바꾸지 않았다. 단 5-2에서 운영자 세션이 1건 생겼다(2026-10-29 16:56 KST, 노트북 tailnet 계정). 같은 날 확인 뒤 T087로 Grafana에 `docker update --memory 512m --memory-swap 1024m`를 적용했다(6-5). 브라우저가 필요하거나 서버 컨테이너를 멈춰야 하는 항목은 실행하지 않았고 아래 "사람이 할 것"에 남긴다. 실패한 항목은 없다. 5-7의 커밋 확인 방법만 실제와 달라 T088로 본문을 고쳤다.

### 4. 접근 경계

| 항목 | 명령/방법 | 기대 | 실제 | 결과 |
| --- | --- | --- | --- | --- |
| 공개 도메인 운영자 API·화면 | `learn-run.run`·`k15e104.p.ssafy.io`에 `curl`로 `/api/v1/admin/me`(잘못된 Bearer 포함), `/admin`, `/admin/login`, `/api/v1/admin/users` | 404 | 두 도메인 모두 404 | 통과 |
| 공개 IP 포트 | `curl -m 5 http://13.125.35.141:<포트>/`, 포트 3001·3100·9090·3000·9100·8080 | 연결 안 됨 | 모두 timeout | 통과 |
| tailnet 어드민 로그인 화면 | `curl https://k15e104.tail27f35d.ts.net/admin/login` | 200 | 200 | 통과 |
| tailnet 쪽 운영자 API·내부 포트 | tailnet 주소의 `/api/v1/admin/me`, `k15e104`의 8080·3100·9090 | API 404, 포트 연결 안 됨 | 404, 세 포트 모두 연결 거부 | 통과 |

### 5. 어드민 시나리오

| 항목 | 명령/방법 | 기대 | 실제 | 결과 |
| --- | --- | --- | --- | --- |
| 5-1 허용 목록 밖 계정 | 브라우저 | "운영자 권한이 없어요" | 미실행(허용 목록 밖 tailnet 계정 기기 필요) | 미실행 |
| 5-2 허용 목록 계정 진입 | 노트북에서 쿠키 없이 `curl`로 `GET /admin` | 로그인 화면 없이 세션 발급 | `POST /admin/auth/tailnet`으로 rewrite돼 303과 `lr_admin` 쿠키를 받았다. 첫 화면 지표·사이드바 이메일은 브라우저로 봐야 한다 | 일부 통과 |
| 5-3~5-6 검색·세션 만료·탈퇴·감사 로그 | 브라우저 | 각 절 기대값 | 미실행(데이터 변경 필요) | 미실행 |
| 5-7 시스템 정보 커밋 | 서버 컨테이너 env, 이미지 태그 | 배포 커밋과 같음 | env `LEARNRUN_BUILD_COMMIT`에 커밋이 있다. 이미지 태그는 `current`라 커밋이 보이지 않아 본문의 `.Config.Image` 방법은 쓸 수 없다(T088로 고침). 화면 값과의 대조는 미실행 | 일부 확인 |

5-2를 확인하면서 노트북 tailnet 계정이 허용 목록에 있어 운영자 세션이 1건 생겼다. 쿠키는 버렸다.

### 6. 관측 시나리오

| 항목 | 명령/방법 | 기대 | 실제 | 결과 |
| --- | --- | --- | --- | --- |
| 6-1 Grafana | `curl http://k15e104:3001/api/health`, 바인드 주소 | 200, tailnet IP에만 바인드 | 200, tailnet IP에만 바인드. 관리자 로그인은 미실행 | 통과 |
| 6-2 요청 ID로 Loki 검색 | `GET https://learn-run.run/api/v1/does-not-exist`의 `X-Request-Id`로 Loki 조회 | 1분 안에 조회 | 401(앱 `SecurityConfig`가 열어 둔 경로 밖은 모두 인증을 먼저 요구하는 의도된 동작)이고 `X-Request-Id`가 붙었다. 약 30초 뒤 Loki에서 조회됐다. 본문 기대값은 T089로 고침 | 통과 |
| 6-3 Prometheus targets | Prometheus `up` 쿼리 | 다섯 개 모두 1 | postgres·jenkins·learnrun-server·prometheus·node 모두 1. 대시보드 24시간 값은 미실행 | 통과 |
| 6-4 Mattermost 알림 | `docker stop learnrun-server-1` 뒤 발생·회복 알림 | 두 알림 수신 | 미실행(서버를 멈춰야 함). 참고로 10-28 15:05~15:19 KST에 `learnrun-5xx-ratio` 규칙이 local notifier로 22번 보낸 로그가 있다. 채널 수신 여부는 확인 필요 | 미실행 |
| 6-5 메모리 | `docker stats --no-stream`, `docker inspect`의 RestartCount·OOMKilled | 각 한도 안 | 아래 표. 모두 restarts=0, OOMKilled=false | 통과 |

| 컨테이너 | 사용/한도 |
| --- | --- |
| grafana | 318/384MiB(82.8%). 이후 T087로 512m로 올려 320/512MiB(62.5%) |
| prometheus | 66/384MiB |
| loki | 83/256MiB |
| alloy | 59/192MiB |
| node-exporter | 12/64MiB |
| postgres-exporter | 9/64MiB |
| admin-web | 69/256MiB |

### 7. 어드민 웹 로그·지표

| 항목 | 명령/방법 | 기대 | 실제 | 결과 |
| --- | --- | --- | --- | --- |
| 7-1 네트워크·포트 | `docker network inspect`, `ss -ltnp`, `tailscale serve status` | admin-web이 관측 네트워크에 있고 Loki·Prometheus 포트가 밖에 없음 | admin-web이 `learnrun-observability_default`에 있다. 열린 포트는 3001(tailnet), `127.0.0.1:3100`, `127.0.0.1:8080`, 8081(tailnet)뿐이고 Loki·Prometheus 포트는 없다. `tailscale serve`는 tailnet only로 `127.0.0.1:3100` | 통과 |
| 7-2~7-4, 7-7 로그 화면·검색·재로그인 | 브라우저 | 각 절 기대값 | 미실행(운영자 브라우저 필요) | 미실행 |
| 7-5 서버 다운 알림 표시 | `docker stop learnrun-server-1` | "API 서버 응답 없음" 대기 → 발생 | 미실행(서버를 멈춰야 함) | 미실행 |
| 7-6 Loki 다운 | `docker stop learnrun-observability-loki-1` | 로그만 연결 오류, 다른 화면 그대로 | 미실행(Loki를 멈춰야 함) | 미실행 |

### 016 범위 밖

- jenkins 컨테이너가 `OOMKilled=true`다. 10-28 05:20 UTC(14:20 KST)에 재기동했고 한도는 9GiB다. 016과 관계없어 기록만 한다.

### 사람이 할 것

T044는 아래 항목이 끝나야 `[x]`로 바꾼다.

1. 브라우저(운영자): 5-1(허용 목록 밖 계정 기기), 5-2 첫 화면 지표·사이드바 이메일, 5-3~5-6(시험 유저로 검색·세션 만료·탈퇴·감사 로그), 6-1 Grafana 로그인, 6-3 대시보드 4개의 24시간 값, 7-2~7-4, 7-7.
2. 5-7: 시스템 정보 화면의 커밋을 아래 값과 대조한다.

   ```bash
   ssh K15E104 "docker inspect learnrun-server-1 -f '{{range .Config.Env}}{{println .}}{{end}}' | grep LEARNRUN_BUILD_COMMIT"
   ```

3. 6-4·7-5: 팀에 먼저 알린 뒤 서버를 멈추고, Mattermost 발생 알림과 어드민 웹 "API 서버 응답 없음" 발생을 확인한 뒤 다시 띄워 회복 알림을 본다.

   ```bash
   ssh K15E104 "docker stop learnrun-server-1"
   # 알림·화면 확인 뒤
   ssh K15E104 "docker start learnrun-server-1"
   ```

4. 7-6: Loki를 멈추고 로그 화면·지표 패널을 본 뒤 다시 띄운다.

   ```bash
   ssh K15E104 "docker stop learnrun-observability-loki-1"
   # 화면 확인 뒤
   ssh K15E104 "docker start learnrun-observability-loki-1"
   ```

5. 6-4 참고: 10-28 15:05~15:19 KST `learnrun-5xx-ratio` 알림이 Mattermost 채널에 왔는지 본다.

### 사람 확인 결과 (2026-11-03 기록)

김륜영이 운영자 브라우저와 개발 서버에서 직접 확인했고 문제가 없었다고 알려 왔다. 항목별 측정값은 따로 남기지 않았다.

| 항목 | 결과 |
| --- | --- |
| 1. 브라우저: 5-1~5-6, 6-1 Grafana 로그인, 6-3 대시보드 24시간 값, 7-2~7-4, 7-7 | 통과(사람 확인) |
| 2. 5-7 시스템 정보 화면 커밋 대조 | 통과(사람 확인) |
| 3. 6-4·7-5 서버 멈춤 발생·회복 알림, "API 서버 응답 없음" | 통과(사람 확인) |
| 4. 7-6 Loki 멈춤: 로그 화면만 연결 오류, 다른 화면 그대로 | 통과(사람 확인) |

같은 날 10:50 KST에 접근 경계·메모리를 다시 쟀다(노트북 tailnet 연결, 데이터·설정 변경 없음).

| 항목 | 결과 |
| --- | --- |
| 공개 도메인 운영자 경로(`learn-run.run`의 `/api/v1/admin/me`·`/admin`, `k15e104.p.ssafy.io`의 `/admin`·`/api/v1/admin/users`) | 모두 404, 통과 |
| tailnet `/admin/login` / tailnet `/api/v1/admin/me` | 200 / 404, 통과 |
| 공개 IP 포트 3001·3100·9090·3000·9100·8080 | 모두 timeout, 통과 |
| 메모리(`docker stats --no-stream`) | grafana 250/512MiB, prometheus 115/384MiB, loki 122/256MiB, alloy 74/192MiB, node-exporter 14/64MiB, postgres-exporter 14/64MiB, admin-web 74/256MiB. 모두 한도 안 |
| RestartCount·OOMKilled | 서버·admin-web·관측 컨테이너 모두 0·false |
