package com.learnrun.consent;

import com.learnrun.shared.error.ApiException;
import com.learnrun.shared.error.ConflictException;
import com.learnrun.shared.error.ErrorCodes;
import com.learnrun.shared.event.ConsentWithdrawn;
import com.learnrun.shared.sync.ChangeEntityType;
import com.learnrun.shared.sync.ChangeLogService;
import com.learnrun.shared.sync.MutationLedger;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * `GET·POST /me/consents`, `POST /me/consents/{consentId}/withdraw`(openapi, data-model 14절).
 * 기록·철회는 멱등 확인 → 변경 → changeSeq 발급 → (철회면) ConsentWithdrawn 발행을 한 트랜잭션으로 한다.
 */
@Service
@RequiredArgsConstructor
public class ConsentService {
  private static final String SCOPE_CREATE = "consents:create";
  private static final String SCOPE_WITHDRAW = "consents:withdraw";

  // consent_records에는 revision 열이 없다. 행은 생성과 철회 두 번만 바뀐다.
  private static final long REVISION_CREATED = 1L;
  private static final long REVISION_WITHDRAWN = 2L;

  private final ConsentRecordRepository records;
  private final ConsentDocumentService documents;
  private final ConsentPolicyService policy;
  private final MutationLedger ledger;
  private final ChangeLogService changeLog;
  private final ApplicationEventPublisher events;
  private final Clock clock;

  @Transactional(readOnly = true)
  public ConsentView view(UUID userId) {
    var history = records.findAll(userId);
    return new ConsentView(history, policy.effective(history));
  }

  /** 현재 문구에만 동의할 수 있다. 같은 종류·버전의 활성 행이 이미 있으면 새로 만들지 않고 그 행을 준다. */
  @Transactional
  public ConsentRecord record(UUID userId, ConsentCreate request) {
    return ledger
        .execute(
            userId,
            request.mutationId(),
            SCOPE_CREATE,
            request,
            ConsentRecord.class,
            () -> {
              ConsentDocument current = documents.currentVersion(request.kind());
              if (current == null || !current.getTextVersion().equals(request.textVersion())) {
                Map<String, Object> details = new LinkedHashMap<>();
                details.put("kind", request.kind().name());
                details.put(
                    "currentTextVersion", current == null ? null : current.getTextVersion());
                throw new ConflictException(
                    ErrorCodes.CONSENT_VERSION_CHANGED,
                    "동의 문구가 바뀌었어요. 새 문구를 확인하고 다시 동의해 주세요.",
                    details);
              }
              ConsentRecord active =
                  records.findActive(userId, request.kind(), request.textVersion());
              return active != null ? active : insert(userId, request, current);
            })
        .getResponse();
  }

  /**
   * 철회 효력 시각은 기기 시각과 서버 수신 시각 중 이른 쪽이고 동의 시각보다 앞서지 않는다. 기기 시각이 앞서 있어도 허용 기간이 늘지 않게 한다(openapi
   * withdrawConsent). 이미 철회된 행은 그대로 준다.
   */
  @Transactional
  public ConsentRecord withdraw(UUID userId, UUID consentId, ConsentWithdraw request) {
    return ledger
        .execute(
            userId,
            request.mutationId(),
            SCOPE_WITHDRAW,
            new WithdrawPayload(consentId, request.observedAt()),
            ConsentRecord.class,
            () -> {
              ConsentRecord record = records.findOwnedForUpdate(userId, consentId);
              if (record == null) {
                throw notFound();
              }
              if (record.withdrawnAt() != null) {
                return record;
              }
              Instant now = clock.instant().truncatedTo(ChronoUnit.MILLIS);
              // PostgreSQL timestamptz 정밀도(µs)에 맞춰 응답과 저장 값이 같게 한다.
              Instant observedAt = request.observedAt().truncatedTo(ChronoUnit.MICROS);
              Instant withdrawnAt = max(min(observedAt, now), record.agreedAt());
              records.markWithdrawn(consentId, withdrawnAt, observedAt);
              changeLog.append(
                  userId, ChangeEntityType.CONSENT, consentId, REVISION_WITHDRAWN, now);
              // 소비자(010·011)는 AFTER_COMMIT으로만 받는다.
              events.publishEvent(
                  new ConsentWithdrawn(this, userId, consentId, record.kind(), withdrawnAt));
              return new ConsentRecord(
                  record.id(),
                  record.kind(),
                  record.textVersion(),
                  record.agreedAt(),
                  withdrawnAt,
                  observedAt,
                  record.serverReceivedAt());
            })
        .getResponse();
  }

  private ConsentRecord insert(UUID userId, ConsentCreate request, ConsentDocument document) {
    Instant now = clock.instant().truncatedTo(ChronoUnit.MILLIS);
    // ConsentCreate에 클라이언트 id가 없어 서버가 id를 정한다.
    var record =
        new ConsentRecord(
            UUID.randomUUID(),
            request.kind(),
            request.textVersion(),
            agreedAt(userId, request, document, now),
            null,
            null,
            now);
    records.insert(userId, record);
    changeLog.append(userId, ChangeEntityType.CONSENT, record.id(), REVISION_CREATED, now);
    return record;
  }

  /**
   * offline 동의도 동의한 뒤 시작한 run부터 쓰도록 기기 시각을 인정한다(FR-016). 철회처럼 서버 시각을 넘지 않는다. 문구 발효 전이나 같은 종류의 이전
   * 동의보다 앞서면 효력 계산(가장 늦은 동의 행)이 뒤집혀 그 시각으로 맞춘다.
   */
  private Instant agreedAt(
      UUID userId, ConsentCreate request, ConsentDocument document, Instant now) {
    if (request.agreedObservedAt() == null) {
      return now;
    }
    // PostgreSQL timestamptz 정밀도(µs)에 맞춰 응답과 저장 값이 같게 한다.
    Instant observed = request.agreedObservedAt().truncatedTo(ChronoUnit.MICROS);
    Instant previous =
        records.findAll(userId).stream()
            .filter(record -> record.kind() == request.kind())
            .map(ConsentRecord::agreedAt)
            .max(Instant::compareTo)
            .orElse(null);
    return Stream.of(min(observed, now), document.getEffectiveAt(), previous)
        .filter(Objects::nonNull)
        .max(Instant::compareTo)
        .orElseThrow();
  }

  private static Instant min(Instant a, Instant b) {
    return a.compareTo(b) <= 0 ? a : b;
  }

  private static Instant max(Instant a, Instant b) {
    return a.compareTo(b) >= 0 ? a : b;
  }

  private static ApiException notFound() {
    return new ApiException(
        HttpStatus.NOT_FOUND, ErrorCodes.NOT_FOUND, "동의 기록을 찾을 수 없어요.", Map.of());
  }

  private record WithdrawPayload(UUID consentId, Instant observedAt) {}
}
