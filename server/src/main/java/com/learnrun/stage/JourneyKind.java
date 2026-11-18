package com.learnrun.stage;

import com.learnrun.shared.model.Axis;

/** 1.6.0 여정 종류(data-model 4-1절). 늘리기는 시간 고정, 줄이기는 거리 고정만 쓰고 버티기는 둘 다 된다. */
public enum JourneyKind {
  EXTEND,
  REDUCE,
  HOLD;

  public boolean allows(Axis axis) {
    return switch (this) {
      case EXTEND -> axis == Axis.DURATION;
      case REDUCE -> axis == Axis.DISTANCE;
      case HOLD -> axis == Axis.DURATION || axis == Axis.DISTANCE;
    };
  }
}
