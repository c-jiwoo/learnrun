package com.learnrun.elevation;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.Deflater;
import lombok.SneakyThrows;
import mil.nga.tiff.FieldTagType;
import mil.nga.tiff.FieldType;
import mil.nga.tiff.FileDirectory;
import mil.nga.tiff.FileDirectoryEntry;
import mil.nga.tiff.Rasters;
import mil.nga.tiff.TIFFImage;
import mil.nga.tiff.TiffReader;
import mil.nga.tiff.TiffWriter;
import mil.nga.tiff.util.TiffConstants;

/**
 * 테스트용 GeoTIFF 샘플 타일. 실제 DEM 대신 6×4칸짜리 float32 타일을 코드로 만든다. 칸 크기는 0.01°, 왼쪽 위 모서리는 (N38.00,
 * E126.00)이고 PixelIsArea라 칸 (col, row)의 중심은 (38.00 - (row + 0.5) × 0.01, 126.00 + (col + 0.5) ×
 * 0.01)이다. 오른쪽 세 열(col 3~5)은 nodata(-32768)인 바다다.
 */
public final class DemSampleTiles {
  public static final double ORIGIN_LATITUDE = 38.0;
  public static final double ORIGIN_LONGITUDE = 126.0;
  public static final double PIXEL_DEGREES = 0.01;
  public static final float NO_DATA = -32768f;

  /** [row][col]. 왼쪽 위 2×2는 선형이 아니라 쌍선형과 최근접·선형 보간이 서로 다른 값을 낸다. */
  static final float[][] VALUES = {
    {100f, 120f, 130f, NO_DATA, NO_DATA, NO_DATA},
    {110f, 150f, 160f, NO_DATA, NO_DATA, NO_DATA},
    {115f, 155f, 170f, NO_DATA, NO_DATA, NO_DATA},
    {118f, 158f, 175f, NO_DATA, NO_DATA, NO_DATA},
  };

  private DemSampleTiles() {}

  /** row 칸 중심의 위도. row에 소수를 넣으면 칸 중심 사이 점이다. */
  public static double latitude(double row) {
    return ORIGIN_LATITUDE - (row + 0.5) * PIXEL_DEGREES;
  }

  /** col 칸 중심의 경도. */
  public static double longitude(double col) {
    return ORIGIN_LONGITUDE + (col + 0.5) * PIXEL_DEGREES;
  }

  /** 테스트 JVM에서 한 번만 만든 타일 폴더. Spring context가 뜰 때 설정값으로 넘긴다. */
  public static Path directory() {
    return Shared.DIRECTORY;
  }

  private static final class Shared {
    static final Path DIRECTORY = create();

    @SneakyThrows
    private static Path create() {
      Path dir = Files.createTempDirectory("learnrun-dem-");
      write(dir.resolve("sample_N37_E126.tif"));
      // GeoTIFF가 아닌 파일은 건너뛴다.
      Files.writeString(dir.resolve("README.txt"), "not a tile");
      dir.toFile().deleteOnExit();
      return dir;
    }
  }

  public static void write(Path file) {
    write(file, ORIGIN_LATITUDE, ORIGIN_LONGITUDE);
  }

  /** 같은 값을 왼쪽 위 모서리가 ({@code originLatitude}, {@code originLongitude})인 타일로 쓴다. */
  @SneakyThrows
  public static void write(Path file, double originLatitude, double originLongitude) {
    int height = VALUES.length;
    int width = VALUES[0].length;
    Rasters rasters = new Rasters(width, height, 1, FieldType.FLOAT);
    for (int row = 0; row < height; row++) {
      for (int col = 0; col < width; col++) {
        rasters.setFirstPixelSample(col, row, VALUES[row][col]);
      }
    }
    FileDirectory directory = new FileDirectory();
    directory.setImageWidth(width);
    directory.setImageHeight(height);
    directory.setBitsPerSample(32);
    directory.setCompression(TiffConstants.COMPRESSION_NO);
    directory.setPhotometricInterpretation(TiffConstants.PHOTOMETRIC_INTERPRETATION_BLACK_IS_ZERO);
    directory.setSamplesPerPixel(1);
    directory.setRowsPerStrip(
        rasters.calculateRowsPerStrip(TiffConstants.PLANAR_CONFIGURATION_CHUNKY));
    directory.setPlanarConfiguration(TiffConstants.PLANAR_CONFIGURATION_CHUNKY);
    directory.setSampleFormat(TiffConstants.SAMPLE_FORMAT_FLOAT);
    directory.setWriteRasters(rasters);
    directory.addEntry(
        new FileDirectoryEntry(
            FieldTagType.ModelPixelScale,
            FieldType.DOUBLE,
            3,
            List.of(PIXEL_DEGREES, PIXEL_DEGREES, 0.0)));
    directory.addEntry(
        new FileDirectoryEntry(
            FieldTagType.ModelTiepoint,
            FieldType.DOUBLE,
            6,
            List.of(0.0, 0.0, 0.0, originLongitude, originLatitude, 0.0)));
    // GTRasterTypeGeoKey(1025) = 1, RasterPixelIsArea
    directory.addEntry(
        new FileDirectoryEntry(
            FieldTagType.GeoKeyDirectory, FieldType.SHORT, 8, List.of(1, 1, 0, 1, 1025, 0, 1, 1)));
    directory.addEntry(
        new FileDirectoryEntry(FieldTagType.GDAL_NODATA, FieldType.ASCII, 7, List.of("-32768")));
    TIFFImage image = new TIFFImage();
    image.add(directory);
    File target = file.toFile();
    TiffWriter.writeTiff(target, image);
    target.deleteOnExit();
  }

