package com.learnrun.feedback.port

import java.time.Duration
import java.util.UUID

/*
 * 010 contracts/feedback-provider.md 1.0.0의 port 선언이다(001 계약 1.1.0).
 * 구현(GmsFeedbackProvider·FakeFeedbackProvider)·ConsentGate·feedback.provider 설정은 010이 만든다.
 * 한 번의 generate 호출은 외부 요청 한 번이다. 재시도·동의·저장은 provider 밖에서 한다.
 */
interface FeedbackProvider {
    /** "gms", "fake" */
    val name: String

    /** timeout을 지키고 예외를 던지지 않는다. 실패는 [ProviderOutcome.Failure]로 돌려준다. */
    suspend fun generate(request: ProviderRequest): ProviderOutcome
}

data class ProviderRequest(
    // feedback_requests.id. 외부로 보내지 않는다.
    val requestId: UUID,
    // 1 또는 2
    val attempt: Int,
    val prompt: RenderedPrompt,
    // 시도별 hard timeout
    val timeout: Duration,
)

data class RenderedPrompt(
    // "feedback-v1"
    val promptVersion: String,
    val system: String,
    // FeedbackInput을 템플릿에 넣은 결과
    val user: String,
    val responseFormat: ResponseFormat,
)

enum class ResponseFormat {
    JSON_SENTENCES,
}

sealed interface ProviderOutcome {
    data class Success(
        val rawText: String,
        val parsed: ProviderOutput?,
        val model: String?,
        val latency: Duration,
    ) : ProviderOutcome

    data class Failure(
        val kind: FailureKind,
        val retryAfter: Duration?,
        val latency: Duration,
    ) : ProviderOutcome

    enum class FailureKind {
        TIMEOUT,
        NETWORK,
        HTTP_429,
        HTTP_5XX,
        HTTP_4XX,
        UNAVAILABLE,
    }
}

data class ProviderOutput(
    // 검사 전 원문. 개수·길이 제한은 validator가 본다.
    val sentences: List<String>,
    // MAINTENANCE | CHALLENGE | PACE_EVEN | SLOW_DOWN | REST | NONE
    val nextAction: String?,
)
