package com.learnrun.consent;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 종류별로 지금 발효 중인 문구(발효 시각이 가장 늦은 행)를 고른다. 가입 동의 단계가 이 버전을 쓴다. */
@Service
@RequiredArgsConstructor
public class ConsentDocumentService {
  private final JdbcTemplate jdbc;
  private final Clock clock;

  @Transactional(readOnly = true)
  public List<ConsentDocument> current() {
    return at(clock.instant());
  }

  /** {@code at} 시각에 발효 중이던 문구. 시작 snapshot의 동의가 그때 현재 버전이었는지 볼 때 쓴다. */
  @Transactional(readOnly = true)
  public List<ConsentDocument> at(Instant at) {
    return jdbc.query(
        """
        SELECT DISTINCT ON (kind) kind, text_version, effective_at, required_for_signup, body
        FROM consent_documents
        WHERE effective_at <= ?
        ORDER BY kind, effective_at DESC, text_version DESC""",
        (rs, rowNum) ->
            new ConsentDocument(
                ConsentKind.valueOf(rs.getString("kind")),
                rs.getString("text_version"),
                rs.getObject("effective_at", OffsetDateTime.class).toInstant(),
                rs.getBoolean("required_for_signup"),
                rs.getString("body")),
        at.atOffset(ZoneOffset.UTC));
  }

  @Nullable
  public ConsentDocument currentVersion(ConsentKind kind) {
    return current().stream().filter(it -> it.kind() == kind).findFirst().orElse(null);
  }

  @Nullable
  public ConsentDocument versionAt(ConsentKind kind, Instant at) {
    return at(at).stream().filter(it -> it.kind() == kind).findFirst().orElse(null);
  }
}
