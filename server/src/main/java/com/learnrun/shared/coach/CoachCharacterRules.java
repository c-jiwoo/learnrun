package com.learnrun.shared.coach;

import java.util.List;

// data-model 15절 필드 그대로. Android core:domain CoachCharacterRules와 같은 모양이다.
public record CoachCharacterRules(
    String version,
    String displayName,
    SpeechLevel speechLevel,
    int maxSentencesPerUtterance,
    long maxSpeechDurationMs,
    int textWarningLength,
    List<String> forbiddenExpressions,
    String safeStopPhrase) {

  public CoachCharacterRules {
    forbiddenExpressions = List.copyOf(forbiddenExpressions);
  }
}
