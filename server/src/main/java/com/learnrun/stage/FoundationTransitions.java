package com.learnrun.stage;

import com.learnrun.shared.error.BusinessRuleException;
import com.learnrun.shared.error.ErrorCodes;
import com.learnrun.shared.model.Axis;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import org.springframework.lang.Nullable;

/**
 * {@code POST /me/foundation:sync}의 상태 전이 검증(data-model 3·4·9~11절). DB 없이 도는 순수 규칙이다. 위반은 422
 * INVALID_TRANSITION. 004 승급 규칙 같은 후속 규칙은 {@link FoundationSyncHook}으로 붙인다.
 */
public final class FoundationTransitions {
  private FoundationTransitions() {}

  /** 변경 당시 시간대의 다음 주 월요일. 오늘이 월요일이어도 다음 월요일이다(data-model 3절). */
  public static LocalDate effectiveOn(Instant changedAt, ZoneId zoneId) {
    return changedAt.atZone(zoneId).toLocalDate().with(TemporalAdjusters.next(DayOfWeek.MONDAY));
  }

  public static FoundationPlan plan(
      FoundationSnapshot before, FoundationMutation mutation, FoundationReferences refs) {
    checkForeignIds(mutation, refs);
    List<MeasurementResult> measurements = planMeasurements(before, mutation, refs);
    GoalChangePlan goalChanges = planGoalChanges(before, mutation);
    Map<UUID, MeasurementResult> afterMeasurements =
        merge(before.measurements(), measurements, MeasurementResult::id);
    Map<UUID, GoalChange> afterGoalChanges =
        merge(
            before.goalChanges(),
            concat(goalChanges.inserts(), goalChanges.updates()),
            GoalChange::id);
    ReservationPlan reservations = planReservations(before, mutation, afterMeasurements);
    Map<UUID, LadderReservation> afterReservations =
        merge(
            before.ladderReservations(),
            concat(reservations.inserts(), reservations.updates()),
            LadderReservation::id);
    List<LadderHistory> historyInserts =
        planHistory(before, mutation, afterGoalChanges, afterMeasurements, refs);
    List<Journey> journeyUpserts = planJourneys(before, mutation);
    StageState afterStage = mutation.stage() != null ? mutation.stage() : before.stage();
    FoundationSnapshot after =
        new FoundationSnapshot(
            afterStage,
            afterGoalChanges,
            afterMeasurements,
            afterReservations,
            merge(before.ladderHistory(), historyInserts, LadderHistory::id),
            merge(before.journeys(), journeyUpserts, Journey::id));
    boolean stageChanged = !Objects.equals(afterStage, before.stage());
    checkActiveJourneys(after);
    if (stageChanged && afterStage != null && afterStage.axis() == Axis.RECORD) {
      throw reject(afterStage.ladderId(), "LEGACY_VALUE", "1.6.0부터 스테이지 축 RECORD는 새로 쓰지 않아요.");
    }
    checkStage(before, after, stageChanged, reservations, historyInserts, journeyUpserts, refs);
    // 적용 시각 순서. 같은 시각이면 들어온 순서를 지킨다.
    List<GoalChange> applied = new ArrayList<>(goalChanges.newlyApplied());
    applied.sort(
        Comparator.comparing(
            GoalChange::appliedAt, Comparator.nullsFirst(Comparator.naturalOrder())));
    return new FoundationPlan(
        after,
        stageChanged,
        goalChanges.inserts(),
        goalChanges.updates(),
        measurements,
        reservations.inserts(),
        reservations.updates(),
        historyInserts,
        applied,
        journeyUpserts);
  }

  /**
   * 여정은 004가 진행 중으로 만들고 끝낸다(data-model 4-1절). 진행 중 여정은 endedAt·endReason을 채우는 것만 받고, 끝난 여정은 바꾸지
   * 않는다. stage·이력과 맞는지는 {@link #checkJourneyStage}가 본다.
   */
  private static List<Journey> planJourneys(
      FoundationSnapshot before, FoundationMutation mutation) {
    List<Journey> upserts = new ArrayList<>();
    for (Journey j : mutation.journeys()) {
      Journey existing = before.journeys().get(j.id());
      if (j.equals(existing)) {
        continue;
      }
      if (existing == null) {
        if (!j.active()) {
          throw reject(j.id(), "JOURNEY_CREATE", "여정은 진행 중으로 만들어요.");
        }
      } else if (!existing.active()) {
        throw reject(j.id(), "JOURNEY_FINAL", "끝난 여정은 바꿀 수 없어요.");
      } else if (!existing.withEndedAt(j.endedAt()).withEndReason(j.endReason()).equals(j)) {
        throw reject(j.id(), "JOURNEY_IMMUTABLE", "여정 내용은 바꿀 수 없어요. 끝내는 것만 돼요.");
      }
      upserts.add(j);
    }
    return upserts;
  }

