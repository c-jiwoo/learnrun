package com.learnrun.shared.error

data class ErrorResponse(
    val error: ErrorBody,
)

data class ErrorBody(
    val code: String,
    val message: String,
    val traceId: String,
    val details: Map<String, Any?>,
)
