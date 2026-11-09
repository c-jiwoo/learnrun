package com.learnrun.run;

import com.learnrun.shared.model.Axis;
import com.learnrun.shared.model.Goal;
import com.learnrun.shared.model.PaceRange;
import com.learnrun.stage.JourneyKind;
import com.learnrun.stage.RunKind;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import lombok.With;
import org.springframework.lang.Nullable;

/**
 * @param stageRuleVersion 1.6.0 시작 당시 004 스테이지 규칙 버전. 1.6.0 전 run은 null이고 키가 없어도 된다.
 * @param journeyId 1.6.0 시작 당시 여정. 측정과 1.6.0 전 run은 null이고 키가 없어도 된다.
 * @param journeyKind 1.6.0 시작 당시 여정 종류. journeyId와 함께 채우거나 함께 비운다.
 */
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
    @Nullable String stageRuleVersion,
    @Nullable UUID journeyId,
    @Nullable JourneyKind journeyKind) {}
