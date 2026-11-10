package com.learnrun.feedback.adapter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.learnrun.feedback.port.ProviderOutput;
import com.learnrun.feedback.port.ResponseFormat;
import com.learnrun.support.TestObjectMapper;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class ProviderOutputParserTest {
  private final ProviderOutputParser parser = new ProviderOutputParser(TestObjectMapper.instance);

  @Test
  void JSON_앞뒤에_붙은_말은_무시하고_객체를_읽는다() {
    ProviderOutput.Sentences output =
        assertInstanceOf(
            ProviderOutput.Sentences.class,
            parser.parse(
                "결과입니다:\n```json\n{\"sentences\":[\"후반에도 잘 버텼어요.\"],\"nextAction\":null}\n```",
                ResponseFormat.JSON_SENTENCES));

    assertEquals(List.of("후반에도 잘 버텼어요."), output.sentences());
    assertNull(output.nextAction());
  }

  @Test
  void 문장형_모양이_다르면_null이다() {
    for (String raw :
        new String[] {
          "{\"text\":\"잘 달렸어요\"}",
          "{\"sentences\":\"잘 달렸어요\"}",
          "{\"sentences\":[1, 2]}",
          "{\"sentences\":[\"잘 달렸어요\"]",
          "{\"sentences\":[\"잘 달렸어요\"],\"nextAction\":3}",
          "{\"sentences\":[\"잘 달렸어요\"],\"nextAction\":[\"REST\"]}"
        }) {
      assertNull(parser.parse(raw, ResponseFormat.JSON_SENTENCES), raw);
    }
  }

  @ParameterizedTest
  @EnumSource(ResponseFormat.class)
  void 원문이_없거나_JSON이_아니면_모든_형식에서_null이다(ResponseFormat format) {
    assertNull(parser.parse(null, format));
    assertNull(parser.parse("", format));
    assertNull(parser.parse("잘 달렸어요", format));
    assertNull(parser.parse("{\"broken\":", format));
  }

  @Test
  void 세_칸은_칸_값과_실제로_온_키_집합을_읽는다() {
    ProviderOutput.Sections output =
        sections(
            "앞말 {\"sections\":{\"good\":\"끝까지 달렸어요.\",\"shortfall\":\"아쉬운 점이 없었어요.\","
                + "\"next\":\"다음에도 이렇게 가요.\"},\"nextAction\":\"MAINTENANCE\"} 뒷말");

    assertEquals("끝까지 달렸어요.", output.good());
    assertEquals("아쉬운 점이 없었어요.", output.shortfall());
    assertEquals("다음에도 이렇게 가요.", output.next());
    assertEquals("MAINTENANCE", output.nextAction());
    assertEquals(Set.of("good", "shortfall", "next"), output.keys());
  }

  @Test
  void 세_칸에서_빠진_칸은_null이고_다른_이름의_키도_키_집합에_남긴다() {
    ProviderOutput.Sections output =
        sections("{\"sections\":{\"good\":\"a\",\"improvement\":\"b\"},\"nextAction\":null}");

    assertEquals("a", output.good());
    assertNull(output.shortfall());
    assertNull(output.next());
    assertNull(output.nextAction());
    assertEquals(Set.of("good", "improvement"), output.keys());
  }

  @Test
  void report_v2의_추천_이유를_읽고_없거나_다른_타입이면_null이다() {
    String sections =
        "\"sections\":{\"good\":\"a\",\"shortfall\":\"b\",\"next\":\"c\"},\"nextAction\":null";

    assertEquals(
        "피로 신호가 없었어요.",
        sections("{" + sections + ",\"recommendationReason\":\"피로 신호가 없었어요.\"}")
            .recommendationReason());
    // 018 T102: 이유가 없거나 null이거나 문자열이 아니어도 세 칸 파싱은 그대로다.
    for (String tail :
        new String[] {"", ",\"recommendationReason\":null", ",\"recommendationReason\":3"}) {
      ProviderOutput.Sections output = sections("{" + sections + tail + "}");
      assertEquals("a", output.good());
      assertNull(output.recommendationReason(), tail);
    }
  }

  @Test
  void 세_칸_모양이_다르면_null이다() {
    for (String raw :
        new String[] {
          "{\"sentences\":[\"잘 달렸어요\"]}",
          "{\"sections\":[\"a\",\"b\",\"c\"]}",
          "{\"sections\":\"a\"}",
          "{\"sections\":{\"good\":1,\"shortfall\":\"b\",\"next\":\"c\"}}",
          "{\"sections\":{\"good\":\"a\",\"shortfall\":null,\"next\":\"c\"}}",
          "{\"sections\":{\"good\":\"a\",\"shortfall\":\"b\",\"next\":\"c\"},\"nextAction\":3}"
        }) {
      assertNull(parser.parse(raw, ResponseFormat.JSON_SECTIONS), raw);
    }
  }

  @Test
  void 주간은_picks_없음과_worst_없음을_나눈다() {
    ProviderOutput.Weekly noPicks =
        weekly("{\"summary\":[\"s\"],\"trends\":[\"t1\",\"t2\"],\"plan\":[\"p1\",\"p2\"]}");
    ProviderOutput.Weekly nullPicks =
        weekly(
            "{\"summary\":[\"s\"],\"picks\":null,\"trends\":[\"t1\",\"t2\"],\"plan\":[\"p1\",\"p2\"]}");
    ProviderOutput.Weekly bestOnly =
        weekly(
            "{\"summary\":[\"s\"],\"picks\":{\"best\":[\"b\"]},\"trends\":[\"t1\"],\"plan\":[\"p1\"]}");
    ProviderOutput.Weekly emptyPicks =
        weekly("{\"summary\":[\"s\"],\"picks\":{},\"trends\":[\"t1\"],\"plan\":[\"p1\"]}");
    ProviderOutput.Weekly full =
        weekly(
            "{\"summary\":[\"s1\",\"s2\"],\"picks\":{\"best\":[\"b\"],\"worst\":[\"w1\",\"w2\"]},"
                + "\"trends\":[\"t1\",\"t2\",\"t3\"],\"plan\":[\"p1\",\"p2\"]}");

    assertFalse(noPicks.picksPresent());
    assertNull(noPicks.best());
    assertNull(noPicks.worst());
    assertFalse(nullPicks.picksPresent());
    assertTrue(bestOnly.picksPresent());
    assertEquals(List.of("b"), bestOnly.best());
    assertNull(bestOnly.worst());
    // 칸이 하나도 없는 picks는 picks가 없는 것과 같다(S15P31E104-501).
    assertFalse(emptyPicks.picksPresent());
    assertNull(emptyPicks.best());
    assertEquals(List.of("s1", "s2"), full.summary());
    assertEquals(List.of("w1", "w2"), full.worst());
    assertEquals(List.of("t1", "t2", "t3"), full.trends());
    assertEquals(List.of("p1", "p2"), full.plan());
  }

  @Test
  void 주간_짚어보기의_빈_배열은_칸이_없는_것과_같다() {
    // dev 실제 응답(2026-11-09, S15P31E104-501): 후보가 없는 주에 빈 배열을 보낸다.
    ProviderOutput.Weekly none =
        weekly(
            "{\"summary\":[\"s\"],\"picks\":{\"best\":[],\"worst\":[]},\"trends\":[\"t1\",\"t2\"],"
                + "\"plan\":[\"p1\",\"p2\"]}");
    ProviderOutput.Weekly only =
        weekly(
            "{\"summary\":[\"s\"],\"picks\":{\"best\":[\"b\"],\"worst\":[]},\"trends\":[\"t1\",\"t2\"],"
                + "\"plan\":[\"p1\",\"p2\"]}");

    assertFalse(none.picksPresent());
    assertNull(none.best());
    assertNull(none.worst());
    assertTrue(only.picksPresent());
    assertEquals(List.of("b"), only.best());
    assertNull(only.worst());
  }

  @Test
  void 주간_모양이_다르면_null이다() {
    for (String raw :
        new String[] {
          "{\"sentences\":[\"잘 달렸어요\"]}",
          "{\"summary\":[\"s\"],\"trends\":[\"t\"]}",
          "{\"summary\":\"s\",\"trends\":[\"t\"],\"plan\":[\"p\"]}",
          "{\"summary\":[1],\"trends\":[\"t\"],\"plan\":[\"p\"]}",
          "{\"summary\":[\"s\"],\"picks\":[\"b\"],\"trends\":[\"t\"],\"plan\":[\"p\"]}",
          "{\"summary\":[\"s\"],\"picks\":{\"best\":\"b\"},\"trends\":[\"t\"],\"plan\":[\"p\"]}",
          "{\"summary\":[\"s\"],\"picks\":{\"worst\":[2]},\"trends\":[\"t\"],\"plan\":[\"p\"]}"
        }) {
      assertNull(parser.parse(raw, ResponseFormat.JSON_WEEKLY), raw);
    }
  }

  private ProviderOutput.Sections sections(String raw) {
    return assertInstanceOf(
        ProviderOutput.Sections.class, parser.parse(raw, ResponseFormat.JSON_SECTIONS));
  }

  private ProviderOutput.Weekly weekly(String raw) {
    return assertInstanceOf(
        ProviderOutput.Weekly.class, parser.parse(raw, ResponseFormat.JSON_WEEKLY));
  }
}
