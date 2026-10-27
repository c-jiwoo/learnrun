package com.learnrun.friends.notify;

import com.learnrun.friends.FriendsProperties;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;

/**
 * 친구 러닝 알림 판정(T047, research R2). 입력만 보고 결과를 정하는 순수 규칙이다. 순서는 종료 시각 없음(판정 안 함) → 늦은 반영 → 짧은 달리기 →
 * 비공개 → 그날 이미 보냄 → 보냄이다. 공개 여부는 달리기 시각이 아니라 판정 시각 값이다.
 */
@Component
public class FriendRunNotificationPolicy {
  private final Duration lateWindow;
  private final Duration minMoving;

  @Autowired
  public FriendRunNotificationPolicy(FriendsProperties properties) {
    this(properties.lateWindow(), properties.minMoving());
  }

  FriendRunNotificationPolicy(Duration lateWindow, Duration minMoving) {
    this.lateWindow = lateWindow;
    this.minMoving = minMoving;
  }

  public enum Outcome {
    SENT,
    SKIPPED_LATE,
    SKIPPED_SHORT,
    SKIPPED_PRIVATE,
    SKIPPED_DAY_USED
  }

  /**
   * @param endedAt 001 RunRecord 종료 시각. 없으면 판정하지 않는다.
   * @param zone run 시작 snapshot의 시간대
   * @param localDate run 시작 snapshot의 날짜(시작 당시 시간대 기준). 자정을 넘긴 달리기도 시작 날짜에 속한다.
   */
  public record RunFacts(
      @Nullable Instant endedAt, long movingMs, ZoneId zone, LocalDate localDate) {}

  /**
   * @param today "오늘" 문구를 쓴다(판정 시각을 run 시간대로 바꾼 날짜가 시작 날짜와 같다)
   * @param minutes 이동 시간을 분으로 반올림한 값(half-up)
   */
  public record Decision(Outcome outcome, boolean today, int minutes) {}

  /** 판정할 수 없으면(종료 시각 없음) null. 다음 TRACKING 반영 때 다시 본다. */
  @Nullable
  public Decision evaluate(
      RunFacts run, boolean runnerPublic, Instant now, boolean dayAlreadyUsed) {
    if (run.endedAt() == null) {
      return null;
    }
    boolean today = now.atZone(run.zone()).toLocalDate().equals(run.localDate());
    int minutes = minutes(run.movingMs());
    Outcome outcome;
    if (Duration.between(run.endedAt(), now).compareTo(lateWindow) > 0) {
      outcome = Outcome.SKIPPED_LATE;
    } else if (run.movingMs() < minMoving.toMillis()) {
      outcome = Outcome.SKIPPED_SHORT;
    } else if (!runnerPublic) {
      outcome = Outcome.SKIPPED_PRIVATE;
    } else if (dayAlreadyUsed) {
      outcome = Outcome.SKIPPED_DAY_USED;
    } else {
      outcome = Outcome.SENT;
    }
    return new Decision(outcome, today, minutes);
  }

  static int minutes(long movingMs) {
    return BigDecimal.valueOf(movingMs)
        .divide(BigDecimal.valueOf(60_000), 0, RoundingMode.HALF_UP)
        .intValueExact();
  }
}
