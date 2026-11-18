package com.learnrun.feedback.weekly.application;

import com.learnrun.feedback.application.FeedbackRunFixture;
import com.learnrun.run.RunSamples;
import com.learnrun.run.RunStart;
import com.learnrun.support.TestAccount;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.lang.Nullable;

/** US3 주간 리포트 테스트가 함께 쓰는 run 표본과 행 조회. run은 001 동기화로 넣고 기록 유지 통과로 판정해 둔다. */
final class WeeklyReportFixture {
  static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

  /** 대상 주 2026-10-19(월). 주가 끝난 뒤 첫 월요일은 2026-10-26이다. */
  static final LocalDate WEEK = LocalDate.parse("2026-10-19");

  static final List<String> TRENDS = List.of("페이스가 고르게 유지됐어요.", "몸 상태도 괜찮았어요.");
  static final List<String> PLAN = List.of("이번 주도 지금처럼 달려요.", "가볍게 시작해요.");

  private final FeedbackRunFixture runs;
  private final JdbcTemplate jdbc;

  WeeklyReportFixture(FeedbackRunFixture runs, JdbcTemplate jdbc) {
    this.runs = runs;
    this.jdbc = jdbc;
  }

  UUID consent(TestAccount account) {
    return runs.consent(account);
  }

  /** 수(10-21)·목(10-22)·토(10-24) 서울 07:00에 달린 run 셋. */
  List<UUID> threeRuns(TestAccount account) {
    UUID consent = consent(account);
    return List.of(
        run(account, consent, seoul("2026-10-21T07:00")),
        run(account, consent, seoul("2026-10-22T07:00")),
        run(account, consent, seoul("2026-10-24T07:00")));
  }

  /** 서울에서 {@code startedAt}에 시작해 30분 달린 run. 소속 주는 그 날짜의 월요일이다. */
  UUID run(TestAccount account, @Nullable UUID consent, Instant startedAt) {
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

  Map<String, Object> report(TestAccount account) {
    return jdbc.queryForMap(
        "SELECT * FROM weekly_reports WHERE user_id = ? AND week_start = ?",
        account.userId(),
        WEEK);
  }

  Map<String, Object> request(TestAccount account, int generation) {
    return jdbc.queryForMap(
        "SELECT * FROM weekly_report_requests WHERE user_id = ? AND week_start = ? AND generation = ?",
        account.userId(),
        WEEK,
        generation);
  }

  int count(String table, TestAccount account) {
    return jdbc.queryForObject(
        "SELECT count(*) FROM " + table + " WHERE user_id = ?", Integer.class, account.userId());
  }

  List<UUID> includedRunIds(TestAccount account) {
    return jdbc.queryForObject(
        "SELECT included_run_ids FROM weekly_reports WHERE user_id = ? AND week_start = ?",
        (rs, rowNum) -> List.of((UUID[]) rs.getArray(1).getArray()),
        account.userId(),
        WEEK);
  }

  static Instant seoul(String localDateTime) {
    return LocalDateTime.parse(localDateTime).atZone(SEOUL).toInstant();
  }
}
