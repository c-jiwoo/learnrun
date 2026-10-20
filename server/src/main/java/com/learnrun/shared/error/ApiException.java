package com.learnrun.shared.error;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import lombok.Getter;
import org.springframework.http.HttpStatus;

/**
 * 계약의 {@code {error:{code,message,traceId,details}}}로 바뀌는 예외. message·details에 token·건강 수치·개인정보를 넣지
 * 않는다(openapi info).
 */
@Getter
public class ApiException extends RuntimeException {
  private final HttpStatus status;
  private final String code;
  private final Map<String, Object> details;

  public ApiException(HttpStatus status, String code, String message) {
    this(status, code, message, Map.of());
  }

  public ApiException(HttpStatus status, String code, String message, Map<String, ?> details) {
    super(message);
    this.status = status;
    this.code = code;
    // null 값을 허용하고 순서를 지킨다.
    this.details = Collections.unmodifiableMap(new LinkedHashMap<>(details));
  }
}
