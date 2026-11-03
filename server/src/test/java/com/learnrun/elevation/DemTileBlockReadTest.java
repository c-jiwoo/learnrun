package com.learnrun.elevation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.learnrun.support.MutableClock;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * 타일 전체 대신 점이 속한 내부 블록과 보간에 필요한 이웃 블록만 읽는다(S15P31E104-416). 40×36칸 타일을 16×16칸 블록(가장자리 블록은 8열·4행)으로
 * 나눠 쓰고, 블록 경계를 걸친 점도 타일 전체를 읽은 값과 같은지, 블록 캐시가 밀리면 다시 읽는지, 읽기 실패를 기억하는지 본다.
 */
class DemTileBlockReadTest {
  private static final int WIDTH = 40;
  private static final int HEIGHT = 36;
  private static final int BLOCK = 16;
  private static final double ORIGIN_LATITUDE = 37.5;
  private static final double ORIGIN_LONGITUDE = 127.5;
  private static final double PIXEL = 0.001;
  private static final Duration RETRY = Duration.ofMinutes(5);

  private final MutableClock clock = new MutableClock(Instant.parse("2026-11-03T00:00:00Z"));
  private final List<List<DemTileStore.BlockKey>> loads = new CopyOnWriteArrayList<>();

  /** 쌍선형과 최근접이 다른 값을 내도록 곱 항을 넣는다. col 30 이상·row 10 미만은 바다(nodata)라 블록 경계(col 32)를 걸친다. */
  private static float[][] values() {
    float[][] values = new float[HEIGHT][WIDTH];
    for (int row = 0; row < HEIGHT; row++) {
      for (int col = 0; col < WIDTH; col++) {
        values[row][col] =
            col >= 30 && row < 10
                ? DemSampleTiles.NO_DATA
                : 100f + 3f * col + 2f * row + 0.05f * col * row;
      }
    }
    return values;
  }

  private static Path tile(Path dir) {
    Path file = dir.resolve("tiled.tif");
    DemSampleTiles.writeTiled(file, values(), BLOCK, ORIGIN_LATITUDE, ORIGIN_LONGITUDE, PIXEL);
    return file;
  }

  private static double latitude(double row) {
    return ORIGIN_LATITUDE - (row + 0.5) * PIXEL;
  }

  private static double longitude(double col) {
    return ORIGIN_LONGITUDE + (col + 0.5) * PIXEL;
  }

  private static LatLng at(double col, double row) {
    return new LatLng(latitude(row), longitude(col));
  }

  private DemTileStore store(Path dir, int maxCachedBlocks, boolean failFirst) {
    AtomicInteger failuresLeft = new AtomicInteger(failFirst ? 1 : 0);
    return new DemTileStore(
        new ElevationProperties("copernicus-glo30", dir, maxCachedBlocks, RETRY),
        clock,
        (tile, keys) -> {
          loads.add(List.copyOf(keys));
          if (failuresLeft.getAndDecrement() > 0) {
            throw new IOException("broken");
          }
          return DemTileStore.Block.read(tile, keys);
        });
  }

  private int loadsOf(int column, int row) {
    return (int)
        loads.stream()
            .flatMap(List::stream)
            .filter(key -> key.column() == column && key.row() == row)
            .count();
  }

