package com.learnrun.core.data.network

import com.learnrun.core.data.network.dto.ErrorDto
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import retrofit2.Response
import java.io.IOException
import java.time.Duration

/**
 * 단발 API 호출 결과를 [DomainResult]로 바꾼다. outbox를 거치지 않는 인증·복원 호출이 쓴다.
 * 네트워크 오류는 Offline, 401은 Unauthenticated, 403·409·410은 Conflict, 429·5xx는 Unavailable, 그 밖의 4xx는 Validation이다.
 * 오류 본문의 code만 꺼내고 message는 남기지 않는다.
 */
internal suspend fun <T> apiCall(block: suspend () -> Response<T>): DomainResult<T> {
    val response =
        try {
            block()
        } catch (_: IOException) {
            return DomainResult.Failure(DomainError.Offline)
        }
    val body = response.body()
    if (response.isSuccessful && body != null) return DomainResult.Success(body)
    return DomainResult.Failure(response.toDomainError())
}

internal fun Response<*>.toDomainError(): DomainError {
    val status = code()
    val code = errorCode() ?: "HTTP_$status"
    return when {
        status == HTTP_UNAUTHORIZED -> DomainError.Unauthenticated
        status == HTTP_FORBIDDEN || status == HTTP_CONFLICT || status == HTTP_GONE -> DomainError.Conflict(code)
        status == HTTP_TOO_MANY || status >= HTTP_SERVER_ERROR -> DomainError.Unavailable(retryAfter())
        else -> DomainError.Validation(code)
    }
}

private fun Response<*>.errorCode(): String? =
    errorBody()?.string()?.let { text ->
        runCatching {
            NetworkJson.json
                .decodeFromString(ErrorDto.serializer(), text)
                .error.code
        }.getOrNull()
    }

private fun Response<*>.retryAfter(): Duration? = headers()["Retry-After"]?.toLongOrNull()?.let { Duration.ofSeconds(it) }

private const val HTTP_UNAUTHORIZED = 401
private const val HTTP_FORBIDDEN = 403
private const val HTTP_CONFLICT = 409
private const val HTTP_GONE = 410
private const val HTTP_TOO_MANY = 429
private const val HTTP_SERVER_ERROR = 500
