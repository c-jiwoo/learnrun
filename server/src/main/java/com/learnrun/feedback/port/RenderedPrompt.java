package com.learnrun.feedback.port;

/**
 * @param promptVersion "feedback-v1" | "report-v1" | "weekly-v1"
 * @param user 입력 요약을 템플릿에 넣은 결과
 * @param responseFormat 템플릿이 요구한 응답 모양
 * @param maxOutputTokens GMS {@code max_output_tokens}(추론 토큰 포함). 템플릿 버전마다 정한다.
 */
public record RenderedPrompt(
    String promptVersion,
    String system,
    String user,
    ResponseFormat responseFormat,
    int maxOutputTokens) {
  public RenderedPrompt {
    if (maxOutputTokens <= 0) {
      throw new IllegalArgumentException("maxOutputTokens는 0보다 커야 한다: " + maxOutputTokens);
    }
  }
}
