package com.learnrun.shared.error;

import java.util.Map;
import org.springframework.http.HttpStatus;

public class ValidationException extends ApiException {
  public ValidationException(String message) {
    this(message, Map.of());
  }

  public ValidationException(String message, Map<String, ?> details) {
    super(HttpStatus.BAD_REQUEST, ErrorCodes.VALIDATION_FAILED, message, details);
  }
}
