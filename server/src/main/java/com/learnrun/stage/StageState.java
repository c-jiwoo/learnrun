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
 * @param challengeGoal 1.1.0: 최고 단계면 null(004 FR-010)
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
    @Required LocalDate belongingWeek) {}
