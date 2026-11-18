package com.learnrun.feedback.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.learnrun.feedback.FeedbackProperties;
import com.learnrun.feedback.adapter.fake.FakeFeedbackProvider;
import com.learnrun.feedback.adapter.fake.FakeScript;
import com.learnrun.feedback.input.FeedbackInputAssembler;
import com.learnrun.feedback.input.LevelGuidanceReader;
import com.learnrun.feedback.input.PlacementReader;
import com.learnrun.feedback.port.FeedbackProvider;
import com.learnrun.feedback.port.ProviderOutcome;
import com.learnrun.feedback.port.ProviderOutcome.FailureKind;
import com.learnrun.feedback.port.ProviderRequest;
import com.learnrun.feedback.prompt.PromptTemplateRegistry;
import com.learnrun.feedback.validation.RecommendationReasonValidator;
import com.learnrun.feedback.validation.ReportOutputValidator;
import com.learnrun.run.RunEntityRepository;
import com.learnrun.run.RunSyncService;
import com.learnrun.support.EmbeddedPostgresIntegrationTest;
import com.learnrun.support.MutableClock;
import com.learnrun.support.TestAccount;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * T037: 재시도는 timeout·네트워크·5xx·429만 1회 한다(FR-015, research R7). 4xx와 검사 탈락은 다시 부르지 않고, 3번째 외부 호출은
 * 없다. 두 시도 모두 timeout이면 TIMED_OUT, 그 밖의 실패는 FAILED다. 지연은 실제로 기다리지 않고 fake가 테스트 시계를 앞으로 돌린다.
 */
@ExtendWith(OutputCaptureExtension.class)
class FeedbackWorkerRetryTest extends EmbeddedPostgresIntegrationTest {
  @Autowired RunSyncService runSync;
  @Autowired FeedbackProperties properties;
  @Autowired TransactionTemplate transaction;
  @Autowired RunEntityRepository runs;
  @Autowired FeedbackRequestRepository requests;
  @Autowired FeedbackResultWriter resultWriter;
  @Autowired ConsentGate consentGate;
  @Autowired FeedbackSettingsService settings;
  @Autowired InputItemsPendingConsentGuard pendingConsentGuard;
  @Autowired InputItemsVersionGuard versionGuard;
  @Autowired FeedbackInputAssembler assembler;
  @Autowired LevelGuidanceReader levelGuidance;
  @Autowired PlacementReader placements;
  @Autowired PromptTemplateRegistry prompts;
  @Autowired ReportOutputValidator validator;
  @Autowired RecommendationReasonValidator reasonValidator;

  private final MutableClock clock = new MutableClock();
  private final List<Integer> attempts = new ArrayList<>();
  private FakeFeedbackProvider fake;
  private FeedbackWorker worker;
  private UUID runId;

  @BeforeEach
  void setUp() {
    FeedbackRunFixture fixture = new FeedbackRunFixture(runSync, objectMapper, jdbc);
    fake =
        new FakeFeedbackProvider(
            objectMapper,
            duration -> {
              clock.setNow(clock.getNow().plus(duration));
              return true;
            },
            false);
    FeedbackProvider counting =
        new FeedbackProvider() {
          @Override
          public String name() {
            return fake.name();
          }

          @Override
          public ProviderOutcome generate(ProviderRequest request) {
            attempts.add(request.attempt());
            return fake.generate(request);
          }
        };
    worker =
        new FeedbackWorker(
            properties,
            jdbc,
            transaction,
            runs,
            requests,
            resultWriter,
            consentGate,
            settings,
            pendingConsentGuard,
            versionGuard,
            assembler,
            levelGuidance,
            placements,
            prompts,
            counting,
            validator,
            reasonValidator,
            objectMapper,
            clock);
    TestAccount account = createAccount();
    runId = fixture.syncRun(account, fixture.consent(account), FeedbackRunFixture.STARTED_AT);
  }

  @AfterEach
  void tearDown() {
    worker.shutdown();
  }

  @Test
  void 서버_오류가_두_번이면_FAILED이고_세_번째_호출은_없다() {
    fake.enqueue(FakeScript.error(FailureKind.HTTP_5XX), FakeScript.error(FailureKind.HTTP_5XX));

    drain();

    assertEquals("FAILED", requestValue("status"));
    assertEquals("HTTP_5XX", requestValue("failure_reason"));
    assertEquals("2", requestValue("attempts"));
    assertEquals(List.of(1, 2), attempts);
    assertEquals("FAILED", resultValue("status"));
  }

  @Test
  void 서버_오류나_네트워크_오류_뒤_두_번째에_성공하면_GENERATED다() {
    for (FailureKind first : List.of(FailureKind.HTTP_5XX, FailureKind.NETWORK)) {
      attempts.clear();
      jdbc.update(
          "UPDATE feedback_requests SET status = 'PENDING', attempts = 0 WHERE run_id = ?", runId);
      fake.enqueue(
          FakeScript.error(first), FakeScript.ok(List.of("오늘도 끝까지 잘 달렸어요."), "MAINTENANCE"));

      drain();

      assertEquals("GENERATED", requestValue("status"), first.name());
      assertNull(requestValue("failure_reason"), first.name());
      assertEquals("2", requestValue("attempts"));
      assertEquals(List.of(1, 2), attempts);
    }
  }

