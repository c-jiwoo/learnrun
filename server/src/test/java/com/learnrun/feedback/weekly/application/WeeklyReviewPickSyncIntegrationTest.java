package com.learnrun.feedback.weekly.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.learnrun.feedback.adapter.fake.FakeFeedbackProvider;
import com.learnrun.feedback.application.FeedbackRunFixture;
import com.learnrun.feedback.port.FeedbackProvider;
import com.learnrun.feedback.weekly.schedule.WeeklyReportScheduler;
import com.learnrun.run.JudgementStatus;
import com.learnrun.run.Report;
import com.learnrun.run.RunSamples;
import com.learnrun.run.RunStart;
import com.learnrun.run.RunSyncService;
import com.learnrun.run.Tracking;
import com.learnrun.shared.model.Axis;
import com.learnrun.shared.model.Goal;
import com.learnrun.stage.RunKind;
import com.learnrun.support.AuthTestConfig;
import com.learnrun.support.EmbeddedPostgresIntegrationTest;
import com.learnrun.support.MutableClock;
import com.learnrun.support.TestAccount;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.lang.Nullable;

/**
 * Bug S15P31E104-485: 앱이 올리는 것과 같은 run 동기화(start·tracking·report·judgement)로 만든 주에서 짚어보기(FR-017)가
 * 결과 화면·기록 탭과 같은 판정을 쓰는지 본다. 기록 유지 run은 004 판정 상태가 {@code NOT_APPLICABLE}이고 통과·실패는 009 {@code
 * report.passed}에만 있다. {@code judgement_status}를 SQL로 바꾸지 않는다.
 */
@Import(AuthTestConfig.class)
class WeeklyReviewPickSyncIntegrationTest extends EmbeddedPostgresIntegrationTest {
  private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
  private static final LocalDate WEEK = LocalDate.parse("2026-10-19");
  private static final Instant SEOUL_MONDAY_0305 = seoul("2026-10-26T03:05");

  @Autowired RunSyncService runSync;
  @Autowired WeeklyReportScheduler scheduler;
  @Autowired WeeklyReportWorker worker;
  @Autowired MutableClock clock;
  @Autowired FeedbackProvider provider;

  private FeedbackRunFixture fixture;

  @BeforeEach
  void setUp() {
    fixture = new FeedbackRunFixture(runSync, objectMapper, jdbc);
    ((FakeFeedbackProvider) provider).reset();
  }

