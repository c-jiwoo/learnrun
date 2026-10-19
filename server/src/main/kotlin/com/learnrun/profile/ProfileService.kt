package com.learnrun.profile

import com.fasterxml.jackson.core.JsonProcessingException
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.databind.node.ObjectNode
import com.learnrun.auth.AgePolicy
import com.learnrun.auth.Nicknames
import com.learnrun.shared.error.BusinessRuleException
import com.learnrun.shared.error.ValidationException
import com.learnrun.shared.model.Axis
import com.learnrun.shared.model.Goal
import com.learnrun.shared.sync.ChangeEntityType
import com.learnrun.shared.sync.ChangeLogService
import com.learnrun.shared.sync.MutationLedger
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.sql.ResultSet
import java.time.Clock
import java.time.Instant
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.UUID

/** openapi ProfileFields. 응답에는 nullable 필드도 모두 넣는다(Profile.fields required). */
data class ProfileFields(
    val nickname: String,
    val experience: String?,
    val continuousRunAnswerMinutes: Int?,
    val axis: Axis?,
    val targetDistanceMeters: Double?,
    val goal: Goal?,
    val weeklyFrequency: Int?,
    val currentWeightKg: Double?,
    val birthYear: Int?,
    val defaultRunMode: String,
    val defaultPhonePosition: String?,
    val autoPause: Boolean,
    val notificationTime: String?,
    val notificationDays: List<Int>,
    val friendNotificationPublic: Boolean,
)

data class Profile(
    val userId: UUID,
    val fields: ProfileFields,
    val watchConnected: Boolean,
    val revision: Long,
    val updatedAt: Instant,
)

data class UserView(
    val id: UUID,
    val provider: String,
    val nickname: String,
    val createdAt: Instant,
    val deletionRequestedAt: Instant?,
    val status: String,
)

data class ProfileView(
    val user: UserView,
    val profile: Profile,
)

/** openapi ProfilePatch. 생략과 명시적 null을 구분하려고 fields는 JSON 그대로 받는다. */
data class ProfilePatchRequest(
    val mutationId: UUID,
    val fields: ObjectNode,
)

/**
 * `GET·PATCH /me/profile`(data-model 2절).
 * - 필드별 last-write: 서버가 받은 순서대로 적용한다. 생략은 유지, nullable 필드의 명시적 null은 삭제다.
 * - 온보딩(weeklyFrequency 저장) 뒤 축·목표·목표 거리·주간 빈도는 GoalChange 예약으로만 바꾼다(422 RESERVATION_REQUIRED).
 * - 같은 mutationId 재전송은 MutationLedger가 원래 응답을 돌려준다.
 */
