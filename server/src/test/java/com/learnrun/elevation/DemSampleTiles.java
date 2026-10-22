package com.learnrun.elevation;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import lombok.SneakyThrows;
import mil.nga.tiff.FieldTagType;
import mil.nga.tiff.FieldType;
import mil.nga.tiff.FileDirectory;
import mil.nga.tiff.FileDirectoryEntry;
import mil.nga.tiff.Rasters;
import mil.nga.tiff.TIFFImage;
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
}
