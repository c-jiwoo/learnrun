package com.learnrun.elevation;

import static com.learnrun.elevation.DemSampleTiles.latitude;
import static com.learnrun.elevation.DemSampleTiles.longitude;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.learnrun.support.MutableClock;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import lombok.SneakyThrows;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * 리뷰(MR !102) 반영: 읽지 못한 타일은 설정 시간 동안 다시 읽지 않고(negative cache), 한 요청 안에서는 타일마다 한 번만 읽으며, 한 타일을 읽는 동안
 * 다른 타일 조회는 막히지 않는다.
 */
class DemTileStoreCacheTest {
  private static final Duration RETRY = Duration.ofMinutes(5);
  // 두 번째 타일. 첫 타일(N38.00, E126.00)과 겹치지 않는다.
  private static final double B_LATITUDE = 37.0;
  private static final double B_LONGITUDE = 127.0;

  private final MutableClock clock = new MutableClock(Instant.parse("2026-10-22T00:00:00Z"));
  private final Map<String, AtomicInteger> loads = new ConcurrentHashMap<>();

  private static ElevationProperties properties(Path dir) {
    return new ElevationProperties("copernicus-glo30", dir, 2, RETRY);
  }

  private static LatLng inA() {
    return new LatLng(latitude(0), longitude(0));
  }

  private static LatLng inB() {
    return new LatLng(B_LATITUDE - 0.005, B_LONGITUDE + 0.005);
  }

  @SneakyThrows
  private static void await(CountDownLatch latch) {
    assertTrue(latch.await(5, TimeUnit.SECONDS));
  }

  private int loadsOf(String name) {
    AtomicInteger count = loads.get(name);
    return count == null ? 0 : count.get();
  }

  @Test
  @DisplayName("읽지 못한 타일은 4,000점 요청에서도 한 번만 읽고 모든 점을 null로 준다")
  void failedTileIsReadOncePerRequest(@TempDir Path dir) {
    DemSampleTiles.write(dir.resolve("a.tif"));
    DemTileStore store =
        new DemTileStore(
            properties(dir),
            clock,
            (tile, keys) -> {
              loads
                  .computeIfAbsent(tile.file().getFileName().toString(), k -> new AtomicInteger())
                  .incrementAndGet();
              throw new IOException("broken");
            });

    List<Double> values = store.elevations(Collections.nCopies(4000, inA()));

    assertEquals(4000, values.size());
    assertTrue(values.stream().allMatch(v -> v == null));
    assertEquals(1, loadsOf("a.tif"));
  }

  @Test
  @DisplayName("읽지 못한 타일은 설정 시간 동안 다시 읽지 않고, 시간이 지나면 다시 읽는다")
  void failedTileIsNegativelyCached(@TempDir Path dir) {
    DemSampleTiles.write(dir.resolve("a.tif"));
    AtomicInteger failuresLeft = new AtomicInteger(1);
    DemTileStore store =
        new DemTileStore(
            properties(dir),
            clock,
            (tile, keys) -> {
              loads
                  .computeIfAbsent(tile.file().getFileName().toString(), k -> new AtomicInteger())
                  .incrementAndGet();
              if (failuresLeft.getAndDecrement() > 0) {
                throw new IOException("broken");
              }
              return DemTileStore.Block.read(tile, keys);
            });

    assertNull(store.elevation(inA().latitude(), inA().longitude()));
    clock.advance(RETRY.minusSeconds(1));
    assertNull(store.elevation(inA().latitude(), inA().longitude()));
    assertEquals(1, loadsOf("a.tif"));

    clock.advance(Duration.ofSeconds(1));
    assertEquals(100.0, store.elevation(inA().latitude(), inA().longitude()), 1e-6);
    assertEquals(2, loadsOf("a.tif"));
  }

  @Test
  @DisplayName("한 타일을 읽는 동안 다른 타일 조회는 기다리지 않고, 같은 타일은 한 번만 읽는다")
  void readsOutsideGlobalLock(@TempDir Path dir) throws Exception {
    DemSampleTiles.write(dir.resolve("a.tif"));
    DemSampleTiles.write(dir.resolve("b.tif"), B_LATITUDE, B_LONGITUDE);
    CountDownLatch aStarted = new CountDownLatch(1);
    CountDownLatch releaseA = new CountDownLatch(1);
    DemTileStore store =
        new DemTileStore(
            properties(dir),
            clock,
            (tile, keys) -> {
              String name = tile.file().getFileName().toString();
              loads.computeIfAbsent(name, k -> new AtomicInteger()).incrementAndGet();
              if (name.equals("a.tif")) {
                aStarted.countDown();
                await(releaseA);
              }
              return DemTileStore.Block.read(tile, keys);
            });

    ExecutorService pool = Executors.newFixedThreadPool(3);
    try {
      Future<List<Double>> first = pool.submit(() -> store.elevations(List.of(inA())));
      assertTrue(aStarted.await(5, TimeUnit.SECONDS));
      Future<List<Double>> sameTile = pool.submit(() -> store.elevations(List.of(inA())));

      // a를 읽는 중이어도 b는 바로 끝난다.
      List<Double> other =
          pool.submit(() -> store.elevations(List.of(inB()))).get(2, TimeUnit.SECONDS);
      assertEquals(100.0, other.get(0), 1e-6);

      releaseA.countDown();
      assertEquals(100.0, first.get(5, TimeUnit.SECONDS).get(0), 1e-6);
      assertEquals(100.0, sameTile.get(5, TimeUnit.SECONDS).get(0), 1e-6);
      assertEquals(1, loadsOf("a.tif"));
      assertEquals(1, loadsOf("b.tif"));
    } finally {
      releaseA.countDown();
      pool.shutdownNow();
    }
  }
}
