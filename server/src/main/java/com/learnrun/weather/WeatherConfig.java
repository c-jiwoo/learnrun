package com.learnrun.weather;

import com.learnrun.weather.kma.KmaUltraShortForecastClient;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/** {@code learnrun.weather.provider}로 제공자를 고른다. kma인데 서비스 키가 없으면 경고를 남기고 fake를 쓴다. */
@Slf4j
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(WeatherProperties.class)
public class WeatherConfig {
  @Bean
  WeatherProvider weatherProvider(
      WeatherProperties properties, ObjectProvider<RestClient.Builder> builders) {
    if (properties.provider() == WeatherProperties.Provider.KMA) {
      if (properties.kma().serviceKey().isBlank()) {
        log.warn("learnrun.weather.kma.service-key가 비어 있어요. 바람 예보는 FAKE 제공자를 써요.");
        return new FakeWeatherProvider();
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
}
