package com.learnrun.shared.logging

import ch.qos.logback.classic.pattern.MessageConverter
import ch.qos.logback.classic.spi.ILoggingEvent
import org.springframework.boot.logging.logback.ExtendedWhitespaceThrowableProxyConverter

/** logback-spring.xml에서 `%m`·`%msg`·`%message`를 대신한다. */
class RedactingMessageConverter : MessageConverter() {
    override fun convert(event: ILoggingEvent): String = LogRedactor.redact(super.convert(event))
}

/** 예외 메시지에 섞인 값도 거른다. `%wEx`를 대신한다. */
class RedactingThrowableConverter : ExtendedWhitespaceThrowableProxyConverter() {
    override fun throwableProxyToString(tp: ch.qos.logback.classic.spi.IThrowableProxy): String =
        LogRedactor.redact(super.throwableProxyToString(tp))
}
