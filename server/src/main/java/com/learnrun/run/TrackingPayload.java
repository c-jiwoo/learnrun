package com.learnrun.run;

import com.learnrun.shared.event.RunSection;
import java.util.Set;

public record TrackingPayload(Tracking value, Set<String> present) implements RunPayload {
  public TrackingPayload {
    present = Set.copyOf(present);
  }

  @Override
  public RunSection section() {
    return RunSection.TRACKING;
  }
}
