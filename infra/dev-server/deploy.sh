#!/usr/bin/env bash
# 개발 서버 배포. 새 이미지를 후보 컨테이너로 먼저 띄워 health를 보고, 통과했을 때만 current로 바꾼다(FR-028).
# 후보가 실패하면 지금 돌고 있는 서버는 건드리지 않는다.
# 한계: 후보도 같은 DB를 쓰므로 Flyway 마이그레이션은 후보가 먼저 적용한다. 실패한 이미지가 적용한 마이그레이션은 되돌리지 않는다.
# 사용: deploy.sh <이미지 tag>. Jenkinsfile의 배포 단계와 서버에서 직접 되돌릴 때 같이 쓴다.
set -euo pipefail

tag=$1
cd "$(dirname "$0")"
env_file=${LEARNRUN_ENV_FILE:-server.env}
candidate=learnrun-server-candidate
candidate_port=18080

compose() { docker compose -p learnrun -f compose.yaml "$@"; }

# 인증 없이 열려 있고 DB를 읽는 API로 기동과 DB 연결을 같이 본다.
health() {
  for _ in $(seq 1 60); do
    curl -fs -o /dev/null "http://127.0.0.1:$1/api/v1/consent-documents" && return 0
    sleep 2
  done
  return 1
}

remove_candidate() { docker rm -f "$candidate" > /dev/null 2>&1 || true; }
trap remove_candidate EXIT

# 첫 배포면 PostgreSQL부터 띄운다.
compose up -d --wait postgres

remove_candidate
# DB 주소는 compose.yaml의 server와 같게 둔다.
docker run -d --name "$candidate" --network learnrun_default \
  --env-file "$env_file" \
  -e SPRING_DATASOURCE_URL=jdbc:postgresql://postgres:5432/learnrun \
  -p "127.0.0.1:$candidate_port:8080" \
  "learnrun-server:$tag" > /dev/null

if ! health "$candidate_port"; then
  echo "후보 learnrun-server:$tag health 확인 실패. 지금 서버는 그대로 둔다." >&2
  docker logs --tail=100 "$candidate" >&2 || true
  exit 1
fi
remove_candidate

had_previous=false
if docker image inspect learnrun-server:current > /dev/null 2>&1; then
  docker tag learnrun-server:current learnrun-server:previous
  had_previous=true
fi
docker tag "learnrun-server:$tag" learnrun-server:current

compose up -d server
if health 8080; then
  echo "배포 성공: learnrun-server:$tag"
  exit 0
fi

# 후보에서 통과한 이미지가 교체 뒤에 실패한 경우만 여기로 온다.
echo "교체 뒤 health 확인 실패. 이전 이미지로 되돌린다." >&2
compose logs --tail=100 server >&2 || true
if $had_previous; then
  docker tag learnrun-server:previous learnrun-server:current
  compose up -d server
  health 8080 || echo "이전 이미지도 health 확인 실패" >&2
fi
exit 1
