package com.learnrun.core.data.db.entity

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.learnrun.core.domain.model.AuthProvider
import com.learnrun.core.domain.model.Experience
import com.learnrun.core.domain.model.GoalChangeField
import com.learnrun.core.domain.model.GoalChangeStatus
import com.learnrun.core.domain.model.GrantState
import com.learnrun.core.domain.model.LocationPermission
import com.learnrun.core.domain.model.PhonePosition
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.Sex
import com.learnrun.core.domain.model.UserStatus
import com.learnrun.core.domain.model.consent.ConsentKind
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** 현재 계정 캐시(data-model 1절). providerSubject·나이 확인 증거는 서버만 보관한다. */
@Entity(tableName = "users")
data class UserEntity(
    @PrimaryKey @ColumnInfo(name = "id") val id: String,
    @ColumnInfo(name = "provider") val provider: AuthProvider,
    @ColumnInfo(name = "nickname") val nickname: String,
    @ColumnInfo(name = "created_at") val createdAt: Instant,
    @ColumnInfo(name = "deletion_requested_at") val deletionRequestedAt: Instant?,
    @ColumnInfo(name = "status") val status: UserStatus,
    @ColumnInfo(name = "purge_at") val purgeAt: Instant?,
    // 1.1.0. 지금은 읽는 곳이 없고 하위 호환을 위해 둔다(001 data-model 1절).
    @ColumnInfo(name = "account_hint") val accountHint: String?,
    // 001 1.8.0(019 FR-019, Room 28). 본인 프로필 사진 주소. 사진이 없으면 null.
    @ColumnInfo(name = "avatar_url") val avatarUrl: String? = null,
)

/** data-model 2절. revision·updated_at은 서버가 발급한 값이며 받기 전에는 null이다. */
@Entity(tableName = "user_profiles")
data class UserProfileEntity(
    @PrimaryKey @ColumnInfo(name = "user_id") val userId: String,
    @ColumnInfo(name = "experience") val experience: Experience?,
    @ColumnInfo(name = "continuous_run_answer_minutes") val continuousRunAnswerMinutes: Int?,
    @ColumnInfo(name = "axis") val axis: com.learnrun.core.domain.model.Axis?,
    @ColumnInfo(name = "target_distance_meters") val targetDistanceMeters: Double?,
    @Embedded(prefix = "goal_") val goal: GoalColumns?,
    @ColumnInfo(name = "weekly_frequency") val weeklyFrequency: Int?,
    @ColumnInfo(name = "current_weight_kg") val currentWeightKg: Double?,
    @ColumnInfo(name = "birth_year") val birthYear: Int?,
    @ColumnInfo(name = "default_run_mode") val defaultRunMode: RunMode,
    // 1.1.0부터 nullable.
    @ColumnInfo(name = "default_phone_position") val defaultPhonePosition: PhonePosition?,
    @ColumnInfo(name = "notification_time") val notificationTime: LocalTime?,
    @ColumnInfo(name = "notification_days") val notificationDays: Set<Int>,
    @ColumnInfo(name = "watch_connected") val watchConnected: Boolean,
    @ColumnInfo(name = "friend_notification_public") val friendNotificationPublic: Boolean,
    // 1.2.0(014). DB version 15에서 추가했다.
    @ColumnInfo(name = "friend_notification_receive", defaultValue = "1") val friendNotificationReceive: Boolean,
    @ColumnInfo(name = "friend_share_prompted_at") val friendSharePromptedAt: Instant?,
    // 1.3.0. DB version 18에서 추가했다.
    @ColumnInfo(name = "height_cm") val heightCm: Double? = null,
    @ColumnInfo(name = "sex") val sex: Sex? = null,
    // 1.5.0(018 주간 리포트 알림 받기). DB version 21에서 추가했다. 서버와 같이 기본은 켜짐이다.
    @ColumnInfo(name = "weekly_report_notification_receive", defaultValue = "1") val weeklyReportNotificationReceive: Boolean = true,
    @ColumnInfo(name = "revision") val revision: Long?,
    @ColumnInfo(name = "updated_at") val updatedAt: Instant?,
)

/** data-model 3절. 이전·새 값은 field에 맞는 Axis/Goal/Int를 openapi GoalChange 값과 같은 JSON으로 둔다. */
@Entity(
    tableName = "goal_change_reservations",
    indices = [Index(value = ["user_id", "status"])],
)
data class GoalChangeReservationEntity(
    @PrimaryKey @ColumnInfo(name = "id") val id: String,
    @ColumnInfo(name = "user_id") val userId: String,
    @ColumnInfo(name = "field") val field: GoalChangeField,
    @ColumnInfo(name = "previous_value") val previousValue: String,
    @ColumnInfo(name = "new_value") val newValue: String,
    @ColumnInfo(name = "changed_at") val changedAt: Instant,
    @ColumnInfo(name = "effective_on") val effectiveOn: LocalDate,
    @ColumnInfo(name = "zone_id") val zoneId: ZoneId,
    @ColumnInfo(name = "status") val status: GoalChangeStatus,
    @ColumnInfo(name = "applied_at") val appliedAt: Instant?,
    @ColumnInfo(name = "cancelled_at") val cancelledAt: Instant?,
)

/** data-model 14절. 재동의는 새 행이다. */
@Entity(
    tableName = "consent_records",
    indices = [Index(value = ["user_id", "kind"])],
)
data class ConsentRecordEntity(
    @PrimaryKey @ColumnInfo(name = "id") val id: String,
    @ColumnInfo(name = "user_id") val userId: String,
    @ColumnInfo(name = "kind") val kind: ConsentKind,
    @ColumnInfo(name = "text_version") val textVersion: String,
    @ColumnInfo(name = "agreed_at") val agreedAt: Instant,
    @ColumnInfo(name = "withdrawn_at") val withdrawnAt: Instant?,
    @ColumnInfo(name = "withdrawal_observed_at") val withdrawalObservedAt: Instant?,
    @ColumnInfo(name = "server_received_at") val serverReceivedAt: Instant,
)

/** data-model 13절. 기기별 값이라 서버로 보내지 않는다. */
@Entity(tableName = "permission_states")
data class PermissionStateEntity(
    @PrimaryKey @ColumnInfo(name = "device_id") val deviceId: String,
    @ColumnInfo(name = "location") val location: LocationPermission,
    @ColumnInfo(name = "activity") val activity: GrantState,
    @ColumnInfo(name = "notification") val notification: GrantState,
    @ColumnInfo(name = "battery_guide_seen") val batteryGuideSeen: Boolean,
    @ColumnInfo(name = "location_can_request") val locationCanRequest: Boolean,
    @ColumnInfo(name = "activity_applicable") val activityApplicable: Boolean,
    @ColumnInfo(name = "notification_applicable") val notificationApplicable: Boolean,
    @ColumnInfo(name = "observed_at") val observedAt: Instant,
)
