package com.learnrun.profile;

import com.learnrun.shared.model.Axis;
import com.learnrun.shared.model.Goal;
import java.time.Instant;
import java.util.List;
import org.springframework.lang.Nullable;

/**
 * openapi ProfileFields. 응답에는 nullable 필드도 모두 넣는다(Profile.fields required). {@code
 * friendNotificationReceive}· {@code friendSharePromptedAt}은 1.2.0 선택 필드다(014 data-model 7절).
 * {@code heightCm}·{@code sex}는 1.3.0 선택 필드다(data-model 2절). {@code
 * weeklyReportNotificationReceive}는 1.5.0 선택 필드다(018 data-model 5절).
 */
public record ProfileFields(
    String nickname,
    @Nullable String experience,
    @Nullable Integer continuousRunAnswerMinutes,
    @Nullable Axis axis,
    @Nullable Double targetDistanceMeters,
    @Nullable Goal goal,
    @Nullable Integer weeklyFrequency,
    @Nullable Double currentWeightKg,
    @Nullable Integer birthYear,
    String defaultRunMode,
    @Nullable String defaultPhonePosition,
    boolean autoPause,
    @Nullable String notificationTime,
    List<Integer> notificationDays,
    boolean friendNotificationPublic,
    boolean friendNotificationReceive,
    @Nullable Instant friendSharePromptedAt,
    @Nullable Double heightCm,
    @Nullable String sex,
    boolean weeklyReportNotificationReceive) {
  public ProfileFields {
    notificationDays = List.copyOf(notificationDays);
  }
}
