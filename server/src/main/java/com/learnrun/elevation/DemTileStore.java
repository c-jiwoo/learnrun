package com.learnrun.elevation;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.FloatBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;
import lombok.extern.slf4j.Slf4j;
import mil.nga.tiff.FieldTagType;
import mil.nga.tiff.FieldType;
import mil.nga.tiff.FileDirectory;
import mil.nga.tiff.FileDirectoryEntry;
import mil.nga.tiff.Rasters;
import mil.nga.tiff.TiffReader;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;

/**
 * 서버에 둔 DEM GeoTIFF 타일에서 위경도 고도를 쌍선형 보간으로 찾는다(research 6절). 위경도 격자(EPSG:4326, 회전 없음) 타일만 읽는다.
 *
 * <ul>
 *   <li>서버가 뜰 때 {@code learnrun.elevation.tile-dir}의 {@code *.tif}·{@code *.tiff} 머리말만 읽어 범위를 색인한다.
 *       폴더가 없거나 비어 있어도 서버는 뜬다. 그때 {@link #available()}이 false라 조회 API는 503이다.
 *   <li>고도 값은 처음 필요할 때 타일 단위로 읽고 최근에 쓴 {@code max-cached-tiles}개만 메모리에 둔다. 읽기는 타일별 락으로 막아 같은 타일은 한
 *       번만 읽고, 다른 타일 조회는 기다리지 않는다.
 *   <li>읽지 못한 타일은 {@code failed-tile-retry} 동안 다시 읽지 않는다. 한 요청 안에서는 타일마다 한 번만 읽기를 시도한다.
 *   <li>둘레 네 칸 중 nodata(바다)는 빼고 남은 칸 가중치로 나눈다. 남은 칸이 없으면 null이다.
 *   <li>좌표·고도 값은 로그에 남기지 않는다. 로그에는 파일 이름과 개수만 쓴다.
 * </ul>
 */
@Slf4j
@Component
public class DemTileStore {
  // GeoTIFF GTRasterTypeGeoKey. 값 2(RasterPixelIsPoint)면 tiepoint가 칸 중심이고, 기본 1(RasterPixelIsArea)은
  // 칸 모서리다.
  private static final int GT_RASTER_TYPE_GEO_KEY = 1025;
  private static final int RASTER_PIXEL_IS_POINT = 2;

  /** 타일 고도 값 읽기. 테스트가 읽기 실패·지연을 끼워 넣는다. */
  @FunctionalInterface
  interface TileLoader {
    Grid load(Tile tile) throws IOException;
  }

  private final String dataset;
  private final List<Tile> tiles;
  private final Map<Path, Grid> cache;
  private final TileLoader loader;
  private final Clock clock;
  private final Duration failedTileRetry;
  // 읽기에 실패한 타일과 다시 읽어도 되는 시각(negative cache).
  private final Map<Path, Instant> failedUntil = new ConcurrentHashMap<>();
  // 타일별 읽기 락. 같은 타일은 한 번만 읽고 다른 타일은 서로 기다리지 않는다.
  private final Map<Path, Object> locks = new ConcurrentHashMap<>();

  @Autowired
  public DemTileStore(ElevationProperties properties, Clock clock) {
    this(properties, clock, Grid::read);
  }

  DemTileStore(ElevationProperties properties, Clock clock, TileLoader loader) {
    this.loader = loader;
    this.clock = clock;
    this.failedTileRetry = properties.failedTileRetry();
    this.dataset = properties.dataset();
    this.tiles = index(properties.tileDir());
    log.info("DEM 타일 {}개를 색인했어요. dataset={}", tiles.size(), dataset);
    int maxCachedTiles = properties.maxCachedTiles();
    this.cache =
        new LinkedHashMap<>(16, 0.75f, true) {
          @Override
          protected boolean removeEldestEntry(Map.Entry<Path, Grid> eldest) {
            return size() > maxCachedTiles;
          }
        };
  }

  public String dataset() {
    return dataset;
  }

  public int tileCount() {
    return tiles.size();
  }

  /** 색인한 타일이 하나라도 있으면 true. 없으면 조회 API가 503을 준다. */
  public boolean available() {
    return !tiles.isEmpty();
  }

  /** 점마다 고도를 입력 순서대로 찾는다. 데이터가 없는 점(바다·타일 범위 밖·타일을 읽지 못함)은 null이다. 한 요청 안에서는 타일마다 한 번만 읽기를 시도한다. */
  public List<Double> elevations(List<LatLng> points) {
    Map<Path, Optional<Grid>> seen = new HashMap<>();
    List<Double> values = new ArrayList<>(points.size());
    for (LatLng point : points) {
      values.add(lookup(point.latitude(), point.longitude(), seen));
    }
    return values;
  }

