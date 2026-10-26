package com.learnrun.profile;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.learnrun.auth.AgePolicy;
import com.learnrun.auth.Nicknames;
import com.learnrun.shared.error.BusinessRuleException;
import com.learnrun.shared.error.ValidationException;
import com.learnrun.shared.model.Axis;
import com.learnrun.shared.model.Goal;
import com.learnrun.shared.sync.ChangeEntityType;
import com.learnrun.shared.sync.ChangeLogService;
import com.learnrun.shared.sync.MutationLedger;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.SneakyThrows;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * {@code GET·PATCH /me/profile}(data-model 2절).
 *
 * <ul>
 *   <li>필드별 last-write: 서버가 받은 순서대로 적용한다. 생략은 유지, nullable 필드의 명시적 null은 삭제다.
 *   <li>온보딩(weeklyFrequency 저장) 뒤 축·목표·목표 거리·주간 빈도는 GoalChange 예약으로만 바꾼다(422 RESERVATION_REQUIRED).
 *   <li>같은 mutationId 재전송은 MutationLedger가 원래 응답을 돌려준다.
 *   <li>{@code friendSharePromptedAt}(1.2.0)은 한 번 채우면 null로 되돌리지 않는다. 명시적 null은 무시한다(014 data-model
 *       7절).
 * </ul>
 */
@Service
@RequiredArgsConstructor
public class ProfileService {
  public static final String SCOPE = "profile:patch";
  public static final String RESERVATION_REQUIRED = "RESERVATION_REQUIRED";
  private static final List<String> RESERVED_FIELDS =
      List.of("axis", "goal", "targetDistanceMeters", "weeklyFrequency");
  private static final Set<String> EXPERIENCES = Set.of("NEW", "PAST", "CURRENT");
  private static final Set<String> RUN_MODES = Set.of("PHONE", "PHONE_WATCH", "WATCH");
  private static final Set<String> PHONE_POSITIONS = Set.of("POCKET", "ARMBAND", "HAND");
  private static final Set<String> AXES =
      Arrays.stream(Axis.values()).map(Axis::name).collect(Collectors.toUnmodifiableSet());
  private static final int WEEKLY_FREQUENCY_MIN = 2;
  private static final int WEEKLY_FREQUENCY_MAX = 5;
  private static final Pattern TIME_PATTERN = Pattern.compile("^\\d{2}:\\d{2}:\\d{2}$");
  private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("HH:mm:ss");

  private final JdbcTemplate jdbc;
  private final ObjectMapper objectMapper;
  private final MutationLedger ledger;
  private final ChangeLogService changeLog;
  private final Clock clock;

  @Transactional(readOnly = true)
  public ProfileView get(UUID userId) {
    return load(userId);
  }

  @Transactional
  public ProfileView patch(UUID userId, ProfilePatchRequest request) {
    Map<String, Object> changes = parse(request.fields());
    return ledger
        .execute(
            userId,
            request.mutationId(),
            SCOPE,
            request,
            ProfileView.class,
            () -> apply(userId, changes))
        .response();
  }

