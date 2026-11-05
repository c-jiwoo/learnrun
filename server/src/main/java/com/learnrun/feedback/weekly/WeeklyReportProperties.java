package com.learnrun.feedback.weekly;

import java.time.Duration;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.Optional;
import java.util.Set;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.lang.Nullable;

/**
 * {@code learnrun.feedback.weekly.*} 설정(application.yml). 시각·횟수·길이는 spec Assumptions의 초안 값이며 설정으로만
 * 바꾼다(research R15). 값이 범위를 벗어나면 바인딩 때 실패해 서버가 뜨지 않는다.
 *
 * @param enabled 끄면 scheduler·worker·notifier가 스스로 돌지 않는다. 테스트는 끄고 직접 부른다.
 * @param generateAt 사용자 시간대 기준 생성 시작·매일 늦은 run 확인 시각(월요일 03:00).
 * @param deadlineAt 주간 완료 목표·AI 시도 마감 시각. 이 시각 뒤에 만든 리포트는 {@code attemptWindow}가 마감이다.
 * @param notifyAt 알림을 보내기 시작하는 시각. 이보다 늦게 만든 리포트는 바로 보낸다.
 * @param notifyUntil 이 시각 뒤에는 알림을 보내지 않고 {@code SKIPPED_LATE}로 둔다.
 * @param lateWindow 주가 끝난 뒤 늦은 run을 반영하는 기간.
 * @param maxRegenerations 늦은 run으로 다시 만드는 최대 횟수. V42 {@code regenerated_count} CHECK에 맞춰 0~1이다.
 * @param maxAttempts AI 외부 호출 시도 수(처음 포함). V42 {@code attempts} 범위에 맞춰 1~3이다.
 * @param attemptWindow {@code deadlineAt} 뒤에 만든 리포트의 AI 시도 시간.
 * @param gmsTimeout 시도별 외부 호출 timeout. 배치라 결과 화면 15초 한도와 관계없다.
 * @param maxRunLines 입력의 러닝별 줄 최대 수. 나머지는 수치 요약에만 들어간다.
 * @param maxSentenceLength AI 글 문장당 최대 길이(code point).
 * @param maxTotalLength AI 글 전체 최대 길이(code point).
 * @param tick 생성·늦은 run 확인 scheduler 주기.
 * @param notifyTick 알림 notifier 주기.
 * @param clockOverride 수동 검증용 고정 시각. local·test 프로필에서만 쓰고 운영 프로필에서는 무시한다({@link
 *     #clockOverrideFor}).
 */
@ConfigurationProperties("learnrun.feedback.weekly")
public record WeeklyReportProperties(
    @DefaultValue("true") boolean enabled,
    @DefaultValue("03:00") LocalTime generateAt,
    @DefaultValue("09:00") LocalTime deadlineAt,
    @DefaultValue("09:00") LocalTime notifyAt,
    @DefaultValue("21:00") LocalTime notifyUntil,
    @DefaultValue("7d") Duration lateWindow,
    @DefaultValue("1") int maxRegenerations,
    @DefaultValue("3") int maxAttempts,
    @DefaultValue("30m") Duration attemptWindow,
    @DefaultValue("60s") Duration gmsTimeout,
    @DefaultValue("14") int maxRunLines,
    @DefaultValue("90") int maxSentenceLength,
    @DefaultValue("700") int maxTotalLength,
    @DefaultValue("10m") Duration tick,
    @DefaultValue("5m") Duration notifyTick,
    @DefaultValue Worker worker,
    @Nullable OffsetDateTime clockOverride) {

  /** 고정 시각을 받아들이는 프로필. 운영·dev 서버 프로필에는 없다. */
  public static final Set<String> CLOCK_OVERRIDE_PROFILES = Set.of("local", "test");

  public WeeklyReportProperties {
    if (!generateAt.isBefore(deadlineAt)) {
      throw new IllegalArgumentException(
          "learnrun.feedback.weekly.generate-at은 deadline-at보다 앞이어야 한다: "
              + generateAt
              + " / "
              + deadlineAt);
    }
    if (!notifyAt.isBefore(notifyUntil)) {
      throw new IllegalArgumentException(
          "learnrun.feedback.weekly.notify-at은 notify-until보다 앞이어야 한다: "
              + notifyAt
              + " / "
              + notifyUntil);
    }
    positive(lateWindow, "late-window");
    between(maxRegenerations, 0, 1, "max-regenerations");
    between(maxAttempts, 1, 3, "max-attempts");
    positive(attemptWindow, "attempt-window");
    positive(gmsTimeout, "gms-timeout");
    between(maxRunLines, 1, 14, "max-run-lines");
    between(maxSentenceLength, 1, Integer.MAX_VALUE, "max-sentence-length");
    between(maxTotalLength, maxSentenceLength, Integer.MAX_VALUE, "max-total-length");
    positive(tick, "tick");
    positive(notifyTick, "notify-tick");
    // lease가 먼저 끝나면 다른 worker가 같은 요청을 다시 집어 외부 호출이 겹친다.
    if (worker.lease().compareTo(gmsTimeout) <= 0) {
      throw new IllegalArgumentException(
          "learnrun.feedback.weekly.worker.lease는 gms-timeout보다 길어야 한다: "
              + worker.lease()
              + " / "
              + gmsTimeout);
    }
  }

  /**
   * @param lease 요청을 집은 worker의 lease. 시도별 timeout 60초보다 길어야 한다.
   * @param pollInterval 대기 요청을 찾는 주기.
   */
  public record Worker(
      @DefaultValue("120s") Duration lease, @DefaultValue("5s") Duration pollInterval) {
    public Worker {
      positive(lease, "worker.lease");
      positive(pollInterval, "worker.poll-interval");
    }
  }

  /** 활성 프로필에 local·test가 있을 때만 고정 시각을 돌려준다. 그 밖에는 설정이 있어도 비운다. */
  public Optional<OffsetDateTime> clockOverrideFor(Collection<String> activeProfiles) {
    if (clockOverride == null
        || activeProfiles.stream().noneMatch(CLOCK_OVERRIDE_PROFILES::contains)) {
      return Optional.empty();
    }
    return Optional.of(clockOverride);
  }

  private static void positive(Duration value, String key) {
    if (value.isZero() || value.isNegative()) {
      throw new IllegalArgumentException(
          "learnrun.feedback.weekly." + key + "는 0보다 커야 한다: " + value);
    }
  }

  private static void between(int value, int min, int max, String key) {
    if (value < min || value > max) {
      throw new IllegalArgumentException(
          "learnrun.feedback.weekly." + key + "는 " + min + " 이상 " + max + " 이하여야 한다: " + value);
    }
  }
}
