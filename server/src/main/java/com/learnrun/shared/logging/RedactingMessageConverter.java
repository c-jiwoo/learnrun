package com.learnrun.shared.logging;

import ch.qos.logback.classic.pattern.MessageConverter;
import ch.qos.logback.classic.spi.ILoggingEvent;

/** logback-spring.xml에서 {@code %m}·{@code %msg}·{@code %message}를 대신한다. */
public class RedactingMessageConverter extends MessageConverter {
  @Override
  public String convert(ILoggingEvent event) {
    return LogRedactor.redact(super.convert(event));
  }
}
