package com.learnrun.run;

import java.time.Instant;
import java.util.List;
import lombok.With;
import org.springframework.lang.Nullable;

@With
public record CheckIn(
    boolean pain,
    // 1.0.0 단일 부위(deprecated). 1.1.0을 쓰는 쪽은 null로 보낸다.
    @Nullable String painArea,
    int fatigue,
    Instant recordedAt,
    // 1.1.0 선택 필드. 없으면 빈 목록이다.
    List<String> painAreas) {
  public CheckIn {
    painAreas = RunCollections.copyOrEmpty(painAreas);
  }
}
