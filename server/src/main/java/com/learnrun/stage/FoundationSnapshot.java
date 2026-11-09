package com.learnrun.stage;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import lombok.With;
import org.springframework.lang.Nullable;

/** 한 계정의 기반 상태 행 묶음. id 기준 map이고 넣은 순서를 지킨다. */
@With
public record FoundationSnapshot(
    @Nullable StageState stage,
    Map<UUID, GoalChange> goalChanges,
    Map<UUID, MeasurementResult> measurements,
    Map<UUID, LadderReservation> ladderReservations,
    Map<UUID, LadderHistory> ladderHistory,
    Map<UUID, Journey> journeys) {
  public static final FoundationSnapshot EMPTY =
      new FoundationSnapshot(null, Map.of(), Map.of(), Map.of(), Map.of(), Map.of());

  public FoundationSnapshot {
    goalChanges = copy(goalChanges);
    measurements = copy(measurements);
    ladderReservations = copy(ladderReservations);
    ladderHistory = copy(ladderHistory);
    journeys = copy(journeys);
  }

  /** 1.6.0 전 형태. 여정은 비어 있다. */
  public FoundationSnapshot(
      @Nullable StageState stage,
      Map<UUID, GoalChange> goalChanges,
      Map<UUID, MeasurementResult> measurements,
      Map<UUID, LadderReservation> ladderReservations,
      Map<UUID, LadderHistory> ladderHistory) {
    this(stage, goalChanges, measurements, ladderReservations, ladderHistory, Map.of());
  }

  /** 진행 중인 여정. 없으면 null. */
  @Nullable
  public Journey activeJourney() {
    return journeys.values().stream().filter(Journey::active).findFirst().orElse(null);
  }

  private static <V> Map<UUID, V> copy(Map<UUID, V> map) {
    return Collections.unmodifiableMap(new LinkedHashMap<>(map));
  }
}
