package com.learnrun.support;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;

/** 테스트가 서버 시각을 정하고 옮기는 Clock. {@code @Primary} bean으로 등록해 기본 Clock 대신 쓴다. */
public class MutableClock extends Clock {
  private volatile Instant now;

  public MutableClock() {
    this(Instant.now().truncatedTo(ChronoUnit.MILLIS));
  }

  public MutableClock(Instant now) {
    this.now = now;
  }

  public Instant getNow() {
    return now;
  }

  public void setNow(Instant now) {
    this.now = now;
  }

  @Override
  public ZoneId getZone() {
    return ZoneOffset.UTC;
  }

  @Override
  public Clock withZone(ZoneId zone) {
    return this;
  }

  @Override
  public Instant instant() {
    return now;
  }

  public Instant advance(Duration duration) {
    now = now.plus(duration);
    return now;
  }
}
