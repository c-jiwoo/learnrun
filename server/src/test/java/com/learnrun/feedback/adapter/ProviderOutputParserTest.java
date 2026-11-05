package com.learnrun.feedback.adapter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.learnrun.feedback.port.ProviderOutput;
import com.learnrun.support.TestObjectMapper;
import java.util.List;
import org.junit.jupiter.api.Test;

class ProviderOutputParserTest {
  private final ProviderOutputParser parser = new ProviderOutputParser(TestObjectMapper.instance);

  @Test
  void JSON_앞뒤에_붙은_말은_무시하고_객체를_읽는다() {
    ProviderOutput.Sentences output =
        parser.parse(
            "결과입니다:\n```json\n{\"sentences\":[\"후반에도 잘 버텼어요.\"],\"nextAction\":null}\n```");

    assertEquals(List.of("후반에도 잘 버텼어요."), output.sentences());
    assertNull(output.nextAction());
  }

  @Test
  void 모양이_다르면_null이다() {
    assertNull(parser.parse(null));
    assertNull(parser.parse(""));
    assertNull(parser.parse("{\"text\":\"잘 달렸어요\"}"));
    assertNull(parser.parse("{\"sentences\":\"잘 달렸어요\"}"));
    assertNull(parser.parse("{\"sentences\":[1, 2]}"));
    assertNull(parser.parse("{\"sentences\":[\"잘 달렸어요\"]"));
    assertNull(parser.parse("{\"sentences\":[\"잘 달렸어요\"],\"nextAction\":3}"));
    assertNull(parser.parse("{\"sentences\":[\"잘 달렸어요\"],\"nextAction\":[\"REST\"]}"));
  }
}
