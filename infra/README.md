# EC2 개발 서버 (learn-run.run, k15e104.p.ssafy.io)

설정은 이 폴더에서 고치고 커밋한다. 서버에서는 `/home/ubuntu/workspace/S15P31E104`에서 `git pull`만 하고, 직접 고치는 건 env 파일뿐이다.

| 구성 | 설치 | 위치 |
| --- | --- | --- |
| nginx | 호스트(apt) | `nginx/learnrun-http.conf`(80, 두 도메인)·`nginx/learnrun.conf`(443, SSAFY 주소)·`nginx/learnrun-domain.conf`(443, learn-run.run) → `/etc/nginx/sites-enabled/` 심볼릭 링크 |
| Tailscale | 호스트(apt) | 호스트 이름 `k15e104`(`k15e104.tail27f35d.ts.net`) |
| Jenkins | Docker | `jenkins/` (host network, Tailscale IP:8081에서만 listen. UI는 tailnet에서 `http://k15e104:8081/jenkins/`, 공개는 nginx의 webhook 경로만) |
| PostgreSQL 16 + API 서버 | Docker | `dev-server/` (API 127.0.0.1:8080 → 공개 `/api/`, PostgreSQL은 tailnet에서 `k15e104:5432`) |
| 로그·지표·알림(Loki·Alloy·Grafana·Prometheus·exporter) | Docker | `observability/` (Grafana만 tailnet에서 `http://k15e104:3001/`, 나머지는 포트를 열지 않음) |
| 어드민 웹(016) | Docker + `tailscale serve` | `admin-web/` (127.0.0.1:3100에만 publish, tailnet에서 `https://k15e104.tail27f35d.ts.net/admin`) |

- Jenkins 플러그인은 `jenkins/plugins.txt`에서 관리한다. job 화면의 Stage View와 빌드 화면의 Pipeline Graph로 단계별 진행을 보고, Android lint·컴파일 경고는 빌드 화면의 Warnings에 모인다. 지표는 tailnet에서 `http://k15e104:8081/jenkins/prometheus/`로 본다.
- 도메인은 두 개다(2026-10-27). 둘 다 같은 EC2(`13.125.35.141`)를 가리킨다.
  - `learn-run.run`: 가비아에서 산 서비스 도메인. 앱 API(`https://learn-run.run/api/v1/`)와 친구 공유 링크(`/f/`)가 쓴다. `www.learn-run.run`은 apex로 301. DNS는 가비아 DNS 관리에서 `@`·`www` A 레코드로 둔다.
  - `k15e104.p.ssafy.io`: SSAFY 주소. SSH, GitLab webhook(`/jenkins/project/`), Mattermost 알림 GIF(`/static/ci/`)가 쓴다. `/api/`도 그대로 열어 둔다.
- SSH는 SSAFY가 준 주소(`ssh K15E104`, `k15e104.p.ssafy.io:22`)로 접속한다.
- Tailscale은 관리 콘솔 전용이다. Jenkins UI, PostgreSQL, 앞으로 붙일 Redis·Grafana는 tailnet에서만 열고 공개 nginx에 올리지 않는다.
- 공개는 nginx(80·443)의 `/api/`, GitLab webhook 경로(`/jenkins/project/`, POST만), dev 빌드 APK 다운로드(`learn-run.run/download/`), 정적 랜딩 페이지(`learn-run.run/`와 그림 경로 `/landing/`, 파일은 `nginx/static/landing/`)뿐이다. 랜딩은 정적 파일이라 `git pull` 뒤 바로 바뀌고, nginx 설정을 바꿨을 때만 reload한다.
- ufw: 기본 차단(`default deny incoming`)에 공개 인터페이스는 22·80·443, `tailscale0`은 전부 허용한다. Jenkins는 ufw와 별개로 Tailscale IP에만 listen한다.
- Docker가 publish한 포트는 ufw를 거치지 않는다. 그래서 기본 publish 주소를 `127.0.0.1`로 두고(`/etc/docker/daemon.json`의 `"ip"`), 관리 포트는 Tailscale IP(`100.117.255.125`)에만 publish한다. 부팅 때 그 IP가 먼저 있어야 하므로 Docker는 tailscaled 다음에 뜬다(`systemd/docker-after-tailscale.conf`).
- 서버에서만 만드는 파일: `jenkins/jenkins.env`, `dev-server/server.env`, `observability/observability.env`, `observability/postgres-exporter.env`, `admin-web/admin-web.env`. 각 `.example`을 복사해 채운다.

