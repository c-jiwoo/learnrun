package com.learnrun.training;

import com.learnrun.shared.event.RunAreaApplied;
import java.time.Clock;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
@RequiredArgsConstructor
public class TrainingJobEnqueuer {
  private final TrainingJobRepository jobs;
  private final Clock clock;

  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
  @Transactional(propagation = Propagation.REQUIRES_NEW)
  public void onRunAreaApplied(RunAreaApplied event) {
    jobs.enqueue(event.getUserId(), event.getRunId(), clock.instant());
  }
}
