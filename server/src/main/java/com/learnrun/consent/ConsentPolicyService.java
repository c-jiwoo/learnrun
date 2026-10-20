package com.learnrun.consent;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnrun.run.RunEntity;
import com.learnrun.run.RunEntityRepository;
import com.learnrun.run.RunStart;
import java.time.Instant;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.SneakyThrows;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 동의 효력과 "이 run의 이 용도 전송 허용 여부"의 원본(research 7절, 010 research R2). 앱이 보낸 값이 아니라 시작 snapshot의 동의 참조와
 * 서버 이력만 본다. 판단만 하고 아무것도 바꾸지 않는다. 허용 조건: 시작 때 이 계정의 같은 종류 동의였고(agreedAt ≤ startedAt, 그때 현재 문구, 그때
 * 미철회), 지금도 철회되지 않았으며, 지금 그 종류의 효력이 GRANTED다.
 */
@Service
@RequiredArgsConstructor
public class ConsentPolicyService {
  // Android ConsentState.from과 같은 순서다. 시각이 같으면 id 문자열이 큰 행을 최신으로 본다.
  private static final Comparator<ConsentRecord> LATEST_FIRST =
      Comparator.comparing(ConsentRecord::agreedAt)
          .thenComparing(ConsentRecord::serverReceivedAt)
          .thenComparing(record -> record.id().toString());

  private final ConsentRecordRepository records;
  private final ConsentDocumentService documents;
  private final RunEntityRepository runs;
  private final ObjectMapper objectMapper;

  /**
   * 종류별 현재 효력. 그 종류에서 가장 늦게 동의한 행 기준이다. 철회됐으면 WITHDRAWN, 현재 문구 버전이면 GRANTED, 이전 버전이면
   * RECONSENT_REQUIRED(data-model 14절).
   */
  @Transactional(readOnly = true)
  public List<EffectiveConsent> effective(UUID userId) {
    return effective(records.findAll(userId));
  }

  public List<EffectiveConsent> effective(List<ConsentRecord> history) {
    Map<ConsentKind, String> current =
        documents.current().stream()
            .collect(
                Collectors.toMap(
                    ConsentDocument::getKind,
                    ConsentDocument::getTextVersion,
                    (first, second) -> second));
    return Arrays.stream(ConsentKind.values())
        .map(
            kind -> {
              ConsentRecord latest =
                  history.stream()
                      .filter(record -> record.kind() == kind)
                      .max(LATEST_FIRST)
                      .orElse(null);
              EffectiveStatus status;
              if (latest == null) {
                status = EffectiveStatus.NOT_GRANTED;
              } else if (latest.withdrawnAt() != null) {
                status = EffectiveStatus.WITHDRAWN;
              } else if (Objects.equals(latest.textVersion(), current.get(kind))) {
                status = EffectiveStatus.GRANTED;
              } else {
                status = EffectiveStatus.RECONSENT_REQUIRED;
              }
              return new EffectiveConsent(kind, status, latest == null ? null : latest.id());
            })
        .toList();
  }

  /** run 시작 snapshot의 {@code kind} 동의 참조로 지금 전송해도 되는지. 다른 계정 run이면 RUN_NOT_FOUND다. */
  @Transactional(readOnly = true)
  public ConsentDecision decide(UUID userId, UUID runId, ConsentKind kind) {
    RunEntity run = runs.findById(runId).orElse(null);
    if (run == null || !run.getUserId().equals(userId)) {
      return denied(null, ConsentDenial.RUN_NOT_FOUND);
    }
    RunStart start = readStart(run.getStartSnapshot());
    return decide(userId, kind, consentId(start, kind), start.getStartedAt());
  }

  @Transactional(readOnly = true)
  public ConsentDecision decide(
      UUID userId, ConsentKind kind, @Nullable UUID consentId, Instant startedAt) {
    ConsentDenial startDenial = startDenial(userId, kind, consentId, startedAt);
    if (startDenial != null) {
      return denied(consentId, startDenial);
    }
    ConsentRecord record = Objects.requireNonNull(records.findById(consentId)).record();
    if (record.withdrawnAt() != null) {
      return denied(consentId, ConsentDenial.WITHDRAWN);
    }
    return switch (single(effective(userId), kind).status()) {
      case GRANTED -> new ConsentDecision(true, consentId, null);
      case RECONSENT_REQUIRED -> denied(consentId, ConsentDenial.RECONSENT_REQUIRED);
      case WITHDRAWN, NOT_GRANTED -> denied(consentId, ConsentDenial.WITHDRAWN);
    };
  }

  /** 시작 시각 기준으로만 본 동의 참조의 문제. 유효했으면 null. {@link RunConsentVerifier}도 이 판단을 쓴다. */
  @Nullable
  @Transactional(readOnly = true)
  public ConsentDenial startDenial(
      UUID userId, ConsentKind kind, @Nullable UUID consentId, Instant startedAt) {
    if (consentId == null) {
      return ConsentDenial.NONE_AT_START;
    }
    StoredConsent stored = records.findById(consentId);
    // 다른 계정의 행은 없는 것과 똑같이 다룬다.
    if (stored == null || !stored.userId().equals(userId)) {
      return ConsentDenial.UNKNOWN;
    }
    ConsentRecord record = stored.record();
    if (record.kind() != kind) {
      return ConsentDenial.KIND_MISMATCH;
    }
    if (record.agreedAt().isAfter(startedAt)) {
      return ConsentDenial.AGREED_AFTER_START;
    }
    if (record.withdrawnAt() != null && !record.withdrawnAt().isAfter(startedAt)) {
      return ConsentDenial.WITHDRAWN_BEFORE_START;
    }
    ConsentDocument document = documents.versionAt(kind, startedAt);
    if (!Objects.equals(
        document == null ? null : document.getTextVersion(), record.textVersion())) {
      return ConsentDenial.OUTDATED_AT_START;
    }
    return null;
  }

  /** 시작 snapshot에서 {@code kind} 용도의 동의 참조. */
  @Nullable
  static UUID consentId(RunStart start, ConsentKind kind) {
    return switch (kind) {
      case AI_FEEDBACK -> start.getAiConsentId();
      case TRAINING -> start.getTrainingConsentId();
    };
  }

  // Kotlin 때처럼 Jackson 예외를 감싸지 않고 그대로 던진다.
  @SneakyThrows
  private RunStart readStart(String snapshot) {
    return objectMapper.readValue(snapshot, RunStart.class);
  }

  private static EffectiveConsent single(List<EffectiveConsent> effective, ConsentKind kind) {
    List<EffectiveConsent> matched =
        effective.stream().filter(consent -> consent.kind() == kind).toList();
    if (matched.size() != 1) {
      throw new IllegalArgumentException("종류별 효력이 하나가 아니다: " + kind);
    }
    return matched.get(0);
  }

  private static ConsentDecision denied(@Nullable UUID consentId, ConsentDenial denial) {
    return new ConsentDecision(false, consentId, denial);
  }
}
