package com.learnrun.friends;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Duration;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.BindException;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

class FriendsPropertiesTest {
  @Test
  void 값이_없으면_spec_research_초안_값을_쓴다() {
    FriendsProperties properties = bind(Map.of());

    assertEquals(50, properties.friendLimit());
    assertEquals(Duration.ofDays(30), properties.requestExpiry());
    assertEquals(Duration.ofMinutes(5), properties.minMoving());
    assertEquals(Duration.ofHours(6), properties.lateWindow());
    assertEquals(
        new FriendsProperties.RequestRate(20, Duration.ofHours(24)), properties.requestRate());
    assertEquals(
        new FriendsProperties.CodeMissRate(10, Duration.ofHours(1)), properties.codeMissRate());
    assertEquals("0 0 4 * * *", properties.expiryJob().cron());
    assertEquals(Duration.ofDays(30), properties.expiryJob().retention());
    assertEquals("https://k15e104.p.ssafy.io/f/ABCD2345", properties.shareUrl("ABCD2345"));
  }

  @Test
  void 한도는_따로_바꿀_수_있다() {
    FriendsProperties properties =
        bind(
            Map.of(
                "learnrun.friends.request-rate.limit", "5",
                "learnrun.friends.request-rate.window", "1h",
                "learnrun.friends.friend-limit", "3"));

    assertEquals(
        new FriendsProperties.RequestRate(5, Duration.ofHours(1)), properties.requestRate());
    assertEquals(3, properties.friendLimit());
  }

  @Test
  void 범위를_벗어난_값은_바인딩_때_실패한다() {
    assertThrows(BindException.class, () -> bind(Map.of("learnrun.friends.friend-limit", "0")));
    assertThrows(BindException.class, () -> bind(Map.of("learnrun.friends.late-window", "0s")));
    assertThrows(
        BindException.class, () -> bind(Map.of("learnrun.friends.request-rate.limit", "0")));
    assertThrows(
        BindException.class,
        () -> bind(Map.of("learnrun.friends.share-base-url", "https://k15e104.p.ssafy.io/f")));
  }

  private static FriendsProperties bind(Map<String, String> values) {
    return new Binder(new MapConfigurationPropertySource(values))
        .bindOrCreate("learnrun.friends", FriendsProperties.class);
  }
}
