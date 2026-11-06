package com.learnrun.feedback.weekly;

import static org.assertj.core.api.Assertions.assertThat;

import com.learnrun.feedback.weekly.application.WeeklyReportWorker;
import com.learnrun.feedback.weekly.notify.WeeklyReportNotifier;
import com.learnrun.feedback.weekly.schedule.WeeklyReportScheduler;
import com.learnrun.support.AuthTestConfig;
import com.learnrun.support.EmbeddedPostgresIntegrationTest;
import com.learnrun.support.MutableClock;
import java.time.Clock;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Import;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * Bug S15P31E104-485: 주간 scheduler·worker·notifier가 {@link WeeklyClockConfig#WEEKLY_CLOCK} 시계를 받는다.
 * 이 테스트 문맥에는 clock-override가 없어 그 시계가 테스트 공통 시계와 같다.
 */
@Import(AuthTestConfig.class)
class WeeklyClockWiringTest extends EmbeddedPostgresIntegrationTest {
  @Autowired MutableClock clock;

  @Autowired
  @Qualifier(WeeklyClockConfig.WEEKLY_CLOCK)
  Clock weeklyClock;

  @Autowired WeeklyReportScheduler scheduler;
  @Autowired WeeklyReportWorker worker;
  @Autowired WeeklyReportNotifier notifier;

  @Test
  void 주간_scheduler_worker_notifier는_주간_시계를_쓰고_설정이_없으면_공통_시계와_같다() {
    assertThat(weeklyClock).isSameAs(clock);
    assertThat(ReflectionTestUtils.getField(scheduler, "clock")).isSameAs(weeklyClock);
    assertThat(ReflectionTestUtils.getField(worker, "clock")).isSameAs(weeklyClock);
    assertThat(ReflectionTestUtils.getField(notifier, "clock")).isSameAs(weeklyClock);
  }
}
