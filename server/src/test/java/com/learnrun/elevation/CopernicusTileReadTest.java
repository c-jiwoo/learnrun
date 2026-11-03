package com.learnrun.elevation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 실제 Copernicus GLO-30 COG 타일(tiled·DEFLATE·predictor 3·overview IFD)을 {@link DemTileStore}가 읽는지
 * 본다(T089). 타일이 커서 저장소에 넣지 않는다. 환경 변수 {@code LEARNRUN_DEM_TEST_DIR}에 {@code
 * infra/dev-server/fetch-dem.sh}로 받은 폴더를 주면 돌고, 없으면 건너뛴다.
 *
 * <pre>
 * LAT_MIN=37 LAT_MAX=37 LON_MIN=126 LON_MAX=127 infra/dev-server/fetch-dem.sh /tmp/dem
 * LEARNRUN_DEM_TEST_DIR=/tmp/dem ./gradlew test --tests '*CopernicusTileReadTest'
 * </pre>
 *
 * <p>Copernicus 타일에는 GDAL nodata 태그가 없고 바다 칸이 0이다. 그래서 타일 안 바다 점은 null이 아니라 0m이고, 바다만 있는 타일은 원본에
 * 없어(404) 타일 범위 밖으로 null이 된다.
 */
class CopernicusTileReadTest {
  private static final String ENV = "LEARNRUN_DEM_TEST_DIR";

  private static Path tileDir(String... required) {
    String dir = System.getenv(ENV);
    assumeTrue(dir != null && !dir.isBlank(), ENV + "가 없어 건너뛰어요");
    Path path = Path.of(dir);
    for (String name : required) {
      assumeTrue(Files.isRegularFile(path.resolve(name)), name + "이 없어 건너뛰어요");
    }
    return path;
  }

  private static DemTileStore store(Path dir) {
    return new DemTileStore(
        new ElevationProperties("copernicus-glo30", dir, 48, Duration.ofMinutes(5)),
        Clock.systemUTC());
  }

  @Test
  @DisplayName("N37_E126: 남산 정상은 약 260m, 한강 위는 0~10m, 타일 안 바다는 0m")
  void readsSeoulWest() {
    DemTileStore store = store(tileDir("N37_E126.tif"));
    assertThat(store.available()).isTrue();

    List<Double> values =
        store.elevations(
            List.of(
                new LatLng(37.5512, 126.9882), // 남산 정상
                new LatLng(37.5180, 126.9960), // 한강(반포대교 부근 강 가운데)
                new LatLng(37.0500, 126.0500))); // 서해(타일 안 바다)
    System.out.println("N37_E126 남산·한강·서해 = " + values);

    assertThat(values.get(0)).isBetween(230.0, 290.0);
    assertThat(values.get(1)).isBetween(-5.0, 15.0);
    assertThat(values.get(2)).isEqualTo(0.0);
  }

  @Test
  @DisplayName("N37_E127: 수락산 정상은 약 590m(30m 칸 보간), 한강 위는 0~10m")
  void readsSeoulEast() {
    DemTileStore store = store(tileDir("N37_E127.tif"));
    assertThat(store.available()).isTrue();

    List<Double> values =
        store.elevations(
            List.of(
                new LatLng(37.6983, 127.0822), // 수락산 정상(637m)
                new LatLng(37.5235, 127.0900))); // 한강(잠실 부근 강 가운데)
    System.out.println("N37_E127 수락산·한강 = " + values);

    assertThat(values.get(0)).isBetween(560.0, 660.0);
    assertThat(values.get(1)).isBetween(-5.0, 15.0);
  }

  @Test
  @DisplayName("N37_E126: 내부 블록(1024칸) 경계를 걸친 점도 타일 전체를 읽은 값과 같다")
  void blockReadMatchesFullRead() throws Exception {
    Path dir = tileDir("N37_E126.tif");
    Path file = dir.resolve("N37_E126.tif");
    DemTileStore store = store(dir);
    DemTileStore.Tile tile = DemTileStore.Tile.read(file);
    // 칸 좌표(col, row). 1023.5는 블록 0·1 사이, 3071.5는 블록 2·3(가장자리 블록) 사이다.
    double[][] cells = {
      {1023.5, 1023.5}, {1023.5, 500}, {2047.25, 2047.75}, {3071.5, 3071.5}, {3599, 3599}
    };
    long started = System.nanoTime();
    Double first = store.elevation(latitude(tile, cells[0][1]), longitude(tile, cells[0][0]));
    System.out.printf("N37_E126 블록 네 개 첫 읽기 %.0fms%n", (System.nanoTime() - started) / 1e6);
    assertThat(first).isNotNull();
    for (double[] cell : cells) {
      double latitude = latitude(tile, cell[1]);
      double longitude = longitude(tile, cell[0]);
      assertThat(store.elevation(latitude, longitude))
          .isEqualTo(DemSampleTiles.fullReadElevation(file, latitude, longitude));
    }
  }

  private static double latitude(DemTileStore.Tile tile, double row) {
    return tile.originLatitude() - (row + (tile.pixelIsPoint() ? 0 : 0.5)) * tile.scaleY();
  }

  private static double longitude(DemTileStore.Tile tile, double col) {
    return tile.originLongitude() + (col + (tile.pixelIsPoint() ? 0 : 0.5)) * tile.scaleX();
  }
}