  private ProfileView apply(UUID userId, Map<String, Object> changes) {
    ProfileFields current = load(userId).profile().fields();
    if (current.weeklyFrequency() != null) {
      for (String field : RESERVED_FIELDS) {
        if (changes.containsKey(field)) {
          throw new BusinessRuleException(
              RESERVATION_REQUIRED, "목표와 주간 빈도는 다음 주 월요일부터 바뀌도록 예약해 주세요.", Map.of("field", field));
        }
      }
    }
    ProfileFields merged = merge(current, changes);
    validate(merged);
    OffsetDateTime now = clock.instant().truncatedTo(ChronoUnit.MILLIS).atOffset(ZoneOffset.UTC);
    long revision =
        Objects.requireNonNull(
            jdbc.queryForObject(
                """
                UPDATE user_profiles SET
                    experience = ?, continuous_run_answer_minutes = ?, axis = ?, target_distance_meters = ?,
                    goal = CAST(? AS jsonb), weekly_frequency = ?, current_weight_kg = ?, birth_year = ?,
                    default_run_mode = ?, default_phone_position = ?, auto_pause = ?, notification_time = ?,
                    notification_days = CAST(? AS smallint[]), friend_notification_public = ?,
                    friend_notification_receive = ?, friend_share_prompted_at = ?,
                    watch_connected = COALESCE(CAST(? AS boolean), watch_connected),
                    revision = revision + 1, updated_at = ?
                WHERE user_id = ?
                RETURNING revision
                """,
                Long.class,
                merged.experience(),
                merged.continuousRunAnswerMinutes(),
                merged.axis() == null ? null : merged.axis().name(),
                merged.targetDistanceMeters(),
                merged.goal() == null ? null : writeJson(merged.goal()),
                merged.weeklyFrequency(),
                merged.currentWeightKg() == null
                    ? null
                    : BigDecimal.valueOf(merged.currentWeightKg()),
                merged.birthYear(),
                merged.defaultRunMode(),
                merged.defaultPhonePosition(),
                merged.autoPause(),
                merged.notificationTime() == null
                    ? null
                    : LocalTime.parse(merged.notificationTime()),
                merged.notificationDays().stream()
                    .map(String::valueOf)
                    .collect(Collectors.joining(",", "{", "}")),
                merged.friendNotificationPublic(),
                merged.friendNotificationReceive(),
                merged.friendSharePromptedAt() == null
                    ? null
                    : merged.friendSharePromptedAt().atOffset(ZoneOffset.UTC),
                // ProfileFields가 아니라 Profile에 있는 값이라 merge에 넣지 않는다. 보내지 않으면 null로 두고 유지한다.
                changes.get("watchConnected"),
                now,
                userId));
    if (changes.containsKey("nickname")) {
      jdbc.update("UPDATE users SET nickname = ? WHERE id = ?", merged.nickname(), userId);
    }
    changeLog.append(userId, ChangeEntityType.PROFILE, userId, revision, now.toInstant());
    return load(userId);
  }

  private ProfileView load(UUID userId) {
    return jdbc
        .query(
            """
            SELECT u.id, u.nickname, u.created_at, u.deletion_requested_at, u.status, p.*
            FROM users u JOIN user_profiles p ON p.user_id = u.id
            WHERE u.id = ?
            """,
            (rs, rowNum) -> view(rs),
            userId)
        .stream()
        .findFirst()
        .orElseThrow(() -> new IllegalStateException("profile not found"));
  }

  private ProfileView view(ResultSet rs) throws SQLException {
    String nickname = rs.getString("nickname");
    OffsetDateTime deletionRequestedAt =
        rs.getObject("deletion_requested_at", OffsetDateTime.class);
    UserView user =
        new UserView(
            rs.getObject("id", UUID.class),
            "GOOGLE",
            nickname,
            rs.getObject("created_at", OffsetDateTime.class).toInstant(),
            deletionRequestedAt == null ? null : deletionRequestedAt.toInstant(),
            rs.getString("status"));
    List<Integer> days =
        Arrays.stream((Object[]) rs.getArray("notification_days").getArray())
            .map(it -> ((Number) it).intValue())
            .sorted()
            .toList();
    String axis = rs.getString("axis");
    String goal = rs.getString("goal");
    BigDecimal currentWeightKg = rs.getBigDecimal("current_weight_kg");
    LocalTime notificationTime = rs.getObject("notification_time", LocalTime.class);
    OffsetDateTime sharePromptedAt = rs.getObject("friend_share_prompted_at", OffsetDateTime.class);
    ProfileFields fields =
        new ProfileFields(
            nickname,
            rs.getString("experience"),
            (Integer) rs.getObject("continuous_run_answer_minutes"),
            axis == null ? null : Axis.valueOf(axis),
            (Double) rs.getObject("target_distance_meters"),
            goal == null ? null : readGoal(goal),
            (Integer) rs.getObject("weekly_frequency"),
            currentWeightKg == null ? null : currentWeightKg.doubleValue(),
            (Integer) rs.getObject("birth_year"),
            rs.getString("default_run_mode"),
            rs.getString("default_phone_position"),
            rs.getBoolean("auto_pause"),
            notificationTime == null ? null : notificationTime.format(TIME_FORMAT),
            days,
            rs.getBoolean("friend_notification_public"),
            rs.getBoolean("friend_notification_receive"),
            sharePromptedAt == null ? null : sharePromptedAt.toInstant());
    Profile profile =
        new Profile(
            user.id(),
            fields,
            rs.getBoolean("watch_connected"),
            rs.getLong("revision"),
            rs.getObject("updated_at", OffsetDateTime.class).toInstant());
    return new ProfileView(user, profile);
  }