  private static void checkActiveJourneys(FoundationSnapshot after) {
    List<Journey> active = after.journeys().values().stream().filter(Journey::active).toList();
    if (active.size() > 1) {
      throw reject(active.get(1).id(), "JOURNEY_ACTIVE_ONE", "진행 중인 여정은 하나만 둘 수 있어요.");
    }
  }

  private static void checkForeignIds(FoundationMutation mutation, FoundationReferences refs) {
    record Ref(FoundationTable table, UUID id) {}
    List<Ref> ids = new ArrayList<>();
    mutation.goalChanges().forEach(it -> ids.add(new Ref(FoundationTable.GOAL_CHANGES, it.id())));
    mutation.measurements().forEach(it -> ids.add(new Ref(FoundationTable.MEASUREMENTS, it.id())));
    mutation
        .ladderReservations()
        .forEach(it -> ids.add(new Ref(FoundationTable.LADDER_RESERVATIONS, it.id())));
    mutation
        .ladderHistory()
        .forEach(it -> ids.add(new Ref(FoundationTable.LADDER_HISTORY, it.id())));
    mutation.journeys().forEach(it -> ids.add(new Ref(FoundationTable.JOURNEYS, it.id())));
    for (Ref ref : ids) {
      if (refs.isForeignId(ref.table(), ref.id())) {
        throw reject(ref.id(), "ID_UNAVAILABLE", "이미 쓰인 id예요.");
      }
    }
  }

  // 측정 결과는 003이 한 번 만들고 바꾸지 않는다.
  private static List<MeasurementResult> planMeasurements(
      FoundationSnapshot before, FoundationMutation mutation, FoundationReferences refs) {
    List<MeasurementResult> inserts = new ArrayList<>();
    Map<UUID, MeasurementResult> usedRunIds = new HashMap<>();
    before.measurements().values().forEach(it -> usedRunIds.put(it.runId(), it));
    for (MeasurementResult m : mutation.measurements()) {
      MeasurementResult existing = before.measurements().get(m.id());
      if (existing != null) {
        if (!existing.equals(m)) {
          throw reject(m.id(), "MEASUREMENT_IMMUTABLE", "측정 결과는 바꿀 수 없어요.");
        }
        continue;
      }
      if (refs.runKind(m.runId()) != RunKind.ASSESSMENT) {
        throw reject(m.id(), "RUN_NOT_FOUND", "측정 결과의 측정 러닝을 먼저 동기화해야 해요.");
      }
      if (usedRunIds.containsKey(m.runId())) {
        throw reject(m.id(), "RUN_ALREADY_MEASURED", "한 측정 러닝에는 결과가 하나예요.");
      }
      if (m.valid() && (m.perceivedExertion() == null || m.invalidReason() != null)) {
        throw reject(m.id(), "MEASUREMENT_VALIDITY", "유효한 측정은 체감이 있고 무효 사유가 없어야 해요.");
      }
      if (!m.valid() && (m.perceivedExertion() != null || m.invalidReason() == null)) {
        throw reject(m.id(), "MEASUREMENT_VALIDITY", "무효 측정은 체감이 없고 무효 사유가 있어야 해요.");
      }
      if (m.goal() != null && m.goal().axis() != m.axis()) {
        throw reject(m.id(), "AXIS_MISMATCH", "측정 목표의 축이 측정 축과 달라요.");
      }
      // 1.6.0: 거리 고정 축(1.6.0 전은 기록 줄이기 축)의 유효 측정만 예상 기록을 둔다.
      if (m.estimatedTargetTimeMs() != null
          && ((m.axis() != Axis.DISTANCE && m.axis() != Axis.RECORD) || !m.valid())) {
        throw reject(m.id(), "ESTIMATE_NOT_ALLOWED", "예상 기록은 거리 고정 축의 유효 측정에만 있어요.");
      }
      usedRunIds.put(m.runId(), m);
      inserts.add(m);
    }
    return inserts;
  }

  private record GoalChangePlan(
      List<GoalChange> inserts, List<GoalChange> updates, List<GoalChange> newlyApplied) {}

