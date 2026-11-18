#!/usr/bin/env bash
# 개발 서버 배포. 새 이미지를 후보 컨테이너로 먼저 띄워 health를 보고, 통과했을 때만 current로 바꾼다(FR-028).
# 후보가 실패하면 지금 돌고 있는 서버는 건드리지 않는다.
# 한계: 후보도 같은 DB를 쓰므로 Flyway 마이그레이션은 후보가 먼저 적용한다. 실패한 이미지가 적용한 마이그레이션은 되돌리지 않는다.
# 사용: deploy.sh <이미지 tag>. Jenkinsfile의 배포 단계와 서버에서 직접 되돌릴 때 같이 쓴다.
set -euo pipefail

tag=$1
cd "$(dirname "$0")"
env_file=${LEARNRUN_ENV_FILE:-server.env}
# compose.yaml의 server와 같은 DEM 타일 폴더(009 고도 조회).
dem_dir=${LEARNRUN_DEM_DIR:-/srv/learnrun/dem}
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

# 타일 폴더가 없으면 Docker가 root 소유 빈 폴더를 만들어 fetch-dem.sh가 쓰지 못한다. 서버는 떠도 고도 조회가 503이다.
if [[ ! -d $dem_dir ]]; then
  echo "경고: DEM 타일 폴더 $dem_dir 가 없다. sudo mkdir -p $dem_dir && sudo chown \$USER $dem_dir 후 fetch-dem.sh로 받는다(infra/README.md)." >&2
fi

remove_candidate
# DB 주소·DEM 타일 폴더·JSON 로그·로그 수집 라벨은 compose.yaml의 server와 같게 둔다.
docker run -d --name "$candidate" --network learnrun_default \
  --env-file "$env_file" \
  -e SPRING_DATASOURCE_URL=jdbc:postgresql://postgres:5432/learnrun \
  -e LEARNRUN_ELEVATION_TILE_DIR=/data/dem \
  -v "$dem_dir:/data/dem:ro" \
  -e SPRING_PROFILES_ACTIVE=json-logs \
  --label learnrun_service=server-candidate \
  --log-driver json-file --log-opt labels=learnrun_service --log-opt max-size=20m --log-opt max-file=3 \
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

if compose up -d server && health 8080; then
  echo "배포 성공: learnrun-server:$tag"
  # current·previous·방금 올린 tag만 남기고 예전 이미지를 지운다(디스크가 차지 않게).
  keep=$(docker image inspect -f '{{.Id}}' learnrun-server:current learnrun-server:previous 2> /dev/null | sort -u || true)
  docker images learnrun-server --format '{{.Tag}} {{.ID}}' | while read -r old_tag old_id; do
    case "$old_tag" in current | previous | "$tag") continue ;; esac
    grep -q "${old_id}" <<< "$keep" || docker rmi "learnrun-server:$old_tag" > /dev/null 2>&1 || true
  done
  exit 0
fi

# 교체(compose up) 자체가 실패했거나, 후보에서 통과한 이미지가 교체 뒤에 실패한 경우다.
echo "교체 실패. 이전 이미지로 되돌린다." >&2
compose logs --tail=100 server >&2 || true
if $had_previous; then
  docker tag learnrun-server:previous learnrun-server:current
  if ! compose up -d server || ! health 8080; then
    echo "이전 이미지도 기동 실패. 서버에서 직접 확인이 필요하다." >&2
  fi
fi
exit 1
