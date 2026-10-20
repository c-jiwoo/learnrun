package com.learnrun.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.fasterxml.jackson.databind.JsonNode;
import com.learnrun.profile.AccountPurgeJob;
import com.learnrun.shared.event.AccountDeletionRequested;
import com.learnrun.support.EmbeddedPostgresSpringTest;
import com.learnrun.support.TestGoogleTokens;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.lang.Nullable;
import org.springframework.test.web.servlet.MvcResult;

/** T085: refresh 회전·재사용 감지·로그아웃·계정 삭제·30일 삭제 job을 실제 PostgreSQL(embedded)에서 확인한다. */
class SessionAndDeletionIntegrationTest extends EmbeddedPostgresSpringTest {
  private static final Pattern SHA256_HEX = Pattern.compile("^[0-9a-f]{64}$");

  @Autowired private AccountPurgeJob purgeJob;

  @Test
  @DisplayName("refresh는 매번 회전하고 이전 session을 폐기한다")
  void refreshRotates() {
    JsonNode first = newAccount();

    JsonNode second = json(refresh(first.get("refreshToken").asText()));
    MvcResult third = refresh(second.get("refreshToken").asText());

    assertNotEquals(first.get("refreshToken").asText(), second.get("refreshToken").asText());
    assertEquals(200, third.getResponse().getStatus());
    UUID userId = UUID.fromString(first.get("userId").asText());
    assertEquals(3, count("auth_sessions", userId));
    assertEquals(
        1,
        jdbc.queryForObject(
            "SELECT count(*) FROM auth_sessions WHERE user_id = ? AND revoked_at IS NULL",
            Integer.class,
            userId));
    assertEquals(
        1,
        jdbc.queryForObject(
            "SELECT count(DISTINCT family_id) FROM auth_sessions WHERE user_id = ?",
            Integer.class,
            userId));
    // 회전 전 access token은 session이 폐기돼 더는 쓸 수 없다.
    assertEquals(401, profile(first.get("accessToken").asText()).getResponse().getStatus());
    assertEquals(200, profile(json(third).get("accessToken").asText()).getResponse().getStatus());
  }

  @Test
  @DisplayName("refresh token은 해시만 저장한다")
  void storesOnlyRefreshHash() {
    JsonNode pair = newAccount();

    List<String> stored =
        jdbc.queryForList("SELECT refresh_token_hash FROM auth_sessions", String.class);

    assertTrue(stored.stream().noneMatch(it -> it.equals(pair.get("refreshToken").asText())));
    assertTrue(stored.stream().allMatch(it -> SHA256_HEX.matcher(it).matches()));
  }

  @Test
  @DisplayName("이미 회전한 refresh token을 다시 쓰면 family 전체를 폐기한다")
  void reuseRevokesFamily() {
    JsonNode first = newAccount();
    JsonNode second = json(refresh(first.get("refreshToken").asText()));

    MvcResult reuse = refresh(first.get("refreshToken").asText());

    assertEquals(401, reuse.getResponse().getStatus());
    assertEquals("REFRESH_REJECTED", errorCode(reuse));
    assertEquals(401, refresh(second.get("refreshToken").asText()).getResponse().getStatus());
    assertEquals(401, profile(second.get("accessToken").asText()).getResponse().getStatus());
    assertEquals(
        0,
        jdbc.queryForObject(
            "SELECT count(*) FROM auth_sessions WHERE revoked_at IS NULL", Integer.class));
  }

  @Test
  @DisplayName("다른 기기의 session family는 재사용 감지에 영향을 받지 않는다")
  void otherDeviceFamilyUnaffected() {
    String subject = "google-two-devices";
    JsonNode phone = signedUp(subject, defaultSignup());
    JsonNode tablet = json(signInAs(subject, null));
    refresh(phone.get("refreshToken").asText());

    refresh(phone.get("refreshToken").asText());

    assertEquals(200, profile(tablet.get("accessToken").asText()).getResponse().getStatus());
  }

  @Test
  @DisplayName("만료된 refresh token은 401이다")
  void expiredRefresh() {
    JsonNode pair = newAccount();
    clock.advance(Duration.ofDays(30).plusSeconds(60));

    assertEquals(401, refresh(pair.get("refreshToken").asText()).getResponse().getStatus());
  }

  @Test
  @DisplayName("access token 자리에 refresh token을 쓸 수 없다")
  void tokenUseSeparated() {
    JsonNode pair = newAccount();

    assertEquals(401, profile(pair.get("refreshToken").asText()).getResponse().getStatus());
    assertEquals(401, refresh(pair.get("accessToken").asText()).getResponse().getStatus());
  }

