package com.learnrun.elevation;

import java.nio.file.Path;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.lang.Nullable;

/**
 * DEM 고도 조회 설정(research 6절).
 *
 * @param dataset 응답 {@code dataset}. 임시 기본값은 Copernicus DEM GLO-30이다. NGII DEM으로 바꾸면 이 값도 바꾼다.
 * @param tileDir 한반도 범위(N33~N39, E124~E132) GeoTIFF 타일 폴더. 비어 있거나 폴더가 없어도 서버는 뜨고 모든 점을 null로 준다.
 * @param maxCachedBlocks 메모리에 올려 두는 타일 내부 블록 수. GLO-30 COG 블록(1024×1024칸) 하나가 float32로 약 4MB라 기본
 *     48개는 약 192MB다.
 * @param failedTileRetry 읽지 못한 타일을 다시 읽기 전까지 기다리는 시간. 그동안 그 타일의 점은 읽기를 시도하지 않고 null이다.
 */
@ConfigurationProperties("learnrun.elevation")
public record ElevationProperties(
    @DefaultValue("copernicus-glo30") String dataset,
    @Nullable Path tileDir,
    @DefaultValue("48") int maxCachedBlocks,
    @DefaultValue("5m") Duration failedTileRetry) {
  public ElevationProperties {
    if (maxCachedBlocks < 1) {
      throw new IllegalArgumentException("learnrun.elevation.max-cached-blocks must be >= 1");
    }
    if (failedTileRetry == null || failedTileRetry.isNegative()) {
      throw new IllegalArgumentException("learnrun.elevation.failed-tile-retry must be >= 0");
    }
  }
}
