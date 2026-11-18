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
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;
import lombok.extern.slf4j.Slf4j;
import mil.nga.tiff.FieldTagType;
import mil.nga.tiff.FieldType;
import mil.nga.tiff.FileDirectory;
import mil.nga.tiff.FileDirectoryEntry;
import mil.nga.tiff.ImageWindow;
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
 *   <li>고도 값은 타일 전체가 아니라 점이 속한 내부 블록(COG tile, strip TIFF면 strip)과 보간에 필요한 이웃 블록만 처음 필요할 때 읽고, 최근에
 *       쓴 {@code max-cached-blocks}개만 메모리에 둔다. GLO-30 블록 하나를 처음 읽는 데 개발 PC에서 약 0.15초, 타일 전체는 약
 *       1.5초다.
 *   <li>읽기는 타일별 락으로 막아 같은 블록은 한 번만 읽고, 다른 타일 조회는 기다리지 않는다. 한 번 읽을 때 그 점에 필요한 블록을 파일 한 번 열어 같이 읽는다.
 *   <li>읽지 못한 타일은 {@code failed-tile-retry} 동안 다시 읽지 않는다. 한 요청 안에서는 블록마다 한 번만 읽고, 읽기에 실패한 타일은 다시
 *       시도하지 않는다.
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

  /** 한 타일의 블록 고도 값 읽기. 요청한 블록을 모두 돌려준다. 테스트가 읽기 실패·지연을 끼워 넣는다. */
  @FunctionalInterface
  interface BlockLoader {
    List<Block> load(Tile tile, List<BlockKey> keys) throws IOException;
  }

  private final String dataset;
  private final List<Tile> tiles;
  private final Map<BlockKey, Block> cache;
  private final BlockLoader loader;
  private final Clock clock;
  private final Duration failedTileRetry;
  // 읽기에 실패한 타일과 다시 읽어도 되는 시각(negative cache).
  private final Map<Path, Instant> failedUntil = new ConcurrentHashMap<>();
  // 타일별 읽기 락. 같은 블록은 한 번만 읽고 다른 타일은 서로 기다리지 않는다.
  private final Map<Path, Object> locks = new ConcurrentHashMap<>();

  @Autowired
  public DemTileStore(ElevationProperties properties, Clock clock) {
    this(properties, clock, Block::read);
  }

  DemTileStore(ElevationProperties properties, Clock clock, BlockLoader loader) {
    this.loader = loader;
    this.clock = clock;
    this.failedTileRetry = properties.failedTileRetry();
    this.dataset = properties.dataset();
    this.tiles = index(properties.tileDir());
    log.info("DEM 타일 {}개를 색인했어요. dataset={}", tiles.size(), dataset);
    int maxCachedBlocks = properties.maxCachedBlocks();
    this.cache =
        new LinkedHashMap<>(16, 0.75f, true) {
          @Override
          protected boolean removeEldestEntry(Map.Entry<BlockKey, Block> eldest) {
            return size() > maxCachedBlocks;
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

  /** 점마다 고도를 입력 순서대로 찾는다. 데이터가 없는 점(바다·타일 범위 밖·타일을 읽지 못함)은 null이다. 한 요청 안에서는 블록마다 한 번만 읽는다. */
  public List<Double> elevations(List<LatLng> points) {
    Request request = new Request();
    List<Double> values = new ArrayList<>(points.size());
    for (LatLng point : points) {
      values.add(lookup(point.latitude(), point.longitude(), request));
    }
    return values;
  }

  /** 데이터가 없는 점(바다·타일 범위 밖·타일을 읽지 못함)은 null이다. */
  @Nullable
  public Double elevation(double latitude, double longitude) {
    return lookup(latitude, longitude, new Request());
  }

  /** 한 요청 안에서 이미 읽은 블록과 읽지 못한 타일. 캐시에서 밀려도 같은 요청에서는 다시 읽지 않는다. */
  private static final class Request {
    final Map<BlockKey, Block> blocks = new HashMap<>();
    final Set<Path> failedTiles = new HashSet<>();
  }

  @Nullable
  private Double lookup(double latitude, double longitude, Request request) {
    for (Tile tile : tiles) {
      double x = tile.column(longitude);
      double y = tile.row(latitude);
      if (!tile.contains(x, y)) {
        continue;
      }
      return bilinear(tile, x, y, request);
    }
    return null;
  }

  @Nullable
  private Double bilinear(Tile tile, double x, double y, Request request) {
    double cx = Math.min(Math.max(x, 0), tile.width() - 1);
    double cy = Math.min(Math.max(y, 0), tile.height() - 1);
    int x0 = (int) Math.floor(cx);
    int y0 = (int) Math.floor(cy);
    int x1 = Math.min(x0 + 1, tile.width() - 1);
    int y1 = Math.min(y0 + 1, tile.height() - 1);
    double tx = cx - x0;
    double ty = cy - y0;
    int[][] corners = {{x0, y0}, {x1, y0}, {x0, y1}, {x1, y1}};
    double[] weights = {(1 - tx) * (1 - ty), tx * (1 - ty), (1 - tx) * ty, tx * ty};
    Set<BlockKey> keys = new LinkedHashSet<>();
    for (int[] corner : corners) {
      keys.add(tile.blockOf(corner[0], corner[1]));
    }
    Map<BlockKey, Block> blocks = blocks(tile, keys, request);
    if (blocks == null) {
      return null;
    }
    double sum = 0;
    double total = 0;
    for (int k = 0; k < corners.length; k++) {
      int col = corners[k][0];
      int row = corners[k][1];
      float value = blocks.get(tile.blockOf(col, row)).value(col, row);
      if (!Float.isNaN(value) && weights[k] > 0) {
        sum += value * weights[k];
        total += weights[k];
      }
    }
    return total > 0 ? sum / total : null;
  }

  /** 요청에서 읽은 블록, 캐시, 파일 순으로 찾는다. 타일을 읽지 못하면 null이다. */
  @Nullable
  private Map<BlockKey, Block> blocks(Tile tile, Set<BlockKey> keys, Request request) {
    if (request.failedTiles.contains(tile.file())) {
      return null;
    }
    Map<BlockKey, Block> found = new HashMap<>();
    List<BlockKey> missing = new ArrayList<>();
    for (BlockKey key : keys) {
      Block block = request.blocks.get(key);
      if (block == null) {
        block = cached(key);
      }
      if (block != null) {
        found.put(key, block);
      } else {
        missing.add(key);
      }
    }
    if (!missing.isEmpty()) {
      List<Block> loaded = load(tile, missing);
      if (loaded == null) {
        request.failedTiles.add(tile.file());
        return null;
      }
      for (Block block : loaded) {
        found.put(block.key(), block);
      }
    }
    request.blocks.putAll(found);
    return found;
  }

  /**
   * 타일별 락 안에서 캐시를 다시 보고 없는 블록만 읽는다. 다른 타일 조회는 이 읽기를 기다리지 않는다. 읽지 못하면 {@code failed-tile-retry} 동안 그
   * 타일을 다시 읽지 않고 null을 준다.
   */
  @Nullable
  private List<Block> load(Tile tile, List<BlockKey> keys) {
    Path file = tile.file();
    if (recentlyFailed(file)) {
      return null;
    }
    synchronized (locks.computeIfAbsent(file, k -> new Object())) {
      if (recentlyFailed(file)) {
        return null;
      }
      List<Block> found = new ArrayList<>(keys.size());
      List<BlockKey> missing = new ArrayList<>(keys.size());
      for (BlockKey key : keys) {
        Block cached = cached(key);
        if (cached != null) {
          found.add(cached);
        } else {
          missing.add(key);
        }
      }
      if (missing.isEmpty()) {
        return found;
      }
      try {
        List<Block> loaded = loader.load(tile, missing);
        synchronized (cache) {
          for (Block block : loaded) {
            cache.put(block.key(), block);
          }
        }
        failedUntil.remove(file);
        found.addAll(loaded);
        return found;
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
  private Block cached(BlockKey key) {
    synchronized (cache) {
      return cache.get(key);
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
      boolean pixelIsPoint,
      int blockWidth,
      int blockHeight) {

    /** 칸 중심을 정수로 두는 연속 열 좌표. */
    double column(double longitude) {
      return (longitude - originLongitude) / scaleX - (pixelIsPoint ? 0 : 0.5);
    }

    double row(double latitude) {
      return (originLatitude - latitude) / scaleY - (pixelIsPoint ? 0 : 0.5);
    }

    /** 칸 (col, row)이 든 내부 블록. */
    BlockKey blockOf(int col, int row) {
      return new BlockKey(file, col / blockWidth, row / blockHeight);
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
      int width = directory.getImageWidth().intValue();
      int height = directory.getImageHeight().intValue();
      // tiled TIFF(COG)는 TileWidth·TileLength, strip TIFF는 이미지 너비 × RowsPerStrip이 한 블록이다.
      Number blockWidth = directory.getTileWidth();
      Number blockHeight = directory.getTileHeight();
      return new Tile(
          file,
          width,
          height,
          tiepoint.get(3) - i * scaleX,
          tiepoint.get(4) + j * scaleY,
          scaleX,
          scaleY,
          rasterType(directory) == RASTER_PIXEL_IS_POINT,
          blockWidth == null ? width : Math.min(blockWidth.intValue(), width),
          blockHeight == null ? height : Math.min(blockHeight.intValue(), height));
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

  /** 타일 안 블록 위치. {@code column}·{@code row}는 칸이 아니라 블록 번호다. */
  record BlockKey(Path file, int column, int row) {}

  /** 한 블록의 고도 값. {@code x0}·{@code y0}는 블록 왼쪽 위 칸이다. nodata·NaN은 NaN으로 바꿔 둔다. */
  record Block(BlockKey key, int x0, int y0, int width, int height, float[] values) {

    /** 타일 칸 (col, row)의 값. 이 블록 안 칸이어야 한다. */
    float value(int col, int row) {
      return values[(row - y0) * width + (col - x0)];
    }

    /** 파일을 한 번 열어 요청한 블록을 창(ImageWindow)으로 읽는다. 창에 걸친 내부 블록만 압축을 푼다. */
    static List<Block> read(Tile tile, List<BlockKey> keys) throws IOException {
      FileDirectory directory = TiffReader.readTiff(tile.file().toFile()).getFileDirectory();
      Double noData = noData(directory);
      List<Block> blocks = new ArrayList<>(keys.size());
      for (BlockKey key : keys) {
        int x0 = key.column() * tile.blockWidth();
        int y0 = key.row() * tile.blockHeight();
        int width = Math.min(tile.blockWidth(), tile.width() - x0);
        int height = Math.min(tile.blockHeight(), tile.height() - y0);
        Rasters rasters = directory.readRasters(new ImageWindow(x0, y0, x0 + width, y0 + height));
        blocks.add(new Block(key, x0, y0, width, height, values(rasters, width, height, noData)));
      }
      return blocks;
    }

    private static float[] values(Rasters rasters, int width, int height, @Nullable Double noData) {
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
      if (noData != null) {
        for (int k = 0; k < values.length; k++) {
          if (values[k] == noData) {
            values[k] = Float.NaN;
          }
        }
      }
      return values;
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
  }
}
