# 개발 서버 로그 검색 (Loki + Grafana)

EC2 개발 서버의 Spring Boot 로그를 tailnet 안의 Grafana에서 검색한다(Jira S15P31E104-285). 2026-10-28부터 운영자는 어드민 웹 "로그"·"지표" 화면(`https://k15e104.tail27f35d.ts.net/admin/logs`, 016 research R13)에서 본다. 어드민 웹 서버가 이 compose 네트워크로 Loki·Prometheus를 읽고, Grafana Explore는 세부 조사용으로 남는다.

```text
server 컨테이너 ─ stdout(한 줄 JSON, LogRedactor 적용) ─ Docker json-file
   └─ /var/lib/docker/containers/*/*-json.log ─(읽기 전용)─ Alloy ─ Loki ─ Grafana(tailnet :3001)
```

| 구성 | 이미지 | 포트 |
| --- | --- | --- |
| Loki | `grafana/loki:3.7.9` | 열지 않음(compose 네트워크 안 `loki:3100`) |
| Alloy | `grafana/alloy:v1.21.2` | 열지 않음 |
| Grafana | `grafana/grafana:13.2.4` | `100.117.255.125:3001`(Tailscale IP)에만 publish |

- Grafana·Loki는 공개 nginx에 올리지 않는다(`specs/001-foundation/research.md` 12절). Grafana는 Tailscale IP에만 publish하고, Loki는 아예 publish하지 않는다.
- Loki 데이터소스는 `grafana/provisioning/datasources/loki.yaml`로 자동 등록된다. 화면에서는 고칠 수 없다.

## 수집기: Grafana Alloy (json-file 로그 파일 읽기)

- **Promtail은 쓰지 않는다.** Loki 3.x부터 deprecated이고 지원이 끝났다(2026-03). 같은 기능은 Alloy로 옮겨졌다.
- **Docker Loki logging driver는 쓰지 않는다.** 호스트에 plugin을 깔아야 하고, Loki가 멈추면 컨테이너 로그 쓰기가 막히거나 `docker logs`가 안 보일 수 있다. `deploy.sh` 후보 컨테이너에도 같은 설정을 반복해야 한다.
- **Alloy의 Docker socket 연동(`discovery.docker`)도 쓰지 않는다.** socket은 `:ro`로 붙여도 Docker API 전체(=호스트 root)에 닿는다.
- 그래서 Alloy가 Docker json-file 로그 파일(`/var/lib/docker/containers`)을 **읽기 전용 bind mount**로 읽는다. 어느 컨테이너 로그를 보낼지는 Docker 라벨로 정한다.
  - `learnrun_service` 라벨이 있고 `--log-opt labels=learnrun_service`로 그 라벨이 로그 줄 `attrs`에 실린 컨테이너만 보낸다. 지금은 `server`(`dev-server/compose.yaml`)와 `server-candidate`(`dev-server/deploy.sh`)다.
  - PostgreSQL·Jenkins 등 라벨 없는 컨테이너 로그는 Alloy에서 버린다.
  - 읽은 위치는 `alloy-data` 볼륨에 남아 재시작해도 같은 줄을 다시 보내지 않는다.

Loki 라벨은 `service`(server·server-candidate), `stream`(stdout·stderr), `level`만 둔다. `requestId`·`userHash`는 값 종류가 많아 라벨로 두지 않고 LogQL `| json`으로 찾는다.

## 서버 로그 형식