## 보안 경계

- MR 빌드는 소스 브랜치의 Jenkinsfile·Gradle 스크립트를 그대로 실행한다. Jenkins 컨테이너에는 Testcontainers와 배포에 쓰는 호스트 Docker socket, 개발 서버 env(`/srv/learnrun-env`, 읽기 전용), Jenkins credential이 있어서 MR 빌드에서도 호스트 root 권한과 이 비밀값에 닿을 수 있다.
- 그래서 빌드는 private 저장소의 `dev` 대상 MR(프로젝트 멤버의 코드)만 돈다. 외부 기여나 fork MR을 받게 되면 빌드용 agent를 따로 두고 Docker socket과 비밀값을 controller에만 남겨야 한다.
- 개발 서버 비밀값(DB 비밀번호, JWT 서명 키)은 운영 값이 아니다. 운영 서버를 따로 만들 때는 이 Jenkins와 공유하지 않는다.

## 처음 한 번

```bash
mkdir -p ~/workspace && git clone https://lab.ssafy.com/s15-final/S15P31E104.git /home/ubuntu/workspace/S15P31E104
cd /home/ubuntu/workspace/S15P31E104/infra

# Docker 기본 publish 주소, tailscaled 다음에 Docker 기동, ufw
echo '{"ip": "127.0.0.1", "log-driver": "json-file", "log-opts": {"max-size": "20m", "max-file": "3"}}' | sudo tee /etc/docker/daemon.json
sudo mkdir -p /etc/systemd/system/docker.service.d
sudo ln -sf /home/ubuntu/workspace/S15P31E104/infra/systemd/docker-after-tailscale.conf /etc/systemd/system/docker.service.d/after-tailscale.conf
sudo systemctl daemon-reload && sudo systemctl restart docker
sudo ufw default deny incoming
sudo ufw allow 22/tcp && # nginx가 clone 안의 Mattermost 알림 GIF(nginx/static/ci/)를 읽게 한다. /home/ubuntu는 750이라 그룹으로만 연다.
sudo usermod -aG ubuntu www-data && sudo systemctl restart nginx
sudo ufw allow 80/tcp && sudo ufw allow 443/tcp && sudo ufw allow in on tailscale0
sudo ufw enable && sudo ufw status verbose

# 개발 서버 env, Jenkins env 채우기
cp dev-server/server.env.example dev-server/server.env
cp jenkins/jenkins.env.example jenkins/jenkins.env
# jenkins.env의 GITLAB_WEBHOOK_SECRET이 비어 있으면 Jenkins가 뜨지 않는다(webhook 인증이 꺼지는 걸 막는다).

# nginx 80번(인증서 없이 뜬다) → 인증서 → 443번
sudo mkdir -p /var/www/certbot
sudo rm -f /etc/nginx/sites-enabled/default
sudo ln -sf /home/ubuntu/workspace/S15P31E104/infra/nginx/learnrun-http.conf /etc/nginx/sites-enabled/learnrun-http
sudo nginx -t && sudo systemctl reload nginx
sudo certbot certonly --webroot -w /var/www/certbot -d k15e104.p.ssafy.io
sudo ln -sf /home/ubuntu/workspace/S15P31E104/infra/nginx/learnrun.conf /etc/nginx/sites-enabled/learnrun
sudo nginx -t && sudo systemctl reload nginx

# 서비스 도메인 learn-run.run(가비아 DNS A 레코드가 EC2를 가리킨 뒤). 80번은 위 learnrun-http.conf가 같이 받는다.
sudo certbot certonly --webroot -w /var/www/certbot -d learn-run.run -d www.learn-run.run
sudo ln -sf /home/ubuntu/workspace/S15P31E104/infra/nginx/learnrun-domain.conf /etc/nginx/sites-enabled/learnrun-domain
sudo nginx -t && sudo systemctl reload nginx

# Jenkins
cd jenkins && docker compose up -d --build
```

인증서 갱신은 certbot 패키지의 systemd timer가 같은 webroot로 한다. 갱신 뒤 nginx reload는 `/etc/letsencrypt/renewal-hooks/deploy/`에 `systemctl reload nginx` 스크립트를 둔다.

