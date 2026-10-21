package com.learnrun.onboarding;

import com.learnrun.shared.error.BusinessRuleException;
import com.learnrun.shared.error.ConflictException;
import com.learnrun.shared.error.ErrorCodes;
import com.learnrun.shared.error.ValidationException;
import com.learnrun.shared.sync.MutationLedger;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * {@code GET·PUT /me/onboarding}(002 contracts/onboarding-api.yaml).
 *
 * <ul>
 *   <li>시작 전 계정은 lastSavedStep=null, revision=0 기본값이다. 처음 저장할 때 행을 만든다.
 *   <li>baseRevision이 서버 revision과 다르면 409 REVISION_CONFLICT, 같은 mutationId는 MutationLedger가 처리한다.
 *   <li>lastSavedStep 감소는 409 ONBOARDING_STEP_DECREASED, COMPLETED 이후 변경은 409
 *       ONBOARDING_ALREADY_COMPLETED다.
 *   <li>runAnswerChoice=UNKNOWN은 프로필 experience=NEW일 때만 받는다(422 RUN_ANSWER_INVALID, research R2).
 *   <li>COMPLETED는 프로필에 경험·맞춤 질문 답·달리기 스테이지 축·주간 빈도(RECORD면 목표 거리)가 있어야 저장한다(422
 *       ONBOARDING_INCOMPLETE). WEIGHT 축은 체중 목표 후속 설계 전까지 완료할 수 없다(422 GOAL_AXIS_UNAVAILABLE).
 * </ul>
 *
 * <p>001 change log에는 온보딩 종류가 없어 기록하지 않는다. 다른 기기는 GET으로 복원한다(research R1).
 */
@Service
@RequiredArgsConstructor
public class OnboardingProgressService {
  public static final String SCOPE = "onboarding:put";
  public static final String STEP_DECREASED = "ONBOARDING_STEP_DECREASED";
  public static final String ALREADY_COMPLETED = "ONBOARDING_ALREADY_COMPLETED";
  public static final String RUN_ANSWER_INVALID = "RUN_ANSWER_INVALID";
  public static final String ONBOARDING_INCOMPLETE = "ONBOARDING_INCOMPLETE";
  public static final String GOAL_AXIS_UNAVAILABLE = "GOAL_AXIS_UNAVAILABLE";
  private static final Set<String> RUNNING_AXES = Set.of("DURATION", "DISTANCE", "RECORD");
  private static final int WEEKLY_FREQUENCY_MIN = 2;
  private static final int WEEKLY_FREQUENCY_MAX = 5;

  private final OnboardingProgressRepository progresses;
  private final JdbcTemplate jdbc;
  private final MutationLedger ledger;
  private final Clock clock;

  @Transactional(readOnly = true)
  public OnboardingProgressView get(UUID userId) {
    return progresses
        .findById(userId)
        .map(OnboardingProgressView::of)
        .orElseGet(() -> OnboardingProgressView.of(notStarted(userId)));
  }

  @Transactional
  public OnboardingProgressView put(UUID userId, OnboardingProgressMutation mutation) {
    validate(mutation);
    return ledger
        .execute(
            userId,
            mutation.mutationId(),
            SCOPE,
            mutation,
            OnboardingProgressView.class,
            () -> apply(userId, mutation))
        .response();
  }

  private OnboardingProgressView apply(UUID userId, OnboardingProgressMutation mutation) {
    OnboardingProgressEntity entity =
        progresses.findById(userId).orElseGet(() -> notStarted(userId));
    if (entity.getRevision() != mutation.baseRevision()) {
      throw new ConflictException(
          ErrorCodes.REVISION_CONFLICT,
          "다른 기기에서 온보딩 진행 상태가 먼저 바뀌었어요.",
          Map.of("revision", entity.getRevision()));
    }
    if (entity.isCompleted()) {
      throw new ConflictException(ALREADY_COMPLETED, "온보딩을 이미 마쳤어요.");
    }
    OnboardingProgressFields fields = mutation.progress();
    if (order(fields.lastSavedStep()) < order(entity.getLastSavedStep())) {
      throw new ConflictException(
          STEP_DECREASED,
          "이미 저장한 단계보다 앞 단계로 되돌릴 수 없어요.",
          Map.of("lastSavedStep", String.valueOf(entity.getLastSavedStep())));
    }
    checkRunAnswer(userId, fields.runAnswerChoice());
    if (fields.lastSavedStep() == OnboardingStep.COMPLETED) {
      checkCompletion(userId);
    }
    entity.setLastSavedStep(fields.lastSavedStep());
    entity.setStartedAt(fields.startedAt());
    entity.setLastSavedAt(fields.lastSavedAt());
    entity.setCompletedAt(fields.completedAt());
    entity.setRunAnswerChoice(fields.runAnswerChoice());
    entity.setRecommendedAxis(fields.recommendedAxis());
    entity.setAxisKeptDefault(fields.axisKeptDefault());
    entity.setRecommendedWeeklyFrequency(fields.recommendedWeeklyFrequency());
    entity.setWeeklyFrequencyKeptDefault(fields.weeklyFrequencyKeptDefault());
    entity.setReminderOutcome(fields.reminderOutcome());
    entity.setRevision(entity.getRevision() + 1);
    entity.setUpdatedAt(now());
    return OnboardingProgressView.of(progresses.saveAndFlush(entity));
  }

