# EC2 개발 서버 (k15e104.p.ssafy.io)

설정은 이 폴더에서 고치고 커밋한다. 서버에서는 `/srv/S15P31E104`에서 `git pull`만 하고, 직접 고치는 건 env 파일뿐이다.

| 구성 | 설치 | 위치 |
| --- | --- | --- |
| nginx | 호스트(apt) | `nginx/learnrun-http.conf`(80)·`nginx/learnrun.conf`(443) → `/etc/nginx/sites-enabled/` 심볼릭 링크 |
| Tailscale | 호스트(apt) | 호스트 이름 `k15e104` |
| Jenkins | Docker | `jenkins/` (127.0.0.1:8081, 밖에서는 `/jenkins/`) |
| PostgreSQL 16 + API 서버 | Docker | `dev-server/` (API 127.0.0.1:8080, 밖에서는 `/api/`) |

- Docker 기본 publish 주소는 `127.0.0.1`이다(`/etc/docker/daemon.json`의 `"ip"`). Docker가 연 포트는 ufw를 거치지 않으므로 밖으로 여는 건 nginx(80·443)뿐이다.
- 서버에서만 만드는 파일: `jenkins/jenkins.env`, `dev-server/server.env`. 각 `.example`을 복사해 채운다.

## 처음 한 번

```bash
sudo git clone https://lab.ssafy.com/s15-final/S15P31E104.git /srv/S15P31E104
sudo chown -R ubuntu:ubuntu /srv/S15P31E104
cd /srv/S15P31E104/infra

# 개발 서버 env, Jenkins env 채우기
cp dev-server/server.env.example dev-server/server.env
cp jenkins/jenkins.env.example jenkins/jenkins.env

# nginx 80번(인증서 없이 뜬다) → 인증서 → 443번
sudo mkdir -p /var/www/certbot
sudo rm -f /etc/nginx/sites-enabled/default
sudo ln -sf /srv/S15P31E104/infra/nginx/learnrun-http.conf /etc/nginx/sites-enabled/learnrun-http
sudo nginx -t && sudo systemctl reload nginx
sudo certbot certonly --webroot -w /var/www/certbot -d k15e104.p.ssafy.io
sudo ln -sf /srv/S15P31E104/infra/nginx/learnrun.conf /etc/nginx/sites-enabled/learnrun
sudo nginx -t && sudo systemctl reload nginx

# Jenkins
cd jenkins && docker compose up -d --build
```

인증서 갱신은 certbot 패키지의 systemd timer가 같은 webroot로 한다. 갱신 뒤 nginx reload는 `/etc/letsencrypt/renewal-hooks/deploy/`에 `systemctl reload nginx` 스크립트를 둔다.

## GitLab 연결

- Webhook: `https://k15e104.p.ssafy.io/jenkins/project/learnrun`, Secret token은 `jenkins.env`의 `GITLAB_WEBHOOK_SECRET`, Push events(`dev`)·Merge request events를 켠다.
- 프로젝트 설정의 "Pipelines must succeed"를 켠다. 상태 이름은 `jenkins/build`다.

## 배포와 되돌리기

`dev`에 머지되고 `server/`(또는 `shared/`)가 바뀌었으면 Jenkins가 `learnrun-server:<commit>` 이미지를 만들고 `dev-server/deploy.sh`로 올린다. health(`GET /api/v1/consent-documents`)가 2분 안에 안 뜨면 이전 이미지로 되돌린다. 손으로 특정 버전으로 돌릴 때도 같은 스크립트를 쓴다.

```bash
cd /srv/S15P31E104/infra/dev-server && ./deploy.sh <commit>
```
