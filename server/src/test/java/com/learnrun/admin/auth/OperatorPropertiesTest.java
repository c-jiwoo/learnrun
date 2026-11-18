package com.learnrun.admin.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;

class OperatorPropertiesTest {

  @Test
  void login은_소문자로_바꾸고_빈_값은_버린다() {
    OperatorProperties properties =
        new OperatorProperties(List.of("", " Runner@Example.com ", "  "), "", Duration.ofHours(8));

    assertThat(properties.logins()).containsExactly("runner@example.com");
  }

  @Test
  void 세션_시간은_0보다_커야_한다() {
    assertThrows(
        IllegalArgumentException.class, () -> new OperatorProperties(List.of(), "", Duration.ZERO));
  }

  @Test
  void 공유_비밀값은_toString에_나오지_않는다() {
    OperatorProperties properties =
        new OperatorProperties(List.of(), "secret-value", Duration.ofHours(8));

    assertThat(properties.toString()).doesNotContain("secret-value");
  }
}