## dev 빌드 APK 다운로드

dev push 빌드가 성공하면 Jenkinsfile `collectApk`·`publishApk`가 APK를 호스트 `/srv/learnrun/apk/builds/<빌드 번호>/`에 올리고 `latest` 링크를 바꾼다. nginx가 이 폴더를 `https://learn-run.run/download/`로 공개한다. 링크만 알면 누구나 받는다(2026-11-09 결정).

| 주소 | 내용 |
| --- | --- |
| `/download/latest/learnrun-app.apk` | 앱, 개발 서버(server flavor) |
| `/download/latest/learnrun-wear.apk` | 워치, 개발 서버 |
| `/download/latest/learnrun-app-fake.apk`, `learnrun-wear-fake.apk` | fake flavor. 그 빌드에서 앱·워치 모듈이 범위에 들지 않아 만들지 않았으면 이전 빌드의 것을 이어 받는다(`build.txt`의 `from previous build`) |
| `/download/latest/build.txt` | 빌드 번호·커밋·빌드 시각(KST) |
| `/download/builds/` | 최근 5개 빌드 |

- Android가 바뀌지 않은 dev push는 APK를 만들지 않아 `latest`가 그대로다.
- 올리기가 실패해도 빌드 결과는 성공으로 두고 Android 단계만 UNSTABLE로 표시한다.

처음 한 번(서버):

```bash
sudo install -d -o 1000 -g 1000 -m 755 /srv/learnrun/apk   # Jenkins 컨테이너 사용자(uid 1000)가 쓴다
cd /home/ubuntu/workspace/S15P31E104/infra/jenkins && docker compose up -d   # 새 mount 반영. 도는 빌드가 없을 때
sudo nginx -t && sudo systemctl reload nginx
```

## DEM 고도 타일(009)

`POST /api/v1/elevation:lookup`이 읽는 Copernicus DEM GLO-30 타일은 저장소에 넣지 않고 호스트 `/srv/learnrun/dem`에 받아 둔다. API 컨테이너는 이 폴더를 `/data/dem`에 읽기 전용으로 마운트하고 `LEARNRUN_ELEVATION_TILE_DIR=/data/dem`으로 읽는다(`dev-server/compose.yaml`, `deploy.sh` 후보 컨테이너도 같다). 다른 곳에 두려면 compose·`deploy.sh`를 띄우는 셸에 `LEARNRUN_DEM_DIR`를 준다.

- 범위: 위도 N33~N38, 경도 E124~E131 타일(1°×1°, 이름은 남서쪽 모서리). 바다만 있는 타일은 원본에 없어(404) 받지 않는다. 받은 타일 안의 바다 칸은 0m로 나온다.
- 크기: 타일 하나 수 MB~약 50MB. 육지가 많은 타일만 커서 전체 1~2GB 정도다.
- 현재 개발 서버: 2026-11-03 기준 `/srv/learnrun/dem`에 35개(733MB)가 있다. 범위 안 나머지 13개는 원본에 없는(404) 바다 타일이고, 기동 로그도 "DEM 타일 35개를 색인했어요"다.
- 받기: 이미 있는 파일은 건너뛰고, 끝나면 받은 개수와 폴더 크기를 찍는다. 다 받은 뒤 서버를 다시 띄워야 색인한다(색인은 기동 때 한 번).

```bash
sudo mkdir -p /srv/learnrun/dem && sudo chown ubuntu: /srv/learnrun/dem
/home/ubuntu/workspace/S15P31E104/infra/dev-server/fetch-dem.sh /srv/learnrun/dem
cd /home/ubuntu/workspace/S15P31E104/infra/dev-server && docker compose -p learnrun up -d --force-recreate server
docker logs learnrun-server-1 2>&1 | grep 'DEM 타일'   # "DEM 타일 N개를 색인했어요"
```

- 라이선스: Copernicus DEM GLO-30은 무료·상업 이용이 가능하지만 출처 표기가 필요하다. 앱 정보 화면 등에 "© DLR e.V. 2010-2014 and © Airbus Defence and Space GmbH 2014-2018 provided under COPERNICUS by the European Union and ESA; all rights reserved"를 넣는다.

