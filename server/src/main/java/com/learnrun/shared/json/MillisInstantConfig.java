package com.learnrun.shared.json;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.BeanProperty;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.JsonDeserializer;
import com.fasterxml.jackson.databind.Module;
import com.fasterxml.jackson.databind.deser.ContextualDeserializer;
import com.fasterxml.jackson.databind.deser.std.StdDeserializer;
import com.fasterxml.jackson.databind.module.SimpleModule;
import com.fasterxml.jackson.datatype.jsr310.deser.InstantDeserializer;
import java.io.IOException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 계약의 시각 정밀도는 밀리초다. 앱(Android 14+ {@code Instant.now()})이 마이크로초 이하까지 보내도 받을 때 밀리초로 잘라, DB에 저장한 값과 앱
 * Room(epoch millis)에서 다시 읽어 보낸 값이 같아지게 한다.
 */
@Configuration(proxyBeanMethods = false)
public class MillisInstantConfig {
  @Bean
  public Module millisInstantModule() {
    SimpleModule module = new SimpleModule("MillisInstant");
    module.addDeserializer(
        Instant.class, new MillisInstantDeserializer(InstantDeserializer.INSTANT));
    return module;
  }

  /** jsr310 기본 Instant 파서에 맡기고 결과만 밀리초로 자른다. */
  static final class MillisInstantDeserializer extends StdDeserializer<Instant>
      implements ContextualDeserializer {
    private final JsonDeserializer<?> delegate;

    MillisInstantDeserializer(JsonDeserializer<?> delegate) {
      super(Instant.class);
      this.delegate = delegate;
    }

    @Override
    public Instant deserialize(JsonParser p, DeserializationContext ctxt) throws IOException {
      Instant value = (Instant) delegate.deserialize(p, ctxt);
      return value == null ? null : value.truncatedTo(ChronoUnit.MILLIS);
    }

    @Override
    public JsonDeserializer<?> createContextual(DeserializationContext ctxt, BeanProperty property)
        throws com.fasterxml.jackson.databind.JsonMappingException {
      JsonDeserializer<?> contextual =
          delegate instanceof ContextualDeserializer c
              ? c.createContextual(ctxt, property)
              : delegate;
      return contextual == delegate ? this : new MillisInstantDeserializer(contextual);
    }
  }
}
