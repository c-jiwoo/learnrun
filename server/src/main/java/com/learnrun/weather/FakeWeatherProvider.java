package com.learnrun.weather;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

/**
 * 외부 호출 없이 고정 표본을 주는 제공자. {@code learnrun.weather.provider=fake}로 명시한 로컬 개발과 계약 테스트에서만 쓴다. 기상청 값이
 * 아니므로 출처를 "테스트 데이터"로 둔다. 기상청처럼 발표 시각 다음 정시부터 6시간을 준다. 두 번째 시간의 풍속이 5.0m/s라 강풍 안내 표본이 된다.
 */
public class FakeWeatherProvider implements WeatherProvider {
  public static final String ID = "FAKE";
  public static final String ATTRIBUTION = "테스트 데이터";
  private static final ZoneId KST = ZoneId.of("Asia/Seoul");
  private static final double[] SPEEDS = {3.2, 5.0, 4.1, 2.6, 1.9, 3.3};
  private static final double[] DIRECTIONS = {270, 280, 290, 300, 310, 320};

  @Override
  public String id() {
    return ID;
  }

  @Override
  public String attribution(String configured) {
    return ATTRIBUTION;
  }

  @Override
  public ProviderForecast fetch(KmaGrid grid, LocalDateTime baseTime) {
    LocalDateTime first = baseTime.truncatedTo(ChronoUnit.HOURS).plusHours(1);
    List<WeatherHourResponse> hours = new ArrayList<>();
    for (int i = 0; i < SPEEDS.length; i++) {
      hours.add(
          new WeatherHourResponse(
              first.plusHours(i).atZone(KST).toInstant(), SPEEDS[i], DIRECTIONS[i]));
    }
    return new ProviderForecast(baseTime.atZone(KST).toInstant(), hours);
  }
}
