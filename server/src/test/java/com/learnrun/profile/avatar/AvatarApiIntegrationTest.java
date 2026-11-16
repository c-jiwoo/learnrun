package com.learnrun.profile.avatar;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import com.fasterxml.jackson.databind.JsonNode;
import com.learnrun.support.EmbeddedPostgresIntegrationTest;
import com.learnrun.support.TestAccount;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.util.Arrays;
import javax.imageio.ImageIO;
import lombok.SneakyThrows;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

/** 019 FR-019·FR-021: 본인 프로필 사진 저장·조회·삭제(001 계약 1.8.0). 사진은 본인만 본다(친구 기능 제거, 2026-11-13). */
class AvatarApiIntegrationTest extends EmbeddedPostgresIntegrationTest {
  private static final String AVATAR = "/api/v1/me/avatar";
  private static final String PROFILE = "/api/v1/me/profile";

  private TestAccount account;

  @BeforeEach
  void signUp() {
    account = createAccount();
  }

  @Test
  @DisplayName("사진이 없으면 avatarUrl은 null이고 사진 조회는 404다")
  void noAvatar() {
    assertTrue(user(account).get("avatarUrl").isNull());
    MvcResult result = send(account, MockMvcRequestBuilders.get(AVATAR));
    assertEquals(404, result.getResponse().getStatus());
    contract.assertValidResponse(result);
  }

  @Test
  @DisplayName("JPEG를 올리면 프로필에 사진 주소가 생기고 본인은 ETag·304로 받는다")
  void putAndGet() throws Exception {
    byte[] jpeg = jpeg(32);
    long before = revision(account);

    MvcResult saved = upload(account, jpeg, MediaType.IMAGE_JPEG_VALUE);

    assertEquals(200, saved.getResponse().getStatus(), saved.getResponse().getContentAsString());
    contract.assertValidResponse(saved);
    String url = json(saved).get("avatarUrl").asText();
    assertTrue(url.matches("/api/v1/me/avatar\\?v=[0-9a-f]{16}"), url);
    assertEquals(url, user(account).get("avatarUrl").asText());
    assertEquals(before + 1, revision(account));
    assertEquals(
        1,
        jdbc.queryForObject(
            "SELECT count(*) FROM change_log WHERE user_id = ? AND entity_type = 'PROFILE'",
            Integer.class,
            account.userId()));

    MvcResult image = send(account, MockMvcRequestBuilders.get(url));
    assertEquals(200, image.getResponse().getStatus());
    assertEquals(MediaType.IMAGE_JPEG_VALUE, image.getResponse().getContentType());
    assertArrayEquals(jpeg, image.getResponse().getContentAsByteArray());
    String etag = image.getResponse().getHeader("ETag");
    assertEquals("\"" + url.substring(url.indexOf("=") + 1) + "\"", etag);
    String cache = image.getResponse().getHeader("Cache-Control");
    assertTrue(cache.contains("private") && cache.contains("max-age=86400"), cache);

    MvcResult unchanged =
        send(account, MockMvcRequestBuilders.get(AVATAR).header("If-None-Match", etag));
    assertEquals(304, unchanged.getResponse().getStatus());
    assertEquals(0, unchanged.getResponse().getContentAsByteArray().length);

    // 같은 사진을 다시 올리면 바꾸지 않는다.
    upload(account, jpeg, MediaType.IMAGE_JPEG_VALUE);
    assertEquals(before + 1, revision(account));
  }

