package com.learnrun.feedback.application;

import static org.junit.jupiter.api.Assertions.*;

import com.learnrun.feedback.adapter.fake.FakeFeedbackProvider;
import com.learnrun.feedback.adapter.fake.FakeScript;
import com.learnrun.feedback.port.ProviderOutcome.FailureKind;
import com.learnrun.feedback.prompt.PromptTemplateRegistry;
import com.learnrun.run.RunSyncService;
import com.learnrun.support.EmbeddedPostgresIntegrationTest;
import java.time.*;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;

/** T055: 실제 새 템플릿으로 생성·실패·탈락·시간 초과의 상태별 운영 기록을 확인한다. */
@SpringBootTest(properties = "learnrun.feedback.prompt-version=feedback-test-v2")
class FeedbackStoredVersionsIntegrationTest extends EmbeddedPostgresIntegrationTest {
  @Autowired RunSyncService runSync;
  @Autowired ApplicationContext context;
  @Autowired PromptTemplateRegistry prompts;

  @Test
  void 최종_상태마다_입력과_지연과_실제_판정_버전을_남긴다() {
    for (String expected : List.of("GENERATED", "FAILED", "REJECTED", "TIMED_OUT")) {
      var clock = new MutableClock();
      var fake =
          new FakeFeedbackProvider(
              objectMapper,
              duration -> {
                clock.now = clock.now.plus(duration);
                return true;
              },
              false);
      switch (expected) {
        case "GENERATED" ->
            fake.enqueue(FakeScript.ok(List.of("오늘 목표 페이스 안에서 82% 달렸어요."), "MAINTENANCE"));
        case "FAILED" ->
            fake.enqueue(
                FakeScript.error(FailureKind.HTTP_5XX), FakeScript.error(FailureKind.HTTP_5XX));
        case "REJECTED" -> fake.enqueue(FakeScript.ok(List.of("무릎 염증 때문에 느려졌어요."), "MAINTENANCE"));
        case "TIMED_OUT" ->
            fake.enqueue(
                FakeScript.slow(Duration.ofSeconds(25)), FakeScript.slow(Duration.ofSeconds(25)));
        default -> throw new AssertionError(expected);
      }
      UUID run = pending();
      FeedbackWorker controlled = TestWorkers.create(context, fake, clock);
      try {
        while (controlled.runOnce()) {
          /* 재시도 대기까지 소비한다. */
        }
      } finally {
        TestWorkers.close(controlled);
      }
      var row = jdbc.queryForMap("SELECT * FROM feedback_requests WHERE run_id = ?", run);
      assertEquals(expected, row.get("status"));
      assertNotNull(row.get("input_summary"));
      assertNotNull(row.get("latency_ms"));
      assertEquals(prompts.versions().prompt(), row.get("prompt_version"));
      assertEquals(prompts.versions().inputItems(), row.get("input_items_version"));
      assertEquals(prompts.versions().validator(), row.get("validator_version"));
      assertEquals(prompts.versions().coachRules(), row.get("coach_rules_version"));
      int sentences =
          jdbc.queryForObject(
              "SELECT jsonb_array_length(sentences) FROM feedback_results WHERE run_id = ?",
              Integer.class,
              run);
      if (expected.equals("GENERATED")) {
        assertTrue(sentences > 0);
        assertNull(row.get("failure_reason"));
      } else {
        assertEquals(0, sentences);
        assertNotNull(row.get("failure_reason"));
      }
    }
  }

  @Test
  void 배포_전_대기_요청도_실제_사용한_새_버전을_남긴다() {
    UUID run = pending();
    // 이전 배포에서 대기 중이던 행을 복원한다. worker는 새 템플릿으로 처리한다.
    jdbc.update(
        "UPDATE feedback_requests SET prompt_version = 'feedback-v1', validator_version = 'old-validator' WHERE run_id = ?",
        run);
    var fake = new FakeFeedbackProvider(objectMapper, duration -> true, false);
    fake.enqueue(FakeScript.ok(List.of("오늘 목표 페이스 안에서 82% 달렸어요."), "MAINTENANCE"));
    var controlled = TestWorkers.create(context, fake, Clock.systemUTC());
    try {
      assertTrue(controlled.runOnce());
    } finally {
      TestWorkers.close(controlled);
    }
    assertEquals(
        "feedback-test-v2",
        jdbc.queryForObject(
            "SELECT prompt_version FROM feedback_requests WHERE run_id = ?", String.class, run));
    assertEquals(
        prompts.versions().validator(),
        jdbc.queryForObject(
            "SELECT validator_version FROM feedback_requests WHERE run_id = ?", String.class, run));
  }

  private UUID pending() {
    var account = createAccount();
    var fixture = new FeedbackRunFixture(runSync, objectMapper, jdbc);
    return fixture.syncRun(account, fixture.consent(account), FeedbackRunFixture.STARTED_AT);
  }

  private static final class MutableClock extends Clock {
    private Instant now = Instant.now();

    public ZoneId getZone() {
      return ZoneOffset.UTC;
    }

    public Clock withZone(ZoneId zone) {
      return Clock.fixed(now, zone);
    }

    public Instant instant() {
      return now;
    }
  }
}