  @Test
  @DisplayName("블록 경계를 걸친 점·가장자리 블록·바다 인접 점도 타일 전체를 읽은 값과 같다")
  void blockReadMatchesFullRead(@TempDir Path dir) {
    Path file = tile(dir);
    List<LatLng> points = new ArrayList<>();
    for (double row = -0.4; row <= HEIGHT - 0.6; row += 0.7) {
      for (double col = -0.4; col <= WIDTH - 0.6; col += 0.9) {
        points.add(at(col, row));
      }
    }
    // 네 블록이 만나는 점, 두 블록 경계, 가장자리 블록, 바다 경계(블록 경계 col 32와 겹침).
    points.addAll(
        List.of(
            at(15.5, 15.5),
            at(15.25, 7),
            at(7, 31.75),
            at(31.5, 31.5),
            at(39.4, 35.4),
            at(29.5, 9.5),
            at(31.5, 10.5),
            at(33, 5)));

    List<Double> values = store(dir, 48, false).elevations(points);

    int compared = 0;
    for (int k = 0; k < points.size(); k++) {
      LatLng point = points.get(k);
      Double expected = DemSampleTiles.fullReadElevation(file, point.latitude(), point.longitude());
      if (expected == null) {
        assertNull(values.get(k), "점 " + k);
      } else {
        assertNotNull(values.get(k), "점 " + k);
        assertEquals(expected, values.get(k), 1e-9, "점 " + k);
        compared++;
      }
    }
    assertTrue(compared > 1000);
    // 블록 3×3을 각각 한 번만 읽었다.
    for (int row = 0; row < 3; row++) {
      for (int column = 0; column < 3; column++) {
        assertEquals(1, loadsOf(column, row), "블록 " + column + "," + row);
      }
    }
  }

  @Test
  @DisplayName("블록 안 점은 그 블록만, 네 블록이 만나는 점은 네 블록을 파일 한 번 열어 읽는다")
  void readsOnlyNeededBlocks(@TempDir Path dir) {
    tile(dir);
    DemTileStore store = store(dir, 48, false);

    assertNotNull(store.elevation(latitude(5), longitude(5)));
    assertEquals(
        List.of(List.of(new DemTileStore.BlockKey(dir.resolve("tiled.tif"), 0, 0))), loads);

    // (0,0)은 캐시에 있으니 나머지 세 블록만 한 번에 읽는다.
    assertNotNull(store.elevation(latitude(15.5), longitude(15.5)));
    assertEquals(2, loads.size());
    assertEquals(3, loads.get(1).size());
    assertEquals(0, loadsOf(2, 2));
  }

  @Test
  @DisplayName("블록 캐시가 꽉 차면 오래된 블록을 버리고 다시 필요할 때 읽어 같은 값을 준다")
  void evictsLeastRecentlyUsedBlock(@TempDir Path dir) {
    tile(dir);
    DemTileStore store = store(dir, 1, false);

    Double first = store.elevation(latitude(3), longitude(3));
    store.elevation(latitude(3), longitude(20));
    Double again = store.elevation(latitude(3), longitude(3));

    assertEquals(first, again);
    assertEquals(2, loadsOf(0, 0));
    assertEquals(1, loadsOf(1, 0));
  }

  @Test
  @DisplayName("한 요청 안에서는 캐시에서 밀린 블록도 다시 읽지 않는다")
  void readsEachBlockOncePerRequest(@TempDir Path dir) {
    tile(dir);
    DemTileStore store = store(dir, 1, false);
    List<LatLng> points = new ArrayList<>();
    for (int k = 0; k < 2000; k++) {
      points.add(at(3, 3));
      points.add(at(20, 3));
    }

    List<Double> values = store.elevations(points);

    assertTrue(values.stream().allMatch(v -> v != null));
    assertEquals(1, loadsOf(0, 0));
    assertEquals(1, loadsOf(1, 0));
  }

  @Test
  @DisplayName("블록을 읽지 못하면 그 타일은 설정 시간 동안 다른 블록도 읽지 않고 null이며, 시간이 지나면 다시 읽는다")
  void failedTileIsNegativelyCached(@TempDir Path dir) {
    tile(dir);
    DemTileStore store = store(dir, 48, true);

    assertNull(store.elevation(latitude(3), longitude(3)));
    clock.advance(RETRY.minusSeconds(1));
    assertNull(store.elevation(latitude(3), longitude(20)));
    assertEquals(1, loads.size());

    clock.advance(Duration.ofSeconds(1));
    assertNotNull(store.elevation(latitude(3), longitude(20)));
    assertEquals(2, loads.size());
  }
}