- EC2 컨테이너는 `SPRING_PROFILES_ACTIVE=json-logs`로 뜬다(`dev-server/compose.yaml`, `deploy.sh`). 이 프로필에서 콘솔이 한 줄 JSON(Spring Boot structured logging, logstash 형식)이 된다. 로컬 개발(`local` 프로필)은 지금처럼 사람이 읽는 형식이다.
- 주요 필드: `@timestamp`, `level`, `logger_name`, `thread_name`, `message`, `stack_trace`, MDC 값(`requestId`, `userHash`).
- `requestId`: 요청마다 하나. 들어온 `X-Request-Id`가 `[A-Za-z0-9._-]{1,64}`이면 그 값을 쓰고, 아니면 서버가 만든다(32자 hex). 응답 헤더 `X-Request-Id`와 오류 응답 본문 `traceId`도 같은 값이다(`TraceIdFilter`).
- `userHash`: 인증된 요청만. userId 원문 대신 `HMAC-SHA256(salt, userId)` 앞 16자(hex)다(`UserLogContextFilter`). salt는 `server.env`의 `LEARNRUN_LOG_USER_HASH_SALT`이고, 비어 있으면 기동마다 임의 salt를 써서 재시작 뒤에는 같은 사용자도 해시가 바뀐다. salt를 바꾸면 이전 로그와 이어서 볼 수 없다.
  - 특정 사용자의 로그는 어드민 유저 상세의 "이 유저 로그 보기"로 찾는다. 서버가 같은 salt로 해시를 계산해 내려 준다(016 FR-034). salt는 로그·Grafana에 넣지 않는다.
- access 로그: 요청마다 응답 뒤 한 줄(logger `com.learnrun.access`, INFO). 메시지는 `GET /api/v1/runs/{runId} 200 12ms`이고 같은 값이 `method`·`route`·`status`·`durationMs` 필드에 있다. `route`는 매칭된 route 틀이고 handler가 없으면(인증 실패 등) `UNMATCHED`다. 원문 경로·query·본문·헤더는 남기지 않고 `/actuator/**`는 남기지 않는다(`AccessLogFilter`, 016 FR-033).

## 마스킹 규칙

로그는 **수집 전에 서버에서** 거른다. 패턴 로그(`%msg`, `%wEx`)는 `RedactingMessageConverter`·`RedactingThrowableConverter`가, JSON 로그는 `RedactingJsonMembersCustomizer`(`logging.structured.json.customizer`)가 같은 `LogRedactor`를 쓴다. JSON에서는 `message`·`stack_trace`·MDC 값 등 모든 문자열 값을 거르고, 필드 이름이 아래 키면 값 종류와 상관없이 `[REDACTED]`로 바꾼다. 규칙을 바꾸면 `LogRedactor`, `LogRedactorTest`, `LogRedactionTest`, 이 표를 같이 고친다.

| 대상 | 키·모양 | 처리 |
| --- | --- | --- |
| token·비밀값 | JWT(`eyJ….….…`), `Bearer …`, `X-Deletion-Confirmation`, `accessToken`·`refreshToken`·`idToken`·`confirmationToken`·`nonce`·`password`·`signingKey` | 값 `[REDACTED]` |
| 생년월일 | `birthDate`·`birth_date`·`dateOfBirth` | 값 `[REDACTED]` |
| 위치 | `latitude`·`longitude`·`lat`·`lng`·`lon`, 이름 없는 좌표 쌍(소수 3자리 이상 `37.566, 126.978`) | 값 `[REDACTED]` |
| 경로 | `tracking`·`routePoints`·`route`·`points`·`trackPoints`·`polyline`·`encodedPolyline`의 배열·객체 값 | 짝이 맞는 괄호까지 통째로 `"[REDACTED]"`. 닫히지 않은(잘린) 값은 끝까지 |
| 심박 | 키 이름에 `heartRate`·`heart_rate`·`bpm`이 든 것(`maxHeartRate`, `targetHeartRateMin`, `hrLimitBpm`, `heartRateSamples` 등) | 숫자·문자열·배열·객체 모두 `[REDACTED]` |
| 체중 | 키 이름에 `weight`가 든 것(`weightKg`, `currentWeightKg`, `targetWeightKg` 등) | 같음 |
| userId | MDC에 원문을 넣지 않는다 | `userHash`(HMAC 앞 16자)만 |

