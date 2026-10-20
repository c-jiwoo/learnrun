package com.learnrun.feedback.port;

import java.util.List;
import org.springframework.lang.Nullable;

/**
 * @param sentences 검사 전 원문. 개수·길이 제한은 validator가 본다.
 * @param nextAction MAINTENANCE | CHALLENGE | PACE_EVEN | SLOW_DOWN | REST | NONE
 */
public record ProviderOutput(List<String> sentences, @Nullable String nextAction) {
  public ProviderOutput {
    sentences = List.copyOf(sentences);
  }
}
