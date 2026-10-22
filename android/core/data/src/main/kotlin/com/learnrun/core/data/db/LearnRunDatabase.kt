package com.learnrun.core.data.db

import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import com.learnrun.core.data.db.dao.ConsentRecordDao
import com.learnrun.core.data.db.dao.GoalChangeReservationDao
import com.learnrun.core.data.db.dao.OutboxDao
import com.learnrun.core.data.db.dao.PermissionStateDao
import com.learnrun.core.data.db.dao.RunDao
import com.learnrun.core.data.db.dao.StageDao
import com.learnrun.core.data.db.dao.SyncCursorDao
import com.learnrun.core.data.db.dao.UserDao
import com.learnrun.core.data.db.dao.UserProfileDao
import com.learnrun.core.data.db.entity.ConsentRecordEntity
import com.learnrun.core.data.db.entity.GoalChangeReservationEntity
import com.learnrun.core.data.db.entity.LadderReplacementHistoryEntity
import com.learnrun.core.data.db.entity.LadderReservationEntity
import com.learnrun.core.data.db.entity.MeasurementResultEntity
import com.learnrun.core.data.db.entity.OutboxEntity
import com.learnrun.core.data.db.entity.PermissionStateEntity
import com.learnrun.core.data.db.entity.StageStateEntity
import com.learnrun.core.data.db.entity.SyncCursorEntity
import com.learnrun.core.data.db.entity.UserEntity
import com.learnrun.core.data.db.entity.UserProfileEntity
import com.learnrun.core.data.db.entity.run.CheckInEntity
import com.learnrun.core.data.db.entity.run.RunCadenceSampleEntity
import com.learnrun.core.data.db.entity.run.RunCalorieEstimateEntity
import com.learnrun.core.data.db.entity.run.RunElevationProfileEntity
import com.learnrun.core.data.db.entity.run.RunEntity
import com.learnrun.core.data.db.entity.run.RunFatigueEvaluationEntity
import com.learnrun.core.data.db.entity.run.RunHeartRateSampleEntity
import com.learnrun.core.data.db.entity.run.RunIntervalAdjustmentEntity
import com.learnrun.core.data.db.entity.run.RunIntervalEntity
import com.learnrun.core.data.db.entity.run.RunIntervalSummaryEntity
import com.learnrun.core.data.db.entity.run.RunPauseEntity
import com.learnrun.core.data.db.entity.run.RunRoutePointEntity
import com.learnrun.core.data.db.entity.run.RunSegmentEntity
import com.learnrun.core.data.db.entity.run.RunSignalEntity
import com.learnrun.core.data.db.entity.run.RunSplitEntity
import com.learnrun.core.data.db.entity.run.RunTargetDistanceMeasurementEntity
import com.learnrun.core.data.db.entity.run.RunVoiceLogEntity
import com.learnrun.core.data.db.entity.run.RunWeatherEntity
import com.learnrun.core.data.engagement.room.NotificationSettingsDao
import com.learnrun.core.data.engagement.room.NotificationSettingsEntity
import com.learnrun.core.data.engagement.room.ReminderDao
import com.learnrun.core.data.engagement.room.ReminderLogEntity
import com.learnrun.core.data.engagement.room.ReminderScheduleEntity
import com.learnrun.core.data.engagement.room.RunArrivalDao
import com.learnrun.core.data.engagement.room.RunArrivalEntity
import com.learnrun.core.data.engagement.room.StreakDao
import com.learnrun.core.data.engagement.room.StreakStateEntity
import com.learnrun.core.data.engagement.room.StreakWeekEntity
import com.learnrun.core.data.engagement.room.XpAwardDao
import com.learnrun.core.data.engagement.room.XpAwardEntity
import com.learnrun.core.data.feedback.FeedbackDao
import com.learnrun.core.data.feedback.FeedbackEntity
import com.learnrun.core.data.feedback.FeedbackReactionEntity
import com.learnrun.core.data.onboarding.OnboardingProgressDao
import com.learnrun.core.data.onboarding.OnboardingProgressEntity
import com.learnrun.core.data.prerun.room.PreRunDraftDao
import com.learnrun.core.data.prerun.room.PreRunDraftEntity
import com.learnrun.core.data.prerun.room.WeatherCacheDao
import com.learnrun.core.data.prerun.room.WeatherCacheEntity
import com.learnrun.core.data.report.RecordCardDao
import com.learnrun.core.data.report.RecordCardEntity
import com.learnrun.core.data.report.RunReportDetailDao
import com.learnrun.core.data.report.RunReportDetailEntity
import com.learnrun.core.data.report.RunUploadHoldDao
import com.learnrun.core.data.report.RunUploadHoldEntity
import com.learnrun.core.data.stage.room.StageLadderDao
import com.learnrun.core.data.stage.room.StageLadderEntity
import com.learnrun.core.data.stage.room.StageRuleCursorDao
import com.learnrun.core.data.stage.room.StageRuleCursorEntity
import com.learnrun.core.data.stage.room.WeeklyRunGuideDao
import com.learnrun.core.data.stage.room.WeeklyRunGuideEntity
import com.learnrun.core.data.stage.room.WeeklyRunGuideRunEntity
import com.learnrun.core.data.tracking.RunSessionDao
import com.learnrun.core.data.tracking.RunSessionEntity

