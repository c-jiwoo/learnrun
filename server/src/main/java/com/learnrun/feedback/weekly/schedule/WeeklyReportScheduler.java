package com.learnrun.feedback.weekly.schedule;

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
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 주간 리포트 생성 scheduler(FR-011·FR-013, research R4). tick(10분)마다 후보 사용자의 시간대(가장 최근 run의 zone)로 지금 시각을
 * 바꿔, 그 zone 기준 이번 주 월요일 03:00이 지났으면 지난주 리포트를 만든다. 아직 안 지났으면 그 전 주기(지지난주가 대상인 주기)로 본다. 리포트가 없던 주에
 * 늦게 들어온 run도 매일 03:00을 기다리지 않고 다음 tick에 처음 만든다(FR-013). 이미 있는 리포트를 다시 만드는 매일 확인은 US3가 더한다.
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
      Clock clock) {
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
   * 후보 사용자마다 지금 주기의 대상 주 리포트를 만든다. 한 사용자가 실패해도 다음 사용자는 처리한다.
   *
   * @return 새로 만든 리포트 수
   */
  public int runTick(Instant now) {
    int created = 0;
    for (UUID userId : targets.candidateUsers(now.atOffset(ZoneOffset.UTC).toLocalDate())) {
      try {
        Optional<ZoneId> zone = zones.resolve(userId);
        if (zone.isEmpty()) {
          continue;
        }
        LocalDate weekStart = targetWeek(now, zone.get());
        if (reports.createIfAbsent(userId, weekStart, zone.get(), now)
            == WeeklyReportService.Outcome.CREATED) {
          created++;
        }
      } catch (RuntimeException e) {
        log.warn("주간 리포트를 만들지 못했다: {}", e.getClass().getSimpleName());
      }
    }
    return created;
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
