package com.learnrun.run;

import com.learnrun.shared.event.RunSection;
import java.util.Set;

/** 형식 검사를 통과한 영역 payload. {@link #present()}는 payload JSON에 실제로 있던 최상위 키다. */
public sealed interface RunPayload
    permits StartPayload, TrackingPayload, ReportPayload, JudgementPayload {
  RunSection section();

  Set<String> present();
}
