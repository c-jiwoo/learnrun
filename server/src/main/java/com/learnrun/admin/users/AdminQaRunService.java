package com.learnrun.admin.users;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.learnrun.admin.AdminErrorCodes;
import com.learnrun.admin.AdminProperties;
import com.learnrun.admin.audit.AdminAuditService;
import com.learnrun.admin.audit.AuditKind;
import com.learnrun.admin.auth.AuthenticatedOperator;
import com.learnrun.auth.AccountSessionReader;
import com.learnrun.consent.ConsentKind;
import com.learnrun.consent.ConsentPolicyService;
import com.learnrun.consent.EffectiveConsent;
import com.learnrun.consent.EffectiveStatus;
import com.learnrun.milestone.DistanceMilestoneService;
import com.learnrun.milestone.MilestoneModels;
import com.learnrun.profile.DataResetRunStartVerifier;
import com.learnrun.profile.ProfileFields;
import com.learnrun.profile.ProfilePatchRequest;
import com.learnrun.profile.ProfileService;
import com.learnrun.run.BatchItemResult;
import com.learnrun.run.BatchItemStatus;
import com.learnrun.run.BatchResult;
import com.learnrun.run.RunBatch;
import com.learnrun.run.RunMutation;
import com.learnrun.run.RunSyncService;
import com.learnrun.shared.contract.ContractVersion;
import com.learnrun.shared.error.ApiException;
import com.learnrun.shared.error.BusinessRuleException;
import com.learnrun.shared.error.ErrorCodes;
import com.learnrun.shared.error.ValidationException;
import com.learnrun.shared.event.RunSection;
import com.learnrun.shared.model.Axis;
import com.learnrun.stage.FoundationMutation;
import com.learnrun.stage.FoundationRepository;
import com.learnrun.stage.FoundationState;
import com.learnrun.stage.FoundationSyncService;
import com.learnrun.stage.LadderReservation;
import com.learnrun.stage.LadderReservationStatus;
import com.learnrun.stage.StageState;
import com.learnrun.stage.ladder.StageLadderService;
import com.learnrun.stage.weekly.WeeklyRunGuideService;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Stream;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * QA용 러닝 기록 넣기(S15P31E104-623). 앱이 run을 올리는 {@link RunSyncService#sync} 경로로
 * start·tracking·report·judgement를 차례로 보내므로 XP·AI 피드백 요청·주간 리포트 입력·앱 내려받기(GET /me/runs)가 실제 run과 같게
 * 생긴다. 앱은 다른 기기에서 내려받은 run으로 거리 이정표를 만들지 않으므로(SYNC_RESTORE), 넣은 run이 넘은 이정표는 앱이 올리는 {@link
 * DistanceMilestoneService#sync}로 서버가 대신 만든다.
 *
 * <p>run마다 트랜잭션이 따로라 중간에 실패하면 앞서 넣은 run은 남는다. 실패 감사 로그의 code로 알 수 있고, 남은 run은 {@code
 * admin_qa_runs}로 찾는다. 스테이지 진행(승급·주간 완료 횟수)은 앱이 기반 상태로 올리는 값이라 바뀌지 않는다.
 *
 * <p>첫 측정 전 계정(S15P31E104-632)은 기록을 넣기 전에 앱이 첫 측정을 마치고 "시작"을 누를 때 올리는 값({@link
 * QaAssessmentFactory})을 같은 서비스(run 동기화 → foundation:sync → stage-ladders:sync → foundation:sync →
 * weekly-run-guides:sync → 프로필 PATCH)로 보내 첫 여정 1단계를 만든다. 측정 run은 가장 이른 기록보다 1시간 앞에 끝난다. 앱은 다음 로그인 때
 * 처음 복원(GET /me/foundation·/me/stage-ladders)으로 이 상태를 받는다.
 */
@Service
public class AdminQaRunService {
  static final double MIN_DISTANCE_KM = 0.1;
  static final double MAX_DISTANCE_KM = 42.195;
  static final int MIN_DURATION_MINUTES = 1;
  static final int MAX_DURATION_MINUTES = 360;
  static final int MAX_COUNT = 20;
  static final int MAX_INTERVAL_DAYS = 14;

  /** 1km 2분 30초보다 빠르거나 20분보다 느린 기록은 받지 않는다. */
  static final double MIN_PACE_SEC_PER_KM = 150;

  static final double MAX_PACE_SEC_PER_KM = 1200;

  static final Duration MAX_AGE = Duration.ofDays(365);

  /** 첫 측정 run이 끝나고 가장 이른 기록이 시작하기까지의 간격. */
  static final Duration ASSESSMENT_GAP = Duration.ofHours(1);

  private static final DateTimeFormatter KST_FORMAT =
      DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

  private final AdminProperties properties;
  private final RunSyncService runs;
  private final DistanceMilestoneService milestones;
  private final FoundationRepository foundation;
  private final FoundationSyncService foundationSync;
  private final StageLadderService ladders;
  private final WeeklyRunGuideService guides;
  private final ProfileService profiles;
  private final AccountSessionReader accounts;
  private final ConsentPolicyService consents;
  private final AdminAuditService audit;
  private final JdbcTemplate jdbc;
  private final ObjectMapper objectMapper;
  private final Clock clock;
  private final TransactionTemplate transactions;

  public AdminQaRunService(
      AdminProperties properties,
      RunSyncService runs,
      DistanceMilestoneService milestones,
      FoundationRepository foundation,
      FoundationSyncService foundationSync,
      StageLadderService ladders,
      WeeklyRunGuideService guides,
      ProfileService profiles,
      AccountSessionReader accounts,
      ConsentPolicyService consents,
      AdminAuditService audit,
      JdbcTemplate jdbc,
      ObjectMapper objectMapper,
      Clock clock,
      PlatformTransactionManager transactionManager) {
    this.properties = properties;
    this.runs = runs;
    this.milestones = milestones;
    this.foundation = foundation;
    this.foundationSync = foundationSync;
    this.ladders = ladders;
    this.guides = guides;
    this.profiles = profiles;
    this.accounts = accounts;
    this.consents = consents;
    this.audit = audit;
    this.jdbc = jdbc;
    this.objectMapper = objectMapper;
    this.clock = clock;
    this.transactions = new TransactionTemplate(transactionManager);
  }

  public ActionRequests.InjectRunsResult injectRuns(
      AuthenticatedOperator operator,
      UUID userId,
      ActionRequests.InjectRuns request,
      String traceId) {
    if (!properties.qaRunsEnabled()) {
      throw new ApiException(
          HttpStatus.FORBIDDEN, AdminErrorCodes.QA_RUNS_DISABLED, "이 서버에서는 러닝 기록 넣기를 쓸 수 없어요.");
    }
    String reason = AdminUserActionService.reason(request.reason());
    return audited(
        operator,
        AuditKind.INJECT_RUNS,
        userId,
        reason,
        () -> {
          List<Instant> starts = check(request);
          active(userId);
          UUID aiConsent = request.aiFeedback() ? aiConsent(userId) : null;
          double distanceMeters = request.distanceKm() * 1000.0;
          long movingMs = request.durationMinutes() * 60_000L;
          ActionRequests.FirstAssessmentResult assessed = null;
          StageState stage = foundation.load(userId).stage();
          if (stage == null) {
            if (!request.completesFirstAssessment()) {
              throw new BusinessRuleException(
                  AdminErrorCodes.STAGE_NOT_READY,
                  "아직 스테이지가 없는 계정이에요. 첫 측정 완료를 켜고 넣거나 앱에서 첫 측정을 마친 뒤 넣어 주세요.");
            }
            assessed =
                completeFirstAssessment(
                    operator,
                    userId,
                    reason,
                    starts.getFirst().minus(ASSESSMENT_GAP),
                    movingMs / distanceMeters,
                    aiConsent,
                    traceId);
            stage = foundation.load(userId).stage();
          } else {
            checkDataReset(userId, starts.getFirst());
          }
          checkAxis(stage);
          // 넣기 전 누적 거리. 이정표는 넣은 run을 이 값 위에 차례로 더해 계산한다.
          double before = completedDistance(userId);
          List<UUID> runIds = new ArrayList<>();
          for (int i = 0; i < starts.size(); i++) {
            QaRunFactory.Plan plan =
                QaRunFactory.plan(stage, starts.get(i), distanceMeters, movingMs, i, aiConsent);
            UUID runId = UUID.randomUUID();
            upload(
                userId,
                runId,
                plan.start(),
                plan.tracking(),
                plan.report(),
                plan.judgement(),
                traceId);
            mark(runId, operator);
            runIds.add(runId);
          }
          List<String> keys = createMilestones(userId, before, runIds, distanceMeters, traceId);
          transactions.executeWithoutResult(
              status -> audit.record(operator, AuditKind.INJECT_RUNS, userId, reason));
          return new ActionRequests.InjectRunsResult(runIds, keys, assessed);
        });
  }

  /**
   * QA용 첫 실력 측정 완료(S15P31E104-684). 기록 넣기 없이 첫 측정과 첫 여정만 만든다. 측정 run은 지금 1분 전에 "시작"을 누른 것으로 끝난다. 이미
   * 스테이지가 있으면(첫 측정을 마친 계정) 409 FIRST_ASSESSMENT_DONE이다.
   */
  public ActionRequests.FirstAssessmentResult completeFirstAssessment(
      AuthenticatedOperator operator,
      UUID userId,
      ActionRequests.CompleteFirstAssessment request,
      String traceId) {
    if (!properties.qaRunsEnabled()) {
      throw new ApiException(
          HttpStatus.FORBIDDEN, AdminErrorCodes.QA_RUNS_DISABLED, "이 서버에서는 QA용 조치를 쓸 수 없어요.");
    }
    String reason = AdminUserActionService.reason(request.reason());
    return audited(
        operator,
        AuditKind.COMPLETE_FIRST_ASSESSMENT,
        userId,
        reason,
        () -> {
          int pace = request.pace();
          if (pace < MIN_PACE_SEC_PER_KM || pace > MAX_PACE_SEC_PER_KM) {
            throw invalid("paceSecPerKm", "페이스는 1km 2분 30초~20분으로 골라 주세요.");
          }
          active(userId);
          if (foundation.load(userId).stage() != null) {
            throw new ApiException(
                HttpStatus.CONFLICT,
                AdminErrorCodes.FIRST_ASSESSMENT_DONE,
                "이미 첫 실력 측정을 마친 계정이에요.");
          }
          UUID aiConsent = aiConsent(userId);
          Instant appliedBy = clock.instant().minus(Duration.ofMinutes(1));
          checkRecentReset(userId, appliedBy, pace);
          return completeFirstAssessment(
              operator, userId, reason, appliedBy, pace, aiConsent, traceId);
        });
  }

  /**
   * 기록 초기화 직후에는 지금 끝나는 측정 run도 초기화 전에 시작한 것이 된다(DataResetRunStartVerifier). 측정 run을 미래에 두지 않고 다시 할
   * 수 있는 시각을 알린다.
   */
  private void checkRecentReset(UUID userId, Instant appliedBy, double paceSecPerKm) {
    Instant resetAt = accounts.dataResetAt(userId);
    if (resetAt == null) return;
    long measuringMs = QaAssessmentFactory.movingMs(profileInput(userId), paceSecPerKm);
    // completeFirstAssessment와 같은 측정 run 시작 시각(초 내림 여유 1초).
    Duration lead = QaAssessmentFactory.SELECTION_DELAY.plusMillis(measuringMs).plusSeconds(1);
    Instant startedAt = appliedBy.minus(lead);
    if (!startedAt.plus(DataResetRunStartVerifier.CLOCK_TOLERANCE).isBefore(resetAt)) return;
    Instant retryAt =
        resetAt
            .plus(lead)
            .minus(DataResetRunStartVerifier.CLOCK_TOLERANCE)
            .plus(Duration.ofMinutes(2));
    throw new BusinessRuleException(
        ErrorCodes.DATA_RESET_STALE,
        "기록을 초기화한 지 얼마 안 돼 측정 기록을 넣을 수 없어요. "
            + KST_FORMAT.format(retryAt.atZone(ZoneId.of(QaRunFactory.ZONE)))
            + " 이후에 다시 해 주세요.");
  }

  /** 범위를 확인하고 시작 시각을 이른 것부터 돌려준다. 같은 시각에 하루 이상 간격이라 run끼리 겹치지 않는다. */
  private List<Instant> check(ActionRequests.InjectRuns r) {
    if (!(r.distanceKm() >= MIN_DISTANCE_KM && r.distanceKm() <= MAX_DISTANCE_KM)) {
      throw invalid("distanceKm", "거리는 " + MIN_DISTANCE_KM + "~" + MAX_DISTANCE_KM + "km로 적어 주세요.");
    }
    if (r.durationMinutes() < MIN_DURATION_MINUTES || r.durationMinutes() > MAX_DURATION_MINUTES) {
      throw invalid(
          "durationMinutes",
          "시간은 " + MIN_DURATION_MINUTES + "~" + MAX_DURATION_MINUTES + "분으로 적어 주세요.");
    }
    double pace = r.durationMinutes() * 60.0 / r.distanceKm();
    if (pace < MIN_PACE_SEC_PER_KM || pace > MAX_PACE_SEC_PER_KM) {
      throw invalid("durationMinutes", "페이스가 1km 2분 30초~20분 안에 들도록 거리와 시간을 맞춰 주세요.");
    }
    if (r.count() < 1 || r.count() > MAX_COUNT) {
      throw invalid("count", "개수는 1~" + MAX_COUNT + "개로 적어 주세요.");
    }
    if (r.intervalDays() < 1 || r.intervalDays() > MAX_INTERVAL_DAYS) {
      throw invalid("intervalDays", "간격은 1~" + MAX_INTERVAL_DAYS + "일로 적어 주세요.");
    }
    Instant now = clock.instant();
    Instant latest = r.latestStartedAt().truncatedTo(ChronoUnit.SECONDS);
    if (latest.plus(Duration.ofMinutes(r.durationMinutes())).isAfter(now)) {
      throw invalid("latestStartedAt", "지금보다 먼저 끝나는 시작 시각을 골라 주세요.");
    }
    List<Instant> starts = new ArrayList<>();
    for (int i = r.count() - 1; i >= 0; i--) {
      starts.add(latest.minus(Duration.ofDays((long) i * r.intervalDays())));
    }
    if (starts.getFirst().isBefore(now.minus(MAX_AGE))) {
      throw invalid("latestStartedAt", "가장 이른 기록이 1년 안에 들도록 시작 시각·개수·간격을 줄여 주세요.");
    }
    return starts;
  }

  /** 정상 계정이어야 한다. */
  private void active(UUID userId) {
    List<String> status =
        jdbc.queryForList("SELECT status FROM users WHERE id = ?", String.class, userId);
    if (status.isEmpty()) {
      throw new ApiException(HttpStatus.NOT_FOUND, AdminErrorCodes.USER_NOT_FOUND, "찾는 유저가 없어요.");
    }
    if (!"ACTIVE".equals(status.getFirst())) {
      throw new BusinessRuleException(AdminErrorCodes.USER_NOT_ACTIVE, "정상 계정에만 넣을 수 있어요.");
    }
  }

  /** 유지 달리기는 현재 스테이지 목표로 넣는다. 시간 고정·거리 고정 스테이지만 받는다. */
  private static void checkAxis(StageState stage) {
    if (stage.axis() != Axis.DURATION && stage.axis() != Axis.DISTANCE) {
      throw new BusinessRuleException(
          AdminErrorCodes.STAGE_NOT_READY, "예전 기록 축(" + stage.axis() + ") 스테이지라 넣을 수 없어요.");
    }
  }

  /** 기록 초기화 전에 시작한 run은 서버가 받지 않는다(DataResetRunStartVerifier). 쓰기 전에 같은 기준으로 확인해 일부만 들어가지 않게 한다. */
  private void checkDataReset(UUID userId, Instant earliestStart) {
    Instant resetAt = accounts.dataResetAt(userId);
    if (resetAt == null
        || !earliestStart.plus(DataResetRunStartVerifier.CLOCK_TOLERANCE).isBefore(resetAt)) {
      return;
    }
    throw invalid(
        "latestStartedAt",
        "기록 초기화("
            + KST_FORMAT.format(resetAt.atZone(ZoneId.of(QaRunFactory.ZONE)))
            + ") 전 시각에는 넣을 수 없어요. 시작 시각을 늦추거나 개수·간격을 줄여 주세요.");
  }

  /**
   * 첫 측정과 첫 여정을 앱이 올리는 순서대로 만든다. 측정 결과 화면에서 appliedBy에 "시작"을 누른 것으로 두고 측정 run 시각을 거꾸로 정한다. 이미 고르기 전
   * 제안이 남아 있으면(앞서 중간에 실패한 경우) 새 제안과 함께 취소한다.
   *
   * @param appliedBy 러닝 기록 넣기는 가장 이른 기록보다 1시간 앞, 첫 측정 완료만 할 때는 지금 1분 전
   */
  private ActionRequests.FirstAssessmentResult completeFirstAssessment(
      AuthenticatedOperator operator,
      UUID userId,
      String reason,
      Instant appliedBy,
      double paceSecPerKm,
      @Nullable UUID aiConsent,
      String traceId) {
    QaAssessmentFactory.ProfileInput profile = profileInput(userId);
    long measuringMs = QaAssessmentFactory.movingMs(profile, paceSecPerKm);
    Instant startedAt =
        appliedBy
            .minus(QaAssessmentFactory.SELECTION_DELAY)
            .minusMillis(measuringMs)
            .truncatedTo(ChronoUnit.SECONDS);
    checkDataReset(userId, startedAt);
    QaAssessmentFactory.Plan plan =
        QaAssessmentFactory.plan(userId, profile, startedAt, paceSecPerKm, aiConsent);

    upload(
        userId,
        plan.runId(),
        plan.start(),
        plan.tracking(),
        plan.report(),
        plan.judgement(),
        traceId);
    mark(plan.runId(), operator);

    FoundationState state = foundationSync.get(userId);
    List<LadderReservation> cancelled =
        state.ladderReservations().stream()
            .filter(r -> r.status() == LadderReservationStatus.AWAITING_SELECTION)
            .map(r -> r.withStatus(LadderReservationStatus.CANCELLED))
            .toList();
    state =
        foundationSync.sync(
            userId,
            new FoundationMutation(
                UUID.randomUUID(),
                state.revision(),
                null,
                List.of(),
                List.of(plan.measurement()),
                Stream.concat(cancelled.stream(), Stream.of(plan.awaiting())).toList(),
                List.of(),
                List.of()));
    // 늘리기·줄이기는 고른 여정 목표를 프로필 최종 목표로 저장한다(앱 saveJourneyGoalAsProfileGoal). 앱은 프로필 목표와 여정이 다르면
    // 목표 변경 여정을 만들기 때문에 같게 맞춘다. 앱은 스테이지 뒤에 저장하지만, 여기서 실패해도 다시 넣을 수 있게 스테이지를 만들기 전에 저장한다.
    // 다시 넣으면 이 값이 프로필 최종 목표라 같은 여정이 나온다.
    var goal = plan.profileGoal();
    if (profile.axis() != goal.axis()
        || !Objects.equals(profile.goal(), goal.goal())
        || profile.targetDistanceMeters() != null) {
      ObjectNode fields = objectMapper.createObjectNode();
      fields.put("axis", goal.axis().name());
      fields.set("goal", objectMapper.valueToTree(goal.goal()));
      fields.putNull("targetDistanceMeters");
      profiles.patch(userId, new ProfilePatchRequest(UUID.randomUUID(), fields));
    }
    applied(
        ladders.sync(
            userId,
            new StageLadderService.Request(UUID.randomUUID(), List.of(plan.ladder())),
            traceId));
    foundationSync.sync(
        userId,
        new FoundationMutation(
            UUID.randomUUID(),
            state.revision(),
            plan.stage(),
            List.of(),
            List.of(),
            List.of(plan.applied()),
            List.of(),
            List.of(plan.journey())));
    // 여기서부터 스테이지가 있다. 뒤 단계가 실패해도 첫 측정을 마친 것은 감사 로그에 남긴다.
    transactions.executeWithoutResult(
        status -> audit.record(operator, AuditKind.COMPLETE_FIRST_ASSESSMENT, userId, reason));
    // 첫 주 안내. 없어도 앱이 이번 주 안내를 만들지만 앱처럼 함께 올린다.
    applied(
        guides.sync(
            userId,
            new WeeklyRunGuideService.Request(UUID.randomUUID(), List.of(plan.guide())),
            traceId));
    return new ActionRequests.FirstAssessmentResult(
        plan.runId(),
        plan.measurement().measuredAt(),
        plan.ladder().axis(),
        plan.ladder().kind().name(),
        plan.ladder().firstStageGoal(),
        plan.ladder().journeyGoal(),
        plan.ladder().maxStageNumber());
  }

  /** 첫 측정에 필요한 프로필 값. 앱처럼 온보딩(경험·축·주간 빈도)을 마친 계정만 받는다. */
  private QaAssessmentFactory.ProfileInput profileInput(UUID userId) {
    ProfileFields p = profiles.get(userId).profile().fields();
    if (p.experience() == null
        || p.axis() == null
        || p.weeklyFrequency() == null
        || p.weeklyFrequency() < 1
        || p.weeklyFrequency() > 7) {
      throw new BusinessRuleException(
          AdminErrorCodes.STAGE_NOT_READY,
          "온보딩(러닝 경험·목표·주간 횟수)을 마치지 않은 계정이에요. 앱에서 온보딩을 마친 뒤 넣어 주세요.");
    }
    return new QaAssessmentFactory.ProfileInput(
        p.axis(), p.goal(), p.targetDistanceMeters(), p.weeklyFrequency());
  }

  private static void applied(BatchResult result) {
    for (BatchItemResult item : result.results()) {
      if (item.status() != BatchItemStatus.APPLIED && item.status() != BatchItemStatus.DUPLICATE) {
        throw rejected(item);
      }
    }
  }

  @Nullable
  private UUID aiConsent(UUID userId) {
    return consents.effective(userId).stream()
        .filter(c -> c.kind() == ConsentKind.AI_FEEDBACK && c.status() == EffectiveStatus.GRANTED)
        .map(EffectiveConsent::consentId)
        .findFirst()
        .orElse(null);
  }

  /** 앱처럼 영역마다 mutation을 하나씩 보낸다. 하나라도 반영되지 않으면 그 code로 실패한다. */
  private void upload(
      UUID userId,
      UUID runId,
      Object start,
      Object tracking,
      Object report,
      Object judgement,
      String traceId) {
    List<RunMutation> items =
        List.of(
            mutation(runId, RunSection.START, start),
            mutation(runId, RunSection.TRACKING, tracking),
            mutation(runId, RunSection.REPORT, report),
            mutation(runId, RunSection.JUDGEMENT, judgement));
    BatchResult result = runs.sync(userId, new RunBatch(ContractVersion.CURRENT, items), traceId);
    for (BatchItemResult item : result.results()) {
      if (item.status() != BatchItemStatus.APPLIED) throw rejected(item);
    }
  }

  private RunMutation mutation(UUID runId, RunSection section, Object payload) {
    return new RunMutation(
        UUID.randomUUID(), runId, section, 0L, objectMapper.valueToTree(payload));
  }

  private void mark(UUID runId, AuthenticatedOperator operator) {
    jdbc.update(
        "INSERT INTO admin_qa_runs (run_id, operator_email, injected_at) VALUES (?, ?, ?)",
        runId,
        operator.email(),
        clock.instant().truncatedTo(ChronoUnit.MILLIS).atOffset(ZoneOffset.UTC));
  }

  /** 앱 기록 탭 누적 거리와 같은 기준(완료 run, 무효 측정 제외)이다. */
  private double completedDistance(UUID userId) {
    return Objects.requireNonNull(
        jdbc.queryForObject(
            """
            SELECT coalesce(sum((r.tracking ->> 'distanceMeters')::double precision), 0)
            FROM runs r
            WHERE r.user_id = ? AND r.ended_at IS NOT NULL
              AND NOT EXISTS (SELECT 1 FROM measurement_results m
                              WHERE m.run_id = r.id AND m.user_id = r.user_id AND NOT m.valid)
            """,
            Double.class,
            userId));
  }

  /** 앱 MilestoneOnRunCompleted와 같은 계산이다. 넣기 전 누적 거리에 넣은 run을 시작 순서대로 더해 새로 넘은 대상을 만든다. */
  private List<String> createMilestones(
      UUID userId, double before, List<UUID> injected, double distanceMeters, String traceId) {
    double total = before;
    Set<String> existing =
        new HashSet<>(
            jdbc.queryForList(
                "SELECT target_key FROM distance_milestones WHERE user_id = ?",
                String.class,
                userId));
    Instant now = clock.instant().truncatedTo(ChronoUnit.MILLIS);
    List<MilestoneModels.Mutation> creates = new ArrayList<>();
    for (UUID runId : injected) {
      double after = total + distanceMeters;
      for (String key : DistanceMilestoneService.reachedTargets(total, after)) {
        if (!existing.add(key)) continue;
        creates.add(
            new MilestoneModels.Mutation(
                UUID.randomUUID(),
                MilestoneModels.Action.CREATE,
                new MilestoneModels.Create(
                    UUID.randomUUID(),
                    key,
                    DistanceMilestoneService.VERSION,
                    runId,
                    total,
                    after,
                    now),
                null,
                null));
      }
      total = after;
    }
    if (creates.isEmpty()) return List.of();
    BatchResult result =
        milestones.sync(userId, new MilestoneModels.Batch("1.0.0", List.copyOf(creates)), traceId);
    for (BatchItemResult item : result.results()) {
      if (item.status() != BatchItemStatus.APPLIED && item.status() != BatchItemStatus.DUPLICATE) {
        throw rejected(item);
      }
    }
    return creates.stream().map(m -> m.create().targetKey()).toList();
  }

  private static ApiException rejected(BatchItemResult item) {
    String code = item.error() == null ? ErrorCodes.INTERNAL_ERROR : item.error().error().code();
    return new BusinessRuleException(
        code,
        "기록을 저장하지 못했어요. 앞서 넣은 기록은 남아 있어요.",
        item.error() == null ? Map.of() : item.error().error().details());
  }

  private <T> T audited(
      AuthenticatedOperator operator,
      AuditKind kind,
      UUID userId,
      String reason,
      Supplier<T> action) {
    try {
      return action.get();
    } catch (ApiException e) {
      audit.recordFailure(operator, kind, userId, reason, e.getCode());
      throw e;
    } catch (RuntimeException e) {
      audit.recordFailure(operator, kind, userId, reason, ErrorCodes.INTERNAL_ERROR);
      throw e;
    }
  }

  private static ValidationException invalid(String field, String message) {
    return new ValidationException(message, Map.of("field", field));
  }
}
