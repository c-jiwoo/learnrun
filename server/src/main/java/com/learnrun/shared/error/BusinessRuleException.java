package com.learnrun.shared.error;

import java.util.Map;
import org.springframework.http.HttpStatus;

public class BusinessRuleException extends ApiException {
  public BusinessRuleException(String code, String message) {
    this(code, message, Map.of());
  }

  public BusinessRuleException(String code, String message, Map<String, ?> details) {
    super(HttpStatus.UNPROCESSABLE_ENTITY, code, message, details);
  }
}
