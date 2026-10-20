package com.learnrun.run;

import com.learnrun.shared.model.Goal;
import com.learnrun.stage.MeasurementConfiguration;
import java.util.UUID;
import org.springframework.lang.Nullable;

public record GoalSnapshot(
    GoalSnapshotKind kind,
    @Nullable Goal goal,
    @Nullable UUID ladderId,
    @Nullable Integer stageNumber,
    @Nullable MeasurementConfiguration assessmentConfiguration,
    @Nullable Long safetyLimitMs) {}
