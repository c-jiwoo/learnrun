package com.learnrun.feedback.input;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.learnrun.run.FatigueSignalKind;
import com.learnrun.run.ImprovementKind;
import com.learnrun.run.LevelGuidanceKind;
import com.learnrun.run.RecommendationKind;
import com.learnrun.shared.model.Axis;
import com.learnrun.stage.JourneyKind;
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
 * @param improvementEvidence 009 고칠 점의 근거 숫자. 고칠 점이 없으면 빈 객체
 * @param recommendationReasons 009 추천의 억제 사유 코드(018 US7, FR-038). 기록 유지 추천일 때만 값이 있고 그 밖에는 빈 목록
 * @param challengeThresholdPercent 009 FR-019 기록 도전 추천 기준 비율(%). 추천이 없으면 null
 * @param levelGuidance 009 FR-044 결과 수준 안내와 그 근거(018 T118). 안내가 없는 run이면 null
 * @param placement 첫 측정 배치 요약의 근거(018 US8, T128). 첫 여정이 만들어진 유효한 첫 측정 run만 값이 있다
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
    @Nullable ImprovementKind improvementKind,
    Map<String, Double> improvementEvidence,
    @Nullable RecommendationKind recommendationKind,
    List<String> recommendationReasons,
    @Nullable Integer challengeThresholdPercent,
    @Nullable LevelGuidance levelGuidance,
    @Nullable Placement placement,
    @Nullable Experience experience) {

  public FeedbackInput {
    gapSplitPacesSecPerKm = List.copyOf(gapSplitPacesSecPerKm);
    fatigueSignals = List.copyOf(fatigueSignals);
    improvementEvidence = Map.copyOf(improvementEvidence);
    recommendationReasons = List.copyOf(recommendationReasons);
  }

  /** 배치 요약 근거가 없는 입력. input-items-v3까지의 필드만 채운다. */
  public FeedbackInput(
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
      @Nullable ImprovementKind improvementKind,
      Map<String, Double> improvementEvidence,
      @Nullable RecommendationKind recommendationKind,
      List<String> recommendationReasons,
      @Nullable Integer challengeThresholdPercent,
      @Nullable LevelGuidance levelGuidance,
      @Nullable Experience experience) {
    this(
        runKind,
        stageNumber,
        stageRunOrdinal,
        axis,
        goalDurationMs,
        goalDistanceMeters,
        goalTargetTimeMs,
        targetPaceFastSecPerKm,
        targetPaceSlowSecPerKm,
        gapSplitPacesSecPerKm,
        cadenceAvgSpm,
        cadenceEarlySpm,
        cadenceLateSpm,
        distanceMeters,
        movingMs,
        inRangeTimeRatio,
        passed,
        perceivedExertion,
        checkIn,
        fatigueSignals,
        heartRateDriftPercent,
        overloadMs,
        improvementKind,
        improvementEvidence,
        recommendationKind,
        recommendationReasons,
        challengeThresholdPercent,
        levelGuidance,
        null,
        experience);
  }

  /** 결과 수준 안내가 없는 입력. input-items-v2까지의 필드만 채우는 테스트에서 쓴다. */
  public FeedbackInput(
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
      @Nullable ImprovementKind improvementKind,
      Map<String, Double> improvementEvidence,
      @Nullable RecommendationKind recommendationKind,
      List<String> recommendationReasons,
      @Nullable Integer challengeThresholdPercent,
      @Nullable Experience experience) {
    this(
        runKind,
        stageNumber,
        stageRunOrdinal,
        axis,
        goalDurationMs,
        goalDistanceMeters,
        goalTargetTimeMs,
        targetPaceFastSecPerKm,
        targetPaceSlowSecPerKm,
        gapSplitPacesSecPerKm,
        cadenceAvgSpm,
        cadenceEarlySpm,
        cadenceLateSpm,
        distanceMeters,
        movingMs,
        inRangeTimeRatio,
        passed,
        perceivedExertion,
        checkIn,
        fatigueSignals,
        heartRateDriftPercent,
        overloadMs,
        improvementKind,
        improvementEvidence,
        recommendationKind,
        recommendationReasons,
        challengeThresholdPercent,
        null,
        experience);
  }

  /**
   * 결과 수준 안내(009 FR-044)와 004 ResultLevelRule이 본 값(018 T118). 단계는 규칙이 정하고 모델은 그 이유만 숫자로 말한다. 오늘 값과
   * 단계 목표는 여정 종류에 따라 하나만 쓴다.
   *
   * <ul>
   *   <li>HOLD 시간: 최대 연속 이동 시간 {@code todayDurationMs} ↔ {@code stageGoalDurationMs}
   *   <li>HOLD 거리: 쉬지 않고 이어 간 거리 {@code todayDistanceMeters} ↔ {@code stageGoalDistanceMeters}
   *   <li>EXTEND: 고정 시간({@code stageGoalDurationMs}) 안 거리 {@code todayDistanceMeters} ↔ {@code
   *       stageGoalDistanceMeters}
   *   <li>REDUCE: 고정 거리({@code stageGoalDistanceMeters}) 기록 {@code todayDurationMs} ↔ {@code
   *       stageGoalTargetTimeMs}
   * </ul>
   *
   * @param stageNumber 오늘 기록으로 유지 목표를 채우는 가장 높은 단계. TRY_AGAIN이면 null
   * @param journeyKind 여정 종류. 근거를 못 읽으면 null이고 그때 아래 값도 모두 null이다
   */
  @JsonInclude(JsonInclude.Include.ALWAYS)
  public record LevelGuidance(
      LevelGuidanceKind kind,
      @Nullable Integer stageNumber,
      @Nullable JourneyKind journeyKind,
      @Nullable Long todayDurationMs,
      @Nullable Double todayDistanceMeters,
      @Nullable Long stageGoalDurationMs,
      @Nullable Double stageGoalDistanceMeters,
      @Nullable Long stageGoalTargetTimeMs) {

    /** 근거 없이 단계만 아는 안내. */
    public static LevelGuidance withoutBasis(
        LevelGuidanceKind kind, @Nullable Integer stageNumber) {
      return new LevelGuidance(kind, stageNumber, null, null, null, null, null, null);
    }

    /** 더 높은 단계 안내이고 오늘 값과 단계 목표가 모두 있어 이유를 숫자로 말할 수 있는지. */
    public boolean explainable() {
      return kind == LevelGuidanceKind.CAN_CLEAR_HIGHER
          && stageNumber != null
          && journeyKind != null
          && (todayDurationMs != null || todayDistanceMeters != null);
    }
  }

  /**
   * 첫 측정 배치 요약의 근거(018 US8, FR-044, research R25). 004 여정 규칙이 첫 여정 1단계를 정한 값을 그대로 옮긴다. 모델은 이 값으로 왜
   * 이 1단계인지 설명만 하고 다시 계산하지 않는다.
   *
   * @param fixedDurationMs 늘리기·시간 버티기의 고정 시간
   * @param fixedDistanceMeters 줄이기·거리 버티기의 고정 거리
   * @param measuredSustainedMs 측정에서 쉬지 않고 달린 시간
   * @param measuredDistanceMeters 측정에서 쉬지 않고 달린 거리
   * @param reachableDistanceMeters 측정 페이스로 고정 시간 동안 갈 수 있는 거리(고정 시간 여정)
   * @param reachableTimeMs 측정 페이스로 고정 거리를 달리는 기록(고정 거리 여정)
   * @param marginRatio 1단계에 두는 여유(004 FR-008, 0.9)
   * @param walkingPaceSecPerKm 버티기 여정이면 걷기로 본 기준 페이스(003 FR-013). 그 밖에는 null
   */
  @JsonInclude(JsonInclude.Include.ALWAYS)
  public record Placement(
      JourneyKind journeyKind,
      Axis axis,
      @Nullable Long fixedDurationMs,
      @Nullable Double fixedDistanceMeters,
      long measuredSustainedMs,
      double measuredDistanceMeters,
      @Nullable Double reachableDistanceMeters,
      @Nullable Long reachableTimeMs,
      double marginRatio,
      @Nullable Long stage1DurationMs,
      @Nullable Double stage1DistanceMeters,
      @Nullable Long stage1TargetTimeMs,
      double stage1PaceFastSecPerKm,
      double stage1PaceSlowSecPerKm,
      @Nullable Double walkingPaceSecPerKm) {}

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
