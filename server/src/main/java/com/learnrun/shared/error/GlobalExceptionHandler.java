package com.learnrun.shared.error;

import com.fasterxml.jackson.databind.JsonMappingException;
import com.learnrun.auth.RateLimitedException;
import com.learnrun.shared.web.TraceIds;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

@RestControllerAdvice
public class GlobalExceptionHandler {
  private final Logger log = LoggerFactory.getLogger(getClass());

  @ExceptionHandler(ApiException.class)
  public ResponseEntity<ErrorResponse> handleApi(ApiException e, HttpServletRequest request) {
    return respond(request, e.getStatus(), e.getCode(), e.getMessage(), e.getDetails());
  }

  // openapi Failure: 429는 Retry-After(초)를 같이 준다.
  @ExceptionHandler(RateLimitedException.class)
  public ResponseEntity<ErrorResponse> handleRateLimited(
      RateLimitedException e, HttpServletRequest request) {
    ResponseEntity<ErrorResponse> response =
        respond(request, e.getStatus(), e.getCode(), e.getMessage(), Map.of());
    return ResponseEntity.status(response.getStatusCode())
        .header("Retry-After", Long.toString(Math.max(e.getRetryAfter().getSeconds(), 1)))
        .body(response.getBody());
  }

  // 알 수 없는 필드·타입 불일치·필수 값 누락. 받은 값은 details에 넣지 않고 경로만 알려 준다.
  @ExceptionHandler(HttpMessageNotReadableException.class)
  public ResponseEntity<ErrorResponse> handleUnreadable(
      HttpMessageNotReadableException e, HttpServletRequest request) {
    Map<String, Object> details =
        e.getCause() instanceof JsonMappingException cause
            ? Map.of("path", jsonPath(cause))
            : Map.of();
    return respond(
        request,
        HttpStatus.BAD_REQUEST,
        ErrorCodes.VALIDATION_FAILED,
        "요청 본문 형식이 계약과 맞지 않아요.",
        details);
  }

  @ExceptionHandler(MissingRequestHeaderException.class)
  public ResponseEntity<ErrorResponse> handleMissingHeader(
      MissingRequestHeaderException e, HttpServletRequest request) {
    return respond(
        request,
        HttpStatus.BAD_REQUEST,
        ErrorCodes.VALIDATION_FAILED,
        "필수 헤더가 없어요.",
        Map.of("header", e.getHeaderName()));
  }

  @ExceptionHandler(MethodArgumentTypeMismatchException.class)
  public ResponseEntity<ErrorResponse> handleTypeMismatch(
      MethodArgumentTypeMismatchException e, HttpServletRequest request) {
    return respond(
        request,
        HttpStatus.BAD_REQUEST,
        ErrorCodes.VALIDATION_FAILED,
        "요청 값 형식이 맞지 않아요.",
        Map.of("parameter", e.getName()));
  }

  @ExceptionHandler(NoResourceFoundException.class)
  public ResponseEntity<ErrorResponse> handleNotFound(HttpServletRequest request) {
    return respond(request, HttpStatus.NOT_FOUND, ErrorCodes.NOT_FOUND, "요청한 리소스가 없어요.", Map.of());
  }

  @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
  public ResponseEntity<ErrorResponse> handleMethod(HttpServletRequest request) {
    return respond(
        request,
        HttpStatus.METHOD_NOT_ALLOWED,
        ErrorCodes.METHOD_NOT_ALLOWED,
        "지원하지 않는 메서드예요.",
        Map.of());
  }

  @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
  public ResponseEntity<ErrorResponse> handleMediaType(HttpServletRequest request) {
    return respond(
        request,
        HttpStatus.UNSUPPORTED_MEDIA_TYPE,
        ErrorCodes.UNSUPPORTED_MEDIA_TYPE,
        "지원하지 않는 본문 형식이에요.",
        Map.of());
  }

  @ExceptionHandler(Exception.class)
  public ResponseEntity<ErrorResponse> handleUnexpected(Exception e, HttpServletRequest request) {
    log.error("처리하지 못한 예외 {}", e.getClass().getName(), e);
    return respond(
        request,
        HttpStatus.INTERNAL_SERVER_ERROR,
        ErrorCodes.INTERNAL_ERROR,
        "일시적인 오류가 생겼어요.",
        Map.of());
  }

  private ResponseEntity<ErrorResponse> respond(
      HttpServletRequest request,
      HttpStatus status,
      String code,
      String message,
      Map<String, ?> details) {
    return ResponseEntity.status(status)
        .body(new ErrorResponse(new ErrorBody(code, message, TraceIds.current(request), details)));
  }

  private String jsonPath(JsonMappingException e) {
    StringBuilder path = new StringBuilder();
    for (JsonMappingException.Reference ref : e.getPath()) {
      if (ref.getFieldName() != null) {
        path.append('.').append(ref.getFieldName());
      } else if (ref.getIndex() >= 0) {
        path.append('[').append(ref.getIndex()).append(']');
      }
    }
    return path.length() > 0 && path.charAt(0) == '.' ? path.substring(1) : path.toString();
  }
}
