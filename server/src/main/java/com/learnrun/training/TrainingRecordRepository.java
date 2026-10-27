package com.learnrun.training;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnrun.consent.ConsentRecord;
import com.learnrun.run.RunStart;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.SneakyThrows;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class TrainingRecordRepository {
  private final JdbcTemplate jdbc;
  private final ObjectMapper mapper;

  @SneakyThrows
  JsonNode find(UUID sourceRef) {
    var rows =
        jdbc.queryForList(
            "SELECT row_to_json(t)::text FROM training.training_records t WHERE source_ref_key = ?",
            String.class,
            sourceRef);
    return rows.isEmpty() ? null : mapper.readTree(rows.getFirst());
  }

  void save(
      UUID sourceRef,
      UUID pseudonym,
      ConsentRecord consent,
      RunStart start,
      TrainingRecordMapper.Values values,
      JsonNode supplemented,
      Instant now) {
    jdbc.update(
        """
        INSERT INTO training.training_records
        (source_ref_key, pseudonym_key, consent_text_version, consent_agreed_at,
         sequence_index, day_of_week, start_hour_local, start_conditions, outcome, signals,
         recommendation, environment, supplemented_at, created_at, updated_at, expires_at)
        VALUES (?, ?, ?, ?, 0, ?, ?, ?::jsonb, ?::jsonb, ?::jsonb, ?::jsonb, ?::jsonb, ?::jsonb, ?, ?, ?)
        ON CONFLICT (source_ref_key) DO UPDATE SET start_conditions = EXCLUDED.start_conditions,
        outcome = EXCLUDED.outcome, signals = EXCLUDED.signals, recommendation = EXCLUDED.recommendation,
        environment = EXCLUDED.environment, supplemented_at = EXCLUDED.supplemented_at,
        updated_at = EXCLUDED.updated_at
        """,
        sourceRef,
        pseudonym,
        consent.textVersion(),
        consent.agreedAt().atOffset(ZoneOffset.UTC),
        start.localDate().getDayOfWeek().getValue(),
        start.startedAt().atZone(ZoneId.of(start.zoneId())).getHour(),
        values.startConditions().toString(),
        values.outcome().toString(),
        values.signals().toString(),
        values.recommendation().toString(),
        values.environment().toString(),
        supplemented.toString(),
        now.atOffset(ZoneOffset.UTC),
        now.atOffset(ZoneOffset.UTC),
        now.atZone(ZoneOffset.UTC).plusYears(2).toOffsetDateTime());
  }
}
