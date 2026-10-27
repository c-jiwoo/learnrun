package com.learnrun.friends.code;

import java.security.SecureRandom;
import java.util.Locale;
import java.util.Optional;
import java.util.random.RandomGenerator;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * 친구 코드(research R4). 헷갈리는 {@code 0 O 1 I L}을 뺀 숫자·대문자 31자에서 8자를 {@link SecureRandom}으로 뽑는다. 입력은
 * 공백·하이픈을 지우고 대문자로 바꾼 뒤 검사한다.
 */
@Component
public class FriendCodeGenerator {
  public static final String ALPHABET = "23456789ABCDEFGHJKMNPQRSTUVWXYZ";
  public static final int LENGTH = 8;

  private final RandomGenerator random;

  @Autowired
  public FriendCodeGenerator() {
    this(new SecureRandom());
  }

  FriendCodeGenerator(RandomGenerator random) {
    this.random = random;
  }

  public String next() {
    StringBuilder code = new StringBuilder(LENGTH);
    for (int i = 0; i < LENGTH; i++) {
      code.append(ALPHABET.charAt(random.nextInt(ALPHABET.length())));
    }
    return code.toString();
  }

  /** 앞뒤·중간 공백과 하이픈을 지우고 대문자로 바꾼다. 8자가 아니거나 집합 밖 문자가 있으면 비어 있다. */
  public static Optional<String> normalize(String input) {
    String code = input.replaceAll("[\\s-]", "").toUpperCase(Locale.ROOT);
    if (code.length() != LENGTH) {
      return Optional.empty();
    }
    for (int i = 0; i < code.length(); i++) {
      if (ALPHABET.indexOf(code.charAt(i)) < 0) {
        return Optional.empty();
      }
    }
    return Optional.of(code);
  }
}
