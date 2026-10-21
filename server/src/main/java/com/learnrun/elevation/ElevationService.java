package com.learnrun.elevation;

import com.learnrun.shared.error.ApiException;
import com.learnrun.shared.error.ValidationException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/**
 * {@code POST /elevation:lookup}. 점마다 {@link DemTileStore}에서 고도를 찾아 입력 순서대로 돌려준다. 요청 좌표와 결과는 저장하지
 * 않고 로그에도 남기지 않는다. 오류 details에는 값 없이 경로만 넣는다.
 *
 * <p>타일 폴더가 설정되지 않았거나 읽을 타일이 하나도 없으면 503 {@code ELEVATION_UNAVAILABLE}이다(Retry-After 없음). 앱은 이때 006
 * 기기 고도 GAP을 유지한다. 타일이 있는데 데이터가 없는 점(바다·범위 밖)은 지금처럼 null이다. 요청 형식 오류(400)를 먼저 본다.
 */
@Service
@RequiredArgsConstructor
public class ElevationService {
  public static final int MAX_POINTS = 4000;
  public static final String UNAVAILABLE = "ELEVATION_UNAVAILABLE";

  private final DemTileStore tiles;

  public ElevationLookupResponse lookup(ElevationLookupRequest request) {
    List<LatLng> points = request.points();
    if (points.isEmpty() || points.size() > MAX_POINTS) {
      throw new ValidationException(
          "고도 조회 점은 1개에서 " + MAX_POINTS + "개까지 보낼 수 있어요.", Map.of("path", "points"));
    }
    for (int i = 0; i < points.size(); i++) {
      LatLng point = points.get(i);
      if (point == null) {
        throw invalid("points[" + i + "]");
      }
      if (!(point.latitude() >= -90 && point.latitude() <= 90)) {
        throw invalid("points[" + i + "].latitude");
      }
      if (!(point.longitude() >= -180 && point.longitude() <= 180)) {
        throw invalid("points[" + i + "].longitude");
      }
    }
    if (!tiles.available()) {
      throw new ApiException(
          HttpStatus.SERVICE_UNAVAILABLE, UNAVAILABLE, "지금은 고도를 조회할 수 없어요.", Map.of());
    }
    List<Double> elevations = new ArrayList<>(points.size());
    for (LatLng point : points) {
      elevations.add(tiles.elevation(point.latitude(), point.longitude()));
    }
    return new ElevationLookupResponse(tiles.dataset(), elevations);
  }

  private static ValidationException invalid(String path) {
    return new ValidationException("위도는 -90~90, 경도는 -180~180이어야 해요.", Map.of("path", path));
  }
}
