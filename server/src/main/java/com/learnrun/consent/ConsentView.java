package com.learnrun.consent;

import java.util.List;

public record ConsentView(List<ConsentRecord> records, List<EffectiveConsent> effective) {

  public ConsentView {
    records = List.copyOf(records);
    effective = List.copyOf(effective);
  }
}
