package com.learnrun.feedback.input;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.learnrun.run.FatigueSignalKind;
import com.learnrun.run.ImprovementKind;
import com.learnrun.run.RecommendationKind;
import com.learnrun.shared.model.Axis;
import com.learnrun.stage.RunKind;
import java.util.List;
import java.util.Map;
import org.springframework.lang.Nullable;

/**
 * provider로 보내는 입력 요약(contracts/openapi.yaml {@code FeedbackInput}, research R3). 허용 필드만 갖는다.
 * 좌표·경로·이름·닉네임·연락처·계정 식별자·날짜를 담을 필드를 두지 않으므로 조립 쪽에서 실수로 넣을 수 없다(FR-007). 시각은 모두 달리기 시작 기준 offset
 * 초다.
 *
 * <p>openapi는 모든 키를 required로 두고 값만 null을 허용하므로 null도 키와 함께 직렬화한다.
 *
 * @param stageNumber 선택 단계. 측정이면 null
 * @param stageRunOrdinal 몇 번째 스테이지 달리기인지(날짜 대신). 측정이면 null
 * @param gapSplitPacesSecPerKm 완주한 1km 구간의 GAP 페이스. GAP 미계산이면 빈 목록
 * @param heartRateDriftPercent 워치 기록만(FR-006)
 * @param overloadMs 워치 기록만(FR-006)
 * @param intervalFastAverageRatio 인터벌 run만. 007 {@code intervalSummary.fastAverageRatio}
 * @param intervalFinishedSegments 인터벌 run만. {@code intervalSummary.finishedWorkSegments}
 * @param intervalPlannedSegments 인터벌 run만. {@code intervalSummary.plannedWorkSegments}
 * @param improvementEvidence 009 고칠 점의 근거 숫자. 고칠 점이 없으면 빈 객체
 */
@JsonInclude(JsonInclude.Include.ALWAYS)
public record FeedbackInput(
    RunKind runKind,
    @Nullable Integer stageNumber,
    @Nullable Integer stageRunOrdinal,
    Axis axis,
    @Nullable Long goalDurationMs,
    @Nullable Double goalDistanceMeters,
    @Nullable Long goalTargetTimeMs,
    @Nullable Double targetPaceFastSecPerKm,
    @Nullable Double targetPaceSlowSecPerKm,
    List<Double> gapSplitPacesSecPerKm,
    @Nullable Double cadenceAvgSpm,
    @Nullable Double cadenceEarlySpm,
    @Nullable Double cadenceLateSpm,
    double distanceMeters,
    long movingMs,
    @Nullable Double inRangeTimeRatio,
    @Nullable Boolean passed,
    @Nullable Integer perceivedExertion,
    @Nullable CheckIn checkIn,
    List<FatigueSignal> fatigueSignals,
    @Nullable Double heartRateDriftPercent,
    @Nullable Long overloadMs,
    @Nullable Double intervalFastAverageRatio,
    @Nullable Boolean intervalPassed,
    @Nullable Integer intervalFinishedSegments,
    @Nullable Integer intervalPlannedSegments,
    @Nullable Boolean intervalCompleted,
    @Nullable ImprovementKind improvementKind,
    Map<String, Double> improvementEvidence,
    @Nullable RecommendationKind recommendationKind,
    @Nullable Experience experience) {

  public FeedbackInput {
    gapSplitPacesSecPerKm = List.copyOf(gapSplitPacesSecPerKm);
    fatigueSignals = List.copyOf(fatigueSignals);
    improvementEvidence = Map.copyOf(improvementEvidence);
  }

  /**
   * 체크인(005). 통증 부위는 005 고정 코드 목록이며 통증이 없으면 빈 목록이다.
   *
   * @param fatigue 피로도 1~5
   */
  @JsonInclude(JsonInclude.Include.ALWAYS)
  public record CheckIn(boolean pain, List<String> painAreas, int fatigue) {
    public CheckIn {
      painAreas = List.copyOf(painAreas);
    }
  }

  /**
   * 008 피로 신호. 날짜 대신 달리기 시작 기준 offset 초를 쓴다.
   *
   * @param causes 008 원인 코드
   */
  @JsonInclude(JsonInclude.Include.ALWAYS)
  public record FatigueSignal(FatigueSignalKind kind, int startOffsetSec, List<String> causes) {
    public FatigueSignal {
      causes = List.copyOf(causes);
    }
  }

  /** 러닝 경험(002). 001 profile의 experience 문자열 값과 같다. */
  public enum Experience {
    NEW,
    PAST,
    CURRENT
  }
}