  private static GoalChangePlan planGoalChanges(
      FoundationSnapshot before, FoundationMutation mutation) {
    List<GoalChange> inserts = new ArrayList<>();
    List<GoalChange> updates = new ArrayList<>();
    List<GoalChange> applied = new ArrayList<>();
    for (GoalChange c : mutation.goalChanges()) {
      checkGoalChangeShape(c);
      GoalChange existing = before.goalChanges().get(c.id());
      if (existing == null) {
        inserts.add(c);
        if (c.status() == GoalChangeStatus.APPLIED) {
          applied.add(c);
        }
        continue;
      }
      boolean sameRequest =
          existing
              .withStatus(c.status())
              .withAppliedAt(c.appliedAt())
              .withCancelledAt(c.cancelledAt())
              .equals(c);
      if (!sameRequest) {
        throw reject(c.id(), "GOAL_CHANGE_IMMUTABLE", "예약 내용은 바꿀 수 없어요. 새 예약을 만들어 주세요.");
      }
      if (existing.equals(c)) {
        continue;
      }
      // PENDING → APPLIED/CANCELLED만 허용한다. 적용·취소된 예약은 바꾸지 않는다.
      if (existing.status() != GoalChangeStatus.PENDING) {
        throw reject(c.id(), "GOAL_CHANGE_FINAL", "적용되거나 취소된 예약은 바꿀 수 없어요.");
      }
      updates.add(c);
      if (c.status() == GoalChangeStatus.APPLIED) {
        applied.add(c);
      }
    }
    Map<UUID, GoalChange> after =
        merge(before.goalChanges(), concat(inserts, updates), GoalChange::id);
    Map<GoalChangeField, List<GoalChange>> pendingByField = new LinkedHashMap<>();
    for (GoalChange c : after.values()) {
      if (c.status() == GoalChangeStatus.PENDING) {
        pendingByField.computeIfAbsent(c.field(), k -> new ArrayList<>()).add(c);
      }
    }
    for (List<GoalChange> group : pendingByField.values()) {
      if (group.size() > 1) {
        throw reject(
            group.get(group.size() - 1).id(),
            "DUPLICATE_PENDING",
            "같은 항목의 대기 중 예약은 하나만 둘 수 있어요. 이전 예약을 취소해 주세요.");
      }
    }
    return new GoalChangePlan(inserts, updates, applied);
  }

  private static void checkGoalChangeShape(GoalChange c) {
    ZoneId zone = ZoneId.of(c.zoneId());
    if (!c.effectiveOn().equals(effectiveOn(c.changedAt(), zone))) {
      throw reject(c.id(), "EFFECTIVE_ON_MISMATCH", "적용일은 변경한 날의 다음 주 월요일이어야 해요.");
    }
    boolean consistent =
        switch (c.status()) {
          case PENDING -> c.appliedAt() == null && c.cancelledAt() == null;
          case APPLIED -> c.appliedAt() != null && c.cancelledAt() == null;
          case CANCELLED -> c.cancelledAt() != null && c.appliedAt() == null;
        };
    if (!consistent) {
      throw reject(c.id(), "STATUS_TIMESTAMPS", "예약 상태와 적용·취소 시각이 맞지 않아요.");
    }
    if (c.appliedAt() != null
        && c.appliedAt().isBefore(c.effectiveOn().atStartOfDay(zone).toInstant())) {
      throw reject(c.id(), "APPLIED_TOO_EARLY", "적용일 전에는 예약을 적용할 수 없어요.");
    }
    if (c.cancelledAt() != null && c.cancelledAt().isBefore(c.changedAt())) {
      throw reject(c.id(), "CANCELLED_BEFORE_CHANGE", "취소 시각이 변경 시각보다 빨라요.");
    }
  }

  private record ReservationPlan(
      List<LadderReservation> inserts,
      List<LadderReservation> updates,
      List<LadderReservation> newlyApplied) {}

  private static final Map<
          LadderBoundary, Map<LadderReservationStatus, Set<LadderReservationStatus>>>
      REACHABLE = reachable();

  private static Map<LadderBoundary, Map<LadderReservationStatus, Set<LadderReservationStatus>>>
      reachable() {
    Map<LadderBoundary, Map<LadderReservationStatus, Set<LadderReservationStatus>>> edges =
        new EnumMap<>(LadderBoundary.class);
    // 첫 측정: 선택 확정 때 바로 APPLIED(초기 stage 생성)
    edges.put(
        LadderBoundary.INITIAL_SELECTION,
        Map.of(
            LadderReservationStatus.AWAITING_SELECTION,
            Set.of(LadderReservationStatus.APPLIED, LadderReservationStatus.CANCELLED)));
    // 재측정: AWAITING → RESERVED → APPLIED, KEEP은 AWAITING → KEPT
    edges.put(
        LadderBoundary.NEXT_STAGE_RUN,
        Map.of(
            LadderReservationStatus.AWAITING_SELECTION,
            Set.of(
                LadderReservationStatus.RESERVED,
                LadderReservationStatus.KEPT,
                LadderReservationStatus.CANCELLED),
            LadderReservationStatus.RESERVED,
            Set.of(LadderReservationStatus.APPLIED, LadderReservationStatus.CANCELLED)));
    return edges;
  }

  private static boolean canReach(
      LadderBoundary boundary, LadderReservationStatus from, LadderReservationStatus to) {
    if (from == to) {
      return true;
    }
    Map<LadderReservationStatus, Set<LadderReservationStatus>> edges = REACHABLE.get(boundary);
    Set<LadderReservationStatus> seen = new HashSet<>(Set.of(from));
    ArrayDeque<LadderReservationStatus> queue = new ArrayDeque<>(List.of(from));
    while (!queue.isEmpty()) {
      Set<LadderReservationStatus> next = edges.getOrDefault(queue.removeFirst(), Set.of());
      if (next.contains(to)) {
        return true;
      }
      for (LadderReservationStatus status : next) {
        if (seen.add(status)) {
          queue.addLast(status);
        }
      }
    }
    return false;
  }

