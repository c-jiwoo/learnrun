package com.learnrun.run;

public enum TrackSegmentKind {
  SIGNAL_LOST,
  STOPPED_EXCLUDED,
  /** 저장하지 않는 맞바람 구간(S15P31E104-622). 구버전 앱이 보내면 {@link Tracking}이 받으면서 버린다. */
  HEADWIND,
  APP_GAP
}