  @Test
  @DisplayName("JPEG가 아니거나 512KB를 넘으면 거절하고 이전 사진을 그대로 둔다")
  void rejectsWrongUploads() throws Exception {
    byte[] jpeg = jpeg(16);
    String url = json(upload(account, jpeg, MediaType.IMAGE_JPEG_VALUE)).get("avatarUrl").asText();

    assertError(upload(account, jpeg, MediaType.IMAGE_PNG_VALUE), 415, "AVATAR_TYPE");
    // 깨진 Content-Type도 같은 415다.
    assertError(upload(account, jpeg, "foo"), 415, "AVATAR_TYPE");
    assertError(upload(account, jpeg, "image/jpeg;;="), 415, "AVATAR_TYPE");
    assertError(
        upload(account, "not a jpeg".getBytes(), MediaType.IMAGE_JPEG_VALUE), 415, "AVATAR_TYPE");
    byte[] large = Arrays.copyOf(jpeg, AvatarService.MAX_BYTES + 1);
    assertError(upload(account, large, MediaType.IMAGE_JPEG_VALUE), 413, "AVATAR_TOO_LARGE");

    assertEquals(url, user(account).get("avatarUrl").asText());
    assertArrayEquals(
        jpeg,
        send(account, MockMvcRequestBuilders.get(AVATAR)).getResponse().getContentAsByteArray());
  }

  @Test
  @DisplayName("사진을 지우면 avatarUrl이 null로 돌아가고 없는 사진을 지워도 204다")
  void deletes() {
    upload(account, jpeg(16), MediaType.IMAGE_JPEG_VALUE);
    long before = revision(account);

    MvcResult removed = send(account, delete(AVATAR));

    assertEquals(204, removed.getResponse().getStatus());
    contract.assertValidResponse(removed);
    assertTrue(user(account).get("avatarUrl").isNull());
    assertEquals(before + 1, revision(account));
    assertEquals(404, send(account, MockMvcRequestBuilders.get(AVATAR)).getResponse().getStatus());
    assertEquals(204, send(account, delete(AVATAR)).getResponse().getStatus());
    assertEquals(before + 1, revision(account));
  }

  @Test
  @DisplayName("다른 계정은 내 사진을 받을 수 없다")
  void ownOnly() {
    upload(account, jpeg(16), MediaType.IMAGE_JPEG_VALUE);
    TestAccount other = createAccount();

    assertEquals(404, send(other, MockMvcRequestBuilders.get(AVATAR)).getResponse().getStatus());
    assertTrue(user(other).get("avatarUrl").isNull());
  }

  @Test
  @DisplayName("계정 행이 지워지면 사진도 같이 지워진다")
  void cascadesWithAccount() {
    upload(account, jpeg(16), MediaType.IMAGE_JPEG_VALUE);

    jdbc.update("DELETE FROM users WHERE id = ?", account.userId());

    assertEquals(
        0,
        jdbc.queryForObject(
            "SELECT count(*) FROM user_avatars WHERE user_id = ?",
            Integer.class,
            account.userId()));
  }

  private void assertError(MvcResult result, int status, String code) throws Exception {
    assertEquals(
        status, result.getResponse().getStatus(), result.getResponse().getContentAsString());
    contract.assertValidResponse(result);
    assertEquals(code, json(result).at("/error/code").asText());
  }

  private MvcResult upload(TestAccount owner, byte[] bytes, String type) {
    // contentType(String)은 값을 파싱해 깨진 값을 못 보내므로 헤더로 그대로 넣는다.
    return send(owner, put(AVATAR).header("Content-Type", type).content(bytes));
  }

  @SneakyThrows
  private MvcResult send(TestAccount owner, MockHttpServletRequestBuilder builder) {
    return mockMvc
        .perform(builder.header("Authorization", "Bearer " + owner.accessToken()))
        .andReturn();
  }

  private JsonNode user(TestAccount owner) {
    return json(get(owner, PROFILE)).get("user");
  }

  private long revision(TestAccount owner) {
    return json(get(owner, PROFILE)).at("/profile/revision").asLong();
  }

  @SneakyThrows
  private JsonNode json(MvcResult result) {
    return objectMapper.readTree(result.getResponse().getContentAsString());
  }

  @SneakyThrows
  private static byte[] jpeg(int size) {
    BufferedImage image = new BufferedImage(size, size, BufferedImage.TYPE_INT_RGB);
    for (int x = 0; x < size; x++) image.setRGB(x, x, 0xFF7A00);
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    ImageIO.write(image, "jpg", out);
    return out.toByteArray();
  }
}
