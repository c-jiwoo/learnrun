package com.learnrun.profile;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.learnrun.shared.model.Axis;
import com.learnrun.shared.model.Goal;
import java.util.List;
import org.springframework.lang.Nullable;

/**
 * openapi ProfileFields. 응답에는 nullable 필드도 모두 넣는다(Profile.fields required). {@code heightCm}·{@code
 * sex}는 1.3.0 선택 필드다(data-model 2절). {@code weeklyReportNotificationReceive}는 1.5.0 선택 필드다(018
 * data-model 5절).
 */
// 저장한 응답을 다시 읽을 때(MutationLedger 재전송) 고정값 friendNotificationPublic·continuousRunAnswerMinutes는 버린다.
@JsonIgnoreProperties(
    value = {"friendNotificationPublic", "continuousRunAnswerMinutes"},
    allowGetters = true)
public record ProfileFields(
    String nickname,
    @Nullable String experience,
    @Nullable Axis axis,
    @Nullable Double targetDistanceMeters,
    @Nullable Goal goal,
    @Nullable Integer weeklyFrequency,
    @Nullable Double currentWeightKg,
    @Nullable Integer birthYear,
    String defaultRunMode,
    @Nullable String defaultPhonePosition,
    @Nullable String notificationTime,
    List<Integer> notificationDays,
    @Nullable Double heightCm,
    @Nullable String sex,
    boolean weeklyReportNotificationReceive) {
  public ProfileFields {
    notificationDays = List.copyOf(notificationDays);
  }

  /** 구버전 앱 호환용 고정값. 친구 기능(014)을 지워 DB 열은 없지만, 이미 배포된 앱은 응답의 이 필드를 필수로 읽으므로 항상 false로 내보낸다. */
  @JsonProperty("friendNotificationPublic")
  public boolean friendNotificationPublic() {
    return false;
  }

  /**
   * 구버전 앱 호환용 고정값. 온보딩 맞춤 질문을 지워(S15P31E104-622) DB 열은 없지만, 계약에 읽기용(deprecated)으로 남아 있고 이미 배포된 앱은
   * 응답의 이 필드를 필수로 읽으므로 항상 null로 내보낸다.
   */
  @Nullable
  @JsonProperty("continuousRunAnswerMinutes")
  public Integer continuousRunAnswerMinutes() {
    return null;
  }
}