  private static ReservationPlan planReservations(
      FoundationSnapshot before,
      FoundationMutation mutation,
      Map<UUID, MeasurementResult> measurements) {
    List<LadderReservation> inserts = new ArrayList<>();
    List<LadderReservation> updates = new ArrayList<>();
    List<LadderReservation> applied = new ArrayList<>();
    for (LadderReservation r : mutation.ladderReservations()) {
      LadderReservation existing = before.ladderReservations().get(r.id());
      checkReservationLegacyValues(existing, r);
      checkReservationShape(r, measurements);
      if (existing == null) {
        if (!canReach(r.boundary(), LadderReservationStatus.AWAITING_SELECTION, r.status())) {
          throw reject(r.id(), "RESERVATION_TRANSITION", "이 사다리 예약 상태로 바꿀 수 없어요.");
        }
        inserts.add(r);
        if (r.status() == LadderReservationStatus.APPLIED) {
          applied.add(r);
        }
        continue;
      }
      if (existing.equals(r)) {
        continue;
      }
      boolean fixed =
          existing
              .withChoice(r.choice())
              .withSelectedFirstGoal(r.selectedFirstGoal())
              .withSelectedAt(r.selectedAt())
              .withStatus(r.status())
              .withAppliedLadderId(r.appliedLadderId())
              .withStartStageNumber(r.startStageNumber())
              .withAppliedAt(r.appliedAt())
              .withAppliedWeek(r.appliedWeek())
              .withAppliedJourneyId(r.appliedJourneyId())
              .equals(r);
      if (!fixed) {
        throw reject(r.id(), "RESERVATION_IMMUTABLE", "사다리 추천 내용은 바꿀 수 없어요.");
      }
      if (existing.choice() != null
          && (existing.choice() != r.choice()
              || !Objects.equals(existing.selectedFirstGoal(), r.selectedFirstGoal())
              || !Objects.equals(existing.selectedAt(), r.selectedAt()))) {
        throw reject(r.id(), "SELECTION_FINAL", "이미 고른 사다리는 바꿀 수 없어요.");
      }
      if (existing.status() == LadderReservationStatus.APPLIED && !existing.equals(r)) {
        throw reject(r.id(), "RESERVATION_FINAL", "적용된 사다리 예약은 바꿀 수 없어요.");
      }
      if (!canReach(r.boundary(), existing.status(), r.status())) {
        throw reject(r.id(), "RESERVATION_TRANSITION", "이 사다리 예약 상태로 바꿀 수 없어요.");
      }
      updates.add(r);
      if (r.status() == LadderReservationStatus.APPLIED) {
        applied.add(r);
      }
    }
    return new ReservationPlan(inserts, updates, applied);
  }

  /**
   * 1.6.0 전 값(data-model 10절). 축 RECORD, choice EASIER·KEEP, status RESERVED·KEPT, boundary
   * NEXT_STAGE_RUN은 이전 행을 읽기 위해서만 남긴다. 새 행에 쓰거나 기존 행을 이 값으로 바꾸면 거절하고, 이전 행은 CANCELLED로 닫는 것만 받는다.
   */
  private static void checkReservationLegacyValues(
      @Nullable LadderReservation existing, LadderReservation r) {
    boolean legacy;
    if (existing == null) {
      legacy =
          r.axis() == Axis.RECORD
              || r.choice() == LadderChoice.EASIER
              || r.choice() == LadderChoice.KEEP
              || r.status() == LadderReservationStatus.RESERVED
              || r.status() == LadderReservationStatus.KEPT
              || r.boundary() == LadderBoundary.NEXT_STAGE_RUN;
    } else if (existing.equals(r)) {
      legacy = false;
    } else {
      boolean legacyRow =
          existing.axis() == Axis.RECORD || existing.boundary() == LadderBoundary.NEXT_STAGE_RUN;
      legacy =
          (legacyRow && r.status() != LadderReservationStatus.CANCELLED)
              || (r.choice() != existing.choice()
                  && (r.choice() == LadderChoice.EASIER || r.choice() == LadderChoice.KEEP))
              || (r.status() != existing.status()
                  && (r.status() == LadderReservationStatus.RESERVED
                      || r.status() == LadderReservationStatus.KEPT));
    }
    if (legacy) {
      throw reject(r.id(), "RESERVATION_TRANSITION_INVALID", "1.6.0부터 이 사다리 예약 값은 새로 쓰지 않아요.");
    }
  }

