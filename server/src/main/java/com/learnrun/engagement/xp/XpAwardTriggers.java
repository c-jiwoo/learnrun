package com.learnrun.engagement.xp;

import com.learnrun.shared.event.RunAreaApplied;
import com.learnrun.stage.FoundationPlan;
import com.learnrun.stage.FoundationSnapshot;
import com.learnrun.stage.FoundationSyncHook;
import com.learnrun.stage.MeasurementResult;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * XP 확정 트리거(T022). 001 규칙대로 커밋 뒤에만 받는다.
 *
 * <ul>
 *   <li>{@code POST /me/runs:sync} 항목 커밋 뒤 {@link RunAreaApplied}
 *   <li>{@code POST /me/foundation:sync}의 측정 결과 저장. 001에 이벤트가 없어 {@link FoundationSyncHook}에서 커밋 뒤
 *       콜백을 건다.
 * </ul>
 *
 * 순서와 관계없이 run과 측정이 둘 다 들어온 뒤에야 측정 XP가 생기고, 빠진 경우는 조회 때 {@link XpAwardService#reconcile}이 메운다.
 */
@Component
public class XpAwardTriggers implements FoundationSyncHook {
  private final XpAwardService service;

  public XpAwardTriggers(XpAwardService service) {
    this.service = service;
  }

  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
  public void onRunArea(RunAreaApplied event) {
    service.awardForRun(event.getUserId(), event.getRunId());
  }

  @Override
  public void beforeSave(UUID userId, FoundationSnapshot before, FoundationPlan plan) {
    List<UUID> runIds = plan.measurementInserts().stream().map(MeasurementResult::runId).toList();
    if (runIds.isEmpty() || !TransactionSynchronizationManager.isSynchronizationActive()) return;
    TransactionSynchronizationManager.registerSynchronization(
        new TransactionSynchronization() {
          @Override
          public void afterCommit() {
            runIds.forEach(runId -> service.awardForRun(userId, runId));
          }
        });
  }
}
