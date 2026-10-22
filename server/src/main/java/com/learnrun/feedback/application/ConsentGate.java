package com.learnrun.feedback.application;

import com.learnrun.consent.ConsentDecision;
import com.learnrun.consent.ConsentKind;
import com.learnrun.consent.ConsentPolicyService;
import com.learnrun.consent.ConsentRecordRepository;
import com.learnrun.consent.StoredConsent;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * AI 피드백 외부 전송 허용 판정(research R2, 010 소유). 요청 행을 만들 때와 provider 호출 직전에 두 번 부른다. 앱이 보낸 값이 아니라 run 시작
 * snapshot의 {@code aiConsentId}와 서버 동의 이력만 본다. 판정 자체는 001 {@link ConsentPolicyService}가 하고, 여기서는
 * 결과를 피드백 요청에 남길 값(동의 행·문구 버전·{@code CONSENT_*} 사유)으로 바꾼다.
 */
@Service
@RequiredArgsConstructor
public class ConsentGate {
  private final ConsentPolicyService policy;
  private final ConsentRecordRepository records;

  /** {@code userId}의 run {@code runId} 요약을 지금 외부로 보내도 되는지. */
  @Transactional(readOnly = true)
  public Verdict check(UUID userId, UUID runId) {
    ConsentDecision decision = policy.decide(userId, runId, ConsentKind.AI_FEEDBACK);
    String textVersion = textVersion(userId, decision.consentId());
    if (decision.allowed()) {
      return new Verdict(true, decision.consentId(), textVersion, null);
    }
    return new Verdict(false, decision.consentId(), textVersion, decision.denial().getCode());
  }

  // 다른 계정의 행이면 버전을 남기지 않는다.
  @Nullable
  private String textVersion(UUID userId, @Nullable UUID consentId) {
    if (consentId == null) {
      return null;
    }
    StoredConsent stored = records.findById(consentId);
    if (stored == null || !stored.userId().equals(userId)) {
      return null;
    }
    return stored.record().textVersion();
  }

  /**
   * @param consentId 판정에 쓴 AI_FEEDBACK 동의 행. 시작 snapshot에 없으면 null
   * @param consentTextVersion 그 행의 문구 버전. 행이 없거나 다른 계정이면 null
   * @param failureReason 막았을 때 {@code CONSENT_*}(001 {@code ConsentDenial#getCode()})
   */
  public record Verdict(
      boolean allowed,
      @Nullable UUID consentId,
      @Nullable String consentTextVersion,
      @Nullable String failureReason) {}
}
