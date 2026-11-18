package com.learnrun.consent;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.lang.Nullable;

/** 동의 테스트 표본. 서버 API로 만들 수 없는 과거 시각 행(fixture 재생)은 표에 직접 넣는다. */
public final class ConsentSamples {
  /** TRAINING seed 문구 버전. */
  static final String SEED_VERSION = "1.0.0";

  /** 효력 있는 AI_FEEDBACK 문구 버전(V36, S15P31E104-279). */
  static final String AI_VERSION = "1.1.0";

  private ConsentSamples() {}

  /** 종류별 효력 있는 seed 문구 버전. */
  static String version(ConsentKind kind) {
    return kind == ConsentKind.AI_FEEDBACK ? AI_VERSION : SEED_VERSION;
  }

  static UUID insertConsent(
      JdbcTemplate jdbc,
      UUID userId,
      ConsentKind kind,
      Instant agreedAt,
      String textVersion,
      @Nullable Instant withdrawnAt) {
    UUID id = UUID.randomUUID();
    jdbc.update(
        """
        INSERT INTO consent_records
            (id, user_id, kind, text_version, agreed_at, withdrawn_at, withdrawal_observed_at, server_received_at)
        VALUES (?, ?, ?, ?, ?, ?, ?, ?)""",
        id,
        userId,
        kind.name(),
        textVersion,
        agreedAt.atOffset(ZoneOffset.UTC),
        utc(withdrawnAt),
        utc(withdrawnAt),
        agreedAt.atOffset(ZoneOffset.UTC));
    return id;
  }

  /** 새 문구 버전 발효. 테스트가 끝나면 {@link #deleteAddedDocuments}로 지운다. */
  static void insertDocument(
      JdbcTemplate jdbc, ConsentKind kind, String textVersion, Instant effectiveAt) {
    jdbc.update(
        "INSERT INTO consent_documents (kind, text_version, effective_at, required_for_signup, body)"
            + " VALUES (?, ?, ?, ?, ?)",
        kind.name(),
        textVersion,
        effectiveAt.atOffset(ZoneOffset.UTC),
        kind == ConsentKind.AI_FEEDBACK,
        "테스트 문구 " + textVersion);
  }

  /** migration이 넣은 문구(AI_FEEDBACK 1.0.0·1.1.0, TRAINING 1.0.0)만 남기고 테스트가 넣은 문구를 지운다. */
  public static final String MIGRATION_SEEDS_ONLY =
      "DELETE FROM consent_documents WHERE NOT ((kind = 'AI_FEEDBACK' AND text_version IN ('1.0.0', '1.1.0'))"
          + " OR (kind = 'TRAINING' AND text_version = '1.0.0'))";

  // 동의 행이 문구를 FK로 참조하므로 계정(동의 행)을 먼저 지운다. seed 문구는 남긴다.
  static void deleteAddedDocuments(JdbcTemplate jdbc) {
    jdbc.execute("DELETE FROM users");
    jdbc.update(MIGRATION_SEEDS_ONLY);
  }

  @Nullable
  private static OffsetDateTime utc(@Nullable Instant instant) {
    return instant == null ? null : instant.atOffset(ZoneOffset.UTC);
  }
}
