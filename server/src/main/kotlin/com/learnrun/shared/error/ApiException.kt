package com.learnrun.shared.error

import org.springframework.http.HttpStatus

/**
 * 계약의 `{error:{code,message,traceId,details}}`로 바뀌는 예외.
 * message·details에 token·건강 수치·개인정보를 넣지 않는다(openapi info).
 */
open class ApiException(
    val status: HttpStatus,
    val code: String,
    override val message: String,
    val details: Map<String, Any?> = emptyMap(),
) : RuntimeException(message)

object ErrorCodes {
    const val VALIDATION_FAILED = "VALIDATION_FAILED"
    const val UNAUTHENTICATED = "UNAUTHENTICATED"
    const val ACCOUNT_BLOCKED = "ACCOUNT_BLOCKED"
    const val NOT_FOUND = "NOT_FOUND"
    const val METHOD_NOT_ALLOWED = "METHOD_NOT_ALLOWED"
    const val UNSUPPORTED_MEDIA_TYPE = "UNSUPPORTED_MEDIA_TYPE"
    const val REVISION_CONFLICT = "REVISION_CONFLICT"
    const val MUTATION_CONFLICT = "MUTATION_CONFLICT"
    const val INVALID_TRANSITION = "INVALID_TRANSITION"
    const val CONSENT_VERSION_CHANGED = "CONSENT_VERSION_CHANGED"
    const val CONSENT_REFERENCE_INVALID = "CONSENT_REFERENCE_INVALID"
    const val INTERNAL_ERROR = "INTERNAL_ERROR"
}

class ValidationException(
    message: String,
    details: Map<String, Any?> = emptyMap(),
) : ApiException(HttpStatus.BAD_REQUEST, ErrorCodes.VALIDATION_FAILED, message, details)

class ConflictException(
    code: String,
    message: String,
    details: Map<String, Any?> = emptyMap(),
) : ApiException(HttpStatus.CONFLICT, code, message, details)

class BusinessRuleException(
    code: String,
    message: String,
    details: Map<String, Any?> = emptyMap(),
) : ApiException(HttpStatus.UNPROCESSABLE_ENTITY, code, message, details)
