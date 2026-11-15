package com.learnrun.profile;

import com.learnrun.auth.AuthErrorCodes;
import com.learnrun.auth.Secrets;
import com.learnrun.shared.error.BusinessRuleException;
import com.learnrun.shared.sync.ChangeLogService;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 기록 초기화(001 US7, FR-030~FR-035). 계정 삭제와 달리 계정 행·닉네임·나이 확인·동의 기록·프로필 사진(user_avatars)과 프로필의 신체
 * 정보(생년·키·성별·현재 체중)는 남기고 나머지 계정 데이터를 보관 기간 없이 바로 지운다. 확인은 계정 삭제와 같은 일회성 token(deletion_challenges,
 * purpose=DATA_RESET)으로 한다.
 *
 * <p>지우는 표는 data-model 18절 표를 따른다. 사용자 소유 표가 새로 생기면 여기와 그 표, AccountResetIntegrationTest의 남김 목록을 같이
 * 고친다. 테스트가 계정 열이 있는 표를 모두 찾아 빠진 표를 알려 준다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AccountResetService {
  private final JdbcTemplate jdbc;
  private final ChangeLogService changeLog;
  private final Clock clock;

  /**
   * 참조하는 쪽부터 지운다. runs 아래 표(check_ins·칼로리·목표 거리 실측·고정 시간 거리 실측·피드백·이정표)는 FK cascade로 함께 지워지지만, 순서를
   * 분명히 하려고 직접 지운다. feedback_requests·weekly_report_requests 삭제 trigger가 그 요청의 품질 점검 표본을 지운다. 표본
   * 대응표(feedback_review_links·weekly_report_review_links)는 계정 열이 없고 trigger와 FK cascade로 함께 지워져 목록에
   * 넣지 않는다. 주간 요청은 리포트를 참조하므로 weekly_reports보다 먼저 지운다(018 FR-035). journeys는 stage_states가 가리키므로 그
   * 뒤에, 여정이 ladder_id로 가리키는 stage_ladders보다 앞에 지운다. ladder_reservations·
   * ladder_replacement_history도 여정 id를 갖지만 FK가 없고, stage_ladders가 ladder_reservations를 참조해 그 순서는
   * 바꾸지 않는다.
   */
  private static final List<String> USER_TABLES =
      List.of(
          "feedback_reactions",
          "feedback_results",
          "feedback_requests",
          "weekly_report_requests",
          "weekly_reports",
          "distance_milestone_changes",
          "distance_milestones",
          "distance_milestone_streams",
          "weight_records",
          "xp_awards",
          "streak_weeks",
          "streak_best",
          "notification_settings",
          "reminder_logs",
          "weekly_run_guides",
          "stage_states",
          "journeys",
          "stage_ladders",
          "ladder_replacement_history",
          "ladder_reservations",
          "goal_change_reservations",
          "measurement_results",
          "runs",
          "onboarding_progress",
          "push_devices",
          "change_log",
          "sync_mutations");

  @Transactional
  public DeletionChallenge createChallenge(UUID userId) {
    Instant now = now();
    String token = Secrets.randomToken();
    DeletionChallenge challenge =
        new DeletionChallenge(token, now.plus(AccountDeletionService.CHALLENGE_TTL));
    jdbc.update(
        """
        INSERT INTO deletion_challenges (id, user_id, token_hash, created_at, expires_at, purpose)
        VALUES (?, ?, ?, ?, ?, 'DATA_RESET')
        """,
        UUID.randomUUID(),
        userId,
        Secrets.sha256Hex(token),
        now.atOffset(ZoneOffset.UTC),
        challenge.expiresAt().atOffset(ZoneOffset.UTC));
    return challenge;
  }

  /**
   * 두 번째 확인. token을 쓰고 계정 데이터를 지운 뒤 프로필을 신체 정보만 남긴 가입 직후 기본값으로 되돌린다. [sessionId]가 속한 family만 남기고 다른
   * session은 폐기한다. 한 트랜잭션이라 실패하면 아무것도 지우지 않는다.
   */
  @Transactional
  public DataResetReceipt confirm(UUID userId, UUID sessionId, String confirmationToken) {
    // 동기화·학습 수집과 같은 계정 → 하위 표 순서로 잠근다.
    changeLog.lockAccount(userId);
    Instant now = now();
    OffsetDateTime at = now.atOffset(ZoneOffset.UTC);
    int consumed =
        jdbc.update(
            """
            UPDATE deletion_challenges SET consumed_at = ?
            WHERE user_id = ? AND token_hash = ? AND consumed_at IS NULL AND expires_at > ?
              AND purpose = 'DATA_RESET'
            """,
            at,
            userId,
            Secrets.sha256Hex(confirmationToken),
            at);
    if (consumed != 1) {
      throw new BusinessRuleException(
          AuthErrorCodes.DATA_RESET_CONFIRMATION_INVALID,
          "초기화 확인이 만료됐어요. 처음부터 다시 해 주세요.",
          Map.of());
    }

    deleteTrainingData(userId);
    for (String table : USER_TABLES) {
      jdbc.update("DELETE FROM " + table + " WHERE user_id = ?", userId);
    }
    // 가입 때와 같은 기본 행(SignupService)으로 다시 만들되, 가입 때만 받는 신체 정보(생년·키·성별)와 현재 체중은 옮겨 담는다
    // (FR-031, S15P31E104-615). 온보딩에는 이 값을 다시 넣는 화면이 없다. revision은 0부터 다시 센다.
    // 읽은 뒤 지우기 전에 프로필 PATCH가 끼어 옛 값으로 덮지 않게 행을 잠그고 읽는다.
    Map<String, Object> body =
        jdbc
            .queryForList(
                """
                SELECT birth_year, height_cm, sex, current_weight_kg FROM user_profiles
                WHERE user_id = ? FOR UPDATE
                """,
                userId)
            .stream()
            .findFirst()
            .orElse(Map.of());
    jdbc.update("DELETE FROM user_profiles WHERE user_id = ?", userId);
    jdbc.update(
        """
        INSERT INTO user_profiles (user_id, updated_at, birth_year, height_cm, sex, current_weight_kg)
        VALUES (?, ?, ?, ?, ?, ?)
        """,
        userId,
        at,
        body.get("birth_year"),
        body.get("height_cm"),
        body.get("sex"),
        body.get("current_weight_kg"));

    jdbc.update(
        """
        UPDATE auth_sessions SET revoked_at = ?
        WHERE user_id = ? AND revoked_at IS NULL
          AND family_id IS DISTINCT FROM (SELECT family_id FROM auth_sessions WHERE id = ?)
        """,
        at,
        userId,
        sessionId);
    jdbc.update("UPDATE users SET data_reset_at = ? WHERE id = ?", at, userId);
    log.info("account data reset");
    return new DataResetReceipt(now);
  }

  /** 011 학습용 가명 데이터. 계정 FK가 없어 cascade되지 않는다. 가명 키의 학습 기록까지 바로 지운다. */
  private void deleteTrainingData(UUID userId) {
    jdbc.queryForList(
        "SELECT id FROM training_link.pseudonym_links WHERE user_id = ? FOR UPDATE", userId);
    jdbc.update(
        """
        DELETE FROM training.training_records WHERE pseudonym_key IN
          (SELECT pseudonym_key FROM training_link.pseudonym_links WHERE user_id = ?)
        """,
        userId);
    jdbc.update("DELETE FROM training_link.training_jobs WHERE user_id = ?", userId);
    jdbc.update("DELETE FROM training_link.pseudonym_links WHERE user_id = ?", userId);
  }

  private Instant now() {
    return clock.instant().truncatedTo(ChronoUnit.MILLIS);
  }
}