  private static void checkReservationShape(
      LadderReservation r, Map<UUID, MeasurementResult> measurements) {
    MeasurementResult measurement = measurements.get(r.measurementId());
    if (measurement == null) {
      throw reject(r.id(), "MEASUREMENT_NOT_FOUND", "예약의 측정 결과가 없어요.");
    }
    if (!measurement.valid()) {
      throw reject(r.id(), "INVALID_MEASUREMENT", "무효 측정으로는 사다리를 만들 수 없어요.");
    }
    // 1.6.0: 여정 중간 재측정도 확인 즉시 적용(INITIAL_SELECTION)한다. NEXT_STAGE_RUN은 이전 재측정 행만 있다.
    boolean typeOk =
        switch (r.boundary()) {
          case INITIAL_SELECTION -> true;
          case NEXT_STAGE_RUN -> measurement.type() == MeasurementType.REASSESSMENT;
        };
    if (!typeOk) {
      throw reject(r.id(), "BOUNDARY_MISMATCH", "측정 종류와 예약 적용 시점이 맞지 않아요.");
    }
    boolean selected =
        r.choice() != null && r.selectedFirstGoal() != null && r.selectedAt() != null;
    boolean shapeOk =
        switch (r.status()) {
          case AWAITING_SELECTION ->
              r.choice() == null && r.selectedFirstGoal() == null && r.selectedAt() == null;
          case RESERVED -> selected;
          case KEPT -> selected && r.choice() == LadderChoice.KEEP;
          case APPLIED ->
              selected
                  && r.appliedLadderId() != null
                  && r.startStageNumber() != null
                  && r.appliedAt() != null
                  && r.appliedWeek() != null;
          case CANCELLED -> true;
        };
    boolean appliedFieldsEmpty =
        r.appliedLadderId() == null
            && r.startStageNumber() == null
            && r.appliedAt() == null
            && r.appliedWeek() == null;
    if (r.status() != LadderReservationStatus.APPLIED && !appliedFieldsEmpty) {
      throw reject(r.id(), "RESERVATION_FIELDS", "적용 전 예약에는 적용 값이 없어야 해요.");
    }
    if (!shapeOk) {
      throw reject(r.id(), "RESERVATION_FIELDS", "사다리 예약 상태에 필요한 값이 없거나 남아 있어요.");
    }
    if (r.choice() == LadderChoice.KEEP && r.boundary() != LadderBoundary.NEXT_STAGE_RUN) {
      throw reject(r.id(), "KEEP_NOT_ALLOWED", "현재 사다리 유지는 재측정에서만 고를 수 있어요.");
    }
    if (r.status() == LadderReservationStatus.APPLIED && r.choice() == LadderChoice.KEEP) {
      throw reject(r.id(), "KEEP_NOT_ALLOWED", "유지를 고른 예약은 적용하지 않아요.");
    }
  }

  // 교체 이력은 append-only다(data-model 11절).
  private static List<LadderHistory> planHistory(
      FoundationSnapshot before,
      FoundationMutation mutation,
      Map<UUID, GoalChange> goalChanges,
      Map<UUID, MeasurementResult> measurements,
      FoundationReferences refs) {
    List<LadderHistory> inserts = new ArrayList<>();
    for (LadderHistory h : mutation.ladderHistory()) {
      LadderHistory existing = before.ladderHistory().get(h.id());
      if (existing != null) {
        if (!existing.equals(h)) {
          throw reject(h.id(), "HISTORY_APPEND_ONLY", "사다리 교체 이력은 바꿀 수 없어요.");
        }
        continue;
      }
      if (h.newAxis() == Axis.RECORD) {
        throw reject(h.id(), "LEGACY_VALUE", "1.6.0부터 스테이지 축 RECORD는 새로 쓰지 않아요.");
      }
      // 1.6.0 여정 전환은 새 여정 스테이지 1에서 시작한다. 이어 붙인 번호는 여정 필드가 없는 이전 이력에만 남긴다.
      if (h.journeyBased() && h.newStartStageNumber() != 1) {
        throw reject(h.id(), "HISTORY_START_STAGE", "새 여정은 스테이지 1에서 시작해요.");
      }
      if (!h.journeyBased() && h.newStartStageNumber() != h.previousLastStageNumber() + 1) {
        throw reject(h.id(), "HISTORY_START_STAGE", "새 사다리는 이전 마지막 스테이지 다음 번호에서 시작해요.");
      }
      if (h.referenceMeasurementId() != null
          && !measurements.containsKey(h.referenceMeasurementId())) {
        throw reject(h.id(), "HISTORY_REFERENCE", "근거 측정이 이 계정에 없어요.");
      }
      if ((h.reason() == LadderReplacementReason.GOAL_CHANGE
              && (h.goalChangeReservationId() == null) == (h.profileChangeId() == null))
          || (h.reason() != LadderReplacementReason.GOAL_CHANGE && h.profileChangeId() != null)) {
        throw reject(h.id(), "HISTORY_REFERENCE", "교체 사유에 맞는 근거 하나가 필요해요.");
      }
      switch (h.reason()) {
        case REASSESSMENT -> {
          if (h.referenceRunId() == null || refs.runKind(h.referenceRunId()) == null) {
            throw reject(h.id(), "HISTORY_REFERENCE", "재측정 교체에는 이 계정의 기준 러닝이 있어야 해요.");
          }
        }
        case NEXT_JOURNEY -> {
          // 1.6.0에 생긴 사유라 여정 필드가 없는 이전 행이 없다.
          if (!h.journeyBased() || h.previousJourneyId() == null) {
            throw reject(h.id(), "HISTORY_JOURNEY_FIELDS", "다음 여정 이력에는 이전·새 여정이 있어야 해요.");
          }
          if (h.referenceRunId() == null || refs.runKind(h.referenceRunId()) == null) {
            throw reject(h.id(), "HISTORY_REFERENCE", "다음 여정에는 직전 여정에서 마지막으로 깬 러닝이 있어야 해요.");
          }
        }
        case GOAL_CHANGE -> {
          if (h.profileChangeId() != null) {
            // 1.6.0: 깬 run이 없으면 마지막 유효 측정을 근거로 쓴다(data-model 11절).
            boolean runOk = h.referenceRunId() != null && refs.runKind(h.referenceRunId()) != null;
            boolean measurementOk =
                h.referenceRunId() == null && h.referenceMeasurementId() != null;
            if (!runOk && !measurementOk) {
              throw reject(h.id(), "HISTORY_REFERENCE", "프로필 변경 교체에는 이 계정의 기준 러닝이나 측정이 있어야 해요.");
            }
            break;
          }
          GoalChange change =
              h.goalChangeReservationId() == null
                  ? null
                  : goalChanges.get(h.goalChangeReservationId());
          if (change == null || change.status() != GoalChangeStatus.APPLIED) {
            throw reject(h.id(), "HISTORY_REFERENCE", "목표 변경 교체에는 적용된 목표 변경 예약이 있어야 해요.");
          }
        }
      }
      inserts.add(h);
    }
    if (inserts.size() > 1) {
      throw reject(inserts.get(1).id(), "HISTORY_ONE_PER_SYNC", "사다리 교체는 한 번에 하나씩 보내 주세요.");
    }
    return inserts;
  }

