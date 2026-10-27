package com.learnrun.weather;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.learnrun.shared.error.ApiException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

/** T045: 위경도 → 기상청 5km Lambert 격자(research §3). */
class KmaGridConverterTest {
  @Test
  @DisplayName("서울시청(37.57, 126.98)은 격자 (60, 127)이다")
  void seoulCityHall() {
    assertEquals(new KmaGrid(60, 127), KmaGridConverter.toGrid(37.57, 126.98));
  }

  @Test
  @DisplayName("국내 좌표는 격자 범위 1~149, 1~253 안에 든다")
  void domesticPointsAreInCoverage() {
    for (double[] point : new double[][] {{33.50, 126.53}, {35.18, 129.08}, {37.88, 127.73}}) {
      KmaGrid grid = KmaGridConverter.toGrid(point[0], point[1]);
      assertTrue(grid.nx() >= 1 && grid.nx() <= 149, grid.toString());
      assertTrue(grid.ny() >= 1 && grid.ny() <= 253, grid.toString());
    }
  }

  @Test
  @DisplayName("격자 범위 밖 좌표는 422 OUT_OF_COVERAGE다")
  void outOfCoverage() {
    for (double[] point : new double[][] {{0.0, 0.0}, {-33.87, 151.21}, {51.51, -0.13}}) {
      ApiException error =
          assertThrows(ApiException.class, () -> KmaGridConverter.toGrid(point[0], point[1]));
      assertEquals(HttpStatus.UNPROCESSABLE_ENTITY, error.getStatus());
      assertEquals(KmaGridConverter.OUT_OF_COVERAGE, error.getCode());
    }
  }
}