  @Test
  @DisplayName("로그아웃 뒤 refresh와 access는 401이다")
  void logoutRevokes() {
    JsonNode pair = newAccount();

    assertEquals(
        204,
        call(post(API + "/auth/logout"), null, pair.get("accessToken").asText(), true)
            .getResponse()
            .getStatus());

    assertEquals(401, refresh(pair.get("refreshToken").asText()).getResponse().getStatus());
    assertEquals(401, profile(pair.get("accessToken").asText()).getResponse().getStatus());
  }

  @Test
  @DisplayName("삭제 요청은 즉시 DELETION_PENDING·모든 session 폐기·purgeAt 요청+30일이다")
  void deletionBlocksImmediately() {
    String subject = "google-delete";
    JsonNode pair = signedUp(subject, defaultSignup());
    JsonNode otherDevice = json(signInAs(subject, null));
    UUID userId = UUID.fromString(pair.get("userId").asText());

    JsonNode receipt = deleteAccount(pair.get("accessToken").asText());

    Map<String, Object> row =
        jdbc.queryForMap(
            "SELECT status, deletion_requested_at, purge_at FROM users WHERE id = ?", userId);
    assertEquals("DELETION_PENDING", row.get("status"));
    Instant requestedAt = ((Timestamp) row.get("deletion_requested_at")).toInstant();
    assertEquals(clock.instant(), requestedAt);
    assertEquals(
        requestedAt.plus(Duration.ofDays(30)), ((Timestamp) row.get("purge_at")).toInstant());
    assertEquals(requestedAt, Instant.parse(receipt.get("deletionRequestedAt").asText()));
    assertEquals(
        0,
        jdbc.queryForObject(
            "SELECT count(*) FROM auth_sessions WHERE user_id = ? AND revoked_at IS NULL",
            Integer.class,
            userId));
    assertEquals(403, profile(otherDevice.get("accessToken").asText()).getResponse().getStatus());
    assertEquals(401, refresh(otherDevice.get("refreshToken").asText()).getResponse().getStatus());
  }

  @Test
  @DisplayName("삭제 대기 중에는 같은 Google 계정의 로그인과 재가입을 거절한다")
  void pendingAccountRejectsLoginAndResignup() {
    String subject = "google-pending";
    deleteAccount(signedUp(subject, defaultSignup()).get("accessToken").asText());

    MvcResult login = signInAs(subject, null);
    MvcResult resignup = signInAs(subject, signup("새계정", "1990-03-07", true, false, "1.0.0"));

    assertEquals(403, login.getResponse().getStatus());
    assertEquals("ACCOUNT_DELETION_PENDING", errorCode(login));
    assertEquals(403, resignup.getResponse().getStatus());
    assertEquals(1, count("users", null));
    assertEquals(
        0,
        jdbc.queryForObject(
            "SELECT count(*) FROM auth_sessions WHERE revoked_at IS NULL", Integer.class));
  }

  @Test
  @DisplayName("삭제 커밋 뒤 AccountDeletionRequested를 한 번 발행한다")
  void publishesDeletionEventOnce() {
    JsonNode pair = newAccount();
    String access = pair.get("accessToken").asText();

    deleteAccount(access);
    // 차단된 계정은 다시 요청해도 삭제·발행이 일어나지 않는다.
    call(delete(API + "/me").header("X-Deletion-Confirmation", "again"), null, access, true);

    List<AccountDeletionRequested> events = deletionEvents.getEvents();
    assertEquals(1, events.size());
    AccountDeletionRequested event = events.get(0);
    assertEquals(UUID.fromString(pair.get("userId").asText()), event.getUserId());
    assertEquals(clock.instant(), event.getRequestedAt());
  }

  @Test
  @DisplayName("확인 token이 틀리거나 만료되면 422이고 삭제하지 않는다")
  void invalidConfirmationToken() {
    JsonNode pair = newAccount();
    String access = pair.get("accessToken").asText();
    String token = deletionToken(access);

    MvcResult wrong =
        call(
            delete(API + "/me").header("X-Deletion-Confirmation", token + "x"), null, access, true);
    clock.advance(Duration.ofMinutes(6));
    MvcResult expired =
        call(delete(API + "/me").header("X-Deletion-Confirmation", token), null, access, true);

    assertEquals(422, wrong.getResponse().getStatus());
    assertEquals("DELETION_CONFIRMATION_INVALID", errorCode(wrong));
    assertEquals(422, expired.getResponse().getStatus());
    assertEquals("ACTIVE", jdbc.queryForObject("SELECT status FROM users", String.class));
    assertTrue(deletionEvents.getEvents().isEmpty());
  }