  /** 데이터가 없는 점(바다·타일 범위 밖·타일을 읽지 못함)은 null이다. */
  @Nullable
  public Double elevation(double latitude, double longitude) {
    return lookup(latitude, longitude, new HashMap<>());
  }

  @Nullable
  private Double lookup(double latitude, double longitude, Map<Path, Optional<Grid>> seen) {
    for (Tile tile : tiles) {
      double x = tile.column(longitude);
      double y = tile.row(latitude);
      if (!tile.contains(x, y)) {
        continue;
      }
      Optional<Grid> grid = seen.computeIfAbsent(tile.file(), k -> Optional.ofNullable(grid(tile)));
      return grid.map(it -> it.bilinear(x, y)).orElse(null);
    }
    return null;
  }

  /**
   * 캐시에 있으면 바로 준다. 없으면 타일별 락 안에서 한 번만 읽는다. 다른 타일 조회는 이 읽기를 기다리지 않는다. 읽지 못하면 {@code
   * failed-tile-retry} 동안 다시 읽지 않고 null을 준다.
   */
  @Nullable
  private Grid grid(Tile tile) {
    Path file = tile.file();
    Grid cached = cached(file);
    if (cached != null || recentlyFailed(file)) {
      return cached;
    }
    synchronized (locks.computeIfAbsent(file, k -> new Object())) {
      cached = cached(file);
      if (cached != null || recentlyFailed(file)) {
        return cached;
      }
      try {
        Grid grid = loader.load(tile);
        synchronized (cache) {
          cache.put(file, grid);
        }
        failedUntil.remove(file);
        return grid;
      } catch (IOException | RuntimeException e) {
        failedUntil.put(file, clock.instant().plus(failedTileRetry));
        log.warn(
            "DEM 타일을 읽지 못했어요. {} 동안 다시 읽지 않아요: {} ({})",
            failedTileRetry,
            file.getFileName(),
            e.getClass().getName());
        return null;
      }
    }
  }

  @Nullable
  private Grid cached(Path file) {
    synchronized (cache) {
      return cache.get(file);
    }
  }

  private boolean recentlyFailed(Path file) {
    Instant until = failedUntil.get(file);
    return until != null && clock.instant().isBefore(until);
  }

  private static List<Tile> index(@Nullable Path dir) {
    if (dir == null || dir.toString().isBlank()) {
      log.warn("learnrun.elevation.tile-dir가 비어 있어요. 고도 조회는 503 ELEVATION_UNAVAILABLE을 돌려줘요.");
      return List.of();
    }
    if (!Files.isDirectory(dir)) {
      log.warn("DEM 타일 폴더가 없어요: {}. 고도 조회는 503 ELEVATION_UNAVAILABLE을 돌려줘요.", dir);
      return List.of();
    }
    List<Path> files;
    try (Stream<Path> listing = Files.list(dir)) {
      files =
          listing
              .filter(Files::isRegularFile)
              .filter(
                  it -> {
                    String name = it.getFileName().toString().toLowerCase(Locale.ROOT);
                    return name.endsWith(".tif") || name.endsWith(".tiff");
                  })
              .sorted()
              .toList();
    } catch (IOException e) {
      log.warn("DEM 타일 폴더를 읽지 못했어요: {} ({})", dir, e.getClass().getName());
      return List.of();
    }
    List<Tile> found = new ArrayList<>();
    for (Path file : files) {
      try {
        Tile tile = Tile.read(file);
        if (tile != null) {
          found.add(tile);
        }
      } catch (IOException | RuntimeException e) {
        log.warn("DEM 타일 머리말을 읽지 못해 건너뛰어요: {} ({})", file.getFileName(), e.getClass().getName());
      }
    }
    return List.copyOf(found);
  }