- 형식은 JSON(`"key": value`), `key=value`·`key: value`, Java record `toString`(`WeightRecord[weightKg=69.8]`)을 모두 본다.
- Alloy에서 한 번 더 JWT·`Bearer` 값을 지운다. JSON 로거를 거치지 않은 평문 줄(JVM 기동 실패 등)에 대비한 것이다.
- 남는 한계: 키 이름 없이 숫자만 찍힌 심박·체중(예: `"value 163"`)은 알아볼 수 없다. 코드에서 건강 값은 키와 함께 찍거나 아예 찍지 않는다. Hibernate SQL 바인딩 로그(`TRACE`)는 값이 이름 없이 찍히므로 켜지 않는다.
- 근거: 001 quickstart 1-2(생년월일 원문이 DB·로그에 없음), 014 T067(위치·경로·체중·심박 비공개), research 7절.

## 보관 기간

- Loki `retention_period: 336h`(14일)로 둔다. 016 admin-console research의 결정을 따른다.
- 수집은 016 research의 `discovery.docker`(docker socket) 대신 컨테이너 로그 파일을 읽기 전용으로 읽는다. socket은 `:ro`여도 Docker API 전체(호스트 root 권한)에 닿기 때문이다. 016 US2(지표·대시보드·알림)는 이 폴더 위에 더한다.
- 7일보다 오래된 줄은 받지 않는다(`reject_old_samples_max_age: 168h`). Alloy를 처음 띄울 때 예전 로그가 몰려 들어가지 않는다.

## 띄우기 (EC2)

`infra/README.md`의 "로그 검색(observability)" 절에 순서가 있다. 요약:

```bash
cd /home/ubuntu/workspace/S15P31E104/infra/observability
cp observability.env.example observability.env   # GF_SECURITY_ADMIN_PASSWORD 채우기
docker compose up -d
```

- `server.env`에 `LEARNRUN_LOG_USER_HASH_SALT`를 채우고, server 컨테이너를 라벨·JSON 프로필이 붙게 다시 만든다(`cd ../dev-server && docker compose -p learnrun up -d server`). 다음 `dev` 배포부터는 `deploy.sh`가 같은 설정으로 띄운다.
- 관리자 비밀번호는 `grafana-data` 볼륨이 빌 때(처음 기동)만 반영된다. 나중에 바꾸려면 `docker compose exec grafana grafana cli admin reset-admin-password '<새 비밀번호>'` 뒤 `observability.env`도 같게 고친다.

## 로컬에서 띄우기

IP와 주소만 env로 바꾼다. Linux Docker 기준이다(Docker Desktop은 `/var/lib/docker/containers`가 VM 안에 있어 `DOCKER_CONTAINERS_DIR`로 맞춰야 할 수 있다).

```bash
cd infra/observability
cp observability.env.example observability.env   # 비밀번호 채우기
OBS_BIND_IP=127.0.0.1 GRAFANA_ROOT_URL=http://localhost:3001/ docker compose up -d
# 수집 확인용 컨테이너 하나
docker run --rm --label learnrun_service=server --log-opt labels=learnrun_service alpine \
  echo '{"level":"INFO","message":"hello loki","requestId":"local-check-1"}'
```

## 확인

1. tailnet에 붙은 기기에서 `http://k15e104:3001/` → `admin` / `observability.env`의 비밀번호로 로그인.
2. Connections → Data sources에 `Loki`가 있고 Test가 성공한다.
3. Explore → Loki에서 쿼리한다.

```logql
{service="server"}                                      # 서버 로그 전체
{service="server", level="ERROR"}                       # 오류만
{service="server"} | json | requestId="<X-Request-Id>"  # 요청 하나 따라가기
{service="server"} | json | userHash="<16자 해시>"        # 한 사용자(해시)의 요청
{service="server"} | json | logger_name="com.learnrun.access" | status >= 500  # 5xx 요청만
{service=~"server.*"} |= "배포"                           # 후보 컨테이너 포함 문자열 검색
```

4. 공개 주소로는 열리지 않는지: tailnet 밖에서 `curl -m 5 http://k15e104.p.ssafy.io:3001/`이 실패해야 한다. EC2에서 `ss -ltnp | grep 3000`이 `100.117.255.125:3000`만 보여야 한다.
5. 마스킹: Explore에서 `{service="server"} |~ "eyJ|birthDate\":\"[0-9]|heartRate\":[0-9]"`가 비어 있어야 한다.
