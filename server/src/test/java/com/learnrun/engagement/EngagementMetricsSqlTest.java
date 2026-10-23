package com.learnrun.engagement;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.learnrun.support.EmbeddedPostgresIntegrationTest;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;
import lombok.SneakyThrows;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

/** T075: 지표 SQL이 현재 스키마에서 모두 실행되는지 본다. 값은 운영 데이터로 확인한다. */
class EngagementMetricsSqlTest extends EmbeddedPostgresIntegrationTest {
  @Test
  @DisplayName("metrics.sql의 쿼리 6개가 기간을 넣으면 모두 실행된다")
  void allQueriesRun() {
    List<String> queries = queries();

    assertEquals(6, queries.size());
    for (String query : queries) {
      jdbc.queryForList(query);
    }
  }

  // psql 변수(:'from'·:'to')를 날짜 값으로 바꾸고 주석 줄을 뺀 뒤 세미콜론으로 나눈다.
  @SneakyThrows
  private List<String> queries() {
    String sql =
        new ClassPathResource("engagement/metrics.sql")
            .getContentAsString(StandardCharsets.UTF_8)
            .replace(":'from'", "'2026-10-01'")
            .replace(":'to'", "'2026-10-31'");
    String body =
        Arrays.stream(sql.split("\\R"))
            .filter(line -> !line.trim().startsWith("--"))
            .collect(Collectors.joining("\n"));
    return Arrays.stream(body.split(";")).map(String::trim).filter(q -> !q.isEmpty()).toList();
  }
}
