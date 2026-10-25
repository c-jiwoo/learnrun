package com.learnrun.weather;

import com.learnrun.weather.kma.KmaUltraShortForecastClient;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/**
 * {@code learnrun.weather.provider}로 제공자를 고른다. kma인데 서비스 키가 없으면 가짜 예보를 기상청 값처럼 내보내지 않도록 모든 요청을
 * 503으로 돌려준다. fake는 명시했을 때만 쓴다.
 */
@Slf4j
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(WeatherProperties.class)
public class WeatherConfig {
  @Bean
  WeatherProvider weatherProvider(
      WeatherProperties properties, ObjectProvider<RestClient.Builder> builders) {
    if (properties.provider() == WeatherProperties.Provider.KMA) {
      if (properties.kma().serviceKey().isBlank()) {
        log.error("learnrun.weather.kma.service-key가 비어 있어요. 바람 예보 요청은 모두 503으로 응답해요.");
        return new MissingKeyWeatherProvider();
      }
      SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
      factory.setConnectTimeout(properties.kma().connectTimeout());
      factory.setReadTimeout(properties.kma().readTimeout());
      RestClient.Builder builder =
          builders.getIfAvailable(RestClient::builder).requestFactory(factory);
      return new KmaUltraShortForecastClient(builder, properties);
    }
    return new FakeWeatherProvider();
  }

  /** 서비스 키 없이 kma로 뜬 서버. 호출마다 실패해 503 {@code WEATHER_UNAVAILABLE}이 된다. */
  static final class MissingKeyWeatherProvider implements WeatherProvider {
    @Override
    public String id() {
      return KmaUltraShortForecastClient.ID;
    }

    @Override
    public ProviderForecast fetch(KmaGrid grid, java.time.LocalDateTime baseTime) {
      throw new WeatherProviderException("기상청 서비스 키 없음");
    }
  }
}
