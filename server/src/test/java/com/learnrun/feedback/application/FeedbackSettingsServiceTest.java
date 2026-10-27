package com.learnrun.feedback.application;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.learnrun.shared.error.ApiException;
import java.time.Clock;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

/** 재개 검사보다 설정 잠금이 먼저이며, 검사 실패 때 상태·감사 이력을 변경하지 않는다. */
class FeedbackSettingsServiceTest {
  @Test
  void 설정을_잠근_뒤_버전을_검사하고_일치하면_재개한다() {
    var repository = mock(FeedbackSettingsRepository.class);
    var versions = mock(InputItemsVersionPolicy.class);
    var jdbc = mock(JdbcTemplate.class);
    var current = new FeedbackSettingsEntity();
    when(repository.lockCurrent()).thenReturn(current);
    var service = new FeedbackSettingsService(repository, jdbc, Clock.systemUTC(), versions);

    service.enable("재개", "operator-hash");

    var order = inOrder(repository, versions, jdbc);
    order.verify(repository).lockCurrent();
    order.verify(versions).blocks();
    order.verify(jdbc).update(anyString(), any(Object[].class));
    assertTrue(current.isGenerationEnabled());
    assertEquals("operator-hash", current.getChangedBy());
  }

  @Test
  void 설정_잠금_후_버전이_다르면_변경과_감사_기록을_하지_않는다() {
    var repository = mock(FeedbackSettingsRepository.class);
    var versions = mock(InputItemsVersionPolicy.class);
    var jdbc = mock(JdbcTemplate.class);
    var current = new FeedbackSettingsEntity();
    current.setReason("운영 점검");
    when(repository.lockCurrent()).thenReturn(current);
    when(versions.blocks()).thenReturn(true);
    var service = new FeedbackSettingsService(repository, jdbc, Clock.systemUTC(), versions);

    var error = assertThrows(ApiException.class, () -> service.enable("재개", "operator-hash"));

    var order = inOrder(repository, versions);
    order.verify(repository).lockCurrent();
    order.verify(versions).blocks();
    assertEquals(409, error.getStatus().value());
    assertEquals(InputItemsVersionPolicy.REASON, error.getCode());
    assertFalse(current.isGenerationEnabled());
    assertEquals("운영 점검", current.getReason());
    verifyNoInteractions(jdbc);
  }
}
