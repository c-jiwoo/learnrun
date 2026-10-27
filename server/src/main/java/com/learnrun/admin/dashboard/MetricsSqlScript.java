package com.learnrun.admin.dashboard;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.core.io.ClassPathResource;

/**
 * 012 지표 SQL({@code engagement/metrics.sql})을 머리줄({@code -- [SC-003-a]})별 쿼리로 나눈다(016 research R7).
 * 012 파일은 고치지 않고 psql 변수 {@code :'from'::date}·{@code :'to'::date}만 named parameter {@code
 * :from}·{@code :to}로 바꾼다.
 */
public final class MetricsSqlScript {
  public static final String RESOURCE = "engagement/metrics.sql";
  private static final Pattern HEADER = Pattern.compile("(?m)^-- \\[(SC-[0-9A-Za-z-]+)\\].*$");

  private MetricsSqlScript() {}

  /** 머리줄 이름 → 실행할 SQL. 파일 순서를 지킨다. */
  public static Map<String, String> load() {
    try {
      return parse(new ClassPathResource(RESOURCE).getContentAsString(StandardCharsets.UTF_8));
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  static Map<String, String> parse(String script) {
    Map<String, String> queries = new LinkedHashMap<>();
    Matcher matcher = HEADER.matcher(script);
    String name = null;
    int start = 0;
    while (matcher.find()) {
      if (name != null) {
        queries.put(name, statement(script.substring(start, matcher.start())));
      }
      name = matcher.group(1);
      start = matcher.end();
    }
    if (name != null) {
      queries.put(name, statement(script.substring(start)));
    }
    return queries;
  }

  // 머리줄 뒤 주석 줄을 빼고 첫 세미콜론까지를 쿼리로 본다.
  private static String statement(String chunk) {
    StringBuilder sql = new StringBuilder();
    for (String line : chunk.split("\\R")) {
      if (!line.strip().startsWith("--")) {
        sql.append(line).append('\n');
      }
    }
    String body = sql.toString();
    int end = body.indexOf(';');
    return (end < 0 ? body : body.substring(0, end))
        .replace(":'from'::date", "CAST(:from AS date)")
        .replace(":'to'::date", "CAST(:to AS date)")
        .strip();
  }
}
