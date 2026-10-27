package com.learnrun.admin.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;

class OperatorPropertiesTest {

  @Test
  void 빈_subject는_버린다() {
    OperatorProperties properties =
        new OperatorProperties(List.of("", " sub-1 ", "  "), Duration.ofHours(8));

    assertThat(properties.subjects()).containsExactly("sub-1");
  }

  @Test
  void 세션_시간은_0보다_커야_한다() {
    assertThrows(
        IllegalArgumentException.class, () -> new OperatorProperties(List.of(), Duration.ZERO));
  }
}
