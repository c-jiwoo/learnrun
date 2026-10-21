package com.learnrun.shared.event;

import java.util.UUID;
import lombok.Getter;
import org.springframework.context.ApplicationEvent;

/** {@code POST /me/runs:sync} 항목 커밋 뒤. 소비: 004·010·011·012. */
@Getter
public class RunAreaApplied extends ApplicationEvent {
  private final UUID userId;
  private final UUID runId;
  private final RunSection section;
  private final long revision;

  public RunAreaApplied(Object source, UUID userId, UUID runId, RunSection section, long revision) {
    super(source);
    this.userId = userId;
    this.runId = runId;
    this.section = section;
    this.revision = revision;
  }

  @Override
  public String toString() {
    return "RunAreaApplied(userId="
        + userId
        + ", runId="
        + runId
        + ", section="
        + section
        + ", revision="
        + revision
        + ")";
  }
}
