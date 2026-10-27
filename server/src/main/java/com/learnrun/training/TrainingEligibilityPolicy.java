package com.learnrun.training;

import com.learnrun.consent.*;
import com.learnrun.run.RunEntity;
import com.learnrun.run.RunStart;
import java.util.Objects;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** 001의 시작 시점 동의 판정에 011의 현재 문구·계정·삭제 대기 조건을 더한다. */
@Component
@RequiredArgsConstructor
public class TrainingEligibilityPolicy {
  private final ConsentPolicyService policy;
  private final ConsentRecordRepository consents;
  private final ConsentDocumentService documents;
  private final JdbcTemplate jdbc;

  public ConsentRecord eligible(RunEntity run, RunStart start) {
    if (!policy
        .decide(run.getUserId(), ConsentKind.TRAINING, start.trainingConsentId(), start.startedAt())
        .allowed()) return null;
    StoredConsent stored = consents.findById(start.trainingConsentId());
    ConsentDocument current = documents.currentVersion(ConsentKind.TRAINING);
    if (stored == null
        || current == null
        || !Objects.equals(stored.record().textVersion(), current.textVersion())) return null;
    if (!jdbc.queryForList(
                "SELECT id FROM users WHERE id = ? AND status = 'ACTIVE'", run.getUserId())
            .isEmpty()
        && jdbc.queryForList(
                "SELECT id FROM training_link.pseudonym_links WHERE training_consent_id = ? AND"
                    + " (revoked_at IS NOT NULL OR purge_due_at IS NOT NULL)",
                start.trainingConsentId())
            .isEmpty()) return stored.record();
    return null;
  }
}
