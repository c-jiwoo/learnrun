package com.learnrun.stage;

import com.learnrun.shared.json.Required;
import com.learnrun.shared.model.Axis;
import com.learnrun.shared.model.Goal;
import java.time.Instant;
import java.util.UUID;
import lombok.With;
import org.springframework.lang.Nullable;

/**
 * 1.6.0 여정(data-model 4-1절). 스테이지 목록({@code stage_ladders})은 004 소유이고 이 행이 ladderId로 가리킨다. 사용자당 진행
 * 중(endedAt=null)인 행은 하나다.
 */
@With
public record Journey(
    @Required UUID id,
    @Required JourneyKind kind,
    @Required Axis axis,
    @Required Goal fixedGoal,
    @Required Goal finalGoal,
    @Required UUID ladderId,
    @Required int stageCount,
    @Required JourneyStartBasis startBasis,
    @Nullable UUID startBasisId,
    @Required Instant startedAt,
    @Nullable Instant endedAt,
    @Nullable JourneyEndReason endReason) {
  public boolean active() {
    return endedAt == null;
  }
}
