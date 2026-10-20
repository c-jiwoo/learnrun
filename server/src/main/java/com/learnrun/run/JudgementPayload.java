package com.learnrun.run;

import com.learnrun.shared.event.RunSection;
import java.util.Set;

public record JudgementPayload(Judgement value, Set<String> present) implements RunPayload {
  public JudgementPayload {
    present = Set.copyOf(present);
  }

  @Override
  public RunSection section() {
    return RunSection.JUDGEMENT;
  }
}
