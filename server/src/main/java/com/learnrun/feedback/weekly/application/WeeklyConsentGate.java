package com.learnrun.feedback.weekly.application;

import com.learnrun.consent.ConsentDocument;
import com.learnrun.consent.ConsentDocumentService;
import com.learnrun.consent.ConsentKind;
import com.learnrun.consent.ConsentPolicyService;
import com.learnrun.consent.ConsentRecordRepository;
import com.learnrun.consent.EffectiveConsent;
import com.learnrun.consent.EffectiveStatus;
import com.learnrun.consent.StoredConsent;
import com.learnrun.feedback.application.ConsentGate;
import com.learnrun.feedback.application.InputItemsVersionPolicy;
import com.learnrun.feedback.weekly.input.WeeklyInputItemsFile;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * 주간 리포트 동의 판정(FR-014, research R11). 리포트 행을 만들 때와 외부 호출 직전·응답 저장 직전에 부른다.
 *
 * <ol>
 *   <li>사용자의 현재 {@code AI_FEEDBACK} 동의가 현재 문구 버전이 아니면(철회·재동의 전 포함) 리포트 행 자체를 만들지 않는다({@link
 *       #currentlyGranted}).
 *   <li>그래도 대상 run마다 010 {@link ConsentGate#check}로 시작 snapshot 동의와 서버 이력을 보고, 하나라도 막히면 AI 상태를
 *       {@code NO_CONSENT}로 두고 외부로 아무것도 보내지 않는다({@link #check}).
 * </ol>
 *
 * <p>탈퇴 대기 계정은 동의와 관계없이 막는다. 외부 호출 직전과 응답 저장 직전에도 다시 보므로 요청을 만든 뒤 탈퇴를 요청해도 보내거나 저장하지 않는다.
 *
 * <p>주간 입력 항목 파일의 동의 문구 버전이 현재 문구와 다르거나 010 입력 항목이 막혀 있으면(010 {@link InputItemsVersionPolicy}) 기동 때
 * 주간 생성만 멈춘다(FR-023).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class WeeklyConsentGate {
  public static final String ITEMS_VERSION_REASON = "WEEKLY_INPUT_ITEMS_VERSION_MISMATCH";
  static final String NOT_GRANTED = "CONSENT_NOT_GRANTED";
  static final String DELETION_PENDING = "ACCOUNT_DELETION_PENDING";

  private final ConsentPolicyService policy;
  private final ConsentRecordRepository records;
  private final ConsentDocumentService documents;
  private final ConsentGate runGate;
  private final InputItemsVersionPolicy runItems;
  private final WeeklyInputItemsFile weeklyItems;
  private final WeeklyGenerationSettings settings;
  private final JdbcTemplate jdbc;

  /** 활성 계정이고 현재 {@code AI_FEEDBACK} 동의가 현재 문구 버전으로 유효한지. 탈퇴 대기 계정은 false다. */
  @Transactional(readOnly = true)
  public boolean currentlyGranted(UUID userId) {
    return active(userId) && effective(userId).status() == EffectiveStatus.GRANTED;
  }

  /** 활성 계정이고 현재 동의와 대상 run 모두의 동의가 유효해야 외부로 보낸다. */
  @Transactional(readOnly = true)
  public Verdict check(UUID userId, List<UUID> runIds) {
    EffectiveConsent current = effective(userId);
    UUID consentId = current.consentId();
    String textVersion = textVersion(userId, consentId);
    if (!active(userId)) {
      return new Verdict(false, consentId, textVersion, DELETION_PENDING);
    }
    if (current.status() != EffectiveStatus.GRANTED) {
      return new Verdict(false, consentId, textVersion, NOT_GRANTED);
    }
    for (UUID runId : runIds) {
      ConsentGate.Verdict run = runGate.check(userId, runId);
      if (!run.allowed()) {
        return new Verdict(false, consentId, textVersion, run.failureReason());
      }
    }
    return new Verdict(true, consentId, textVersion, null);
  }

  /** 주간 입력 항목이나 010 입력 항목이 현재 동의 문구와 맞지 않으면 true. */
  public boolean itemsVersionBlocks() {
    if (runItems.blocks()) {
      return true;
    }
    ConsentDocument current = documents.currentVersion(ConsentKind.AI_FEEDBACK);
    return current == null || !weeklyItems.consentTextVersion().equals(current.textVersion());
  }

  @EventListener(ApplicationReadyEvent.class)
  public void onApplicationReady() {
    if (itemsVersionBlocks()) {
      settings.disable(ITEMS_VERSION_REASON, "system");
      log.warn("주간 입력 항목과 현재 AI_FEEDBACK 동의 문구 버전이 달라 주간 리포트 생성을 멈춘다");
    }
  }

  // 탈퇴를 요청해 삭제 대기 중인 계정은 리포트를 만들지 않고 외부로도 보내지 않는다(spec Edge Cases).
  private boolean active(UUID userId) {
    return Boolean.TRUE.equals(
        jdbc.queryForObject(
            "SELECT EXISTS (SELECT 1 FROM users WHERE id = ? AND status = 'ACTIVE')",
            Boolean.class,
            userId));
  }

  private EffectiveConsent effective(UUID userId) {
    return policy.effective(userId).stream()
        .filter(consent -> consent.kind() == ConsentKind.AI_FEEDBACK)
        .findFirst()
        .orElseThrow();
  }

  @Nullable
  private String textVersion(UUID userId, @Nullable UUID consentId) {
    if (consentId == null) {
      return null;
    }
    StoredConsent stored = records.findById(consentId);
    return stored == null || !stored.userId().equals(userId) ? null : stored.record().textVersion();
  }

  /**
   * @param consentId 판정에 쓴 현재 AI_FEEDBACK 동의 행
   * @param consentTextVersion 그 행의 문구 버전
   * @param failureReason 막았을 때 사유. 탈퇴 대기 계정이면 {@code ACCOUNT_DELETION_PENDING}, 현재 동의가 없으면 {@code
   *     CONSENT_NOT_GRANTED}, run이 막혔으면 010 {@code CONSENT_*}
   */
  public record Verdict(
      boolean allowed,
      @Nullable UUID consentId,
      @Nullable String consentTextVersion,
      @Nullable String failureReason) {}
}
