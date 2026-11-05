package com.learnrun.feedback.weekly.summary;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.fasterxml.jackson.databind.JsonNode;
import com.learnrun.feedback.weekly.schedule.WeeklyTargetQuery;
import com.learnrun.run.Report;
import com.learnrun.run.RunSamples;
import com.learnrun.run.RunStart;
import com.learnrun.run.Tracking;
import com.learnrun.stage.RunKind;
import com.learnrun.support.EmbeddedPostgresIntegrationTest;
import com.learnrun.support.TestAccount;
import java.io.File;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * T051(SC-005): 같은 run 표본으로 서버 주간 요약의 총 거리·횟수·이동 시간이 앱 011 {@code completed_records} 요일별 거리 합과 같은지
 * 공용 사례(shared/records/weekly-summary-cases.json)로 확인한다. 앱은 같은 파일을 core/data {@code
 * WeeklySummaryParityTest}에서 읽는다. 서버는 run을 DB에 넣고 대상 run 조회부터 계산까지 실제 경로로 돌린다.
 */
class WeeklySummaryParityTest extends EmbeddedPostgresIntegrationTest {
  private static final File CASES =
      new File(
          System.getProperty(
              "learnrun.records.weekly-summary-cases.path",
              "../shared/records/weekly-summary-cases.json"));

  @Autowired WeeklyTargetQuery targets;
  @Autowired WeeklySummaryCalculator calculator;

  @Test
  void 공용_사례의_총_거리_횟수_이동_시간이_같다() throws Exception {
    JsonNode root = objectMapper.readTree(CASES);
    ZoneId zone = ZoneId.of(root.get("zoneId").asText());
    for (JsonNode sample : root.get("cases")) {
      TestAccount account = createAccount();
      for (JsonNode run : sample.get("runs")) {
        insert(account, zone, run);
      }
      LocalDate week = LocalDate.parse(sample.get("weekStart").asText());

      List<WeeklyRun> runs = targets.targetRuns(account.userId(), week);
      WeeklySummary summary = calculator.calculate(runs, null, List.of());

      JsonNode expected = sample.get("expected");
      String name = sample.get("name").asText();
      assertEquals(expected.get("runCount").asInt(), summary.runCount(), name);
      assertEquals(expected.get("distanceMeters").asDouble(), summary.distanceMeters(), 1e-6, name);
      assertEquals(expected.get("movingMs").asLong(), summary.movingMs(), name);
    }
  }

  private void insert(TestAccount account, ZoneId zone, JsonNode run) throws Exception {
    LocalDate local = LocalDate.parse(run.get("localDate").asText());
    Instant startedAt = local.atTime(run.get("hour").asInt(), 0).atZone(zone).toInstant();
    RunKind kind = RunKind.valueOf(run.get("kind").asText());
    LocalDate week = local.with(DayOfWeek.MONDAY);
    RunStart start =
        RunSamples.start(kind, startedAt, null, 65.0)
            .withZoneId(zone.getId())
            .withLocalDate(local)
            .withBelongingWeek(week);
    Tracking tracking =
        RunSamples.tracking()
            .withDistanceMeters(run.get("distanceMeters").asDouble())
            .withMovingMs(run.get("movingMs").asLong());
    Report report = RunSamples.report();
    jdbc.update(
        """
        INSERT INTO runs (id, user_id, contract_version, kind, mode, started_at, zone_id, local_date, belonging_week,
                          judgement_status, start_snapshot, tracking, report, updated_at)
        VALUES (?, ?, '1.1.0', ?, 'PHONE', ?, ?, ?, ?, ?, CAST(? AS jsonb), CAST(? AS jsonb), CAST(? AS jsonb), ?)""",
        UUID.randomUUID(),
        account.userId(),
        kind.name(),
        startedAt.atOffset(ZoneOffset.UTC),
        zone.getId(),
        local,
        week,
        run.has("judgement") ? run.get("judgement").asText() : "PASSED",
        objectMapper.writeValueAsString(start),
        objectMapper.writeValueAsString(tracking),
        objectMapper.writeValueAsString(report),
        startedAt.atOffset(ZoneOffset.UTC));
  }
}
