package com.learnrun.stage;

import com.learnrun.shared.json.Required;
import com.learnrun.shared.model.Axis;
import com.learnrun.shared.model.Goal;
import com.learnrun.shared.model.PaceRange;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import lombok.With;
import org.springframework.lang.Nullable;

// openapi.yaml 1.1.0 FoundationState·FoundationMutation과 하위 schema. 필드 이름은 계약과 같다.

/**
 * @param challengeGoal 1.1.0: 최고 단계면 null(004 FR-010). 1.6.0: 여정의 마지막 스테이지면 null
 * @param journeyId 1.6.0 현재 여정. 1.6.0 전 상태는 null
 * @param journeyKind 1.6.0 현재 여정 종류. journeyId와 함께 채운다
 */
@With
public record StageState(
    @Required int currentStageNumber,
    @Required Instant reachedAt,
    @Required Axis axis,
    @Required Goal maintenanceGoal,
    @Nullable Goal challengeGoal,
    @Required PaceRange targetPace,
    @Required UUID ladderId,
    @Required int firstStageNumber,
    @Required Goal firstStageGoal,
    @Required UUID assessmentId,
    @Required int weeklyCompletedRuns,
    @Required LocalDate belongingWeek,
    @Nullable UUID journeyId,
    @Nullable JourneyKind journeyKind) {
  /** 1.6.0 전 상태. 여정 필드는 null이다. */
  public StageState(
      int currentStageNumber,
      Instant reachedAt,
      Axis axis,
      Goal maintenanceGoal,
      @Nullable Goal challengeGoal,
      PaceRange targetPace,
      UUID ladderId,
      int firstStageNumber,
      Goal firstStageGoal,
      UUID assessmentId,
      int weeklyCompletedRuns,
      LocalDate belongingWeek) {
    this(
        currentStageNumber,
        reachedAt,
        axis,
        maintenanceGoal,
        challengeGoal,
        targetPace,
        ladderId,
        firstStageNumber,
        firstStageGoal,
        assessmentId,
        weeklyCompletedRuns,
        belongingWeek,
        null,
        null);
  }
}