  @Test
  void 기록_유지_통과_실패와_기록_도전_통과가_섞인_주에서_가장_좋았던_러닝과_아쉬웠던_러닝을_FR017대로_고른다() {
    TestAccount account = createAccount();
    UUID consent = fixture.consent(account);
    UUID maintenancePassed =
        sync(account, consent, RunKind.MAINTENANCE, seoul("2026-10-21T07:00"), true, 0.92);
    UUID maintenanceFailed =
        sync(account, consent, RunKind.MAINTENANCE, seoul("2026-10-22T07:00"), false, 0.60);
    UUID challengePassed =
        sync(account, consent, RunKind.CHALLENGE, seoul("2026-10-24T07:00"), true, 0.85);
    // 판정 없이 보관한 짧은 기록 유지 run(report.passed·비율 null)은 비율이 더 낮아도 후보가 아니다.
    UUID keptShort =
        sync(account, consent, RunKind.MAINTENANCE, seoul("2026-10-25T07:00"), null, null);

    assertEquals(
        List.of("NOT_APPLICABLE", "NOT_APPLICABLE", "PASSED", "NOT_APPLICABLE"),
        jdbc.queryForList(
            "SELECT judgement_status FROM runs WHERE user_id = ? ORDER BY started_at",
            String.class,
            account.userId()));

    assertEquals(1, scheduler.runTick(SEOUL_MONDAY_0305));

    Map<String, Object> report =
        jdbc.queryForMap(
            "SELECT summary, picks FROM weekly_reports WHERE user_id = ? AND week_start = ?",
            account.userId(),
            WEEK);
    JsonNode picks = json(report.get("picks"));
    assertEquals(2, picks.size());
    assertEquals("BEST", picks.get(0).get("role").asText());
    assertEquals(maintenancePassed.toString(), picks.get(0).get("runId").asText());
    assertEquals("PASSED", picks.get(0).get("verdict").asText());
    assertEquals(1, picks.get(0).get("ordinal").asInt());
    assertEquals("WORST", picks.get(1).get("role").asText());
    assertEquals(maintenanceFailed.toString(), picks.get(1).get("runId").asText());
    assertEquals("FAILED", picks.get(1).get("verdict").asText());
    assertEquals(2, picks.get(1).get("ordinal").asInt());

    // 수치 요약은 판정과 관계없이 대상 run 전부(짧은 보관 run 포함)다.
    assertEquals(4, json(report.get("summary")).get("runCount").asInt());

    // AI 입력의 러닝별 판정도 같은 기준이다. 입력은 worker가 부를 때 남긴다.
    clock.setNow(SEOUL_MONDAY_0305);
    assertTrue(worker.runOnce());
    JsonNode lines =
        json(jdbc.queryForObject(
                "SELECT input_summary FROM weekly_report_requests WHERE user_id = ? AND week_start = ?",
                String.class,
                account.userId(),
                WEEK))
            .get("runs");
    List<String> verdicts = new ArrayList<>();
    lines.forEach(line -> verdicts.add(line.get("verdict").asText()));
    assertEquals(List.of("PASSED", "FAILED", "PASSED", "NONE"), verdicts);
    assertEquals(
        List.of(maintenancePassed, maintenanceFailed, challengePassed, keptShort),
        List.of(
            (UUID[])
                jdbc.queryForObject(
                    "SELECT included_run_ids FROM weekly_reports WHERE user_id = ? AND week_start = ?",
                    (rs, rowNum) -> rs.getArray(1).getArray(),
                    account.userId(),
                    WEEK)));
  }

  private UUID sync(
      TestAccount account,
      UUID consent,
      RunKind kind,
      Instant startedAt,
      @Nullable Boolean passed,
      @Nullable Double ratio) {
    UUID runId = UUID.randomUUID();
    LocalDate local = startedAt.atZone(SEOUL).toLocalDate();
    RunStart start =
        RunSamples.start(kind, startedAt, null, 65.0)
            .withAiConsentId(consent)
            .withZoneId(SEOUL.getId())
            .withLocalDate(local)
            .withBelongingWeek(local.with(DayOfWeek.MONDAY));
    if (kind == RunKind.CHALLENGE) {
      // 실측 기록(1,790,000ms)이 도전 목표 기록 안이어야 통과다.
      start =
          start.withChallengeGoal(new Goal(Axis.DISTANCE, null, 5000.0, 1_800_000L, null, null));
    }
    Tracking tracking = RunSamples.tracking(startedAt.plusSeconds(1800), true);
    Report report = RunSamples.report().withPassed(passed).withInRangeTimeRatio(ratio);
    List<ObjectNode> items = new ArrayList<>();
    items.add(fixture.item(runId, "start", start, 0));
    items.add(fixture.item(runId, "tracking", tracking, 0));
    items.add(fixture.item(runId, "report", report, 0));
    // 앱은 기록 유지에도 judgement 영역을 보낸다. 004는 기록 도전만 판정하므로 기록 유지는 NOT_APPLICABLE이다.
    JudgementStatus judgement =
        kind != RunKind.CHALLENGE
            ? JudgementStatus.NOT_APPLICABLE
            : Boolean.TRUE.equals(passed) ? JudgementStatus.PASSED : JudgementStatus.FAILED;
    items.add(fixture.item(runId, "judgement", RunSamples.judgement(judgement), 0));
    fixture.sync(account, items.toArray(ObjectNode[]::new));
    return runId;
  }

  private JsonNode json(Object value) {
    try {
      return objectMapper.readTree(value.toString());
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  private static Instant seoul(String localDateTime) {
    return LocalDateTime.parse(localDateTime).atZone(SEOUL).toInstant();
  }
}
