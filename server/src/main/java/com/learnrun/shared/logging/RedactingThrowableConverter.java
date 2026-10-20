package com.learnrun.shared.logging;

import ch.qos.logback.classic.spi.IThrowableProxy;
import org.springframework.boot.logging.logback.ExtendedWhitespaceThrowableProxyConverter;

/** 예외 메시지에 섞인 값도 거른다. {@code %wEx}를 대신한다. */
public class RedactingThrowableConverter extends ExtendedWhitespaceThrowableProxyConverter {
  @Override
  protected String throwableProxyToString(IThrowableProxy tp) {
    return LogRedactor.redact(super.throwableProxyToString(tp));
  }
}
