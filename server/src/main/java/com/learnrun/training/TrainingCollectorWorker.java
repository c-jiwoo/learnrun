package com.learnrun.training;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.learnrun.run.*;
import com.learnrun.shared.event.RunSection;
import com.learnrun.shared.sync.ChangeLogService;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.SneakyThrows;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@Component
@RequiredArgsConstructor
public class TrainingCollectorWorker {
  private final TrainingJobRepository jobs;
  private final RunEntityRepository runs;
  private final PseudonymLinkRepository links;
  private final TrainingRecordRepository records;
  private final TrainingEligibilityPolicy eligibility;
  private final TrainingRecordMapper recordMapper;
  private final NextRunLinker linker;
  private final ChangeLogService changeLog;
  private final JdbcTemplate jdbc;
  private final ObjectMapper mapper;
  private final Clock clock;
  private final PlatformTransactionManager transactions;

  @Scheduled(cron = "${learnrun.training.collector-cron:0 * * * * *}", zone = "UTC")
  public void run() {
    var tx = new TransactionTemplate(transactions);
    for (var job : jobs.pending()) {
      try {
        tx.executeWithoutResult(status -> collect(job));
      } catch (RuntimeException failure) {
        tx.executeWithoutResult(status -> jobs.failed(job));
      }
    }
  }

  @SneakyThrows
  private void collect(TrainingJobRepository.Job job) {
    // 계정 -> 작업 순서. 이벤트가 나중에 도착하면 삭제 뒤 새 작업으로 남아 업데이트를 잃지 않는다.
    var account = jdbc.queryForList("SELECT id FROM users WHERE id = ? FOR UPDATE", job.userId());
    if (account.isEmpty()) {
      jobs.complete(job);
      return;
    }
    changeLog.lockAccount(job.userId());
    if (!jobs.lock(job)) return;
    RunEntity run = runs.findById(job.runId()).orElse(null);
    if (run == null || !run.getUserId().equals(job.userId())) {
      jobs.complete(job);
      return;
    }
    RunStart start = mapper.readValue(run.getStartSnapshot(), RunStart.class);
    var consent = eligibility.eligible(run, start);
    if (consent == null) {
      jobs.complete(job);
      return;
    }
    var now = clock.instant();
    var link = links.getOrCreate(job.userId(), consent.id(), now);
    UUID pseudonym = (UUID) link.get("pseudonym_key");
    var found = links.runLink(run.getId());
    Map<String, Object> old = found.isEmpty() ? Map.of() : found.getFirst();
    UUID sourceRef =
        found.isEmpty()
            ? links.createRunLink(run, (UUID) link.get("id"))
            : (UUID) old.get("source_ref_key");
    var previous = records.find(sourceRef);
    // 링크와 최초 기록은 원자적으로 만든다. 남은 링크만 있으면 보관 만료로 은퇴한 원본이다.
    if (!found.isEmpty()
        && (previous == null
            || !OffsetDateTime.parse(previous.get("expires_at").asText())
                .toInstant()
                .isAfter(now))) {
      linker.relink(pseudonym);
      jobs.complete(job);
      return;
    }
    ObjectNode supplemented =
        previous == null
            ? mapper.createObjectNode()
            : (ObjectNode) previous.get("supplemented_at").deepCopy();
    boolean changed = false;
    for (RunSection section : RunSection.values()) {
      long revision = run.sectionRevision(section);
      long before =
          old.containsKey(section.getWire() + "_revision")
              ? ((Number) old.get(section.getWire() + "_revision")).longValue()
              : 0;
      if (revision > before) {
        supplemented.put(section.getWire(), now.toString());
        changed = true;
      }
    }
    if (changed || previous == null) {
      // 여정 구분 키는 가명 링크마다 따로 만들어 재동의 전후 여정을 잇지 않는다.
      UUID journeyRefKey =
          start.journeyId() == null
              ? null
              : links.journeyRefKey((UUID) link.get("id"), start.journeyId(), now);
      var values =
          recordMapper.map(
              start,
              read(run.getTracking(), Tracking.class),
              read(run.getReport(), Report.class),
              read(run.getJudgement(), Judgement.class),
              journeyRefKey);
      var heartRate = values.outcome().get("heartRate");
      if (!heartRate.isNull()
          && (previous == null || !heartRate.equals(previous.path("outcome").get("heartRate"))))
        supplemented.put("heartRate", now.toString());
      records.save(sourceRef, pseudonym, consent, start, values, supplemented, now);
      links.revisions(run);
      linker.relink(pseudonym);
    }
    jobs.complete(job);
  }

  @SneakyThrows
  private <T> T read(String json, Class<T> type) {
    return json == null ? null : mapper.readValue(json, type);
  }
}
