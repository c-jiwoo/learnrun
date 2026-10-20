package com.learnrun.feedback.port;

/*
 * 010 contracts/feedback-provider.md 1.0.0의 port 선언이다(001 계약 1.1.0).
 * 구현(GmsFeedbackProvider·FakeFeedbackProvider)·ConsentGate·feedback.provider 설정은 010이 만든다.
 * 한 번의 generate 호출은 외부 요청 한 번이다. 재시도·동의·저장은 provider 밖에서 한다.
 */
public interface FeedbackProvider {
  /** "gms", "fake" */
  String name();

  /**
   * 응답을 받을 때까지 막히는 동기 호출이다. HTTP 요청 thread에서 부르지 않는다. timeout을 지키고 예외를 던지지 않는다. 실패는 {@link
   * ProviderOutcome.Failure}로 돌려준다.
   */
  ProviderOutcome generate(ProviderRequest request);
}
