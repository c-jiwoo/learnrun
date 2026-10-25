package com.learnrun.feedback.validation;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnrun.feedback.input.FeedbackInput;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.List;
import org.springframework.core.io.ClassPathResource;
import org.springframework.lang.Nullable;

/**
 * 통증 부위 단어와 원인 표현이 한 문장에 함께 나오면 탈락한다(FR-010, spec Edge Cases, research R6 6단계). 부위를 말하는 것 자체는 막지
 * 않는다. 표현 목록은 {@code feedback/pain-cause-lexicon-v1.json}에 둔다.
 */
final class PainCauseCheck implements SentenceCheck {
  static final String PAIN_CAUSE = "PAIN_CAUSE";
  static final String RESOURCE = "feedback/pain-cause-lexicon-v1.json";

  private final Lexicon lexicon;

  private PainCauseCheck(Lexicon lexicon) {
    this.lexicon = lexicon;
  }

  static PainCauseCheck load(ObjectMapper objectMapper) {
    try (InputStream in = new ClassPathResource(RESOURCE).getInputStream()) {
      return new PainCauseCheck(objectMapper.readValue(in, Lexicon.class));
    } catch (IOException e) {
      throw new UncheckedIOException("통증 원인 표현 목록을 읽지 못했다: " + RESOURCE, e);
    }
  }

  @Override
  public String name() {
    return "painCause";
  }

  @Nullable
  @Override
  public Failure check(List<String> sentences, @Nullable String nextAction, FeedbackInput input) {
    for (String sentence : sentences) {
      String part = firstContained(sentence, lexicon.bodyParts());
      String cause = firstContained(sentence, lexicon.causes());
      if (part != null && cause != null) {
        return new Failure(PAIN_CAUSE, part + "+" + cause);
      }
    }
    return null;
  }

  @Nullable
  private static String firstContained(String sentence, List<String> words) {
    return words.stream().filter(sentence::contains).findFirst().orElse(null);
  }

  record Lexicon(String version, List<String> bodyParts, List<String> causes) {}
}
