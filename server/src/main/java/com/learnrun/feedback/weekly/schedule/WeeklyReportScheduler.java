package com.learnrun.feedback.weekly.schedule;

import com.learnrun.feedback.weekly.WeeklyClockConfig;
import com.learnrun.feedback.weekly.WeeklyReportProperties;
import com.learnrun.feedback.weekly.application.WeeklyReportService;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.TemporalAdjusters;
import java.util.Optional;
import java.util.UUID;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 주간 리포트 생성 scheduler(FR-011·FR-013, research R4). tick(10분)마다 후보 사용자의 시간대(가장 최근 run의 zone)로 지금 시각을
 * 바꿔, 그 zone 기준 이번 주 월요일 03:00이 지났으면 지난주 리포트를 만든다. 아직 안 지났으면 그 전 주기(지지난주가 대상인 주기)로 본다. 리포트가 없던 주에
 * 늦게 들어온 run도 매일 03:00을 기다리지 않고 다음 tick에 처음 만든다(FR-013).
 *
 * <p>이미 있는 리포트는 하루 한 번만 늦은 run을 확인한다(FR-013, research R4·R5). zone 기준 오늘 03:00이 지났고 {@code
 * last_checked_on}이 오늘보다 앞인 리포트 중 주가 끝난 뒤 7일 창 안이면 {@link WeeklyReportService#regenerate}를 부르고, 다시
 * 만들지 않았으면 오늘 확인했다고만 남긴다. 같은 날 다음 tick은 그 리포트를 다시 보지 않는다.
 */
@Slf4j
@Component
public class WeeklyReportScheduler {
  private final WeeklyReportProperties properties;
  private final WeeklyTargetQuery targets;
  private final UserZoneResolver zones;
  private final WeeklyReportService reports;
  private final Clock clock;

  public WeeklyReportScheduler(
      WeeklyReportProperties properties,
      WeeklyTargetQuery targets,
      UserZoneResolver zones,
      WeeklyReportService reports,
      @Qualifier(WeeklyClockConfig.WEEKLY_CLOCK) Clock clock) {
    this.properties = properties;
    this.targets = targets;
    this.zones = zones;
    this.reports = reports;
    this.clock = clock;
  }

  @Scheduled(fixedDelayString = "${learnrun.feedback.weekly.tick:10m}")
  public void tick() {
    if (properties.enabled()) {
      runTick(clock.instant());
    }
  }

  /**
   * 후보 사용자마다 지금 주기의 대상 주 리포트를 만들고 늦은 run을 확인한다. 한 사용자가 실패해도 다음 사용자는 처리한다.
   *
   * @return 새로 만들거나 다시 만든 리포트 수
   */
  public int runTick(Instant now) {
    int changed = 0;
    for (UUID userId : targets.candidateUsers(now.atOffset(ZoneOffset.UTC).toLocalDate())) {
      try {
        Optional<ZoneId> zone = zones.resolve(userId);
        if (zone.isEmpty()) {
          continue;
        }
        LocalDate weekStart = targetWeek(now, zone.get());
        if (reports.createIfAbsent(userId, weekStart, zone.get(), now)
            == WeeklyReportService.Outcome.CREATED) {
          changed++;
        }
        changed += checkLateRuns(userId, zone.get(), now);
      } catch (RuntimeException e) {
        log.warn("주간 리포트를 만들지 못했다: {}", e.getClass().getSimpleName());
      }
    }
    return changed;
  }

  // 오늘 generate-at 전이면 확인하지 않는다. 늦은 run 창이 끝난 주는 다시 만들지 않고 확인만 남긴다.
  private int checkLateRuns(UUID userId, ZoneId zone, Instant now) {
    LocalDate today = now.atZone(zone).toLocalDate();
    if (now.isBefore(today.atTime(properties.generateAt()).atZone(zone).toInstant())) {
      return 0;
    }
    int regenerated = 0;
    LocalDate since = today.minusWeeks(1).minusDays(properties.lateWindow().toDays());
    for (LocalDate weekStart : reports.uncheckedWeeks(userId, today, since)) {
      if (withinLateWindow(weekStart, zone, now)
          && reports.regenerate(userId, weekStart, today, now)) {
        regenerated++;
      } else {
        reports.markChecked(userId, weekStart, today);
      }
    }
    return regenerated;
  }

  /** 주가 끝난 다음 월요일 {@code generate-at}부터 {@code late-window} 안인지. */
  boolean withinLateWindow(LocalDate weekStart, ZoneId zone, Instant now) {
    Instant closesAt =
        weekStart
            .plusWeeks(1)
            .atTime(properties.generateAt())
            .atZone(zone)
            .plus(properties.lateWindow())
            .toInstant();
    return now.isBefore(closesAt);
  }

  /** zone 기준 가장 최근 월요일 {@code generate-at}이 연 주기의 대상 주(그 월요일의 전 주). */
  LocalDate targetWeek(Instant now, ZoneId zone) {
    LocalDate monday =
        now.atZone(zone).toLocalDate().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
    Instant opensAt = monday.atTime(properties.generateAt()).atZone(zone).toInstant();
    LocalDate cycleMonday = now.isBefore(opensAt) ? monday.minusWeeks(1) : monday;
    return cycleMonday.minusWeeks(1);
  }
}
