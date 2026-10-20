package com.learnrun.run;

import com.learnrun.shared.event.RunSection;
import java.util.Set;

public record ReportPayload(Report value, Set<String> present) implements RunPayload {
  public ReportPayload {
    present = Set.copyOf(present);
  }

  @Override
  public RunSection section() {
    return RunSection.REPORT;
  }
}