  /** 완료 조건(FR-024, SC-002). 앱 OnboardingRepositoryImpl.complete()와 같은 순서로 첫 번째 빈 필드를 알린다. */
  private void checkCompletion(UUID userId) {
    // user_profiles 행은 가입 트랜잭션에서 users와 같이 만들고 users 삭제 때만 함께 지워지므로 인증된 사용자에게는 항상 있다.
    Map<String, Object> profile =
        jdbc.queryForMap(
            """
            SELECT experience, continuous_run_answer_minutes, axis, weekly_frequency, target_distance_meters
            FROM user_profiles WHERE user_id = ?""",
            userId);
    String axis = (String) profile.get("axis");
    String missing = null;
    if (profile.get("experience") == null) {
      missing = "experience";
    } else if (profile.get("continuous_run_answer_minutes") == null) {
      missing = "continuousRunAnswerMinutes";
    } else if (axis == null) {
      missing = "axis";
    } else if (!RUNNING_AXES.contains(axis)) {
      throw new BusinessRuleException(
          GOAL_AXIS_UNAVAILABLE,
          "체중 줄이기 목표로는 아직 온보딩을 마칠 수 없어요.",
          Map.of("code", GOAL_AXIS_UNAVAILABLE, "field", "axis"));
    } else if (profile.get("weekly_frequency") == null) {
      missing = "weeklyFrequency";
    } else if ("RECORD".equals(axis) && profile.get("target_distance_meters") == null) {
      missing = "targetDistanceMeters";
    }
    if (missing != null) {
      throw new BusinessRuleException(
          ONBOARDING_INCOMPLETE,
          "온보딩을 마치려면 빠진 답을 먼저 채워 주세요.",
          Map.of("code", ONBOARDING_INCOMPLETE, "field", missing));
    }
  }

  // 같은 mutationId 재전송은 원래 응답을 받도록 MutationLedger 안에서 검사한다.
  private void checkRunAnswer(UUID userId, @Nullable RunAnswerChoice choice) {
    if (choice != RunAnswerChoice.UNKNOWN) {
      return;
    }
    String experience =
        jdbc
            .query(
                "SELECT experience FROM user_profiles WHERE user_id = ?",
                (rs, rowNum) -> rs.getString("experience"),
                userId)
            .stream()
            .findFirst()
            .orElse(null);
    if (!"NEW".equals(experience)) {
      throw new BusinessRuleException(
          RUN_ANSWER_INVALID,
          "잘 모르겠어요는 처음 달리는 경우에만 고를 수 있어요.",
          Map.of("code", RUN_ANSWER_INVALID, "field", "progress.runAnswerChoice"));
    }
  }

  private void validate(OnboardingProgressMutation mutation) {
    OnboardingProgressFields fields = mutation.progress();
    if (mutation.mutationId() == null || mutation.baseRevision() == null || fields == null) {
      throw new ValidationException("mutationId·baseRevision·progress가 필요해요.");
    }
    if (mutation.baseRevision() < 0) {
      throw new ValidationException("baseRevision은 0 이상이에요.", Map.of("field", "baseRevision"));
    }
    if (fields.startedAt() == null) {
      throw new ValidationException("startedAt이 필요해요.", Map.of("field", "progress.startedAt"));
    }
    boolean completed = fields.lastSavedStep() == OnboardingStep.COMPLETED;
    if (completed != (fields.completedAt() != null)) {
      throw new ValidationException(
          "completedAt은 COMPLETED일 때만 넣어요.", Map.of("field", "progress.completedAt"));
    }
    Integer frequency = fields.recommendedWeeklyFrequency();
    if (frequency != null
        && (frequency < WEEKLY_FREQUENCY_MIN || frequency > WEEKLY_FREQUENCY_MAX)) {
      throw new ValidationException(
          "추천 주간 빈도는 2~5회예요.", Map.of("field", "progress.recommendedWeeklyFrequency"));
    }
  }

  private OnboardingProgressEntity notStarted(UUID userId) {
    Instant now = now();
    return new OnboardingProgressEntity(userId, now, now);
  }

  private Instant now() {
    return clock.instant().truncatedTo(ChronoUnit.MILLIS);
  }

  private static int order(@Nullable OnboardingStep step) {
    return step == null ? -1 : step.ordinal();
  }
}
