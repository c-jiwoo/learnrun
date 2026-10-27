package com.learnrun.friends.code;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.SplittableRandom;
import org.junit.jupiter.api.Test;

/** T018: 친구 코드는 헷갈리는 문자 없이 8자이고, 입력은 공백·하이픈·소문자를 정규화한다(research R4). */
class FriendCodeGeneratorTest {
  private final FriendCodeGenerator generator = new FriendCodeGenerator(new SplittableRandom(14));

  @Test
  void 코드는_8자이고_헷갈리는_문자를_쓰지_않는다() {
    Set<Character> used = new HashSet<>();
    for (int i = 0; i < 2_000; i++) {
      String code = generator.next();
      assertEquals(8, code.length());
      for (char c : code.toCharArray()) {
        assertTrue(FriendCodeGenerator.ALPHABET.indexOf(c) >= 0, code);
        used.add(c);
      }
    }
    for (char confusing : "0O1IL".toCharArray()) {
      assertTrue(!used.contains(confusing), String.valueOf(confusing));
    }
    assertEquals(31, FriendCodeGenerator.ALPHABET.length());
    assertEquals(31, used.size(), "모든 문자가 고르게 나온다");
  }

  @Test
  void 공백_하이픈_소문자를_정규화한다() {
    assertEquals(Optional.of("ABCD2345"), FriendCodeGenerator.normalize("abcd2345"));
    assertEquals(Optional.of("ABCD2345"), FriendCodeGenerator.normalize("  ABCD-2345 "));
    assertEquals(Optional.of("ABCD2345"), FriendCodeGenerator.normalize("ab cd-23 45"));
  }

  @Test
  void 길이가_다르거나_집합_밖_문자가_있으면_형식_오류다() {
    assertTrue(FriendCodeGenerator.normalize("ABCD234").isEmpty());
    assertTrue(FriendCodeGenerator.normalize("ABCD23456").isEmpty());
    assertTrue(FriendCodeGenerator.normalize("ABCD2340").isEmpty(), "0");
    assertTrue(FriendCodeGenerator.normalize("ABCDO234").isEmpty(), "O");
    assertTrue(FriendCodeGenerator.normalize("ABCD1234").isEmpty(), "1");
    assertTrue(FriendCodeGenerator.normalize("ABCDI234").isEmpty(), "I");
    assertTrue(FriendCodeGenerator.normalize("abcdl234").isEmpty(), "소문자 l도 L로 바뀌어 막힌다");
    assertTrue(FriendCodeGenerator.normalize("ABCD23!5").isEmpty());
  }
}