## GitLab 연결

- Webhook: `https://k15e104.p.ssafy.io/jenkins/project/learnrun`, Secret token은 `jenkins.env`의 `GITLAB_WEBHOOK_SECRET`, Push events(`dev`)·Merge request events를 켠다.
- 상태 이름은 `jenkins/build`다. 프로젝트 설정 "Pipelines must succeed"는 켜지 않는다(2026-10-26 결정). 머지 전에 이 상태가 성공인지 확인한다.

## Jenkins 설정 바꾸기

- `jenkins/casc/casc.yaml`(job·trigger·credential): 서버에서 `git pull` 뒤 재시작 없이 반영한다. 돌고 있는 빌드는 끊기지 않는다.
  - credential 값은 `jenkins.env`에서 읽는다. `jenkins.env`에 값을 새로 넣거나 바꾸면 컨테이너를 다시 만들어야(`docker compose up -d`) 환경 변수가 들어간다. reload만으로는 안 된다. 순서는 아래 이미지 재생성과 같이 quietDown부터 한다.

```bash
P=$(grep ^JENKINS_ADMIN_PASSWORD= jenkins/jenkins.env | cut -d= -f2-)
C=$(curl -s -u admin:$P -c /tmp/jc http://100.117.255.125:8081/jenkins/crumbIssuer/api/json | python3 -c 'import json,sys;d=json.load(sys.stdin);print(d["crumbRequestField"]+":"+d["crumb"])')
curl -s -u admin:$P -b /tmp/jc -H "$C" -X POST http://100.117.255.125:8081/jenkins/configuration-as-code/reload
```

- Android 빌드는 노트북 agent `android-laptop`(Docker)이 붙어 있으면 거기서 돈다. 띄우는 법과 끄는 법은 `jenkins/agent/README.md`.
- `jenkins/plugins.txt`·`jenkins/Dockerfile`·`jenkins/compose.yaml`: 이미지를 다시 만들어야 한다. 먼저 `/jenkins/quietDown`(POST)으로 새 빌드 시작을 멈추고, 돌던 빌드가 끝나면 `cd jenkins && docker compose up -d --build`. 대기열은 재시작 뒤에도 남는다.
  - quietDown 중에 executor를 기다리던 빌드는 재시작 뒤 이어서 돈다. 이 빌드는 처음 시작할 때 읽은 Jenkinsfile과 체크아웃을 그대로 써서, 그사이 Jenkinsfile이 바뀌었으면 옛 방식으로 돈다(2026-10-28 병렬 빌드가 다시 돌아 OOM). 재시작 전에 Jenkins 화면에서 이런 빌드를 중단하고, 재시작 뒤 해당 MR에 `/jenkins`를 다시 단다.
- 플러그인을 **뺄 때**는 `plugins.txt`에서 지우는 것만으로는 안 된다. 이미 Jenkins 홈 볼륨(`/var/jenkins_home/plugins/`)에 설치돼 있어서, quietDown 뒤 `docker exec jenkins rm -rf /var/jenkins_home/plugins/<이름>.jpi /var/jenkins_home/plugins/<이름>`로 지우고 `docker compose up -d --build`로 다시 띄운다.
- `Jenkinsfile`은 항상 dev의 것을 쓴다. 머지 전에 시험하려면 Jenkins 빌드 화면의 Replay로 고친 내용을 한 번 돌려 본다.

## Jenkins 감시(infra/watchdog)

빌드를 30초마다 보고, 쓸모없거나 멈춘 빌드를 정리한다. Docker로 띄워 재부팅 뒤에도 다시 뜬다.

- 머지·닫힌 MR의 빌드, 빌드 중 새 커밋이 올라온 MR의 옛 빌드(최신 커밋으로 `/jenkins` 다시 요청), 15분 넘게 로그가 없는 빌드를 중단한다.
- 대기열에서 머지·닫힌 MR과 같은 MR의 중복 항목을 취소한다.
- 메모리 여유 1GB 미만, 디스크 85% 이상, Jenkins·GitLab 응답 오류는 상태가 바뀔 때만 남긴다.
- 기록은 `docker logs jenkins-watchdog`와 `infra/watchdog/log/watchdog.log`(커밋하지 않음)에 남는다.

