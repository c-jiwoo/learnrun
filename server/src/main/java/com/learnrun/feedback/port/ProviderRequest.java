package com.learnrun.feedback.port;

import java.time.Duration;
import java.util.UUID;

/**
 * @param requestId feedback_requests.id. 외부로 보내지 않는다.
 * @param attempt 1 또는 2
 * @param timeout 시도별 hard timeout
 */
public record ProviderRequest(
    UUID requestId, int attempt, RenderedPrompt prompt, Duration timeout) {}
