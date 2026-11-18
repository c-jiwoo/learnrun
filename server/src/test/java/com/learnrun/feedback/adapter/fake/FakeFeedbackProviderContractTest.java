package com.learnrun.feedback.adapter.fake;

import com.learnrun.feedback.port.FeedbackProvider;
import com.learnrun.feedback.port.FeedbackProviderContractTest;
import com.learnrun.feedback.port.ProviderOutcome.FailureKind;
import com.learnrun.support.TestObjectMapper;
import java.time.Duration;
import org.springframework.lang.Nullable;

/** fake도 GMS와 같은 provider 계약을 지킨다(T008·T009). HTTP 상황은 script의 실패 종류로 흉내 낸다. */
class FakeFeedbackProviderContractTest extends FeedbackProviderContractTest {
  @Override
  protected FeedbackProvider respondingWith(String rawBody) {
    return withScript(FakeScript.raw(rawBody));
  }

  @Override
  protected FeedbackProvider respondingAfter(Duration delay) {
    return withScript(FakeScript.slow(delay));
  }

  @Override
  protected FeedbackProvider failingWithStatus(int status, @Nullable Duration retryAfter) {
    FailureKind kind =
        status == 429
            ? FailureKind.HTTP_429
            : status >= 500 ? FailureKind.HTTP_5XX : FailureKind.HTTP_4XX;
    return withScript(new FakeScript.Error(kind, retryAfter));
  }

  @Override
  protected FeedbackProvider failingToConnect() {
    return withScript(FakeScript.error(FailureKind.NETWORK));
  }

  @Override
  @Nullable
  protected Integer lastSentMaxOutputTokens() {
    // fake는 외부 요청을 보내지 않는다.
    return null;
  }

  private static FeedbackProvider withScript(FakeScript script) {
    FakeFeedbackProvider provider = new FakeFeedbackProvider(TestObjectMapper.instance);
    provider.enqueue(script);
    return provider;
  }
}