  /**
   * 1.6.0 여정과 stage·전환 이력(data-model 4·4-1·11절).
   *
   * <ul>
   *   <li>여정이 있는 stage는 이 계정의 진행 중 여정을 가리키고 사다리·종류·축이 같으며 번호가 단계 수 안이다.
   *   <li>여정이 바뀌면 이전 여정 종료(사유가 이력 reason과 같음)와 전환 이력 1건이 함께 오고 새 여정은 스테이지 1이다.
   *   <li>여정은 stage 전환 없이 끝내지 않는다.
   * </ul>
   */
  private static void checkJourneyStage(
      FoundationSnapshot before,
      FoundationSnapshot after,
      boolean stageChanged,
      List<LadderHistory> historyInserts,
      List<Journey> journeyUpserts) {
    StageState stage = after.stage();
    StageState previous = before.stage();
    List<Journey> ended =
        journeyUpserts.stream()
            .filter(it -> !it.active() && before.journeys().containsKey(it.id()))
            .toList();
    if (!stageChanged || stage == null) {
      if (!ended.isEmpty()) {
        throw reject(ended.get(0).id(), "JOURNEY_SWITCH", "여정을 끝내려면 새 여정으로 바꾸는 스테이지 변경이 함께 와야 해요.");
      }
      return;
    }
    UUID anyId = stage.ladderId();
    if (stage.journeyId() == null) {
      if (previous != null && previous.journeyId() != null) {
        throw reject(anyId, "JOURNEY_STAGE_MISMATCH", "여정이 있던 스테이지를 여정 없이 바꿀 수 없어요.");
      }
      if (!ended.isEmpty()) {
        throw reject(ended.get(0).id(), "JOURNEY_SWITCH", "여정을 끝내려면 새 여정으로 바꾸는 스테이지 변경이 함께 와야 해요.");
      }
      return;
    }
    Journey journey = after.journeys().get(stage.journeyId());
    if (journey == null
        || !journey.active()
        || !journey.ladderId().equals(stage.ladderId())
        || journey.kind() != stage.journeyKind()
        || journey.axis() != stage.axis()
        || stage.currentStageNumber() > journey.stageCount()
        || stage.firstStageNumber() != 1) {
      throw reject(anyId, "JOURNEY_STAGE_MISMATCH", "스테이지가 이 계정의 진행 중 여정과 맞지 않아요.");
    }
    boolean switched =
        previous != null
            && previous.journeyId() != null
            && !previous.journeyId().equals(stage.journeyId());
    if (!switched) {
      if (!ended.isEmpty()) {
        throw reject(ended.get(0).id(), "JOURNEY_SWITCH", "여정을 끝내려면 새 여정으로 바꾸는 스테이지 변경이 함께 와야 해요.");
      }
      return;
    }
    Journey closed = after.journeys().get(previous.journeyId());
    LadderHistory history = historyInserts.size() == 1 ? historyInserts.get(0) : null;
    boolean matches =
        closed != null
            && !closed.active()
            && ended.size() == 1
            && ended.get(0).id().equals(closed.id())
            && history != null
            && closed.endReason() != null
            && closed.endReason().name().equals(history.reason().name())
            && closed.id().equals(history.previousJourneyId())
            && journey.id().equals(history.newJourneyId())
            && journey.kind() == history.newJourneyKind()
            && journey.ladderId().equals(history.newLadderId())
            && stage.currentStageNumber() == 1;
    if (!matches) {
      throw reject(
          history != null ? history.id() : anyId,
          "JOURNEY_SWITCH",
          "여정을 바꾸려면 이전 여정 종료와 전환 이력 1건이 함께 와야 해요.");
    }
  }

