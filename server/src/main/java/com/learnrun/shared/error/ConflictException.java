package com.learnrun.shared.error;

import java.util.Map;
import org.springframework.http.HttpStatus;

public class ConflictException extends ApiException {
  public ConflictException(String code, String message) {
    this(code, message, Map.of());
  }

  public ConflictException(String code, String message, Map<String, ?> details) {
    super(HttpStatus.CONFLICT, code, message, details);
  }
}
