package com.learnrun.feedback.application;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.learnrun.consent.ConsentDocument;
import com.learnrun.consent.ConsentDocumentService;
import com.learnrun.consent.ConsentKind;
import com.learnrun.feedback.input.InputItemsFile;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

/** 동의 문서 누락도 버전 불일치처럼 닫고, 일치하면 기존 운영 설정을 임의로 켜지 않는다. */
class InputItemsVersionGuardTest {
  @Test
  void 버전이_일치하면_기존_설정을_바꾸지_않는다() {
    var documents = mock(ConsentDocumentService.class);
    var settings = mock(FeedbackSettingsService.class);
    when(documents.currentVersion(ConsentKind.AI_FEEDBACK)).thenReturn(document("1.0.0"));
    var guard = guard(documents, settings);
    assertFalse(guard.blocks());
    guard.onApplicationReady();
    verifyNoInteractions(settings);
  }

  @Test
  void 문서가_없거나_버전이_다르면_생성을_막는다() {
    for (ConsentDocument document : java.util.Arrays.asList(null, document("2.0.0"))) {
      var documents = mock(ConsentDocumentService.class);
      var settings = mock(FeedbackSettingsService.class);
      when(documents.currentVersion(ConsentKind.AI_FEEDBACK)).thenReturn(document);
      var guard = guard(documents, settings);
      assertTrue(guard.blocks());
      guard.onApplicationReady();
      verify(settings).disable(InputItemsVersionGuard.REASON, "system");
    }
  }

  private static InputItemsVersionGuard guard(
      ConsentDocumentService documents, FeedbackSettingsService settings) {
    return new InputItemsVersionGuard(
        new InputItemsVersionPolicy(
            new InputItemsFile("input-items-v1", "1.0.0", List.of(), List.of()), documents),
        settings);
  }

  private static ConsentDocument document(String version) {
    return new ConsentDocument(ConsentKind.AI_FEEDBACK, version, Instant.EPOCH, true, "테스트 문구");
  }
}
