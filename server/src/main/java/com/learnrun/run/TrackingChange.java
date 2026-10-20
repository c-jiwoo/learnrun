package com.learnrun.run;

public sealed interface TrackingChange
    permits TrackingChange.Unchanged, TrackingChange.Replaced, TrackingChange.Supplemented {
  Unchanged UNCHANGED = new Unchanged();
  Replaced REPLACED = new Replaced();

  record Unchanged() implements TrackingChange {}

  /** 아직 종료되지 않았거나 처음 쓰는 tracking. 영역 전체를 바꾼다. */
  record Replaced() implements TrackingChange {}

  record Supplemented(SupplementGroup group) implements TrackingChange {}
}
