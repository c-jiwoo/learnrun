package com.learnrun.shared.logging;

import org.springframework.boot.json.JsonWriter.MemberPath;
import org.springframework.boot.json.JsonWriter.Members;
import org.springframework.boot.json.JsonWriter.ValueProcessor;
import org.springframework.boot.logging.structured.StructuredLoggingJsonMembersCustomizer;

/**
 * 구조화(JSON) 로그에도 LogRedactor를 건다. {@code logging.structured.json.customizer}로
 * 등록한다(application.yml).
 *
 * <ul>
 *   <li>모든 문자열 값(message, stack_trace, MDC·key-value 값)을 LogRedactor로 거른다.
 *   <li>필드 이름이 민감 키(heartRate, latitude, refreshToken 등)면 값 종류와 상관없이 지운다.
 * </ul>
 */
public class RedactingJsonMembersCustomizer
    implements StructuredLoggingJsonMembersCustomizer<Object> {
  @Override
  public void customize(Members<Object> members) {
    members.applyingValueProcessor(
        new ValueProcessor<Object>() {
          @Override
          public Object processValue(MemberPath path, Object value) {
            if (value == null) {
              return null;
            }
            if (path != null && LogRedactor.isSensitiveKey(path.name())) {
              return LogRedactor.MASK;
            }
            return value instanceof CharSequence text ? LogRedactor.redact(text.toString()) : value;
          }
        });
  }
}
