#!/usr/bin/env bash
# 한반도 범위 Copernicus DEM GLO-30 타일을 받는다(009 research 6절, T089).
# 범위: 위도 N33~N38, 경도 E124~E131 타일(1°×1°, 남서쪽 모서리 기준). 바다만 있는 타일은 원본에 없어 404가 나오고 건너뛴다.
# 이미 받은 파일은 다시 받지 않는다. 받은 파일 이름은 서버가 읽는 N37_E127.tif 형식이다.
# 사용: fetch-dem.sh <dir>
# 범위를 좁힐 때: LAT_MIN=37 LAT_MAX=37 LON_MIN=126 LON_MAX=127 fetch-dem.sh <dir>
# 데이터 출처·라이선스: Copernicus DEM(© DLR e.V. 2010-2014 and © Airbus Defence and Space GmbH 2014-2018,
# provided under COPERNICUS by the European Union and ESA). 화면·문서에 출처를 표기해야 한다.
set -euo pipefail

if [[ $# -ne 1 ]]; then
  echo "사용: $0 <dir>" >&2
  exit 2
fi

dir=$1
lat_min=${LAT_MIN:-33}
lat_max=${LAT_MAX:-38}
lon_min=${LON_MIN:-124}
lon_max=${LON_MAX:-131}
base=https://copernicus-dem-30m.s3.amazonaws.com

mkdir -p "$dir"

fetched=0
skipped=0
missing=0
failed=0
for lat in $(seq "$lat_min" "$lat_max"); do
  for lon in $(seq "$lon_min" "$lon_max"); do
    file=$(printf 'N%02d_E%03d.tif' "$lat" "$lon")
    target=$dir/$file
    if [[ -s $target ]]; then
      skipped=$((skipped + 1))
      continue
    fi
    name=$(printf 'Copernicus_DSM_COG_10_N%02d_00_E%03d_00_DEM' "$lat" "$lon")
    part=$target.part
    status=$(curl -sS -L --retry 3 -o "$part" -w '%{http_code}' "$base/$name/$name.tif" || echo 000)
    case "$status" in
      200)
        mv "$part" "$target"
        fetched=$((fetched + 1))
        echo "받음: $file"
        ;;
      404)
        # 바다만 있는 타일은 원본에 없다(404). 403 등 다른 오류는 접근 실패로 보고 아래에서 실패로 센다.
        rm -f "$part"
        missing=$((missing + 1))
        ;;
      *)
        rm -f "$part"
        failed=$((failed + 1))
        echo "실패: $file (HTTP $status)" >&2
        ;;
    esac
  done
done

count=$(find "$dir" -maxdepth 1 -name '*.tif' | wc -l)
# 서울 부근 육지 타일이 없으면 받기 자체가 막힌 것으로 본다(모든 요청이 403이어도 바다로 오인하지 않게).
if [[ ! -s "$dir/N37_E126.tif" ]] && (( lat_min <= 37 && 37 <= lat_max && lon_min <= 126 && 126 <= lon_max )); then
  echo "육지 타일 N37_E126을 받지 못했다. 네트워크·접근 권한을 확인한다." >&2
  failed=$((failed + 1))
fi
size=$(du -sh "$dir" | cut -f1)
echo "새로 받음 ${fetched}개, 이미 있음 ${skipped}개, 원본 없음(바다) ${missing}개, 실패 ${failed}개"
echo "$dir: 타일 ${count}개, ${size}"
if [[ $failed -gt 0 ]]; then
  exit 1
fi