  /**
   * 내부 블록(tile)으로 나뉜 GeoTIFF를 쓴다. tiff-java의 {@link TiffWriter}는 tiled TIFF를 쓰지 못해 머리말과 블록을 직접 쓴다.
   * 실제 GLO-30 COG처럼 블록마다 DEFLATE로 압축하고(predictor 없음) float32, little endian, PixelIsArea, GDAL
   * nodata {@value #NO_DATA}이다. {@code values}는 [row][col]이고 가장자리 블록의 남는 칸은 0으로 채운다.
   */
  @SneakyThrows
  public static void writeTiled(
      Path file,
      float[][] values,
      int blockSize,
      double originLatitude,
      double originLongitude,
      double pixelDegrees) {
    int height = values.length;
    int width = values[0].length;
    int across = (width + blockSize - 1) / blockSize;
    int down = (height + blockSize - 1) / blockSize;
    List<byte[]> blocks = new ArrayList<>();
    for (int by = 0; by < down; by++) {
      for (int bx = 0; bx < across; bx++) {
        ByteBuffer raw =
            ByteBuffer.allocate(blockSize * blockSize * 4).order(ByteOrder.LITTLE_ENDIAN);
        for (int y = 0; y < blockSize; y++) {
          for (int x = 0; x < blockSize; x++) {
            int row = by * blockSize + y;
            int col = bx * blockSize + x;
            raw.putFloat(row < height && col < width ? values[row][col] : 0f);
          }
        }
        blocks.add(deflate(raw.array()));
      }
    }
    byte[] noData = (formatNoData() + "\0").getBytes(StandardCharsets.US_ASCII);
    // 태그는 번호 순서여야 한다. {tag, type, count}와 값(4바이트 이하는 IFD 안, 넘으면 extra 영역).
    int tagCount = 16;
    int ifdSize = 2 + tagCount * 12 + 4;
    int extraStart = 8 + ifdSize;
    ByteBuffer extra = ByteBuffer.allocate(4096 + blocks.size() * 8).order(ByteOrder.LITTLE_ENDIAN);
    int offsetsAt = extraStart + extra.position();
    int dataStart = extraStart + blocks.size() * 8 + 3 * 8 + 6 * 8 + 8 * 2 + noData.length;
    int cursor = dataStart;
    for (byte[] block : blocks) {
      extra.putInt(cursor);
      cursor += block.length;
    }
    int countsAt = extraStart + extra.position();
    for (byte[] block : blocks) {
      extra.putInt(block.length);
    }
    int scaleAt = extraStart + extra.position();
    for (double v : new double[] {pixelDegrees, pixelDegrees, 0}) {
      extra.putDouble(v);
    }
    int tiepointAt = extraStart + extra.position();
    for (double v : new double[] {0, 0, 0, originLongitude, originLatitude, 0}) {
      extra.putDouble(v);
    }
    int geoKeysAt = extraStart + extra.position();
    for (int v : new int[] {1, 1, 0, 1, 1025, 0, 1, 1}) {
      extra.putShort((short) v);
    }
    int noDataAt = extraStart + extra.position();
    extra.put(noData);
    if (extraStart + extra.position() != dataStart) {
      throw new IllegalStateException("extra 영역 크기 계산이 틀렸어요");
    }

    ByteBuffer out = ByteBuffer.allocate(cursor).order(ByteOrder.LITTLE_ENDIAN);
    out.put((byte) 'I').put((byte) 'I').putShort((short) 42).putInt(8);
    out.putShort((short) tagCount);
    short shortType = 3;
    short longType = 4;
    entry(out, 256, longType, 1, width);
    entry(out, 257, longType, 1, height);
    entry(out, 258, shortType, 1, 32);
    entry(out, 259, shortType, 1, TiffConstants.COMPRESSION_DEFLATE);
    entry(out, 262, shortType, 1, TiffConstants.PHOTOMETRIC_INTERPRETATION_BLACK_IS_ZERO);
    entry(out, 277, shortType, 1, 1);
    entry(out, 284, shortType, 1, TiffConstants.PLANAR_CONFIGURATION_CHUNKY);
    entry(out, 322, longType, 1, blockSize);
    entry(out, 323, longType, 1, blockSize);
    entry(out, 324, longType, blocks.size(), blocks.size() == 1 ? dataStart : offsetsAt);
    entry(out, 325, longType, blocks.size(), blocks.size() == 1 ? blocks.get(0).length : countsAt);
    entry(out, 339, shortType, 1, TiffConstants.SAMPLE_FORMAT_FLOAT);
    entry(out, 33550, (short) 12, 3, scaleAt);
    entry(out, 33922, (short) 12, 6, tiepointAt);
    entry(out, 34735, shortType, 8, geoKeysAt);
    entry(out, 42113, (short) 2, noData.length, noDataAt);
    out.putInt(0);
    out.put(extra.array(), 0, extra.position());
    for (byte[] block : blocks) {
      out.put(block);
    }
    Files.write(file, out.array());
    file.toFile().deleteOnExit();
  }