  /** 전달된 필드만 꺼낸다. 값이 null이면 삭제 의도로 남긴다. */
  private Map<String, Object> parse(ObjectNode fields) {
    if (fields.isEmpty()) {
      throw new ValidationException("바꿀 필드를 하나 이상 보내 주세요.", Map.of("field", "fields"));
    }
    Map<String, Object> changes = new LinkedHashMap<>();
    for (Map.Entry<String, JsonNode> entry : fields.properties()) {
      String name = entry.getKey();
      JsonNode node = entry.getValue();
      JsonNode value = nullable(node);
      if (name.equals("friendSharePromptedAt") && value == null) {
        // 한 번 답한 질문을 다시 묻게 되돌리지 않는다. 다른 기기의 늦은 null도 무시한다.
        continue;
      }
      Object parsed =
          switch (name) {
            case "nickname" -> Nicknames.normalize(textOrFail(required(name, node), name));
            case "experience" -> value == null ? null : enumOf(value, name, EXPERIENCES);
            case "continuousRunAnswerMinutes" ->
                value == null ? null : intOf(value, name, 0, Integer.MAX_VALUE);
            case "axis" -> value == null ? null : Axis.valueOf(enumOf(value, name, AXES));
            case "targetDistanceMeters" -> value == null ? null : positiveNumber(value, name);
            case "goal" -> value == null ? null : goal(value);
            case "weeklyFrequency" ->
                value == null
                    ? null
                    : intOf(value, name, WEEKLY_FREQUENCY_MIN, WEEKLY_FREQUENCY_MAX);
            case "currentWeightKg" -> value == null ? null : positiveNumber(value, name);
            case "birthYear" ->
                value == null
                    ? null
                    : intOf(value, name, 1, clock.instant().atZone(AgePolicy.ZONE).getYear());
            case "defaultRunMode" -> enumOf(required(name, node), name, RUN_MODES);
            case "defaultPhonePosition" ->
                value == null ? null : enumOf(value, name, PHONE_POSITIONS);
            case "autoPause",
                "friendNotificationPublic",
                "friendNotificationReceive",
                "watchConnected" ->
                booleanOf(required(name, node), name);
            case "notificationTime" -> value == null ? null : timeOf(value, name);
            case "notificationDays" -> days(required(name, node));
            case "friendSharePromptedAt" -> instantOf(value, name);
            default -> throw new ValidationException("알 수 없는 프로필 필드예요.", Map.of("field", name));
          };
      changes.put(name, parsed);
    }
    return changes;
  }

  private ProfileFields merge(ProfileFields current, Map<String, Object> changes) {
    return new ProfileFields(
        pick(changes, "nickname", current.nickname()),
        pick(changes, "experience", current.experience()),
        pick(changes, "continuousRunAnswerMinutes", current.continuousRunAnswerMinutes()),
        pick(changes, "axis", current.axis()),
        pick(changes, "targetDistanceMeters", current.targetDistanceMeters()),
        pick(changes, "goal", current.goal()),
        pick(changes, "weeklyFrequency", current.weeklyFrequency()),
        pick(changes, "currentWeightKg", current.currentWeightKg()),
        pick(changes, "birthYear", current.birthYear()),
        pick(changes, "defaultRunMode", current.defaultRunMode()),
        pick(changes, "defaultPhonePosition", current.defaultPhonePosition()),
        pick(changes, "autoPause", current.autoPause()),
        pick(changes, "notificationTime", current.notificationTime()),
        pick(changes, "notificationDays", current.notificationDays()),
        pick(changes, "friendNotificationPublic", current.friendNotificationPublic()),
        pick(changes, "friendNotificationReceive", current.friendNotificationReceive()),
        pick(changes, "friendSharePromptedAt", current.friendSharePromptedAt()));
  }

  @SuppressWarnings("unchecked")
  private static <T> T pick(Map<String, Object> changes, String name, T old) {
    return changes.containsKey(name) ? (T) changes.get(name) : old;
  }

