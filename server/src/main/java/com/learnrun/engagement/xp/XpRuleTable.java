package com.learnrun.engagement.xp;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.learnrun.engagement.xp.XpAwardEntity.XpLine;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.lang.Nullable;

/**
 * XP 표(012 spec FR-002, research R2). 원본은 shared/engagement/xp-rules.json이고 build 때
 * resource({@value #RESOURCE_PATH})로 들어온다. 앱 core:domain XpRules와 같은 규칙이며 둘 다
 * shared/engagement/xp-rule-cases.json을 통과한다.
 */
public final class XpRuleTable {
  public static final String RESOURCE_PATH = "engagement/xp-rules.json";
  private static final List<String> REASONS =
      List.of(
          "MAINTENANCE_COMPLETE",
          "CHALLENGE_COMPLETE",
          "CHALLENGE_PASS_BONUS",
          "INTERVAL_COMPLETE",
          "ASSESSMENT_COMPLETE");

  private final String version;
  private final Map<String, Integer> amounts;
  private final Set<String> assessmentExcludedEndReasons;

  private XpRuleTable(
      String version, Map<String, Integer> amounts, Set<String> assessmentExcludedEndReasons) {
    this.version = version;
    this.amounts = Map.copyOf(amounts);
    this.assessmentExcludedEndReasons = Set.copyOf(assessmentExcludedEndReasons);
  }

  /** 판정에 쓰는 run 값만 담는다. 완료 여부는 006·007이 저장한 값 그대로다. */
  public record Input(
      String runKind,
      @Nullable Boolean completed,
      String judgementStatus,
      boolean promotionApplied,
      @Nullable String measurementEndReason) {}

  public static XpRuleTable fromClasspath() {
    try (InputStream in = XpRuleTable.class.getClassLoader().getResourceAsStream(RESOURCE_PATH)) {
      if (in == null) throw new IllegalStateException(RESOURCE_PATH + " resource가 없다");
      return parse(JsonMapper.builder().build().readTree(in));
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  static XpRuleTable parse(JsonNode root) {
    Map<String, Integer> amounts = new LinkedHashMap<>();
    for (String reason : REASONS) {
      int amount = root.path("amounts").path(reason).asInt(0);
      if (amount <= 0)
        throw new IllegalStateException("xp-rules.json amounts." + reason + " 값이 없다");
      amounts.put(reason, amount);
    }
    Set<String> excluded = new HashSet<>();
    root.path("assessmentExcludedEndReasons").forEach(it -> excluded.add(it.asText()));
    return new XpRuleTable(root.path("version").asText(), amounts, excluded);
  }

  public String version() {
    return version;
  }

  /**
   * 측정은 결과가 있고 종료 사유가 앱 종료·권한 회수가 아니면 측정 XP, 스테이지 달리기는 판정이 PENDING이 아니고 완료면 완료 XP다. 기록 도전은 승급이 반영된
   * 통과에만 보너스를 더한다. 적립하지 않으면 빈 값이다.
   */
  public Optional<List<XpLine>> award(Input input) {
    List<XpLine> lines = new ArrayList<>();
    if ("ASSESSMENT".equals(input.runKind())) {
      String end = input.measurementEndReason();
      if (end != null && !assessmentExcludedEndReasons.contains(end))
        lines.add(line("ASSESSMENT_COMPLETE"));
    } else if (!"PENDING".equals(input.judgementStatus())
        && Boolean.TRUE.equals(input.completed())) {
      switch (input.runKind()) {
        case "MAINTENANCE" -> lines.add(line("MAINTENANCE_COMPLETE"));
        case "INTERVAL" -> lines.add(line("INTERVAL_COMPLETE"));
        case "CHALLENGE" -> {
          lines.add(line("CHALLENGE_COMPLETE"));
          if ("PASSED".equals(input.judgementStatus()) && input.promotionApplied()) {
            lines.add(line("CHALLENGE_PASS_BONUS"));
          }
        }
        default -> {}
      }
    }
    return lines.isEmpty() ? Optional.empty() : Optional.of(List.copyOf(lines));
  }

  private XpLine line(String reason) {
    return new XpLine(reason, amounts.get(reason));
  }
}
