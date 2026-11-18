package com.learnrun.stage;

import java.util.List;

/**
 * 저장할 변경. inserts·updates는 id 기준이고 {@code appliedGoalChanges}는 profile에 반영할 예약이다. {@code
 * journeyUpserts}는 새 여정과 끝난 여정(1.6.0)이다.
 */
public record FoundationPlan(
    FoundationSnapshot after,
    boolean stageChanged,
    List<GoalChange> goalChangeInserts,
    List<GoalChange> goalChangeUpdates,
    List<MeasurementResult> measurementInserts,
    List<LadderReservation> reservationInserts,
    List<LadderReservation> reservationUpdates,
    List<LadderHistory> historyInserts,
    List<GoalChange> appliedGoalChanges,
    List<Journey> journeyUpserts) {
  public FoundationPlan {
    goalChangeInserts = List.copyOf(goalChangeInserts);
    goalChangeUpdates = List.copyOf(goalChangeUpdates);
    measurementInserts = List.copyOf(measurementInserts);
    reservationInserts = List.copyOf(reservationInserts);
    reservationUpdates = List.copyOf(reservationUpdates);
    historyInserts = List.copyOf(historyInserts);
    appliedGoalChanges = List.copyOf(appliedGoalChanges);
    journeyUpserts = List.copyOf(journeyUpserts);
  }

  public boolean hasChanges() {
    return stageChanged
        || !goalChangeInserts.isEmpty()
        || !goalChangeUpdates.isEmpty()
        || !measurementInserts.isEmpty()
        || !reservationInserts.isEmpty()
        || !reservationUpdates.isEmpty()
        || !historyInserts.isEmpty()
        || !journeyUpserts.isEmpty();
  }
}
