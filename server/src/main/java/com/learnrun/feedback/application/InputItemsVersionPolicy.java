package com.learnrun.feedback.application;

import com.learnrun.consent.ConsentDocument;
import com.learnrun.consent.ConsentDocumentService;
import com.learnrun.consent.ConsentKind;
import com.learnrun.feedback.input.InputItemsFile;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** 기동·재개·worker가 공유하는 읽기 전용 버전 비교. 운영 설정 변경은 각 호출자가 맡는다. */
@Component
@RequiredArgsConstructor
public class InputItemsVersionPolicy {
  public static final String REASON = "INPUT_ITEMS_VERSION_MISMATCH";
  private final InputItemsFile items;
  private final ConsentDocumentService documents;

  public boolean blocks() {
    ConsentDocument current = documents.currentVersion(ConsentKind.AI_FEEDBACK);
    return current == null || !items.consentTextVersion().equals(current.textVersion());
  }
}
