package com.learnrun.support;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.fasterxml.jackson.module.kotlin.KotlinModule;
import org.springframework.http.converter.json.Jackson2ObjectMapperBuilder;

/** application.yml의 spring.jackson 설정과 같은 ObjectMapper. Spring context 없는 테스트에서 쓴다. */
public final class TestObjectMapper {
  // 남은 Kotlin DTO용 KotlinModule은 T151에서 뺀다.
  public static final ObjectMapper instance =
      Jackson2ObjectMapperBuilder.json()
          .modules(new KotlinModule.Builder().build(), new JavaTimeModule())
          .featuresToEnable(
              DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES,
              DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES)
          .featuresToDisable(
              DeserializationFeature.ACCEPT_FLOAT_AS_INT,
              MapperFeature.ALLOW_COERCION_OF_SCALARS,
              SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
          .build();

  private TestObjectMapper() {}
}
