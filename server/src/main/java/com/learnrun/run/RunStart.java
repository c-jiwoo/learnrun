package com.learnrun.run;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.learnrun.shared.model.Axis;
import com.learnrun.shared.model.Goal;
import com.learnrun.shared.model.PaceRange;
import com.learnrun.stage.RunKind;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import lombok.With;
import org.springframework.lang.Nullable;

@With
public record RunStart(
    RunKind kind,
    GoalSnapshot goalSnapshot,
    RunMode mode,
    Instant startedAt,
    Axis axis,
    @Nullable Double targetDistanceMeters,
    @Nullable UUID ladderId,
    @Nullable Integer currentStageNumber,
    @Nullable Integer selectedStageNumber,
    @Nullable Integer challengeStageNumber,
    @Nullable Goal challengeGoal,
    @Nullable PaceRange targetPace,
    String zoneId,
    LocalDate localDate,
    LocalDate belongingWeek,
    double weightKg,
    WeightSource weightSource,
    @Nullable PhonePosition phonePosition,
    @Nullable CheckIn checkIn,
    @Nullable UUID aiConsentId,
    @Nullable UUID trainingConsentId,
    // 1.1.0 선택 필드. schema가 null을 허용하지 않아 값이 없으면 키를 뺀다.
    @Nullable @JsonInclude(JsonInclude.Include.NON_NULL) Boolean autoPause) {}
