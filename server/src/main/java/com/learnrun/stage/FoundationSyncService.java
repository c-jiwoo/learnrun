package com.learnrun.stage;

import com.learnrun.shared.error.ConflictException;
import com.learnrun.shared.error.ErrorCodes;
import com.learnrun.shared.sync.ChangeEntityType;
import com.learnrun.shared.sync.ChangeEntry;
import com.learnrun.shared.sync.ChangeLogService;
import com.learnrun.shared.sync.MutationLedger;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * {@code GET /me/foundation}, {@code POST /me/foundation:sync}(openapi
 * FoundationState·FoundationMutation). 기반 상태 전체에 revision 하나를 둔다. 값은 change_log의 FOUNDATION
 * 항목(entityId=userId)에서 읽는다. sync는 baseRevision 비교 → 전이 검증 → hook → 저장 → changeSeq 발급을 한 트랜잭션으로
 * 처리한다.
 */
@Service
@RequiredArgsConstructor
public class FoundationSyncService {
  public static final String SCOPE = "foundation:sync";

  private final FoundationRepository repository;
  private final FoundationPayloadValidator validator;
  private final MutationLedger ledger;
  private final ChangeLogService changeLog;
  private final List<FoundationSyncHook> hooks;
  private final Clock clock;

  @Transactional(readOnly = true)
  public FoundationState get(UUID userId) {
    return state(userId, repository.load(userId));
  }

  @Transactional
  public FoundationState sync(UUID userId, FoundationMutation request) {
    FoundationMutation mutation = validator.validate(request);
    return ledger
        .execute(
            userId,
            mutation.mutationId(),
            SCOPE,
            mutation,
            FoundationState.class,
            () -> apply(userId, mutation))
        .response();
  }

  private FoundationState apply(UUID userId, FoundationMutation mutation) {
    Revision current = currentRevision(userId);
    if (mutation.baseRevision() != current.revision()) {
      throw new ConflictException(
          ErrorCodes.REVISION_CONFLICT,
          "기반 상태가 먼저 바뀌었어요. 다시 받아서 합쳐 주세요.",
          Map.of("currentRevision", current.revision()));
    }
    FoundationSnapshot before = repository.load(userId);
    FoundationPlan plan =
        FoundationTransitions.plan(before, mutation, repository.references(userId));
    if (!plan.hasChanges()) {
      return state(userId, before);
    }
    hooks.forEach(it -> it.beforeSave(userId, before, plan));

    Instant now = clock.instant().truncatedTo(ChronoUnit.MILLIS);
    long revision = current.revision() + 1;
    plan.measurementInserts()
        .forEach(it -> repository.insertMeasurement(userId, it, revision, now));
    // 대기 예약 하나 규칙(부분 unique index) 때문에 취소·적용을 먼저 쓰고 새 예약을 넣는다.
    plan.goalChangeUpdates()
        .forEach(it -> repository.updateGoalChangeStatus(userId, it, revision, now));
    plan.goalChangeInserts().forEach(it -> repository.insertGoalChange(userId, it, revision, now));
    List<LadderReservation> reservations = new ArrayList<>(plan.reservationUpdates());
    reservations.addAll(plan.reservationInserts());
    reservations.forEach(it -> repository.upsertReservation(userId, it, revision, now));
    // 진행 중 여정 하나 규칙(부분 unique index) 때문에 끝난 여정을 먼저 쓰고 새 여정을 넣는다.
    plan.journeyUpserts().stream()
        .sorted(Comparator.comparing(Journey::active))
        .forEach(it -> repository.upsertJourney(userId, it, revision, now));
    if (plan.stageChanged()) {
      StageState stage = plan.after().stage();
      if (stage == null) {
        throw new IllegalStateException("Required value was null.");
      }
      repository.upsertStage(userId, stage, revision, now);
    }
    plan.historyInserts().forEach(it -> repository.insertHistory(userId, it, revision, now));
    for (GoalChange change : plan.appliedGoalChanges()) {
      Long profileRevision = repository.applyGoalChangeToProfile(userId, change, now);
      if (profileRevision != null) {
        changeLog.append(userId, ChangeEntityType.PROFILE, userId, profileRevision, now);
      }
    }
    changeLog.append(userId, ChangeEntityType.FOUNDATION, userId, revision, now);
    return state(userId, repository.load(userId));
  }

  private record Revision(long revision, Instant updatedAt) {}

  private Revision currentRevision(UUID userId) {
    ChangeEntry latest = changeLog.latest(userId, ChangeEntityType.FOUNDATION, userId);
    if (latest != null) {
      return new Revision(latest.revision(), latest.createdAt());
    }
    Instant createdAt = repository.userCreatedAt(userId);
    if (createdAt == null) {
      throw new IllegalStateException("account not found");
    }
    return new Revision(0, createdAt);
  }

  private FoundationState state(UUID userId, FoundationSnapshot snapshot) {
    Revision revision = currentRevision(userId);
    return new FoundationState(
        revision.revision(),
        revision.updatedAt(),
        snapshot.stage(),
        List.copyOf(snapshot.goalChanges().values()),
        List.copyOf(snapshot.measurements().values()),
        List.copyOf(snapshot.ladderReservations().values()),
        List.copyOf(snapshot.ladderHistory().values()),
        List.copyOf(snapshot.journeys().values()));
  }
}