  /** 합친 결과의 필드 간 규칙(data-model 2절). Android UserProfile.validate와 같은 규칙이다. */
  private void validate(ProfileFields fields) {
    List<String> issues = new ArrayList<>();
    if (fields.axis() == Axis.RECORD && fields.targetDistanceMeters() == null) {
      issues.add("targetDistanceMeters");
    }
    Goal goal = fields.goal();
    if (goal != null) {
      if (goal.axis() != fields.axis()) {
        issues.add("goal.axis");
      }
      if (fields.axis() == Axis.RECORD
          && !sameNumber(goal.distanceMeters(), fields.targetDistanceMeters())) {
        issues.add("goal.distanceMeters");
      }
    }
    if (fields.notificationTime() != null && fields.notificationDays().isEmpty()) {
      issues.add("notificationDays");
    }
    if (!fields.notificationDays().isEmpty() && fields.notificationTime() == null) {
      issues.add("notificationTime");
    }
    if (!issues.isEmpty()) {
      throw new ValidationException("프로필 값이 서로 맞지 않아요.", Map.of("fields", issues));
    }
  }

  // 둘 다 null이거나 값이 같으면 같다고 본다.
  private static boolean sameNumber(@Nullable Double left, @Nullable Double right) {
    if (left == null || right == null) {
      return left == right;
    }
    return left.doubleValue() == right.doubleValue();
  }

  private Goal goal(JsonNode node) {
    Goal goal;
    try {
      goal = objectMapper.treeToValue(node, Goal.class);
    } catch (JsonProcessingException e) {
      throw invalid("goal");
    }
    if (!goal.violations().isEmpty()) {
      throw invalid("goal");
    }
    return goal;
  }

  private List<Integer> days(JsonNode node) {
    if (!node.isArray()) {
      throw invalid("notificationDays");
    }
    List<Integer> days = new ArrayList<>();
    for (JsonNode element : node) {
      days.add(intOf(element, "notificationDays", 1, 7));
    }
    if (new HashSet<>(days).size() != days.size()) {
      throw invalid("notificationDays");
    }
    return days.stream().sorted().toList();
  }

  private static JsonNode required(String name, JsonNode node) {
    JsonNode value = nullable(node);
    if (value == null) {
      throw invalid(name);
    }
    return value;
  }

  @Nullable
  private static JsonNode nullable(JsonNode node) {
    return node.isNull() ? null : node;
  }

  private static String textOrFail(JsonNode node, String name) {
    if (node.isTextual()) {
      return node.asText();
    }
    throw invalid(name);
  }

  private static String enumOf(JsonNode node, String name, Set<String> allowed) {
    String text = textOrFail(node, name);
    if (allowed.contains(text)) {
      return text;
    }
    throw invalid(name);
  }

  private static int intOf(JsonNode node, String name, int min, int max) {
    if (node.isIntegralNumber()
        && node.canConvertToInt()
        && node.asInt() >= min
        && node.asInt() <= max) {
      return node.asInt();
    }
    throw invalid(name);
  }

  private static double positiveNumber(JsonNode node, String name) {
    if (node.isNumber() && Double.isFinite(node.asDouble()) && node.asDouble() > 0) {
      return node.asDouble();
    }
    throw invalid(name);
  }

  private static boolean booleanOf(JsonNode node, String name) {
    if (node.isBoolean()) {
      return node.asBoolean();
    }
    throw invalid(name);
  }

  private static String timeOf(JsonNode node, String name) {
    String text = textOrFail(node, name);
    if (TIME_PATTERN.matcher(text).matches() && parsesAsTime(text)) {
      return text;
    }
    throw invalid(name);
  }

  /** RFC3339 시각. 저장 정밀도에 맞춰 밀리초로 자른다. */
  private static Instant instantOf(JsonNode node, String name) {
    String text = textOrFail(node, name);
    try {
      return OffsetDateTime.parse(text).toInstant().truncatedTo(ChronoUnit.MILLIS);
    } catch (RuntimeException e) {
      throw invalid(name);
    }
  }

  private static boolean parsesAsTime(String text) {
    try {
      LocalTime.parse(text);
      return true;
    } catch (RuntimeException e) {
      return false;
    }
  }

  private static ValidationException invalid(String field) {
    return new ValidationException("프로필 값 형식이 맞지 않아요.", Map.of("field", field));
  }

  // Jackson 예외를 감싸지 않고 그대로 던진다.
  @SneakyThrows
  private String writeJson(Goal goal) {
    return objectMapper.writeValueAsString(goal);
  }

  @SneakyThrows
  private Goal readGoal(String json) {
    return objectMapper.readValue(json, Goal.class);
  }
}
