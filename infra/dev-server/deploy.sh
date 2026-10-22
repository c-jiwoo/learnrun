#!/usr/bin/env bash
# 개발 서버 배포. learnrun-server:<tag>를 current로 올리고, health가 안 뜨면 이전 이미지로 되돌린다(FR-028).
# 사용: deploy.sh <이미지 tag>. Jenkinsfile의 배포 단계와 서버에서 직접 되돌릴 때 같이 쓴다.
set -euo pipefail

tag=$1
cd "$(dirname "$0")"

compose() { docker compose -p learnrun -f compose.yaml "$@"; }

# 인증 없이 열려 있고 DB를 읽는 API로 기동과 DB 연결을 같이 본다.
health() {
  for _ in $(seq 1 60); do
    curl -fsS -o /dev/null http://127.0.0.1:8080/api/v1/consent-documents && return 0
    sleep 2
  done
  return 1
}

had_previous=false
if docker image inspect learnrun-server:current > /dev/null 2>&1; then
  docker tag learnrun-server:current learnrun-server:previous
  had_previous=true
fi
docker tag "learnrun-server:$tag" learnrun-server:current

compose up -d
if health; then
  echo "배포 성공: learnrun-server:$tag"
  exit 0
fi

echo "health 확인 실패. 이전 이미지로 되돌린다." >&2
compose logs --tail=100 server >&2 || true
if $had_previous; then
  docker tag learnrun-server:previous learnrun-server:current
  compose up -d server
  health || echo "이전 이미지도 health 확인 실패" >&2
fi
exit 1