@Service
class ProfileService(
    private val jdbc: JdbcTemplate,
    private val objectMapper: ObjectMapper,
    private val ledger: MutationLedger,
    private val changeLog: ChangeLogService,
    private val clock: Clock,
) {
    @Transactional(readOnly = true)
    fun get(userId: UUID): ProfileView = load(userId)

    @Transactional
    fun patch(
        userId: UUID,
        request: ProfilePatchRequest,
    ): ProfileView {
        val changes = parse(request.fields)
        return ledger
            .execute(userId, request.mutationId, SCOPE, request, ProfileView::class.java) {
                apply(userId, changes)
            }.response
    }

    private fun apply(
        userId: UUID,
        changes: Map<String, Any?>,
    ): ProfileView {
        val current = load(userId).profile.fields
        if (current.weeklyFrequency != null) {
            RESERVED_FIELDS.firstOrNull { it in changes }?.let {
                throw BusinessRuleException(
                    RESERVATION_REQUIRED,
                    "목표와 주간 빈도는 다음 주 월요일부터 바뀌도록 예약해 주세요.",
                    mapOf("field" to it),
                )
            }
        }
        val merged = merge(current, changes)
        validate(merged)
        val now = clock.instant().truncatedTo(ChronoUnit.MILLIS).atOffset(ZoneOffset.UTC)
        val revision =
            jdbc.queryForObject(
                """
                UPDATE user_profiles SET
                    experience = ?, continuous_run_answer_minutes = ?, axis = ?, target_distance_meters = ?,
                    goal = CAST(? AS jsonb), weekly_frequency = ?, current_weight_kg = ?, birth_year = ?,
                    default_run_mode = ?, default_phone_position = ?, auto_pause = ?, notification_time = ?,
                    notification_days = CAST(? AS smallint[]), friend_notification_public = ?,
                    revision = revision + 1, updated_at = ?
                WHERE user_id = ?
                RETURNING revision
                """.trimIndent(),
                Long::class.java,
                merged.experience,
                merged.continuousRunAnswerMinutes,
                merged.axis?.name,
                merged.targetDistanceMeters,
                merged.goal?.let { objectMapper.writeValueAsString(it) },
                merged.weeklyFrequency,
                merged.currentWeightKg?.toBigDecimal(),
                merged.birthYear,
                merged.defaultRunMode,
                merged.defaultPhonePosition,
                merged.autoPause,
                merged.notificationTime?.let { LocalTime.parse(it) },
                merged.notificationDays.joinToString(",", "{", "}"),
                merged.friendNotificationPublic,
                now,
                userId,
            )!!
        if ("nickname" in changes) jdbc.update("UPDATE users SET nickname = ? WHERE id = ?", merged.nickname, userId)
        changeLog.append(userId, ChangeEntityType.PROFILE, userId, revision, now.toInstant())
        return load(userId)
    }

    private fun load(userId: UUID): ProfileView =
        jdbc
            .query(
                """
                SELECT u.id, u.nickname, u.created_at, u.deletion_requested_at, u.status, p.*
                FROM users u JOIN user_profiles p ON p.user_id = u.id
                WHERE u.id = ?
                """.trimIndent(),
                { rs, _ -> view(rs) },
                userId,
            ).firstOrNull() ?: error("profile not found")

    private fun view(rs: ResultSet): ProfileView {
        val nickname = rs.getString("nickname")
        val user =
            UserView(
                id = rs.getObject("id", UUID::class.java),
                provider = "GOOGLE",
                nickname = nickname,
                createdAt = rs.getObject("created_at", OffsetDateTime::class.java).toInstant(),
                deletionRequestedAt = rs.getObject("deletion_requested_at", OffsetDateTime::class.java)?.toInstant(),
                status = rs.getString("status"),
            )
        val days = (rs.getArray("notification_days").array as Array<*>).map { (it as Number).toInt() }.sorted()
        val fields =
            ProfileFields(
                nickname = nickname,
                experience = rs.getString("experience"),
                continuousRunAnswerMinutes = rs.getObject("continuous_run_answer_minutes") as Int?,
                axis = rs.getString("axis")?.let { Axis.valueOf(it) },
                targetDistanceMeters = rs.getObject("target_distance_meters") as Double?,
                goal = rs.getString("goal")?.let { objectMapper.readValue(it, Goal::class.java) },
                weeklyFrequency = rs.getObject("weekly_frequency") as Int?,
                currentWeightKg = rs.getBigDecimal("current_weight_kg")?.toDouble(),
                birthYear = rs.getObject("birth_year") as Int?,
                defaultRunMode = rs.getString("default_run_mode"),
                defaultPhonePosition = rs.getString("default_phone_position"),
                autoPause = rs.getBoolean("auto_pause"),
                notificationTime = rs.getObject("notification_time", LocalTime::class.java)?.format(TIME_FORMAT),
                notificationDays = days,
                friendNotificationPublic = rs.getBoolean("friend_notification_public"),
            )
        val profile =
            Profile(
                userId = user.id,
                fields = fields,
                watchConnected = rs.getBoolean("watch_connected"),
                revision = rs.getLong("revision"),
                updatedAt = rs.getObject("updated_at", OffsetDateTime::class.java).toInstant(),
            )
        return ProfileView(user, profile)
    }

    /** 전달된 필드만 꺼낸다. 값이 null이면 삭제 의도로 남긴다. */
    private fun parse(fields: ObjectNode): Map<String, Any?> {
        if (fields.isEmpty) throw ValidationException("바꿀 필드를 하나 이상 보내 주세요.", mapOf("field" to "fields"))
        return fields.properties().associate { (name, node) ->
            val value =
                when (name) {
                    "nickname" -> Nicknames.normalize(required(name, node).textOrFail(name))
                    "experience" -> node.nullable()?.enumOf(name, EXPERIENCES)
                    "continuousRunAnswerMinutes" -> node.nullable()?.intOf(name, 0..Int.MAX_VALUE)
                    "axis" -> node.nullable()?.enumOf(name, Axis.entries.map { it.name })?.let { Axis.valueOf(it) }
                    "targetDistanceMeters" -> node.nullable()?.positiveNumber(name)
                    "goal" -> node.nullable()?.let { goal(it) }
                    "weeklyFrequency" -> node.nullable()?.intOf(name, WEEKLY_FREQUENCY)
                    "currentWeightKg" -> node.nullable()?.positiveNumber(name)
                    "birthYear" -> node.nullable()?.intOf(name, 1..clock.instant().atZone(AgePolicy.ZONE).year)
                    "defaultRunMode" -> required(name, node).enumOf(name, RUN_MODES)
                    "defaultPhonePosition" -> node.nullable()?.enumOf(name, PHONE_POSITIONS)
                    "autoPause", "friendNotificationPublic" -> required(name, node).booleanOf(name)
                    "notificationTime" -> node.nullable()?.timeOf(name)
                    "notificationDays" -> days(required(name, node))
                    else -> throw ValidationException("알 수 없는 프로필 필드예요.", mapOf("field" to name))
                }
            name to value
        }
    }

    private fun merge(
        current: ProfileFields,
        changes: Map<String, Any?>,
    ): ProfileFields {
        fun <T> pick(
            name: String,
            old: T,
        ): T {
            @Suppress("UNCHECKED_CAST")
            return if (name in changes) changes[name] as T else old
        }
        return ProfileFields(
            nickname = pick("nickname", current.nickname),
            experience = pick("experience", current.experience),
            continuousRunAnswerMinutes = pick("continuousRunAnswerMinutes", current.continuousRunAnswerMinutes),
            axis = pick("axis", current.axis),
            targetDistanceMeters = pick("targetDistanceMeters", current.targetDistanceMeters),
            goal = pick("goal", current.goal),
            weeklyFrequency = pick("weeklyFrequency", current.weeklyFrequency),
            currentWeightKg = pick("currentWeightKg", current.currentWeightKg),
            birthYear = pick("birthYear", current.birthYear),
            defaultRunMode = pick("defaultRunMode", current.defaultRunMode),
            defaultPhonePosition = pick("defaultPhonePosition", current.defaultPhonePosition),
            autoPause = pick("autoPause", current.autoPause),
            notificationTime = pick("notificationTime", current.notificationTime),
            notificationDays = pick("notificationDays", current.notificationDays),
            friendNotificationPublic = pick("friendNotificationPublic", current.friendNotificationPublic),
        )
    }

    /** 합친 결과의 필드 간 규칙(data-model 2절). Android UserProfile.validate와 같은 규칙이다. */
    private fun validate(fields: ProfileFields) {
        val issues = mutableListOf<String>()
        if (fields.axis == Axis.RECORD && fields.targetDistanceMeters == null) issues += "targetDistanceMeters"
        fields.goal?.let { goal ->
            if (goal.axis != fields.axis) issues += "goal.axis"
            if (fields.axis == Axis.RECORD && goal.distanceMeters != fields.targetDistanceMeters) issues += "goal.distanceMeters"
        }
        if (fields.notificationTime != null && fields.notificationDays.isEmpty()) issues += "notificationDays"
        if (fields.notificationDays.isNotEmpty() && fields.notificationTime == null) issues += "notificationTime"
        if (issues.isNotEmpty()) throw ValidationException("프로필 값이 서로 맞지 않아요.", mapOf("fields" to issues))
    }

    private fun goal(node: JsonNode): Goal {
        val goal =
            try {
                objectMapper.treeToValue(node, Goal::class.java)
            } catch (e: JsonProcessingException) {
                throw invalid("goal")
            }
        if (goal.violations().isNotEmpty()) throw invalid("goal")
        return goal
    }

    private fun days(node: JsonNode): List<Int> {
        if (!node.isArray) throw invalid("notificationDays")
        val days = node.map { it.intOf("notificationDays", 1..7) }
        if (days.toSet().size != days.size) throw invalid("notificationDays")
        return days.sorted()
    }

    private fun required(
        name: String,
        node: JsonNode,
    ): JsonNode = node.nullable() ?: throw invalid(name)

    private fun JsonNode.nullable(): JsonNode? = takeUnless { it.isNull }

    private fun JsonNode.textOrFail(name: String): String = if (isTextual) asText() else throw invalid(name)

    private fun JsonNode.enumOf(
        name: String,
        allowed: Collection<String>,
    ): String = textOrFail(name).takeIf { it in allowed } ?: throw invalid(name)

    private fun JsonNode.intOf(
        name: String,
        range: IntRange,
    ): Int = if (isIntegralNumber && canConvertToInt() && asInt() in range) asInt() else throw invalid(name)

    private fun JsonNode.positiveNumber(name: String): Double =
        if (isNumber && asDouble().isFinite() && asDouble() > 0) asDouble() else throw invalid(name)

    private fun JsonNode.booleanOf(name: String): Boolean = if (isBoolean) asBoolean() else throw invalid(name)

    private fun JsonNode.timeOf(name: String): String =
        textOrFail(name).takeIf { TIME_PATTERN.matches(it) && runCatching { LocalTime.parse(it) }.isSuccess } ?: throw invalid(name)

    private fun invalid(field: String) = ValidationException("프로필 값 형식이 맞지 않아요.", mapOf("field" to field))

    companion object {
        const val SCOPE = "profile:patch"
        const val RESERVATION_REQUIRED = "RESERVATION_REQUIRED"
        private val RESERVED_FIELDS = listOf("axis", "goal", "targetDistanceMeters", "weeklyFrequency")
        private val EXPERIENCES = setOf("NEW", "PAST", "CURRENT")
        private val RUN_MODES = setOf("PHONE", "PHONE_WATCH", "WATCH")
        private val PHONE_POSITIONS = setOf("POCKET", "ARMBAND", "HAND")
        private val WEEKLY_FREQUENCY = 2..5
        private val TIME_PATTERN = Regex("""^\d{2}:\d{2}:\d{2}$""")
        private val TIME_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm:ss")
    }
}