  @Test
  void 두_시도_모두_시간_초과면_TIMED_OUT이다() {
    fake.enqueue(FakeScript.slow(Duration.ofSeconds(25)), FakeScript.slow(Duration.ofSeconds(25)));

    drain();

    assertEquals("TIMED_OUT", requestValue("status"));
    assertEquals("TIMEOUT", requestValue("failure_reason"));
    assertEquals(List.of(1, 2), attempts);
    assertEquals("TIMED_OUT", resultValue("status"));
  }

  @Test
  void 시간_초과_뒤_서버_오류면_FAILED다() {
    fake.enqueue(FakeScript.slow(Duration.ofSeconds(25)), FakeScript.error(FailureKind.HTTP_5XX));

    drain();

    assertEquals("FAILED", requestValue("status"));
    assertEquals("HTTP_5XX", requestValue("failure_reason"));
  }

  @Test
  void 십칠_초_걸려도_생성되고_보조_지표만_false다() {
    fake.enqueue(FakeScript.slow(Duration.ofSeconds(17)));

    drain();

    assertEquals("GENERATED", requestValue("status"));
    assertEquals("false", resultValue("display_on_result"));
    assertEquals(List.of(1), attempts);
  }

  @Test
  void 요청_한도_초과는_Retry_After가_hard_timeout_안이면_그만큼_기다렸다_다시_부른다() {
    fake.enqueue(
        new FakeScript.Error(FailureKind.HTTP_429, Duration.ofSeconds(5)),
        FakeScript.ok(List.of("오늘도 끝까지 잘 달렸어요."), "MAINTENANCE"));

    assertTrue(worker.runOnce());
    assertEquals("PENDING", requestValue("status"));
    assertFalse(worker.runOnce(), "Retry-After 전에는 다시 부르지 않는다");

    clock.setNow(clock.getNow().plusSeconds(5));
    drain();

    assertEquals("GENERATED", requestValue("status"));
    assertEquals(List.of(1, 2), attempts);
  }

  @Test
  void 요청_한도_초과의_Retry_After가_hard_timeout보다_길면_바로_FAILED다() {
    fake.enqueue(new FakeScript.Error(FailureKind.HTTP_429, Duration.ofSeconds(30)));

    drain();

    assertEquals("FAILED", requestValue("status"));
    assertEquals("HTTP_429", requestValue("failure_reason"));
    assertEquals(List.of(1), attempts);
  }

  @Test
  void 그_밖의_요청_오류와_검사_탈락은_다시_부르지_않는다() {
    fake.enqueue(FakeScript.error(FailureKind.HTTP_4XX));
    drain();
    assertEquals("FAILED", requestValue("status"));
    assertEquals("HTTP_4XX", requestValue("failure_reason"));
    assertEquals(List.of(1), attempts);

    attempts.clear();
    jdbc.update(
        "UPDATE feedback_requests SET status = 'PENDING', attempts = 0 WHERE run_id = ?", runId);
    fake.enqueue(FakeScript.ok(List.of("오늘 7km를 잘 달렸어요."), "MAINTENANCE"));
    drain();
    assertEquals("REJECTED", requestValue("status"));
    assertEquals("NUMBER_MISMATCH", requestValue("failure_reason"));
    assertEquals(List.of(1), attempts);
  }

  @Test
  void 로그에는_요청_id와_시도_결과만_남고_문장은_남지_않는다(CapturedOutput output) {
    fake.enqueue(FakeScript.ok(List.of("오늘 목표 페이스 안에서 끝까지 달렸어요."), "MAINTENANCE"));

    drain();

    String id = requestValue("id");
    assertTrue(
        output
            .getAll()
            .contains(
                "feedback attempt requestId=" + id + " attempt=1 provider=fake outcome=SUCCESS"),
        "시도 로그가 없다");
    assertFalse(output.getAll().contains("끝까지 달렸어요"), "응답 문장이 로그에 남았다");
    assertEquals("GENERATED", requestValue("status"));
  }

  private void drain() {
    for (int i = 0; i < 10 && worker.runOnce(); i++) {
      // 하나씩 처리한다.
    }
  }

  private String requestValue(String column) {
    Map<String, Object> row =
        jdbc.queryForMap("SELECT * FROM feedback_requests WHERE run_id = ?", runId);
    Object value = row.get(column);
    return value == null ? null : value.toString();
  }

  private String resultValue(String column) {
    Map<String, Object> row =
        jdbc.queryForMap("SELECT * FROM feedback_results WHERE run_id = ?", runId);
    Object value = row.get(column);
    return value == null ? null : value.toString();
  }
}
