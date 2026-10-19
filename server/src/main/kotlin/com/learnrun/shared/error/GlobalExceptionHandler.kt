package com.learnrun.shared.error

import com.fasterxml.jackson.databind.JsonMappingException
import com.learnrun.auth.RateLimitedException
import com.learnrun.shared.web.TraceIds
import jakarta.servlet.http.HttpServletRequest
import org.slf4j.LoggerFactory
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.http.converter.HttpMessageNotReadableException
import org.springframework.web.HttpMediaTypeNotSupportedException
import org.springframework.web.HttpRequestMethodNotSupportedException
import org.springframework.web.bind.MissingRequestHeaderException
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException
import org.springframework.web.servlet.resource.NoResourceFoundException

@RestControllerAdvice
class GlobalExceptionHandler {
    private val log = LoggerFactory.getLogger(javaClass)

    @ExceptionHandler(ApiException::class)
    fun handleApi(
        e: ApiException,
        request: HttpServletRequest,
    ): ResponseEntity<ErrorResponse> = respond(request, e.status, e.code, e.message, e.details)

    // openapi Failure: 429는 Retry-After(초)를 같이 준다.
    @ExceptionHandler(RateLimitedException::class)
    fun handleRateLimited(
        e: RateLimitedException,
        request: HttpServletRequest,
    ): ResponseEntity<ErrorResponse> {
        val response = respond(request, e.status, e.code, e.message)
        return ResponseEntity
            .status(response.statusCode)
            .header(
                "Retry-After",
                e.retryAfter.seconds
                    .coerceAtLeast(1)
                    .toString(),
            ).body(response.body)
    }

    // 알 수 없는 필드·타입 불일치·필수 값 누락. 받은 값은 details에 넣지 않고 경로만 알려 준다.
    @ExceptionHandler(HttpMessageNotReadableException::class)
    fun handleUnreadable(
        e: HttpMessageNotReadableException,
        request: HttpServletRequest,
    ): ResponseEntity<ErrorResponse> {
        val cause = e.cause as? JsonMappingException
        val details = cause?.let { mapOf("path" to jsonPath(it)) } ?: emptyMap()
        return respond(request, HttpStatus.BAD_REQUEST, ErrorCodes.VALIDATION_FAILED, "요청 본문 형식이 계약과 맞지 않아요.", details)
    }

    @ExceptionHandler(MissingRequestHeaderException::class)
    fun handleMissingHeader(
        e: MissingRequestHeaderException,
        request: HttpServletRequest,
    ): ResponseEntity<ErrorResponse> =
        respond(request, HttpStatus.BAD_REQUEST, ErrorCodes.VALIDATION_FAILED, "필수 헤더가 없어요.", mapOf("header" to e.headerName))

    @ExceptionHandler(MethodArgumentTypeMismatchException::class)
    fun handleTypeMismatch(
        e: MethodArgumentTypeMismatchException,
        request: HttpServletRequest,
    ): ResponseEntity<ErrorResponse> =
        respond(request, HttpStatus.BAD_REQUEST, ErrorCodes.VALIDATION_FAILED, "요청 값 형식이 맞지 않아요.", mapOf("parameter" to e.name))

    @ExceptionHandler(NoResourceFoundException::class)
    fun handleNotFound(request: HttpServletRequest): ResponseEntity<ErrorResponse> =
        respond(request, HttpStatus.NOT_FOUND, ErrorCodes.NOT_FOUND, "요청한 리소스가 없어요.")

    @ExceptionHandler(HttpRequestMethodNotSupportedException::class)
    fun handleMethod(request: HttpServletRequest): ResponseEntity<ErrorResponse> =
        respond(request, HttpStatus.METHOD_NOT_ALLOWED, ErrorCodes.METHOD_NOT_ALLOWED, "지원하지 않는 메서드예요.")

    @ExceptionHandler(HttpMediaTypeNotSupportedException::class)
    fun handleMediaType(request: HttpServletRequest): ResponseEntity<ErrorResponse> =
        respond(request, HttpStatus.UNSUPPORTED_MEDIA_TYPE, ErrorCodes.UNSUPPORTED_MEDIA_TYPE, "지원하지 않는 본문 형식이에요.")

    @ExceptionHandler(Exception::class)
    fun handleUnexpected(
        e: Exception,
        request: HttpServletRequest,
    ): ResponseEntity<ErrorResponse> {
        log.error("처리하지 못한 예외 {}", e.javaClass.name, e)
        return respond(request, HttpStatus.INTERNAL_SERVER_ERROR, ErrorCodes.INTERNAL_ERROR, "일시적인 오류가 생겼어요.")
    }

    private fun respond(
        request: HttpServletRequest,
        status: HttpStatus,
        code: String,
        message: String,
        details: Map<String, Any?> = emptyMap(),
    ): ResponseEntity<ErrorResponse> =
        ResponseEntity.status(status).body(ErrorResponse(ErrorBody(code, message, TraceIds.current(request), details)))

    private fun jsonPath(e: JsonMappingException): String =
        e.path
            .joinToString(separator = "") { ref ->
                when {
                    ref.fieldName != null -> ".${ref.fieldName}"
                    ref.index >= 0 -> "[${ref.index}]"
                    else -> ""
                }
            }.removePrefix(".")
}