```bash
cd /home/ubuntu/workspace/S15P31E104/infra/watchdog && docker compose up -d --build
```

## 로그 검색(observability)

API 서버 로그를 Grafana Explore에서 검색한다. 구성·수집기 선택 이유·마스킹 규칙·LogQL 예시는 `observability/README.md`에 있다.

- 서버 컨테이너는 `json-logs` 프로필로 한 줄 JSON 로그를 낸다. 로그는 서버의 `LogRedactor`가 수집 전에 거른다(token·생년월일·위치·경로·심박·체중, userId는 `userHash`로만).
- Alloy가 Docker json-file 로그 파일을 읽기 전용으로 읽어 `learnrun_service` 라벨이 붙은 컨테이너 로그만 Loki로 보낸다. Docker socket은 붙이지 않는다.
- Loki 보관 기간은 14일(016 research)이다.

```bash
cd /home/ubuntu/workspace/S15P31E104/infra
# 처음 한 번
# 1) userHash salt(값이 비어 있을 때만 채운다). 한 번 정하면 바꾸지 않는다(바꾸면 이전 로그와 해시가 이어지지 않는다).
grep -q '^LEARNRUN_LOG_USER_HASH_SALT=.' dev-server/server.env || {
  sed -i '/^LEARNRUN_LOG_USER_HASH_SALT=/d' dev-server/server.env
  echo "LEARNRUN_LOG_USER_HASH_SALT=$(openssl rand -hex 32)" >> dev-server/server.env
}

# 2) Grafana 관리자 비밀번호(처음 기동 때만 반영된다)
cp -n observability/observability.env.example observability/observability.env
grep -q '^GF_SECURITY_ADMIN_PASSWORD=.' observability/observability.env || \
  sed -i "s/^GF_SECURITY_ADMIN_PASSWORD=.*/GF_SECURITY_ADMIN_PASSWORD=$(openssl rand -hex 16)/" observability/observability.env

# 3) Loki·Alloy·Grafana
cd observability && docker compose up -d && docker compose ps

# 4) API 서버를 JSON 로그·수집 라벨이 붙게 다시 만든다(이 변경이 dev에 배포된 이미지여야 JSON으로 나온다).
cd ../dev-server && docker compose -p learnrun up -d server
docker inspect -f '{{index .Config.Labels "learnrun_service"}} {{.HostConfig.LogConfig.Config.labels}}' learnrun-server-1   # "server learnrun_service"
docker logs --tail=3 learnrun-server-1                                                                                      # JSON 한 줄씩
```

- 접속: tailnet 기기에서 `http://k15e104:3001/`, `admin` / `observability.env`의 비밀번호. Explore → Loki에서 `{service="server"}`.
- 공개 인터페이스로 안 열리는지: `ss -ltnp | grep 3001`이 `100.117.255.125:3001`만 보여야 한다.
- 설정을 바꾼 뒤(`git pull`): `alloy/`·`loki/`·`grafana/provisioning/`은 폴더째 붙어 있어 `docker compose restart <서비스>`로 반영한다. 이미지 버전을 바꿨으면 `docker compose up -d`.

### 지표·알림(016 US2)

같은 compose에 Prometheus·node-exporter·postgres-exporter를 더하고, Grafana에 Prometheus 데이터소스·대시보드 4개(`Learn Run` 폴더)·알림 3개를 provisioning으로 붙인다(specs/016-admin-console research R8~R10). 지표는 API 서버 관리 포트(`server:8081`, publish 안 함)와 Jenkins `/jenkins/prometheus/`에서 긁는다.

운영자는 Grafana 대신 어드민 웹 "로그"·"지표" 화면에서 본다(2026-10-28, research R13). 어드민 웹 컨테이너가 이 compose의 기본 네트워크(`learnrun-observability_default`)에 external로 붙어 `loki:3100`·`prometheus:9090`을 읽기만 한다. Loki·Prometheus는 계속 publish하지 않는다. 그래서 관측 스택을 먼저 띄우고 어드민 웹을 다시 만든다(`cd ../admin-web && docker compose --env-file admin-web.env up -d --build`). 알림 상태는 `prometheus/rules/alerts.yml`(Grafana 규칙과 같은 조건, 발송 없음)을 읽는다. Grafana는 Mattermost 알림 발송과 세부 조사용으로 남는다.

