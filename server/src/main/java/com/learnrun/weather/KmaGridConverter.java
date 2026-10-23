package com.learnrun.weather;

import com.learnrun.shared.error.ApiException;
import java.util.Map;
import org.springframework.http.HttpStatus;

/**
 * 위경도를 기상청 동네예보 격자(Lambert 등각원추도법)로 바꾼다(research §3). 기상청 공개 변환식의 상수를 그대로 쓴다: 지구 반경 6371.00877km,
 * 격자 간격 5km, 표준위도 30°·60°, 기준점 126°E·38°N, 기준점 격자 (43, 136).
 *
 * <p>격자 범위(nx 1~149, ny 1~253) 밖이면 422 {@link #OUT_OF_COVERAGE}다. 앱은 이때 "날씨를 못 가져왔어요"로 처리한다. 좌표는 오류
 * 메시지·details에 넣지 않는다.
 */
public final class KmaGridConverter {
  public static final String OUT_OF_COVERAGE = "OUT_OF_COVERAGE";

  private static final double EARTH_RADIUS_KM = 6371.00877;
  private static final double GRID_KM = 5.0;
  private static final double STANDARD_LAT1 = Math.toRadians(30.0);
  private static final double STANDARD_LAT2 = Math.toRadians(60.0);
  private static final double ORIGIN_LON = Math.toRadians(126.0);
  private static final double ORIGIN_LAT = Math.toRadians(38.0);
  private static final double ORIGIN_X = 43;
  private static final double ORIGIN_Y = 136;
  private static final int MAX_NX = 149;
  private static final int MAX_NY = 253;

  private static final double RE = EARTH_RADIUS_KM / GRID_KM;
  private static final double SN =
      Math.log(Math.cos(STANDARD_LAT1) / Math.cos(STANDARD_LAT2))
          / Math.log(quarter(STANDARD_LAT2) / quarter(STANDARD_LAT1));
  private static final double SF =
      Math.pow(quarter(STANDARD_LAT1), SN) * Math.cos(STANDARD_LAT1) / SN;
  private static final double RO = RE * SF / Math.pow(quarter(ORIGIN_LAT), SN);

  private KmaGridConverter() {}

  public static KmaGrid toGrid(double latitude, double longitude) {
    double ra = RE * SF / Math.pow(quarter(Math.toRadians(latitude)), SN);
    double theta = Math.toRadians(longitude) - ORIGIN_LON;
    if (theta > Math.PI) theta -= 2.0 * Math.PI;
    if (theta < -Math.PI) theta += 2.0 * Math.PI;
    theta *= SN;
    double x = Math.floor(ra * Math.sin(theta) + ORIGIN_X + 0.5);
    double y = Math.floor(RO - ra * Math.cos(theta) + ORIGIN_Y + 0.5);
    if (!Double.isFinite(x) || !Double.isFinite(y) || x < 1 || x > MAX_NX || y < 1 || y > MAX_NY) {
      throw new ApiException(
          HttpStatus.UNPROCESSABLE_ENTITY, OUT_OF_COVERAGE, "이 위치의 바람 예보는 제공하지 않아요.", Map.of());
    }
    return new KmaGrid((int) x, (int) y);
  }

  private static double quarter(double latitudeRadians) {
    return Math.tan(Math.PI * 0.25 + latitudeRadians * 0.5);
  }
}
