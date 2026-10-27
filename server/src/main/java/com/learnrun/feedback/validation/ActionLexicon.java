package com.learnrun.feedback.validation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnrun.run.ImprovementKind;
import com.learnrun.run.RecommendationKind;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.lang.Nullable;

/**
 * {@code feedback/action-lexicon-v1.json}(research R6). 009 추천·고칠 점마다 문장에 나오면 안 되는 행동 표현과 {@code
 * nextAction} 값을 담는다. 추천이 없는 측정 run은 키 {@code NULL}을 쓴다.
 */
public final class ActionLexicon {
  public static final String CLASSPATH = "/feedback/action-lexicon-v1.json";
  private static final String NO_RECOMMENDATION = "NULL";

  private final String version;
  private final Map<String, List<String>> recommendationPhrases;
  private final Map<String, List<String>> improvementPhrases;
  private final Map<String, List<String>> recommendationActions;
  private final Map<String, List<String>> improvementActions;

  private ActionLexicon(JsonNode root) {
    this.version = root.get("version").asText();
    this.recommendationPhrases = section(root.at("/phrases/recommendation"));
    this.improvementPhrases = section(root.at("/phrases/improvement"));
    this.recommendationActions = section(root.at("/nextActionConflicts/recommendation"));
    this.improvementActions = section(root.at("/nextActionConflicts/improvement"));
  }

  public static ActionLexicon load(ObjectMapper objectMapper) {
    try (InputStream in = ActionLexicon.class.getResourceAsStream(CLASSPATH)) {
      if (in == null) {
        throw new IllegalStateException(CLASSPATH + "가 없다");
      }
      return new ActionLexicon(objectMapper.readTree(in));
    } catch (IOException e) {
      throw new UncheckedIOException(CLASSPATH + "를 읽지 못했다", e);
    }
  }

  public String version() {
    return version;
  }

  /** 이 추천·고칠 점에서 문장에 나오면 탈락하는 표현(공백을 지운 형태). */
  public List<String> forbiddenPhrases(
      @Nullable RecommendationKind recommendation, @Nullable ImprovementKind improvement) {
    List<String> phrases =
        new ArrayList<>(recommendationPhrases.getOrDefault(key(recommendation), List.of()));
    if (improvement != null) {
      phrases.addAll(improvementPhrases.getOrDefault(improvement.name(), List.of()));
    }
    return phrases.stream().map(ActionLexicon::compact).distinct().toList();
  }

  /** 이 추천·고칠 점에서 탈락하는 {@code nextAction} 값. */
  public Set<String> forbiddenNextActions(
      @Nullable RecommendationKind recommendation, @Nullable ImprovementKind improvement) {
    List<String> actions =
        new ArrayList<>(recommendationActions.getOrDefault(key(recommendation), List.of()));
    if (improvement != null) {
      actions.addAll(improvementActions.getOrDefault(improvement.name(), List.of()));
    }
    return Set.copyOf(actions);
  }

  /** 띄어쓰기 차이로 표현을 놓치지 않게 공백을 모두 지운다. */
  static String compact(String text) {
    return text.replaceAll("\\s+", "");
  }

  private static String key(@Nullable RecommendationKind recommendation) {
    return recommendation == null ? NO_RECOMMENDATION : recommendation.name();
  }

  private static Map<String, List<String>> section(JsonNode node) {
    Map<String, List<String>> values = new HashMap<>();
    node.fields()
        .forEachRemaining(
            entry -> {
              List<String> items = new ArrayList<>();
              entry.getValue().forEach(item -> items.add(item.asText()));
              values.put(entry.getKey(), List.copyOf(items));
            });
    return Map.copyOf(values);
  }
}
