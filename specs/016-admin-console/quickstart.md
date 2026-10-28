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
- 조치: 세션 강제 만료 뒤 앱 refresh 401, 탈퇴 처리 뒤 `DELETION_PENDING`·`purgeAt` = 요청 + 30일, 본인 계정 409, 이미 탈퇴 대기 409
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

```bash
# EC2, /home/ubuntu/workspace/S15P31E104/infra
git pull
sudo nginx -t && sudo systemctl reload nginx                 # /api/v1/admin/ 차단 반영
cd observability && cp observability.env.example observability.env  # Grafana 비밀번호, Mattermost webhook, postgres-exporter DSN
docker compose -p observability up -d
cd ../admin-web && docker compose -p admin-web up -d --build
sudo tailscale serve --bg --https=443 http://127.0.0.1:3100
```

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
7. 시스템 정보의 커밋이 `docker inspect learnrun-server-1 --format '{{.Config.Image}}'`로 배포된 커밋과 같다.

## 6. 관측 시나리오 (US2)

1. `http://k15e104:3001`에 Grafana 관리자 계정으로 로그인한다.
2. 앱 API에 일부러 404 요청을 보내고 응답 `traceId`를 복사한다. Explore → Loki에서 `{container="learnrun-server-1"} | traceId="<값>"`로 1분 안에 찾는다.
3. 대시보드 "Learn Run / API", "Host", "PostgreSQL"에 최근 24시간 값이 있다.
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