```bash
cd /home/ubuntu/workspace/S15P31E104/infra
# 1) postgres-exporter 읽기 계정. 슈퍼유저가 아니라 pg_monitor 역할만 준다.
P=$(openssl rand -hex 16)
docker exec -i learnrun-postgres-1 sh -c 'psql -U "$POSTGRES_USER" -d learnrun' <<SQL
CREATE ROLE learnrun_monitor LOGIN PASSWORD '$P';
GRANT pg_monitor TO learnrun_monitor;
SQL
cp -n observability/postgres-exporter.env.example observability/postgres-exporter.env
sed -i "s/CHANGE_ME/$P/" observability/postgres-exporter.env

# 2) 알림 webhook(Jenkins 알림과 같은 Mattermost 채널)
grep -q '^MATTERMOST_WEBHOOK_URL=.' observability/observability.env || \
  sed -i "s|^MATTERMOST_WEBHOOK_URL=.*|MATTERMOST_WEBHOOK_URL=$(grep ^MATTERMOST_WEBHOOK_URL= jenkins/jenkins.env | cut -d= -f2-)|" observability/observability.env

# 3) 띄우기. 서버 관리 포트가 열린 이미지가 dev에 배포돼 있어야 learnrun-server 지표가 모인다.
cd observability && docker compose up -d && docker compose ps
```

- 확인: Grafana → Dashboards → Learn Run에 API·Host·PostgreSQL·Logs가 있고, Alerting → Alert rules에 규칙 세 개가 있다.
- `prometheus/`·`grafana/dashboards/`도 폴더째 붙어 있어 `git pull` 뒤 `docker compose restart prometheus grafana`로 반영한다.
- Grafana는 256MB 한도에서 기동 중 두 번 OOM 재시작해(2026-10-28) 384MB로 올리고 기동 때 플러그인 설치를 껐다. 384MB에서도 평소 사용량이 83%(318MB)라 2026-10-29에 512MB로 올렸다. 반복되면 `docker inspect -f '{{.State.OOMKilled}} {{.RestartCount}}' learnrun-observability-grafana-1`로 확인한다.

#### Jenkins 지표(ufw)

Jenkins는 host network로 Tailscale IP(`100.117.255.125:8081`)에서만 듣는다. Prometheus 컨테이너가 이 주소로 보내는 연결은 `tailscale0`이 아니라 docker bridge에서 호스트로 들어오고, ufw는 공개 22·80·443과 `tailscale0`만 열어 두므로 버려진다. 그래서 Prometheus 화면에 `jenkins` target이 `context deadline exceeded`로 `down`이 된다(2026-10-28).

Prometheus가 어느 docker 네트워크(`learnrun-observability_default`, `learnrun_default`)로 나가든 걸리도록, ufw는 interface 대신 docker 내부 대역(`172.16.0.0/12`)에서 Jenkins 주소의 8081 하나만 연다. 공개 인터페이스와 다른 포트는 그대로 막힌다. Jenkins 자체는 로그인이 있어 컨테이너가 화면에 들어갈 수는 없다.

```bash
sudo ufw allow from 172.16.0.0/12 to 100.117.255.125 port 8081 proto tcp comment 'docker -> jenkins metrics'
sudo ufw status numbered | grep 8081
# 1분쯤 뒤 jenkins가 up인지
docker exec learnrun-observability-prometheus-1 wget -qO- 'http://localhost:9090/api/v1/query?query=up' \
  | grep -o '"job":"[a-z-]*"},"value":\[[^]]*\]'      # 다섯 job 모두 끝 값이 "1"
```

- docker 대역을 바꿨다면(`/etc/docker/daemon.json`의 `default-address-pools`) 규칙의 대역도 같이 바꾼다. `docker network inspect learnrun-observability_default -f '{{(index .IPAM.Config 0).Subnet}}'`로 실제 대역을 본다.
- 연결은 되는데 `403`이면 네트워크가 아니라 Jenkins prometheus 플러그인의 인증 설정(Manage Jenkins → System → Prometheus, "Enable authentication for prometheus end-point")을 본다.

## 어드민 웹(016)