  private static void checkStage(
      FoundationSnapshot before,
      FoundationSnapshot after,
      boolean stageChanged,
      ReservationPlan reservations,
      List<LadderHistory> historyInserts,
      List<Journey> journeyUpserts,
      FoundationReferences refs) {
    checkJourneyStage(before, after, stageChanged, historyInserts, journeyUpserts);
    StageState stage = after.stage();
    List<LadderReservation> initialApplied =
        reservations.newlyApplied().stream()
            .filter(it -> it.boundary() == LadderBoundary.INITIAL_SELECTION)
            .toList();
    List<LadderReservation> nextApplied =
        reservations.newlyApplied().stream()
            .filter(it -> it.boundary() == LadderBoundary.NEXT_STAGE_RUN)
            .toList();
    UUID anyId = stage != null ? stage.ladderId() : new UUID(0, 0);

    // 첫 사다리 선택: 예약 APPLIED와 첫 StageState가 같은 mutation으로 와야 한다(selectLadder).
    // 1.6.0: 여정 중간 재측정은 지금 여정을 끝내고 새 여정을 만드는 전환(이력 REASSESSMENT)과 함께 바로 적용한다.
    for (LadderReservation r : initialApplied) {
      MeasurementResult measurement = after.measurements().get(r.measurementId());
      boolean reassessment =
          measurement != null && measurement.type() == MeasurementType.REASSESSMENT;
      if (before.stage() != null && !reassessment) {
        throw reject(r.id(), "STAGE_EXISTS", "첫 사다리는 스테이지가 없을 때만 적용해요.");
      }
      if (reassessment
          && (before.stage() == null
              || historyInserts.stream()
                  .noneMatch(
                      h ->
                          h.reason() == LadderReplacementReason.REASSESSMENT
                              && h.newLadderId().equals(r.appliedLadderId())))) {
        throw reject(r.id(), "REPLACEMENT_MISMATCH", "재측정 새 여정은 지금 여정 전환 이력과 함께 적용해요.");
      }
      if (r.appliedJourneyId() != null
          && (stage == null || !r.appliedJourneyId().equals(stage.journeyId()))) {
        throw reject(r.id(), "JOURNEY_STAGE_MISMATCH", "예약으로 만든 여정과 스테이지의 여정이 달라요.");
      }
      if (stage == null
          || !stage.ladderId().equals(r.appliedLadderId())
          || !Objects.equals(r.startStageNumber(), 1)
          || stage.firstStageNumber() != 1
          || stage.currentStageNumber() != 1
          || !stage.firstStageGoal().equals(r.selectedFirstGoal())
          || !stage.assessmentId().equals(r.measurementId())) {
        throw reject(r.id(), "INITIAL_STAGE_MISMATCH", "첫 사다리 적용과 첫 스테이지가 함께 와야 하고 값이 맞아야 해요.");
      }
    }
    if (initialApplied.size() > 1) {
      throw reject(initialApplied.get(1).id(), "INITIAL_STAGE_MISMATCH", "첫 사다리는 하나만 적용해요.");
    }

    // 재측정 사다리 적용: 교체 이력과 스테이지 교체가 함께 와야 한다.
    for (LadderReservation r : nextApplied) {
      LadderHistory history =
          historyInserts.stream()
              .filter(it -> it.newLadderId().equals(r.appliedLadderId()))
              .findFirst()
              .orElse(null);
      if (stage == null
          || !stage.ladderId().equals(r.appliedLadderId())
          || history == null
          || history.reason() != LadderReplacementReason.REASSESSMENT) {
        throw reject(r.id(), "REPLACEMENT_MISMATCH", "재측정 사다리 적용에는 교체 이력과 새 스테이지가 함께 있어야 해요.");
      }
    }

    if (!stageChanged) {
      if (!historyInserts.isEmpty()) {
        throw reject(historyInserts.get(0).id(), "REPLACEMENT_MISMATCH", "교체 이력에 맞는 스테이지 변경이 없어요.");
      }
      return;
    }
    if (stage == null) {
      throw new IllegalStateException("Required value was null.");
    }
    if (!after.measurements().containsKey(stage.assessmentId())) {
      throw reject(anyId, "MEASUREMENT_NOT_FOUND", "스테이지의 측정 결과가 없어요.");
    }
    StageState previous = before.stage();
    if (previous == null) {
      if (initialApplied.isEmpty()) {
        throw reject(anyId, "STAGE_CREATE", "스테이지는 첫 사다리 선택으로만 만들어요.");
      }
      return;
    }
    // 1.6.0 전 stage를 새 규칙의 첫 여정으로 바꾸는 변경은 이력 없이 받는다(004 FR-043). 마지막으로 적용한 유효 측정
    // (이전 stage의 assessmentId)으로 이번 mutation에서 새로 만든 여정의 스테이지 1이어야 한다. "시작" 확인이 없어 예약은 없다.
    if (previous.journeyId() == null && stage.journeyId() != null) {
      if (!historyInserts.isEmpty()) {
        throw reject(
            historyInserts.get(0).id(), "REPLACEMENT_MISMATCH", "첫 여정으로 바꾸는 변경에는 전환 이력이 없어요.");
      }
      Journey created =
          journeyUpserts.stream()
              .filter(it -> it.id().equals(stage.journeyId()))
              .filter(it -> !before.journeys().containsKey(it.id()))
              .findFirst()
              .orElse(null);
      MeasurementResult basis = after.measurements().get(stage.assessmentId());
      boolean firstJourney =
          created != null
              && created.startBasis() == JourneyStartBasis.MEASUREMENT
              && stage.assessmentId().equals(created.startBasisId())
              && stage.assessmentId().equals(previous.assessmentId())
              && basis != null
              && basis.valid()
              && stage.currentStageNumber() == 1;
      if (!firstJourney) {
        throw reject(
            anyId,
            "FIRST_JOURNEY_MISMATCH",
            "1.6.0 전 스테이지는 마지막 유효 측정으로 새로 만든 여정의 스테이지 1로만 바꿀 수 있어요.");
      }
      return;
    }
    if (!stage.ladderId().equals(previous.ladderId())) {
      if (historyInserts.size() != 1) {
        throw reject(anyId, "REPLACEMENT_MISMATCH", "사다리를 바꾸려면 교체 이력이 함께 있어야 해요.");
      }
      LadderHistory history = historyInserts.get(0);
      boolean matches =
          history.previousLadderId().equals(previous.ladderId())
              && history.newLadderId().equals(stage.ladderId())
              && history.previousLastStageNumber() == previous.currentStageNumber()
              && history.newStartStageNumber() == stage.firstStageNumber()
              && stage.currentStageNumber() == stage.firstStageNumber()
              && history.newAxis() == stage.axis();
      if (!matches) {
        throw reject(history.id(), "REPLACEMENT_MISMATCH", "교체 이력과 새 스테이지 값이 맞지 않아요.");
      }
      return;
    }
    if (!historyInserts.isEmpty()) {
      throw reject(historyInserts.get(0).id(), "REPLACEMENT_MISMATCH", "교체 이력에 맞는 사다리 변경이 없어요.");
    }
    if (stage.firstStageNumber() != previous.firstStageNumber()
        || !stage.firstStageGoal().equals(previous.firstStageGoal())
        || !stage.assessmentId().equals(previous.assessmentId())) {
      throw reject(anyId, "STAGE_LADDER_FIXED", "사다리를 바꾸지 않으면 시작 스테이지와 측정은 그대로예요.");
    }
    int current = stage.currentStageNumber();
    int last = previous.currentStageNumber();
    if (current == last) {
      if (!stage.reachedAt().equals(previous.reachedAt())) {
        throw reject(anyId, "STAGE_REACHED_AT", "스테이지가 그대로면 도달 시각도 그대로예요.");
      }
      return;
    }
    if (current < last) {
      throw reject(anyId, "STAGE_NUMBER", "같은 사다리에서 스테이지는 내려가지 않아요.");
    }
    // 기록 도전은 높은 스테이지를 골라 여러 단계를 한 번에 오를 수 있다(2026-11-05).
    // 임의 승급 거절: 새 현재 스테이지를 대상으로 판정 통과·승급 반영된 도전 run이 있어야 한다.
    if (!refs.hasPromotedChallenge(current)) {
      throw reject(anyId, "PROMOTION_NOT_JUDGED", "판정으로 확정된 승급이 없어요.");
    }
    if (!stage.reachedAt().isAfter(previous.reachedAt())) {
      throw reject(anyId, "STAGE_REACHED_AT", "승급 도달 시각이 이전보다 늦어야 해요.");
    }
  }

  // id가 같은 항목은 기존 key 자리를 그대로 두고 값만 바꾸고, 새 id는 뒤에 붙인다.
  private static <T> Map<UUID, T> merge(Map<UUID, T> base, List<T> items, Function<T, UUID> id) {
    Map<UUID, T> merged = new LinkedHashMap<>(base);
    for (T item : items) {
      merged.put(id.apply(item), item);
    }
    return merged;
  }

  private static <T> List<T> concat(List<T> first, List<T> second) {
    List<T> all = new ArrayList<>(first);
    all.addAll(second);
    return all;
  }

  private static BusinessRuleException reject(UUID id, String reason, String message) {
    Map<String, Object> details = new LinkedHashMap<>();
    details.put("id", id.toString());
    details.put("reason", reason);
    return new BusinessRuleException(ErrorCodes.INVALID_TRANSITION, message, details);
  }
}