/**
 * 계정별 Room DB. 출시 전이라 계약 1.1.0을 포함한 schema 1로 시작한다(data-model 머리말).
 * 이후 표·열을 바꾸면 version을 올리고 schemas/에 export된 이전 schema로 migration 테스트를 한다.
 * - 2: 002 onboarding_progress 표 추가(표만 늘어 AutoMigration).
 * - 3: 005 prerun_drafts, weather_cache 로컬 전용 표 추가(PRE_RUN_MIGRATION_2_3).
 * - 4: 006 진행 중 달리기 재개 표 run_sessions 추가(표만 늘어 AutoMigration).
 * - 5: 004 사다리·주간 안내·인정 run·평가 cursor 표 추가(수동 4→5 migration).
 * - 6: 009 기기 보조값 run_report_details 표 추가(표만 늘어 AutoMigration).
 * - 7: 009 짧은 기록 전송 보류 run_upload_holds 표 추가(표만 늘어 AutoMigration).
 * - 8: 010 AI 피드백 feedback_results·feedback_reactions 표 추가(표만 늘어 AutoMigration).
 * - 9: 004 즉시 프로필 변경 근거와 적용한 프로필 목표 추가(수동 8→9 migration).
 * - 10: 009 기록 카드 record_cards 표 추가(표만 늘어 AutoMigration).
 * - 11: 012 xp_awards·streak_weeks·streak_state·notification_settings·reminder_schedule·reminder_logs·run_arrivals 표 추가(표만 늘어 AutoMigration).
 */
@Database(
    version = 11,
    exportSchema = true,
    autoMigrations = [
        AutoMigration(from = 1, to = 2),
        AutoMigration(from = 3, to = 4),
        AutoMigration(from = 5, to = 6),
        AutoMigration(from = 6, to = 7),
        AutoMigration(from = 7, to = 8),
        AutoMigration(from = 9, to = 10),
        AutoMigration(from = 10, to = 11),
    ],
    entities = [
        UserEntity::class,
        UserProfileEntity::class,
        GoalChangeReservationEntity::class,
        StageStateEntity::class,
        MeasurementResultEntity::class,
        LadderReservationEntity::class,
        LadderReplacementHistoryEntity::class,
        ConsentRecordEntity::class,
        PermissionStateEntity::class,
        RunEntity::class,
        CheckInEntity::class,
        RunRoutePointEntity::class,
        RunSplitEntity::class,
        RunCadenceSampleEntity::class,
        RunHeartRateSampleEntity::class,
        RunPauseEntity::class,
        RunWeatherEntity::class,
        RunSegmentEntity::class,
        RunSignalEntity::class,
        RunVoiceLogEntity::class,
        RunIntervalEntity::class,
        RunCalorieEstimateEntity::class,
        RunTargetDistanceMeasurementEntity::class,
        RunIntervalSummaryEntity::class,
        RunIntervalAdjustmentEntity::class,
        RunFatigueEvaluationEntity::class,
        RunElevationProfileEntity::class,
        RunSessionEntity::class,
        OutboxEntity::class,
        SyncCursorEntity::class,
        OnboardingProgressEntity::class,
        StageLadderEntity::class,
        WeeklyRunGuideEntity::class,
        WeeklyRunGuideRunEntity::class,
        StageRuleCursorEntity::class,
        PreRunDraftEntity::class,
        WeatherCacheEntity::class,
        RunReportDetailEntity::class,
        RunUploadHoldEntity::class,
        FeedbackEntity::class,
        FeedbackReactionEntity::class,
        RecordCardEntity::class,
        XpAwardEntity::class,
        StreakWeekEntity::class,
        StreakStateEntity::class,
        NotificationSettingsEntity::class,
        ReminderScheduleEntity::class,
        ReminderLogEntity::class,
        RunArrivalEntity::class,
    ],
)
@TypeConverters(Converters::class)
abstract class LearnRunDatabase : RoomDatabase() {
    abstract fun userDao(): UserDao

    abstract fun userProfileDao(): UserProfileDao

    abstract fun goalChangeReservationDao(): GoalChangeReservationDao

    abstract fun stageDao(): StageDao

    abstract fun consentRecordDao(): ConsentRecordDao

    abstract fun permissionStateDao(): PermissionStateDao

    abstract fun runDao(): RunDao

    abstract fun outboxDao(): OutboxDao

    abstract fun syncCursorDao(): SyncCursorDao

    abstract fun onboardingProgressDao(): OnboardingProgressDao

    abstract fun stageLadderDao(): StageLadderDao

    abstract fun weeklyRunGuideDao(): WeeklyRunGuideDao

    abstract fun stageRuleCursorDao(): StageRuleCursorDao

    abstract fun runSessionDao(): RunSessionDao

    abstract fun preRunDraftDao(): PreRunDraftDao

    abstract fun weatherCacheDao(): WeatherCacheDao

    abstract fun runReportDetailDao(): RunReportDetailDao

    abstract fun runUploadHoldDao(): RunUploadHoldDao

    abstract fun feedbackDao(): FeedbackDao

    abstract fun recordCardDao(): RecordCardDao

    abstract fun xpAwardDao(): XpAwardDao

    abstract fun streakDao(): StreakDao

    abstract fun notificationSettingsDao(): NotificationSettingsDao

    abstract fun reminderDao(): ReminderDao

    abstract fun runArrivalDao(): RunArrivalDao
}