운영자 콘솔이다. 컨테이너는 `127.0.0.1:3100`에만 publish하고 호스트의 `tailscale serve`가 tailnet에만 HTTPS로 연다(specs/016-admin-console research R1~R3). 로그인 화면은 없다. `tailscale serve`가 요청에 붙이는 `Tailscale-User-Login`(tailnet 로그인 이메일)을 어드민 웹이 서버 `POST /api/v1/admin/auth/tailnet`에 넘기고, 서버는 두 값을 확인한다.

- 요청 헤더 `X-Admin-Web-Secret`이 `LEARNRUN_OPERATOR_WEB_SECRET`과 같다(어드민 웹의 `ADMIN_WEB_SECRET`). 비었거나 다르면 401.
- login(소문자)이 `LEARNRUN_OPERATOR_LOGINS`(쉼표로 여러 개)에 있다. 없으면 403("운영자 권한이 없어요").

공개 nginx는 `/api/v1/admin/`을 404로 막는다. 운영자 API는 어드민 웹이 docker 네트워크(`server:8080`)로만 부른다.

### 처음 한 번

```bash
cd /home/ubuntu/workspace/S15P31E104/infra
# 1) 공유 비밀값. 서버와 어드민 웹에 같은 값을 넣는다(값을 화면에 찍지 않는다).
grep -q '^LEARNRUN_OPERATOR_WEB_SECRET=.' dev-server/server.env || {
  sed -i '/^LEARNRUN_OPERATOR_WEB_SECRET=/d' dev-server/server.env
  echo "LEARNRUN_OPERATOR_WEB_SECRET=$(openssl rand -hex 32)" >> dev-server/server.env
}
cp -n admin-web/admin-web.env.example admin-web/admin-web.env
sed -i "s|^ADMIN_WEB_SECRET=.*|ADMIN_WEB_SECRET=$(grep ^LEARNRUN_OPERATOR_WEB_SECRET= dev-server/server.env | cut -d= -f2-)|" admin-web/admin-web.env

# 2) 운영자 허용 목록. tailnet 로그인 이메일을 쉼표로 적는다(tailscale status --json | jq -r '.User[].LoginName').
#    이미 값이 있으면 건드리지 않는다. 바꿀 때는 아래 "운영자 추가·제외"를 따른다.
LOGINS='learnrun5@gmail.com'
grep -q '^LEARNRUN_OPERATOR_LOGINS=.' dev-server/server.env || {
  sed -i '/^LEARNRUN_OPERATOR_LOGINS=/d' dev-server/server.env
  echo "LEARNRUN_OPERATOR_LOGINS=$LOGINS" >> dev-server/server.env
}

# 3) 서버가 새 env를 읽게 다시 만든다(Jenkins 배포도 같은 server.env를 읽는다).
cd dev-server && docker compose -p learnrun up -d server && cd ..

# 4) 어드민 웹 이미지 빌드·기동, tailnet에만 공개
cd admin-web && docker compose --env-file admin-web.env up -d --build && cd ..
sudo tailscale serve --bg --https=443 http://127.0.0.1:3100
tailscale serve status                                    # https://k15e104.tail27f35d.ts.net → http://127.0.0.1:3100
```

- 확인: `ss -ltnp | grep 3100`이 `127.0.0.1:3100`만 보이고, `curl -s -o /dev/null -w '%{http_code}\n' https://learn-run.run/api/v1/admin/me`가 404다. tailnet 기기에서 `https://k15e104.tail27f35d.ts.net/admin`을 열면 바로 첫 화면이 나온다.
- 두 비밀값이 같은지는 값을 찍지 않고 해시로 본다: `for f in dev-server/server.env admin-web/admin-web.env; do grep -E '^(LEARNRUN_OPERATOR_WEB_SECRET|ADMIN_WEB_SECRET)=' $f | cut -d= -f2- | sha256sum; done`
- `tailscale serve` 설정은 tailscaled가 저장해 재부팅 뒤에도 남는다. 끄려면 `sudo tailscale serve --https=443 off`.

### 운영자 추가·제외, 비밀값 교체

