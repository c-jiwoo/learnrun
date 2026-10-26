package com.learnrun.friends.relation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.UUID;
import org.junit.jupiter.api.Test;

class FriendPairTest {
  // UUID.compareTo는 부호 있는 비교라 8로 시작하는 id를 0으로 시작하는 id보다 작다고 본다. PostgreSQL은 반대다.
  private final UUID zero = UUID.fromString("0aaaaaaa-aaaa-4aaa-8aaa-000000000001");
  private final UUID eight = UUID.fromString("8aaaaaaa-aaaa-4aaa-8aaa-000000000002");

  @Test
  void PostgreSQL_uuid_순서로_쌍을_만든다() {
    assertTrue(eight.compareTo(zero) < 0);

    FriendPair pair = FriendPair.of(eight, zero);

    assertEquals(zero, pair.low());
    assertEquals(eight, pair.high());
    assertEquals(pair, FriendPair.of(zero, eight));
    assertEquals(eight, pair.other(zero));
    assertEquals(zero, pair.other(eight));
  }

  @Test
  void 같은_사용자나_순서가_틀린_쌍은_만들지_않는다() {
    assertThrows(IllegalArgumentException.class, () -> FriendPair.of(zero, zero));
    assertThrows(IllegalArgumentException.class, () -> new FriendPair(eight, zero));
    assertThrows(
        IllegalArgumentException.class, () -> FriendPair.of(zero, eight).other(UUID.randomUUID()));
  }
}
