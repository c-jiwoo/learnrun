package com.learnrun.weather;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.learnrun.shared.error.ApiException;
import com.learnrun.shared.error.ValidationException;
import com.learnrun.weather.WeatherProvider.ProviderForecast;
import com.learnrun.weather.WeatherProvider.WeatherProviderException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;

/**
 * 바람 예보 조회(research §3·§4). 좌표를 기상청 격자로 바꿔 격자·발표 시각 키로 캐시하고, 요청 시각이 속한 정시부터 {@code hours}개를
 * 돌려준다(45~59분에는 다음 정시부터). 제공자가 주지 않은 시간은 빠진다.
 *
 * <p>위도·경도는 저장하지 않고 로그·오류 메시지에도 넣지 않는다. 제공자 장애는 503 {@link #UNAVAILABLE}이고 캐시하지 않는다. 격자 범위 밖은 422
 * {@code OUT_OF_COVERAGE}다.
 */
@Slf4j
@Service
public class WeatherService {
  public static final String UNAVAILABLE = "WEATHER_UNAVAILABLE";
  public static final int DEFAULT_HOURS = 3;
  public static final int MAX_HOURS = 6;

  private static final ZoneId KST = ZoneId.of("Asia/Seoul");
  // 초단기예보는 매시 30분 발표, 45분 이후 조회할 수 있다.
  private static final int ISSUE_MINUTE = 30;
  private static final int AVAILABLE_MINUTE = 45;
  private static final long MAX_CACHE_ENTRIES = 10_000;

  private final WeatherProvider provider;
  private final WeatherProperties properties;
  private final Clock clock;
  private final Cache<CacheKey, ProviderForecast> cache;

  public WeatherService(WeatherProvider provider, WeatherProperties properties, Clock clock) {
    this.provider = provider;
    this.properties = properties;
    this.clock = clock;
    this.cache =
        Caffeine.newBuilder()
            .expireAfterWrite(properties.cacheTtl())
            .maximumSize(MAX_CACHE_ENTRIES)
            .build();
  }

  public WindForecastResult forecast(
      @Nullable Double latitude, @Nullable Double longitude, @Nullable Integer hours) {
    validate(latitude, -90, 90, "lat");
    validate(longitude, -180, 180, "lon");
    int count = hours == null ? DEFAULT_HOURS : hours;
    if (count < 1 || count > MAX_HOURS) {
      throw new ValidationException("hours는 1~6이어야 해요.", Map.of("path", "hours"));
    }
    KmaGrid grid = KmaGridConverter.toGrid(latitude, longitude);
    Instant now = clock.instant();
    ZonedDateTime nowKst = now.atZone(KST);
    LocalDateTime baseTime = baseTime(nowKst);
    ProviderForecast forecast = cache.get(new CacheKey(grid, baseTime), key -> fetch(key));

    // 45~59분에는 새 발표를 쓰므로 지금 정시 값이 없고 다음 정시부터 온다. 그래도 count개를 채운다.
    Instant start = nowKst.truncatedTo(ChronoUnit.HOURS).toInstant();
    WindForecastResponse body =
        new WindForecastResponse(
            provider.id(),
            forecast.issuedAt(),
            now,
            forecast.hours().stream().filter(it -> !it.at().isBefore(start)).limit(count).toList(),
            provider.attribution(properties.attribution()));
    return new WindForecastResult(body, maxAgeSeconds(now, baseTime));
  }

  private ProviderForecast fetch(CacheKey key) {
    try {
      return provider.fetch(key.grid(), key.baseTime());
    } catch (WeatherProviderException e) {
      // 좌표·격자·요청 URL(서비스 키 포함)은 남기지 않는다.
      log.warn("바람 예보 제공자 호출 실패: {}", e.getMessage());
      throw new ApiException(
          HttpStatus.SERVICE_UNAVAILABLE, UNAVAILABLE, "지금은 바람 예보를 가져올 수 없어요.", Map.of());
    }
  }

  private static void validate(@Nullable Double value, double min, double max, String path) {
    if (value == null || !Double.isFinite(value) || value < min || value > max) {
      throw new ValidationException("위도는 -90~90, 경도는 -180~180이어야 해요.", Map.of("path", path));
    }
  }

  // 45분 전이면 아직 이번 시 발표를 조회할 수 없으므로 한 시간 전 발표를 쓴다.
  private static LocalDateTime baseTime(ZonedDateTime nowKst) {
    ZonedDateTime hour = nowKst.truncatedTo(ChronoUnit.HOURS);
    if (nowKst.getMinute() < AVAILABLE_MINUTE) hour = hour.minusHours(1);
    return hour.withMinute(ISSUE_MINUTE).toLocalDateTime();
  }

  // 다음 발표를 조회할 수 있는 시각까지 앱이 같은 응답을 다시 써도 된다.
  private static long maxAgeSeconds(Instant now, LocalDateTime baseTime) {
    Instant nextAvailable =
        baseTime.plusHours(1).withMinute(AVAILABLE_MINUTE).atZone(KST).toInstant();
    long seconds = Duration.between(now, nextAvailable).toSeconds();
    return Math.max(0, Math.min(seconds, Duration.ofHours(1).toSeconds()));
  }

  private record CacheKey(KmaGrid grid, LocalDateTime baseTime) {}

  /** 응답 본문과 {@code Cache-Control: private, max-age}에 쓸 초. */
  public record WindForecastResult(WindForecastResponse body, long maxAgeSeconds) {}
}
