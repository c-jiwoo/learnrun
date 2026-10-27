package com.learnrun.friends;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import com.learnrun.friends.notify.FriendPushMessage;
import com.learnrun.support.TestAccount;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

/**
 * T067: 친구 API 응답과 FCM payload 어디에도 기록·위치·경로·체중·심박·체크인 값이 없다(spec FR-023, SC-004). 계약 schema의 필드
 * 이름과 실제 직렬화 결과를 둘 다 본다. 친구가 달린 기록이 있어도 친구 화면 응답에는 나오지 않는다.
 */
class FriendPrivacyTest extends FriendsApiTestSupport {
  // 이름에 이 낱말이 들어가면 기록·건강 정보로 본다.
  private static final List<String> FORBIDDEN =
      List.of(
          "run",
          "distance",
          "pace",
          "route",
          "lat",
          "lng",
          "lon",
          "location",
          "weight",
          "heart",
          "checkin",
          "stage",
          "rpe",
          "cadence",
          "split",
          "elevation",
          "birth",
          "email");

  // 위 낱말을 품지만 기록과 무관한 계약 필드(push 기기 플랫폼).
  private static final Set<String> ALLOWED = Set.of("platform");

  @Test
  void 친구_계약_schema에_기록_건강_필드가_없다() throws Exception {
    JsonNode spec =
        new ObjectMapper(new YAMLFactory())
            .readTree(Files.readString(Path.of("../specs/014-friends/contracts/openapi.yaml")));
    Set<String> names = new HashSet<>();
    collectPropertyNames(spec.path("components").path("schemas"), names);

    assertTrue(names.contains("nickname"), "schema를 제대로 읽었는지 확인");
    assertEquals(Set.of(), violations(names));
  }

  @Test
  void 친구가_달린_기록이_있어도_친구_화면_응답에는_나오지_않는다() {
    TestAccount me = createAccount();
    TestAccount friend = createAccount();
    befriend(me, friend);
    insertRun(friend.userId());
    requestTo(createAccount(), me);

    JsonNode home = home(me);
    Set<String> keys = new HashSet<>();
    collectKeys(home, keys);

    assertEquals(Set.of(), violations(keys));
    assertEquals(1, home.path("friends").size());
    JsonNode blocks = json(send(me, MockMvcRequestBuilders.get(API + "/blocks"), null, 200));
    Set<String> blockKeys = new HashSet<>();
    collectKeys(blocks, blockKeys);
    assertEquals(Set.of(), violations(blockKeys));
  }

  @Test
  void FCM_payload에는_닉네임과_분_말고_사람에_관한_값이_없다() {
    UUID recipient = UUID.randomUUID();
    UUID runner = UUID.randomUUID();
    for (FriendPushMessage message :
        List.of(
            FriendPushMessage.runFinished(recipient, "0123456789abcdef", runner, "민지", 32, true),
            FriendPushMessage.requestReceived(recipient, "0123456789abcdef", "서준"),
            FriendPushMessage.requestAccepted(recipient, "0123456789abcdef", "서준"))) {
      var data = message.data(Instant.parse("2026-10-27T09:00:00Z"));
      assertEquals(Set.of(), violations(data.keySet()));
      assertTrue(
          Set.of("schema", "type", "sentAt", "accountHint", "phraseKey", "nickname", "minutes")
              .containsAll(data.keySet()));
      assertTrue(data.values().stream().noneMatch(value -> value.contains(runner.toString())));
      assertTrue(data.values().stream().noneMatch(value -> value.contains(recipient.toString())));
    }
  }

  private static Set<String> violations(Set<String> names) {
    Set<String> found = new HashSet<>();
    for (String name : names) {
      String lower = name.toLowerCase(Locale.ROOT);
      if (ALLOWED.contains(lower)) {
        continue;
      }
      for (String word : FORBIDDEN) {
        if (lower.contains(word)) {
          found.add(name);
        }
      }
    }
    return found;
  }

  private static void collectPropertyNames(JsonNode node, Set<String> names) {
    if (node.isObject()) {
      node.path("properties")
          .fieldNames()
          .forEachRemaining(name -> names.add(name.toLowerCase(Locale.ROOT)));
      node.elements().forEachRemaining(child -> collectPropertyNames(child, names));
    } else if (node.isArray()) {
      node.elements().forEachRemaining(child -> collectPropertyNames(child, names));
    }
  }

  private static void collectKeys(JsonNode node, Set<String> keys) {
    if (node.isObject()) {
      node.fieldNames().forEachRemaining(keys::add);
      node.elements().forEachRemaining(child -> collectKeys(child, keys));
    } else if (node.isArray()) {
      node.elements().forEachRemaining(child -> collectKeys(child, keys));
    }
  }
}
