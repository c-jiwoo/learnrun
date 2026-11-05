package com.learnrun.feedback.weekly;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnrun.feedback.adapter.fake.FakeScript;
import com.learnrun.feedback.application.FeedbackRunFixture;
import com.learnrun.run.RunSamples;
import com.learnrun.run.RunStart;
import com.learnrun.run.RunSyncService;
import com.learnrun.support.TestAccount;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 018 운영자 테스트(US6)용 주간 리포트 준비. 대상 주는 2026-10-19(월) 주이고, 서울 사용자의 리포트는 {@link #SEOUL_MONDAY_0305}
 * tick에 만들어진다. 대상 run 셋은 수·목·토 07:00(서울) 기록 유지 통과 run이다.
 */
public final class WeeklyReportFixture {
  public static final LocalDate WEEK = LocalDate.parse("2026-10-19");
  public static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
  public static final Instant SEOUL_MONDAY_0305 =
      LocalDateTime.parse("2026-10-26T03:05").atZone(SEOUL).toInstant();

  private final FeedbackRunFixture runs;
  private final JdbcTemplate jdbc;

  public WeeklyReportFixture(RunSyncService runSync, ObjectMapper objectMapper, JdbcTemplate jdbc) {
    this.runs = new FeedbackRunFixture(runSync, objectMapper, jdbc);
    this.jdbc = jdbc;
  }

  /** 동의한 계정에 대상 run 셋을 올린다. 각 run의 러닝 리포트 요청도 함께 만들어진다. */
  public List<UUID> threeRuns(TestAccount account) {
    UUID consent = runs.consent(account);
    return List.of(
        syncRun(account, consent, at("2026-10-21T07:00")),
        syncRun(account, consent, at("2026-10-22T07:00")),
        syncRun(account, consent, at("2026-10-24T07:00")));
  }

  /** 검사를 통과하는 주간 AI 글 script. 숫자를 쓰지 않는다. */
  public static FakeScript.Weekly passingWeekly() {
    return FakeScript.weekly(
        List.of("지난주에도 꾸준히 달렸어요."),
        List.of("가장 길게 달린 러닝이었어요."),
        List.of("페이스가 조금 흔들렸어요."),
        List.of("페이스가 고르게 유지됐어요.", "몸 상태도 괜찮았어요."),
        List.of("이번 주도 지금처럼 달려요.", "가볍게 시작해요."));
  }

  private UUID syncRun(TestAccount account, UUID consent, Instant startedAt) {
    UUID runId = UUID.randomUUID();
    LocalDate local = startedAt.atZone(SEOUL).toLocalDate();
    RunStart start =
        RunSamples.start(startedAt, consent, null)
            .withZoneId(SEOUL.getId())
            .withLocalDate(local)
            .withBelongingWeek(local.with(DayOfWeek.MONDAY));
    runs.sync(
        account,
        runs.item(runId, "start", start, 0),
        runs.item(runId, "tracking", RunSamples.tracking(startedAt.plusSeconds(1800), true), 0),
        runs.item(runId, "report", RunSamples.report(), 0));
    jdbc.update("UPDATE runs SET judgement_status = 'PASSED' WHERE id = ?", runId);
    return runId;
  }

  private static Instant at(String localDateTime) {
    return LocalDateTime.parse(localDateTime).atZone(SEOUL).toInstant();
  }
}