  private static String formatNoData() {
    return Integer.toString((int) NO_DATA);
  }

  // SHORT 값 하나는 IFD 값 칸 앞 2바이트에 왼쪽 정렬로 넣는다.
  private static void entry(ByteBuffer out, int tag, short type, int count, int value) {
    out.putShort((short) tag).putShort(type).putInt(count);
    if (type == 3 && count == 1) {
      out.putShort((short) value).putShort((short) 0);
    } else {
      out.putInt(value);
    }
  }

  private static byte[] deflate(byte[] raw) {
    Deflater deflater = new Deflater();
    deflater.setInput(raw);
    deflater.finish();
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    byte[] buffer = new byte[8192];
    while (!deflater.finished()) {
      out.write(buffer, 0, deflater.deflate(buffer));
    }
    deflater.end();
    return out.toByteArray();
  }

  /**
   * 비교 기준: 예전 방식대로 타일 전체를 한 번에 풀어 같은 쌍선형 보간(nodata 칸 제외)을 한 값. 블록 단위 읽기가 이 값과 같아야 한다. 범위 밖이면
   * null이다.
   */
  @SneakyThrows
  public static Double fullReadElevation(Path file, double latitude, double longitude) {
    DemTileStore.Tile tile = DemTileStore.Tile.read(file);
    double x = tile.column(longitude);
    double y = tile.row(latitude);
    if (!tile.contains(x, y)) {
      return null;
    }
    FileDirectory directory = TiffReader.readTiff(file.toFile()).getFileDirectory();
    Rasters rasters = directory.readRasters();
    String noDataText = directory.getStringEntryValue(FieldTagType.GDAL_NODATA);
    Double noData = noDataText == null ? null : Double.parseDouble(noDataText.trim());
    double cx = Math.min(Math.max(x, 0), tile.width() - 1);
    double cy = Math.min(Math.max(y, 0), tile.height() - 1);
    int x0 = (int) Math.floor(cx);
    int y0 = (int) Math.floor(cy);
    int x1 = Math.min(x0 + 1, tile.width() - 1);
    int y1 = Math.min(y0 + 1, tile.height() - 1);
    double tx = cx - x0;
    double ty = cy - y0;
    double[][] corners = {
      {x0, y0, (1 - tx) * (1 - ty)},
      {x1, y0, tx * (1 - ty)},
      {x0, y1, (1 - tx) * ty},
      {x1, y1, tx * ty},
    };
    double sum = 0;
    double weights = 0;
    for (double[] corner : corners) {
      float value = rasters.getFirstPixelSample((int) corner[0], (int) corner[1]).floatValue();
      boolean missing = Float.isNaN(value) || (noData != null && value == noData);
      if (!missing && corner[2] > 0) {
        sum += value * corner[2];
        weights += corner[2];
      }
    }
    return weights > 0 ? sum / weights : null;
  }
}