  /**
   * 타일 범위. {@code originLongitude}·{@code originLatitude}는 0열·0행의 왼쪽 위 모서리(PixelIsArea)나
   * 중심(PixelIsPoint)이다.
   */
  record Tile(
      Path file,
      int width,
      int height,
      double originLongitude,
      double originLatitude,
      double scaleX,
      double scaleY,
      boolean pixelIsPoint) {

    /** 칸 중심을 정수로 두는 연속 열 좌표. */
    double column(double longitude) {
      return (longitude - originLongitude) / scaleX - (pixelIsPoint ? 0 : 0.5);
    }

    double row(double latitude) {
      return (originLatitude - latitude) / scaleY - (pixelIsPoint ? 0 : 0.5);
    }

    // 가장자리 칸의 바깥 반 칸까지 타일 범위로 본다.
    boolean contains(double x, double y) {
      return x >= -0.5 && x <= width - 0.5 && y >= -0.5 && y <= height - 0.5;
    }

    @Nullable
    static Tile read(Path file) throws IOException {
      FileDirectory directory = TiffReader.readTiff(file.toFile(), false).getFileDirectory();
      List<Double> scale = directory.getModelPixelScale();
      List<Double> tiepoint = directory.getModelTiepoint();
      if (scale == null || scale.size() < 2 || tiepoint == null || tiepoint.size() < 6) {
        log.warn("GeoTIFF 위치 정보(ModelPixelScale·ModelTiepoint)가 없어 건너뛰어요: {}", file.getFileName());
        return null;
      }
      double scaleX = scale.get(0);
      double scaleY = scale.get(1);
      if (!(scaleX > 0) || !(scaleY > 0)) {
        log.warn("GeoTIFF 칸 크기가 0 이하라 건너뛰어요: {}", file.getFileName());
        return null;
      }
      double i = tiepoint.get(0);
      double j = tiepoint.get(1);
      return new Tile(
          file,
          directory.getImageWidth().intValue(),
          directory.getImageHeight().intValue(),
          tiepoint.get(3) - i * scaleX,
          tiepoint.get(4) + j * scaleY,
          scaleX,
          scaleY,
          rasterType(directory) == RASTER_PIXEL_IS_POINT);
    }

    // GeoKeyDirectory: [버전, 개정, 부개정, 키 수, (keyId, tagLocation, count, value)...]
    private static int rasterType(FileDirectory directory) {
      FileDirectoryEntry entry =
          directory.getFieldTagTypeMapping().get(FieldTagType.GeoKeyDirectory);
      if (entry == null || !(entry.getValues() instanceof List<?> values) || values.size() < 4) {
        return 1;
      }
      int keys = ((Number) values.get(3)).intValue();
      for (int k = 0; k < keys && 4 + k * 4 + 3 < values.size(); k++) {
        int base = 4 + k * 4;
        if (((Number) values.get(base)).intValue() == GT_RASTER_TYPE_GEO_KEY
            && ((Number) values.get(base + 1)).intValue() == 0) {
          return ((Number) values.get(base + 3)).intValue();
        }
      }
      return 1;
    }
  }

  /** 한 타일의 고도 값. nodata·NaN은 NaN으로 바꿔 둔다. */
  record Grid(int width, int height, float[] values) {

    static Grid read(Tile tile) throws IOException {
      FileDirectory directory = TiffReader.readTiff(tile.file().toFile()).getFileDirectory();
      Rasters rasters = directory.readRasters();
      int width = rasters.getWidth();
      int height = rasters.getHeight();
      float[] values = new float[width * height];
      FieldType[] types = rasters.getFieldTypes();
      if (rasters.hasSampleValues() && types.length > 0 && types[0] == FieldType.FLOAT) {
        ByteBuffer samples = rasters.getSampleValues()[0];
        // duplicate()는 byte order를 big endian으로 되돌리므로 원래 order를 다시 건다.
        FloatBuffer buffer = samples.duplicate().order(samples.order()).rewind().asFloatBuffer();
        buffer.get(values);
      } else {
        for (int row = 0; row < height; row++) {
          for (int col = 0; col < width; col++) {
            values[row * width + col] = rasters.getFirstPixelSample(col, row).floatValue();
          }
        }
      }
      Double noData = noData(directory);
      if (noData != null) {
        for (int k = 0; k < values.length; k++) {
          if (values[k] == noData) {
            values[k] = Float.NaN;
          }
        }
      }
      return new Grid(width, height, values);
    }

    @Nullable
    private static Double noData(FileDirectory directory) {
      String text = directory.getStringEntryValue(FieldTagType.GDAL_NODATA);
      if (text == null || text.isBlank()) {
        return null;
      }
      try {
        double value = Double.parseDouble(text.trim());
        return Double.isNaN(value) ? null : value;
      } catch (NumberFormatException e) {
        return null;
      }
    }

    @Nullable
    Double bilinear(double x, double y) {
      double cx = Math.min(Math.max(x, 0), width - 1);
      double cy = Math.min(Math.max(y, 0), height - 1);
      int x0 = (int) Math.floor(cx);
      int y0 = (int) Math.floor(cy);
      int x1 = Math.min(x0 + 1, width - 1);
      int y1 = Math.min(y0 + 1, height - 1);
      double tx = cx - x0;
      double ty = cy - y0;
      double sum = 0;
      double weights = 0;
      double[][] corners = {
        {x0, y0, (1 - tx) * (1 - ty)},
        {x1, y0, tx * (1 - ty)},
        {x0, y1, (1 - tx) * ty},
        {x1, y1, tx * ty},
      };
      for (double[] corner : corners) {
        float value = values[(int) corner[1] * width + (int) corner[0]];
        if (!Float.isNaN(value) && corner[2] > 0) {
          sum += value * corner[2];
          weights += corner[2];
        }
      }
      return weights > 0 ? sum / weights : null;
    }
  }
}
