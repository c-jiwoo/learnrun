package com.learnrun.admin.users;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.learnrun.admin.users.AdminUserQuery.Week;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

/** 016 T049: 012 data-model 3절 currentStreak 경계. 이번 주는 2026-11-02(월)이다. */
class CurrentStreakTest {
  private static final LocalDate THIS_WEEK = LocalDate.of(2026, 11, 2);

  @Test
  void 주_결과가_없으면_0이다() {
    assertEquals(0, AdminUserQuery.currentStreak(List.of(), THIS_WEEK));
  }

  @Test
  void 이번_주를_채웠으면_이번_주부터_센다() {
    assertEquals(
        3,
        AdminUserQuery.currentStreak(
            List.of(open(THIS_WEEK, true), done(1, true), done(2, true), done(3, false)),
            THIS_WEEK));
  }

  @Test
  void 이번_주가_아직이면_지난주부터_센다() {
    assertEquals(
        2,
        AdminUserQuery.currentStreak(
            List.of(open(THIS_WEEK, null), done(1, true), done(2, true), done(3, false)),
            THIS_WEEK));
  }

  @Test
  void 이번_주_행이_없어도_지난주부터_센다() {
    assertEquals(2, AdminUserQuery.currentStreak(List.of(done(1, true), done(2, true)), THIS_WEEK));
  }

  @Test
  void 지난주가_비어_있으면_끊긴_것이다() {
    assertEquals(
        0,
        AdminUserQuery.currentStreak(
            List.of(done(3, true), done(4, true), done(5, true), done(6, true)), THIS_WEEK));
  }

  @Test
  void 중간에_빈_주가_있으면_거기서_멈춘다() {
    assertEquals(1, AdminUserQuery.currentStreak(List.of(done(1, true), done(3, true)), THIS_WEEK));
  }

  @Test
  void 지난주가_실패면_0이다() {
    assertEquals(
        0,
        AdminUserQuery.currentStreak(
            List.of(open(THIS_WEEK, null), done(1, false), done(2, true)), THIS_WEEK));
  }

  private static Week open(LocalDate weekStart, Boolean success) {
    return new Week(weekStart, success, "OPEN", "Asia/Seoul");
  }

  private static Week done(int weeksAgo, boolean success) {
    return new Week(THIS_WEEK.minusWeeks(weeksAgo), success, "FINAL", "Asia/Seoul");
  }
}
