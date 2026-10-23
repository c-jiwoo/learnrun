package com.learnrun.core.data.engagement.room

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.learnrun.core.domain.engagement.ReminderBlockedReason
import com.learnrun.core.domain.engagement.ReminderOutcome
import com.learnrun.core.domain.engagement.StreakWeekState
import com.learnrun.core.domain.engagement.StreakWeekSyncState
import com.learnrun.core.domain.engagement.XpAwardSource
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.stage.RunKindOfDay
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * 012 XP 적립 기록(012 data-model 1절). run 1:0..1이고 run 행이 지워져도 남는다(FR-003)라 run FK를 걸지 않는다.
 * [lines]는 `[{reason, amount}]` JSON TEXT다. 서버 행을 받기 전에는 [revision]·[updatedAt]이 null이다.
 */
@Entity(
    tableName = "xp_awards",
    indices = [Index(value = ["user_id", "run_id"], unique = true), Index(value = ["user_id", "belonging_week"])],
)
data class XpAwardEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "user_id") val userId: String,
    @ColumnInfo(name = "run_id") val runId: String,
    @ColumnInfo(name = "run_kind") val runKind: RunKind,
    val lines: String,
    val amount: Int,
    @ColumnInfo(name = "belonging_week") val belongingWeek: LocalDate,
    @ColumnInfo(name = "rule_version") val ruleVersion: String,
    @ColumnInfo(name = "earned_at") val earnedAt: Instant,
    val source: XpAwardSource,
    val revision: Long?,
    @ColumnInfo(name = "updated_at") val updatedAt: Instant?,
)

/** 012 주 결과(012 data-model 2절). PK는 (userId, weekStart). */
@Entity(tableName = "streak_weeks", primaryKeys = ["user_id", "week_start"])
data class StreakWeekEntity(
    @ColumnInfo(name = "user_id") val userId: String,
    @ColumnInfo(name = "week_start") val weekStart: LocalDate,
    @ColumnInfo(name = "weekly_frequency") val weeklyFrequency: Int,
    @ColumnInfo(name = "completed_count") val completedCount: Int,
    val success: Boolean?,
    val state: StreakWeekState,
    @ColumnInfo(name = "zone_id") val zoneId: ZoneId,
    @ColumnInfo(name = "closes_at") val closesAt: Instant,
    @ColumnInfo(name = "evaluated_at") val evaluatedAt: Instant?,
    @ColumnInfo(name = "sync_state") val syncState: StreakWeekSyncState,
    val revision: Long?,
)

/** 012 연속 기록 상태(012 data-model 3절). goal_card_shown_week는 Room 전용이다(research R17). */
@Entity(tableName = "streak_state")
data class StreakStateEntity(
    @PrimaryKey @ColumnInfo(name = "user_id") val userId: String,
    @ColumnInfo(name = "current_streak") val currentStreak: Int,
    @ColumnInfo(name = "best_streak") val bestStreak: Int,
    @ColumnInfo(name = "last_evaluated_week") val lastEvaluatedWeek: LocalDate?,
    @ColumnInfo(name = "last_success_week") val lastSuccessWeek: LocalDate?,
    @ColumnInfo(name = "this_week_start") val thisWeekStart: LocalDate,
    @ColumnInfo(name = "this_week_completed") val thisWeekCompleted: Int,
    @ColumnInfo(name = "this_week_frequency") val thisWeekFrequency: Int?,
    @ColumnInfo(name = "goal_card_shown_week") val goalCardShownWeek: LocalDate?,
    @ColumnInfo(name = "computed_at") val computedAt: Instant,
    // 서버 best와 아직 맞추지 않았으면 true.
    @ColumnInfo(name = "best_pending") val bestPending: Boolean,
)

/**
 * 012 알림 설정(012 data-model 4절). 시간·요일은 001 user_profiles에 있고 여기에는 켜짐·알림 기기만 둔다.
 * [pendingMutationId]가 있으면 서버에 아직 보내지 않은 저장이다.
 */
@Entity(tableName = "notification_settings")
data class NotificationSettingsEntity(
    @PrimaryKey @ColumnInfo(name = "user_id") val userId: String,
    val enabled: Boolean,
    @ColumnInfo(name = "notification_device_id") val notificationDeviceId: String?,
    @ColumnInfo(name = "last_sent_on") val lastSentOn: LocalDate?,
    val revision: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Instant?,
    @ColumnInfo(name = "pending_mutation_id") val pendingMutationId: String?,
)

/** 012 이 기기의 예약 상태(012 data-model 5절). Room 전용. */
@Entity(tableName = "reminder_schedule")
data class ReminderScheduleEntity(
    @PrimaryKey @ColumnInfo(name = "user_id") val userId: String,
    @ColumnInfo(name = "scheduled_for") val scheduledFor: Instant?,
    @ColumnInfo(name = "zone_id") val zoneId: ZoneId,
    val exact: Boolean,
    @ColumnInfo(name = "next_display_at") val nextDisplayAt: Instant?,
    @ColumnInfo(name = "blocked_reason") val blockedReason: ReminderBlockedReason?,
)

/** 012 발송 기록(012 data-model 6절). 알람이 울릴 때마다 한 행이고 같은 날 여러 행이 있을 수 있다. */
@Entity(tableName = "reminder_logs", primaryKeys = ["user_id", "device_id", "local_date", "fired_at"])
data class ReminderLogEntity(
    @ColumnInfo(name = "user_id") val userId: String,
    @ColumnInfo(name = "device_id") val deviceId: String,
    @ColumnInfo(name = "local_date") val localDate: LocalDate,
    @ColumnInfo(name = "scheduled_for") val scheduledFor: Instant,
    @ColumnInfo(name = "fired_at") val firedAt: Instant,
    @ColumnInfo(name = "posted_at") val postedAt: Instant?,
    val outcome: ReminderOutcome,
    @ColumnInfo(name = "run_kind_shown") val runKindShown: RunKindOfDay?,
    @ColumnInfo(name = "lookback_included") val lookbackIncluded: Boolean,
    val exact: Boolean,
    val synced: Boolean,
)

/** 012 run이 이 기기 Room에 처음 들어온 시각(012 data-model 8절, research R5). 서버로 보내지 않는다. */
@Entity(tableName = "run_arrivals")
data class RunArrivalEntity(
    @PrimaryKey @ColumnInfo(name = "run_id") val runId: String,
    @ColumnInfo(name = "first_seen_at") val firstSeenAt: Instant,
)
