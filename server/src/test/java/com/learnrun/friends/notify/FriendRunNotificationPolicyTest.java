package com.learnrun.friends.notify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.learnrun.friends.notify.FriendRunNotificationPolicy.Decision;
import com.learnrun.friends.notify.FriendRunNotificationPolicy.Outcome;
import com.learnrun.friends.notify.FriendRunNotificationPolicy.RunFacts;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import org.junit.jupiter.api.Test;

/** T043: 친구 러닝 알림 판정 경계(research R2). 6시간, 5분, 비공개, 같은 날 두 번째, 자정·시간대, 분 반올림. */
class FriendRunNotificationPolicyTest {
  private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
  private static final Instant ENDED = Instant.parse("2026-10-27T01:00:00Z");
  private static final LocalDate DATE = LocalDate.parse("2026-10-27");
  private static final long THIRTY_MIN = Duration.ofMinutes(30).toMillis();

  private final FriendRunNotificationPolicy policy =
      new FriendRunNotificationPolicy(Duration.ofHours(6), Duration.ofMinutes(5));

  @Test
  void 종료_시각이_없으면_판정하지_않는다() {
    assertNull(policy.evaluate(new RunFacts(null, THIRTY_MIN, SEOUL, DATE), true, ENDED, false));
  }

  @Test
  void 종료_뒤_정확히_6시간은_보내고_6시간_1초는_늦은_반영이다() {
    assertEquals(Outcome.SENT, outcome(ENDED.plus(Duration.ofHours(6)), THIRTY_MIN, true, false));
    assertEquals(
        Outcome.SKIPPED_LATE,
        outcome(ENDED.plus(Duration.ofHours(6)).plusSeconds(1), THIRTY_MIN, true, false));
  }

  @Test
  void 이동_4분59초는_짧은_달리기이고_5분은_보낸다() {
    assertEquals(
        Outcome.SKIPPED_SHORT, outcome(ENDED, Duration.ofSeconds(299).toMillis(), true, false));
    assertEquals(Outcome.SENT, outcome(ENDED, Duration.ofMinutes(5).toMillis(), true, false));
  }

  @Test
  void 비공개와_같은_날_두_번째는_보내지_않고_늦은_반영이_먼저다() {
    assertEquals(Outcome.SKIPPED_PRIVATE, outcome(ENDED, THIRTY_MIN, false, false));
    assertEquals(Outcome.SKIPPED_DAY_USED, outcome(ENDED, THIRTY_MIN, true, true));
    assertEquals(
        Outcome.SKIPPED_LATE, outcome(ENDED.plus(Duration.ofHours(7)), 60_000, false, true));
    assertEquals(Outcome.SKIPPED_SHORT, outcome(ENDED, 60_000, false, true));
  }

  @Test
  void 판정_시각이_시작_날짜와_같으면_오늘이고_자정을_넘겨_반영되면_오늘이_아니다() {
    // 서울 2026-10-27 23:30에 끝난 달리기가 다음 날 0:30에 반영됐다.
    Instant lateNight = Instant.parse("2026-10-27T14:30:00Z");
    Decision sameDay =
        policy.evaluate(new RunFacts(lateNight, THIRTY_MIN, SEOUL, DATE), true, lateNight, false);
    Decision nextDay =
        policy.evaluate(
            new RunFacts(lateNight, THIRTY_MIN, SEOUL, DATE),
            true,
            lateNight.plus(Duration.ofHours(1)),
            false);

    assertTrue(sameDay.today());
    assertFalse(nextDay.today());
    assertEquals(Outcome.SENT, nextDay.outcome());
  }

  @Test
  void 오늘은_run_시간대로_본다() {
    ZoneId losAngeles = ZoneId.of("America/Los_Angeles");
    // LA 2026-10-26 20:00 = UTC 2026-10-27 03:00. 서울로 보면 이미 27일이지만 LA 기준 26일이다.
    Instant ended = Instant.parse("2026-10-27T03:00:00Z");
    LocalDate laDate = LocalDate.parse("2026-10-26");

    assertTrue(
        policy
            .evaluate(new RunFacts(ended, THIRTY_MIN, losAngeles, laDate), true, ended, false)
            .today());
    assertFalse(
        policy
            .evaluate(new RunFacts(ended, THIRTY_MIN, SEOUL, laDate), true, ended, false)
            .today());
  }

  @Test
  void 분은_반올림한다() {
    assertEquals(
        32, FriendRunNotificationPolicy.minutes(Duration.ofMinutes(32).plusSeconds(29).toMillis()));
    assertEquals(
        33, FriendRunNotificationPolicy.minutes(Duration.ofMinutes(32).plusSeconds(30).toMillis()));
    assertEquals(
        5,
        policy
            .evaluate(
                new RunFacts(ENDED, Duration.ofMinutes(5).toMillis(), SEOUL, DATE),
                true,
                ENDED,
                false)
            .minutes());
  }

  private Outcome outcome(Instant now, long movingMs, boolean runnerPublic, boolean dayUsed) {
    return policy
        .evaluate(new RunFacts(ENDED, movingMs, SEOUL, DATE), runnerPublic, now, dayUsed)
        .outcome();
  }
}
