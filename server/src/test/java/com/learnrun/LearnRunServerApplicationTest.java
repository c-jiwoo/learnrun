package com.learnrun;

import static org.junit.jupiter.api.Assertions.assertNotNull;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.SpringBootApplication;

class LearnRunServerApplicationTest {

  @Test
  @DisplayName("메인 클래스에 SpringBootApplication이 붙어 있다")
  void mainClassHasSpringBootApplication() {
    assertNotNull(LearnRunServerApplication.class.getAnnotation(SpringBootApplication.class));
  }
}
