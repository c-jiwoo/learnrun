package com.learnrun.feedback.validation;

import com.learnrun.feedback.input.FeedbackInput;
import com.learnrun.run.ImprovementKind;
import org.springframework.lang.Nullable;

/**
 * "아쉬운 점"이 009 고칠 점과 반대되는 사실을 말하면 탈락(018 FR-003, research R2 8단계). 고칠 점이 NONE이거나 없으면 반대 표현은 보지 않고,
 * 통과 여부가 false가 아니면 "아쉬운 점이 없었어요" 같은 중립 문장을 허용한다(false면 아래 마지막 문단). 고칠 점이 있으면 아래 둘을 반대 사실로 본다.
 *
 * <ul>
 *   <li>그 종류의 반대 표현. 다만 표현 바로 뒤에 부정·대조 표현이 오면("고르게 유지하지 못했어요", "힘들지 않았지만 후반에 지쳤어요") 반대 사실이 아니다.
 *   <li>칸 전체가 중립 문장인 경우. 중립 표현 뒤에 어미만 붙어 끝날 때만 중립 문장으로 보고, "초반엔 아쉬움이 없었지만 후반에…"처럼 말이 이어지면 보지 않는다.
 * </ul>
 *
 * <p>목표를 못 채워 통과하지 못한 러닝({@code passed=false})은 고칠 점이 NONE이어도 칸 전체가 중립 문장이면 탈락이다(2026-11-10, T122).
 * 009 고칠 점은 페이스 계열만 있어 목표 미달 실패도 NONE이 되는데, 그때 "크게 아쉬운 점이 없었어요"는 기록과 맞지 않는다. 판정이 없는 러닝(null)은 전처럼
 * 허용한다.
 */
final class ShortfallCheck implements SectionCheck {
  static final String SHORTFALL_MISMATCH = "SHORTFALL_MISMATCH";

  /** 실패 러닝에 중립 문장이 왔을 때 detail 앞부분. */
  static final String GOAL_MISSED = "GOAL_MISSED";

  private final ReportLexicon lexicon;

  ShortfallCheck(ReportLexicon lexicon) {
    this.lexicon = lexicon;
  }

  @Override
  public String name() {
    return "shortfall";
  }

  @Nullable
  @Override
  public SentenceCheck.Failure check(ReportOutputValidator.Sections sections, FeedbackInput input) {
    ImprovementKind kind = input.improvementKind();
    String compact = ActionLexicon.compact(sections.shortfall());
    if (kind == null || kind == ImprovementKind.NONE) {
      return Boolean.FALSE.equals(input.passed()) ? neutralFailure(compact, GOAL_MISSED) : null;
    }
    for (String phrase : lexicon.contradictions(kind)) {
      if (contradicts(compact, phrase)) {
        return new SentenceCheck.Failure(SHORTFALL_MISMATCH, kind + ":" + phrase);
      }
    }
    return neutralFailure(compact, kind.name());
  }

  // 칸 전체가 중립 문장이면 [label]:표현으로 탈락시킨다.
  @Nullable
  private SentenceCheck.Failure neutralFailure(String compact, String label) {
    String body = stripTrailingPunctuation(compact);
    for (String phrase : lexicon.neutral()) {
      if (neutralSentence(body, phrase)) {
        return new SentenceCheck.Failure(SHORTFALL_MISMATCH, label + ":" + phrase);
      }
    }
    return null;
  }

  // 표현이 나온 자리마다 바로 뒤를 본다. 한 자리라도 부정·대조 없이 끝나면 반대 사실이다.
  private boolean contradicts(String compact, String phrase) {
    for (int at = compact.indexOf(phrase); at >= 0; at = compact.indexOf(phrase, at + 1)) {
      int from = at + phrase.length();
      String after =
          compact.substring(
              from, Math.min(compact.length(), from + lexicon.notContradictionWindow()));
      if (lexicon.notContradictionMarkers().stream().noneMatch(after::contains)) {
        return true;
      }
    }
    return false;
  }

  // 중립 표현의 마지막 자리 뒤가 어미 하나뿐이면 칸 전체가 "아쉬운 점 없음" 문장이다.
  private boolean neutralSentence(String body, String phrase) {
    int at = body.lastIndexOf(phrase);
    if (at < 0) {
      return false;
    }
    String rest = body.substring(at + phrase.length());
    return lexicon.neutralEndings().contains(rest);
  }

  private static String stripTrailingPunctuation(String text) {
    int end = text.length();
    while (end > 0 && !Character.isLetterOrDigit(text.codePointBefore(end))) {
      end -= Character.charCount(text.codePointBefore(end));
    }
    return text.substring(0, end);
  }
}
