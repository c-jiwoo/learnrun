package com.learnrun.feedback.input;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.learnrun.support.TestObjectMapper;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

/**
 * S15P31E104-279, 010 FR-008: 입력 요약 항목마다 그 항목을 알리는 표현이 001 AI_FEEDBACK 동의 문구(항목 파일의
 * consentTextVersion)의 '보내는 항목'에 있는지 본다. 항목을 늘렸는데 아래 표에 표현이 없으면 실패해, 동의 문구도 함께 고치게 한다.
 */
class InputItemsConsentTextTest {
  // 항목 키 → 동의 문구 '보내는 항목'에 있어야 할 표현.
  private static final Map<String, String> PHRASES =
      Map.ofEntries(
          Map.entry("runKind", "달리기 종류"),
          Map.entry("stageNumber", "스테이지 단계"),
          Map.entry("stageRunOrdinal", "스테이지 단계"),
          Map.entry("axis", "스테이지 단계와 목표"),
          Map.entry("goalDurationMs", "목표(시간"),
          Map.entry("goalDistanceMeters", "목표(시간·거리"),
          Map.entry("goalTargetTimeMs", "목표(시간·거리·기록"),
          Map.entry("targetPaceFastSecPerKm", "목표 페이스 범위"),
          Map.entry("targetPaceSlowSecPerKm", "목표 페이스 범위"),
          Map.entry("gapSplitPacesSecPerKm", "1km 구간 페이스"),
          Map.entry("cadenceAvgSpm", "케이던스"),
          Map.entry("cadenceEarlySpm", "케이던스"),
          Map.entry("cadenceLateSpm", "케이던스"),
          Map.entry("distanceMeters", "달린 시간·거리"),
          Map.entry("movingMs", "달린 시간"),
          Map.entry("inRangeTimeRatio", "목표 범위 안 시간 비율"),
          Map.entry("passed", "판정 결과"),
          Map.entry("perceivedExertion", "체감 강도"),
          Map.entry("checkIn", "체크인(통증 여부·통증 부위·피로도)"),
          Map.entry("fatigueSignals", "피로 신호"),
          Map.entry("heartRateDriftPercent", "심박 변화"),
          Map.entry("overloadMs", "과강도 시간"),
          Map.entry("improvementKind", "고칠 점"),
          Map.entry("improvementEvidence", "근거 숫자"),
          Map.entry("recommendationKind", "추천 종류"),
          Map.entry("recommendationReasons", "추천 종류"),
          Map.entry("challengeThresholdPercent", "추천 종류"),
          // 안내 단계·그 단계 목표와, 오늘 달린 시간·거리에서 고른 근거 값(018 T118)
          Map.entry("levelGuidance", "스테이지 단계와 목표"),
          // 첫 여정 1단계를 정한 근거: 측정에서 달린 시간·거리와 1단계 목표(018 T128)
          Map.entry("placement", "스테이지 단계와 목표"),
          Map.entry("experience", "러닝 경험"));

  private static final Pattern AI_DOCUMENT =
      Pattern.compile("'AI_FEEDBACK',\\s*'([0-9.]+)',.*?\\$text\\$(.*?)\\$text\\$", Pattern.DOTALL);

  @Test
  void 입력_항목마다_대응하는_동의_문구_표현이_정해져_있다() {
    InputItemsFile items = InputItemsFile.load(TestObjectMapper.instance);

    assertEquals(new TreeSet<>(items.keys()), new TreeSet<>(PHRASES.keySet()));
  }

  @Test
  void 항목_파일이_가리키는_동의_문구의_보내는_항목에_모든_항목_표현이_있다() throws IOException {
    InputItemsFile items = InputItemsFile.load(TestObjectMapper.instance);
    String sent = sentItemsLine(items.consentTextVersion());

    List<String> missing = new ArrayList<>();
    for (String key : items.keys()) {
      String phrase = PHRASES.get(key);
      if (phrase == null || !sent.contains(phrase)) {
        missing.add(key + " → " + phrase);
      }
    }
    assertTrue(missing.isEmpty(), () -> "동의 문구에 없는 항목: " + missing);
  }

  // migration에서 해당 버전의 AI_FEEDBACK 문구를 찾아 '보내는 항목' 줄만 돌려준다.
  private static String sentItemsLine(String version) throws IOException {
    for (Resource resource :
        new PathMatchingResourcePatternResolver().getResources("classpath:db/migration/*.sql")) {
      String sql = resource.getContentAsString(StandardCharsets.UTF_8);
      Matcher matcher = AI_DOCUMENT.matcher(sql);
      while (matcher.find()) {
        if (!matcher.group(1).equals(version)) {
          continue;
        }
        return matcher
            .group(2)
            .lines()
            .filter(line -> line.startsWith("- 보내는 항목:"))
            .findFirst()
            .orElseThrow(() -> new AssertionError("'보내는 항목' 줄이 없다: " + version));
      }
    }
    throw new AssertionError("AI_FEEDBACK 동의 문구 " + version + "를 migration에서 찾지 못했다");
  }
}
