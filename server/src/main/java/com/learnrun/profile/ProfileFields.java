package com.learnrun.profile;

import com.learnrun.shared.model.Axis;
import com.learnrun.shared.model.Goal;
import java.util.List;
import org.springframework.lang.Nullable;

/** openapi ProfileFields. 응답에는 nullable 필드도 모두 넣는다(Profile.fields required). */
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
    boolean friendNotificationPublic) {
  public ProfileFields {
    notificationDays = List.copyOf(notificationDays);
  }
}
