package com.learnrun.run;

import com.learnrun.shared.event.RunSection;
import java.util.Set;

public record StartPayload(RunStart value, Set<String> present) implements RunPayload {
  public StartPayload {
    present = Set.copyOf(present);
  }

  @Override
  public RunSection section() {
    return RunSection.START;
  }
}
