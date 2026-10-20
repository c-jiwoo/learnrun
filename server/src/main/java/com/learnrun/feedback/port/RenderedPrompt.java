package com.learnrun.feedback.port;

/**
 * @param promptVersion "feedback-v1"
 * @param user FeedbackInput을 템플릿에 넣은 결과
 */
public record RenderedPrompt(
    String promptVersion, String system, String user, ResponseFormat responseFormat) {}