  @Test
  @DisplayName("다른 계정의 확인 token으로는 삭제할 수 없다")
  void otherAccountTokenRejected() {
    JsonNode mine = newAccount();
    JsonNode other = newAccount();
    String otherToken = deletionToken(other.get("accessToken").asText());

    MvcResult result =
        call(
            delete(API + "/me").header("X-Deletion-Confirmation", otherToken),
            null,
            mine.get("accessToken").asText(),
            true);

    assertEquals(422, result.getResponse().getStatus());
    assertEquals(
        2,
        jdbc.queryForObject("SELECT count(*) FROM users WHERE status = 'ACTIVE'", Integer.class));
  }

  @Test
  @DisplayName("30일 뒤 삭제 job이 개인 데이터를 지우고 그 뒤에는 같은 Google 계정으로 다시 가입할 수 있다")
  void purgeAfterRetentionAllowsResignup() {
    String subject = "google-purge";
    JsonNode pair = signedUp(subject, signup("러너", "1990-03-07", true, true, "1.0.0"));
    UUID userId = UUID.fromString(pair.get("userId").asText());
    deleteAccount(pair.get("accessToken").asText());

    clock.advance(Duration.ofDays(30).minusSeconds(1));
    assertEquals(0, purgeJob.purgeDue());
    assertEquals(1, count("users", userId));

    clock.advance(Duration.ofSeconds(1));
    assertEquals(1, purgeJob.purgeDue());

    for (String table :
        List.of(
            "users", "user_profiles", "consent_records", "auth_sessions", "deletion_challenges")) {
      assertEquals(0, count(table, userId), table);
    }
    MvcResult again = signInAs(subject, defaultSignup());
    assertEquals(200, again.getResponse().getStatus());
    assertNotEquals(userId.toString(), json(again).get("userId").asText());
  }

  @Test
  @DisplayName("삭제 job은 대기 중이 아닌 계정과 기한 전 계정을 지우지 않는다")
  void purgeSkipsActiveAndNotDue() {
    JsonNode active = newAccount();
    JsonNode pending = newAccount();
    deleteAccount(pending.get("accessToken").asText());
    clock.advance(Duration.ofDays(10));

    assertEquals(0, purgeJob.purgeDue());
    assertEquals(2, count("users", null));
    assertEquals(
        "ACTIVE",
        jdbc.queryForObject(
            "SELECT status FROM users WHERE id = ?",
            String.class,
            UUID.fromString(active.get("userId").asText())));
  }

  private MvcResult profile(String accessToken) {
    return call(get(API + "/me/profile"), null, accessToken, true);
  }

  private String deletionToken(String accessToken) {
    return json(call(post(API + "/me/deletion-challenges"), null, accessToken, true))
        .get("confirmationToken")
        .asText();
  }

  private JsonNode deleteAccount(String accessToken) {
    MvcResult result =
        call(
            delete(API + "/me").header("X-Deletion-Confirmation", deletionToken(accessToken)),
            null,
            accessToken,
            true);
    if (result.getResponse().getStatus() != 202) {
      throw new IllegalStateException(contentOf(result));
    }
    return json(result);
  }

  private static String contentOf(MvcResult result) {
    try {
      return result.getResponse().getContentAsString();
    } catch (java.io.UnsupportedEncodingException e) {
      throw new IllegalStateException(e);
    }
  }

  private Map<String, Object> defaultSignup() {
    return signup("러너", "1990-03-07", true, false, "1.0.0");
  }

  private JsonNode newAccount() {
    return signedUp("google-" + UUID.randomUUID(), defaultSignup());
  }

  private MvcResult signInAs(String subject, @Nullable Map<String, Object> signup) {
    JsonNode challenge = createChallenge();
    return signIn(
        subject,
        signup,
        challenge,
        TestGoogleTokens.INSTANCE.idToken(
            subject,
            challenge.get("nonce").asText(),
            clock.instant(),
            Duration.ofHours(1),
            TestGoogleTokens.CLIENT_ID,
            TestGoogleTokens.ISSUER,
            TestGoogleTokens.INSTANCE.getKey()));
  }
}
