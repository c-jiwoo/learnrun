package com.learnrun.auth;

import com.learnrun.consent.ConsentDocument;
import com.learnrun.consent.ConsentDocumentService;
import com.learnrun.consent.ConsentKind;
import com.learnrun.shared.error.BusinessRuleException;
import com.learnrun.shared.error.ConflictException;
import com.learnrun.shared.error.ValidationException;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Google 로그인과 신규 가입(openapi signInGoogle, research 4절). challenge 소비·계정·프로필·동의·session 발급을 한 트랜잭션으로
 * 처리해 실패하면 아무것도 남기지 않는다.
 */
@Service
@RequiredArgsConstructor
public class SignupService {
  private static final int ACCOUNT_HINT_LENGTH = 16;

  private final JdbcTemplate jdbc;
  private final GoogleIdTokenVerifier google;
  private final AuthChallengeService challenges;
  private final AgePolicy agePolicy;
  private final ConsentDocumentService consentDocuments;
  private final SessionService sessions;
  private final NicknameRegistry nicknames;

  @Transactional
  public TokenPair signIn(GoogleSignInRequest request) {
    GoogleIdentity identity = google.verify(request.idToken());
    challenges.consume(request.challengeId(), identity.nonce());
    Account existing = findAccount(identity.subject());
    if (existing != null) {
      return logIn(existing);
    }
    SignupRequest signup = request.signup();
    if (signup == null) {
      throw new ConflictException(AuthErrorCodes.SIGNUP_REQUIRED, "가입 정보를 입력해 주세요.", Map.of());
    }
    UUID created = createAccount(identity.subject(), signup);
    // 같은 subject 가입이 겹쳐 다른 요청이 먼저 만들었으면 그 계정으로 로그인한다. 커밋된 행을 다시 읽는다.
    if (created != null) {
      return sessions.issue(created);
    }
    Account winner = findAccount(identity.subject());
    if (winner == null) {
      throw new IllegalStateException("가입 충돌 뒤 계정을 찾지 못했다");
    }
    return logIn(winner);
  }

  private record Account(UUID userId, String status) {}

  @Nullable
  private Account findAccount(String subject) {
    return jdbc
        .query(
            "SELECT id, status FROM users WHERE provider = 'GOOGLE' AND provider_subject = ?",
            (rs, rowNum) -> new Account(rs.getObject("id", UUID.class), rs.getString("status")),
            subject)
        .stream()
        .findFirst()
        .orElse(null);
  }

  private TokenPair logIn(Account account) {
    // 삭제 대기 중에는 로그인도 재가입도 받지 않는다(data-model 1절).
    if (!"ACTIVE".equals(account.status())) {
      throw new AccountDeletionPendingException();
    }
    return sessions.issue(account.userId());
  }

  /**
   * 새 계정 id. 같은 subject 행이 이미 있으면(동시 가입) null이고 아무것도 만들지 않는다. 유니크 위반 예외를 잡으면 PostgreSQL 트랜잭션이 깨지므로
   * {@code ON CONFLICT DO NOTHING}으로 받는다.
   */
  @Nullable
  private UUID createAccount(String subject, SignupRequest signup) {
    String nickname = Nicknames.normalize(signup.nickname());
    AgeVerification age = agePolicy.verify(signup.birthDate());
    List<SignupConsentRequest> agreed = checkConsents(signup.consents());
    OffsetDateTime now = age.verifiedAt().atOffset(ZoneOffset.UTC);
    UUID userId = UUID.randomUUID();
    // 닉네임이 겹치면 유일 제약 위반을 409 NICKNAME_TAKEN으로 돌려준다. 트랜잭션이 롤백돼 같은 challenge로 다시 가입할 수 있다.
    int inserted =
        nicknames.guard(
            () ->
                jdbc.update(
                    """
                    INSERT INTO users (id, provider, provider_subject, nickname, created_at, status, age_verified_at, age_verified_on, account_hint)
                    VALUES (?, 'GOOGLE', ?, ?, ?, 'ACTIVE', ?, ?, ?)
                    ON CONFLICT ON CONSTRAINT users_provider_subject_key DO NOTHING
                    """,
                    userId,
                    subject,
                    nickname,
                    now,
                    now,
                    age.verifiedOn(),
                    newAccountHint()));
    if (inserted == 0) {
      return null;
    }
    jdbc.update("INSERT INTO user_profiles (user_id, updated_at) VALUES (?, ?)", userId, now);
    for (SignupConsentRequest consent : agreed) {
      jdbc.update(
          """
          INSERT INTO consent_records (id, user_id, kind, text_version, agreed_at, server_received_at)
          VALUES (?, ?, ?, ?, ?, ?)
          """,
          UUID.randomUUID(),
          userId,
          consent.kind().name(),
          consent.textVersion(),
          now,
          now);
    }
    return userId;
  }

  /** 종류별로 한 항목씩, 현재 문구 버전이어야 한다. AI_FEEDBACK 거절은 가입을 막는다(FR-013). */
  private List<SignupConsentRequest> checkConsents(List<SignupConsentRequest> consents) {
    List<ConsentKind> kinds = consents.stream().map(SignupConsentRequest::kind).sorted().toList();
    if (!kinds.equals(Arrays.stream(ConsentKind.values()).sorted().toList())) {
      throw new ValidationException("동의 항목을 종류별로 하나씩 보내 주세요.", Map.of("field", "consents"));
    }
    Map<ConsentKind, ConsentDocument> current =
        consentDocuments.current().stream()
            .collect(
                Collectors.toMap(
                    ConsentDocument::kind, Function.identity(), (first, second) -> second));
    for (SignupConsentRequest consent : consents) {
      ConsentDocument document = current.get(consent.kind());
      String currentVersion = document == null ? null : document.textVersion();
      if (consent.agreed() && !Objects.equals(currentVersion, consent.textVersion())) {
        throw new ConflictException(
            AuthErrorCodes.CONSENT_VERSION_CHANGED, "동의 문구가 바뀌었어요. 새 문구를 확인해 주세요.", Map.of());
      }
    }
    Set<ConsentKind> required =
        current.values().stream()
            .filter(ConsentDocument::requiredForSignup)
            .map(ConsentDocument::kind)
            .collect(Collectors.toSet());
    if (consents.stream().anyMatch(it -> required.contains(it.kind()) && !it.agreed())) {
      throw new BusinessRuleException(
          AuthErrorCodes.CONSENT_REQUIRED, "AI 피드백 동의가 있어야 가입할 수 있어요.", Map.of());
    }
    return consents.stream().filter(SignupConsentRequest::agreed).toList();
  }

  /**
   * 계정마다 무작위 값을 만들고 SHA-256 앞 16자(hex)만 저장한다. 원천 값은 저장하지 않는다(T132, V4 migration). 로그인 응답은 이 열 값을
   * 그대로 돌려줘 같은 계정은 늘 같은 값이다.
   */
  private String newAccountHint() {
    return Secrets.sha256Hex(Secrets.randomToken()).substring(0, ACCOUNT_HINT_LENGTH);
  }
}