- 추가·제외: `dev-server/server.env`의 `LEARNRUN_OPERATOR_LOGINS`를 고치고 `docker compose -p learnrun up -d server`. 목록에서 빠진 운영자는 세션이 남아 있어도 다음 요청부터 401이다.
- 비밀값 교체: 1)은 값이 있으면 건너뛰므로, 교체할 때는 아래처럼 기존 줄을 지우고 새로 만든 뒤 서버와 어드민 웹을 둘 다 다시 띄운다. 이미 발급된 운영자 세션은 그대로 쓰인다.

  ```bash
  cd /home/ubuntu/workspace/S15P31E104/infra
  sed -i '/^LEARNRUN_OPERATOR_WEB_SECRET=/d' dev-server/server.env
  echo "LEARNRUN_OPERATOR_WEB_SECRET=$(openssl rand -hex 32)" >> dev-server/server.env
  sed -i "s|^ADMIN_WEB_SECRET=.*|ADMIN_WEB_SECRET=$(grep ^LEARNRUN_OPERATOR_WEB_SECRET= dev-server/server.env | cut -d= -f2-)|" admin-web/admin-web.env
  (cd dev-server && docker compose -p learnrun up -d server)
  (cd admin-web && docker compose --env-file admin-web.env up -d)
  ```
- `web/`을 고친 뒤에는 Jenkins가 검사만 하므로 EC2에서 `git pull` 뒤 4)의 `docker compose ... up -d --build`를 다시 한다.

## 메모리 확인과 관측 스택 이전(R11)

관측 스택 메모리 상한 합은 약 1.4GB다(Loki 256m, Alloy 192m, Prometheus 384m, Grafana 512m, node-exporter 64m, postgres-exporter 64m). 어드민 웹은 256m다. 016 SC-008은 CI 빌드 중 남은 메모리가 1GB 아래로 떨어지는 시간이 하루 10분을 넘지 않는 것이다.

```bash
docker stats --no-stream --format 'table {{.Name}}\t{{.MemUsage}}\t{{.MemPerc}}'   # 각 컨테이너가 상한 안에 있는지
free -m
grep -E '서버 메모리 여유' /home/ubuntu/workspace/S15P31E104/infra/watchdog/log/watchdog.log | tail -20   # 1GB 아래로 떨어진 시각과 회복 시각
```

- Grafana Explore → Prometheus에서 최근 하루 동안 1GB 아래였던 분: `sum_over_time((node_memory_MemAvailable_bytes < bool 1073741824)[1d:30s]) / 2`
- 이 값이 며칠 이어서 10분을 넘으면 Loki·Prometheus·Grafana를 다른 tailnet 장비로 옮긴다(research R11).
  1. 새 장비에 이 저장소를 받고 `infra/observability`에서 loki·prometheus·grafana만 띄운다(`docker compose up -d loki prometheus grafana`). Grafana는 그 장비의 Tailscale IP에 publish한다(`OBS_BIND_IP`).
  2. EC2에는 alloy·node-exporter·postgres-exporter만 남긴다. Alloy의 Loki 주소를 새 장비로 바꾸고, Prometheus는 새 장비에서 EC2의 exporter·서버 관리 포트를 긁어야 하므로 그 포트들을 EC2 Tailscale IP에 publish한다(공개 인터페이스에는 열지 않는다).
  3. 데이터(Loki 14일·Prometheus 15일)는 옮기지 않고 새로 쌓는다. 옮긴 뒤 어드민 시스템 정보의 Grafana 바로가기(`LEARNRUN_ADMIN_GRAFANA_URL`)를 새 주소로 바꾼다.

## 배포와 되돌리기

`dev`에 머지되고 `server/`(또는 `shared/`)가 바뀌었으면 Jenkins가 `learnrun-server:<commit>` 이미지를 만들고 `dev-server/deploy.sh`로 올린다. 새 이미지는 먼저 후보 컨테이너(127.0.0.1:18080)로 띄워 health(`GET /api/v1/consent-documents`)를 보고, 2분 안에 안 뜨면 후보만 지우고 지금 서버는 그대로 둔다. 통과했을 때만 `current`로 바꾸고, 교체 뒤에 실패하면 `previous`로 되돌린다. 손으로 특정 버전으로 돌릴 때도 같은 스크립트를 쓴다.

- 후보도 같은 DB를 쓰므로 Flyway 마이그레이션은 후보가 먼저 적용한다. 실패한 이미지가 적용한 마이그레이션은 되돌리지 않는다.

```bash
cd /home/ubuntu/workspace/S15P31E104/infra/dev-server && ./deploy.sh <commit>
```
