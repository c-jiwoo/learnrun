package com.learnrun.core.data.db

import android.database.SQLException
import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import com.learnrun.core.data.db.dao.ConsentRecordDao
import com.learnrun.core.data.db.dao.GoalChangeReservationDao
import com.learnrun.core.data.db.dao.JourneyDao
import com.learnrun.core.data.db.dao.OutboxDao
import com.learnrun.core.data.db.dao.PermissionStateDao
import com.learnrun.core.data.db.dao.RunCompletionOriginDao
import com.learnrun.core.data.db.dao.RunDao
import com.learnrun.core.data.db.dao.StageDao
import com.learnrun.core.data.db.dao.SyncCursorDao
import com.learnrun.core.data.db.dao.UserDao
import com.learnrun.core.data.db.dao.UserProfileDao
import com.learnrun.core.data.db.entity.ConsentRecordEntity
import com.learnrun.core.data.db.entity.GoalChangeReservationEntity
import com.learnrun.core.data.db.entity.JourneyEntity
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
import com.learnrun.core.data.db.entity.run.RunCompletionOriginEntity
import com.learnrun.core.data.db.entity.run.RunElevationProfileEntity
import com.learnrun.core.data.db.entity.run.RunEntity
import com.learnrun.core.data.db.entity.run.RunFatigueEvaluationEntity
import com.learnrun.core.data.db.entity.run.RunFixedTimeDistanceMeasurementEntity
import com.learnrun.core.data.db.entity.run.RunHeartRateSampleEntity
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
import com.learnrun.core.data.records.CompletedRecordView
import com.learnrun.core.data.records.CompletedRecordsDao
import com.learnrun.core.data.records.DistanceMilestoneDao
import com.learnrun.core.data.records.DistanceMilestoneEntity
import com.learnrun.core.data.records.MilestoneCompletionEntity
import com.learnrun.core.data.records.RecordsDao
import com.learnrun.core.data.records.RunCadenceSummaryDao
import com.learnrun.core.data.records.RunCadenceSummaryEntity
import com.learnrun.core.data.records.RunResultViewDao
import com.learnrun.core.data.records.RunResultViewEntity
import com.learnrun.core.data.records.WeightRecordDao
import com.learnrun.core.data.records.WeightRecordEntity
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
import com.learnrun.core.data.weeklyreport.WeeklyReportDao
import com.learnrun.core.data.weeklyreport.WeeklyReportEntity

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
 * - 11: 011 완료 기록 view·케이던스 요약 캐시 추가(수동 10→11 migration).
 * - 12: 011 체중 기록 원본 추가(수동 11→12 migration).
 * - 13: 011 최초 결과 열람·완료 출처 표 추가(수동 12→13 migration).
 * - 14: 012 xp_awards·streak_weeks·streak_state·notification_settings·reminder_schedule·reminder_logs·run_arrivals 표 추가(표만 늘어 AutoMigration).
 * - 15: 014 user_profiles에 friend_notification_receive(기본 1)·friend_share_prompted_at 열과
 *   친구 캐시 friend_code·friends·friend_requests·friend_blocks·friend_sync_state 표 추가(AutoMigration).
 * - 16: 011 거리 이정표·완료 처리 표시 추가(표만 늘어 AutoMigration).
 * - 17: 011 주간 체중 안내 소비 표시 추가(표만 늘어 AutoMigration).
 * - 18: 001 1.3.0 user_profiles에 height_cm·sex 열 추가(nullable 열만 늘어 AutoMigration).
 * - 19: 004 판정보다 먼저 보내 거절된 주간 안내 outbox 행 정리(표는 그대로, 수동 18→19 migration).
 * - 20: 005 prerun_drafts에 홈에서 고른 기록 도전 단계 selection_challenge_target 열 추가(nullable 열만 늘어 AutoMigration).
 * - 21: 018 feedback_results에 format_version(기본 SENTENCES_V1)·sections 열, user_profiles에
 *   weekly_report_notification_receive(기본 1) 열, 주간 리포트 weekly_reports 표 추가(AutoMigration).
 * - 22: 007 인터벌 러닝 제거. 인터벌 표·runs.intervals_present 열을 지우고 저장된 인터벌을 기록 유지로 바꾼다(AutoMigration + [IntervalRemovalMigrationSpec]).
 * - 23: 자동 일시정지 제거. user_profiles.auto_pause·runs.auto_pause·run_sessions.auto_pause_enabled 열을 지우고 저장된 AUTO 일시정지를 MANUAL로 바꾼다(AutoMigration + [AutoPauseRemovalMigrationSpec]).
 * - 25: 018 US7 feedback_results에 recommendation_reason·recommendation_basis_kind·recommendation_basis_reasons 열 추가
 *   (nullable 열만 늘어 AutoMigration).
 * - 26: 018 T120 feedback_results에 결과 수준 안내 이유의 안내 단계 recommendation_basis_level_stage 열 추가(nullable, AutoMigration).
 * - 27: 018 T131 feedback_results에 첫 측정 배치 요약 표시 placement 열 추가(기본 0, AutoMigration).
 * - 28: 014 친구 기능 제거. 친구 캐시 표와 user_profiles의 친구 알림 열을 지운다(AutoMigration + [FriendsRemovalMigrationSpec]).
 * - 29: 019 FR-019 users에 본인 프로필 사진 주소 avatar_url 열 추가(nullable 열만 늘어 AutoMigration).
 * - 30: 011 주간 감량 속도 안내 제거. weight_pace_notices 표를 지운다(AutoMigration + [WeightPaceNoticeRemovalMigrationSpec]).
 * - 31: 002 온보딩 맞춤 질문 제거. user_profiles.continuous_run_answer_minutes·onboarding_progress.run_answer_choice 열을 지우고
 *   RUN_ANSWER까지 저장한 진행 상태를 EXPERIENCE로 바꾼다(AutoMigration + [RunAnswerRemovalMigrationSpec]).
 * - 32: 001 프로필 워치 연결 이력 제거. user_profiles.watch_connected 열을 지운다(AutoMigration + [WatchConnectedRemovalMigrationSpec]).
 * - 33: 006 맞바람 구간 저장 제거. run_segments의 heading_degrees·headwind_mps·announced 열과 HEADWIND 행을 지운다
 *   (AutoMigration + [HeadwindSegmentRemovalMigrationSpec]).
 */
@Database(
    version = 33,
    exportSchema = true,
    views = [CompletedRecordView::class],
    autoMigrations = [
        AutoMigration(from = 1, to = 2),
        AutoMigration(from = 3, to = 4),
        AutoMigration(from = 5, to = 6),
        AutoMigration(from = 6, to = 7),
        AutoMigration(from = 7, to = 8),
        AutoMigration(from = 9, to = 10),
        AutoMigration(from = 13, to = 14),
        AutoMigration(from = 14, to = 15),
        AutoMigration(from = 15, to = 16),
        AutoMigration(from = 16, to = 17),
        AutoMigration(from = 17, to = 18),
        AutoMigration(from = 19, to = 20),
        AutoMigration(from = 20, to = 21),
        AutoMigration(from = 21, to = 22, spec = IntervalRemovalMigrationSpec::class),
        AutoMigration(from = 22, to = 23, spec = AutoPauseRemovalMigrationSpec::class),
        AutoMigration(from = 24, to = 25),
        AutoMigration(from = 25, to = 26),
        AutoMigration(from = 26, to = 27),
        AutoMigration(from = 27, to = 28, spec = FriendsRemovalMigrationSpec::class),
        AutoMigration(from = 28, to = 29),
        AutoMigration(from = 29, to = 30, spec = WeightPaceNoticeRemovalMigrationSpec::class),
        AutoMigration(from = 30, to = 31, spec = RunAnswerRemovalMigrationSpec::class),
        AutoMigration(from = 31, to = 32, spec = WatchConnectedRemovalMigrationSpec::class),
        AutoMigration(from = 32, to = 33, spec = HeadwindSegmentRemovalMigrationSpec::class),
    ],
    entities = [
        UserEntity::class,
        UserProfileEntity::class,
        GoalChangeReservationEntity::class,
        StageStateEntity::class,
        JourneyEntity::class,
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
        RunCalorieEstimateEntity::class,
        RunTargetDistanceMeasurementEntity::class,
        RunFixedTimeDistanceMeasurementEntity::class,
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
        RunCadenceSummaryEntity::class,
        WeightRecordEntity::class,
        RunResultViewEntity::class,
        RunCompletionOriginEntity::class,
        XpAwardEntity::class,
        StreakWeekEntity::class,
        StreakStateEntity::class,
        NotificationSettingsEntity::class,
        ReminderScheduleEntity::class,
        ReminderLogEntity::class,
        RunArrivalEntity::class,
        DistanceMilestoneEntity::class,
        MilestoneCompletionEntity::class,
        WeeklyReportEntity::class,
    ],
)
@TypeConverters(Converters::class)
abstract class LearnRunDatabase : RoomDatabase() {
    abstract fun journeyDao(): JourneyDao

    @Volatile
    private var closeRequested = false

    /**
     * 닫혔거나 [close]가 불린 DB인지. 계정 전환 때 닫은 이전 DB의 관찰 오류를 가를 때 쓴다.
     * in-memory Room은 close 뒤 남은 쿼리(롤백 등)가 DB를 다시 열 수 있어 [isOpen]만으로는 판단이 흔들린다.
     */
    val isClosedOrClosing: Boolean get() = closeRequested || !isOpen

    override fun close() {
        closeRequested = true
        super.close()
    }

    abstract fun distanceMilestoneDao(): DistanceMilestoneDao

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

    abstract fun weeklyReportDao(): WeeklyReportDao

    abstract fun recordCardDao(): RecordCardDao

    abstract fun completedRecordsDao(): CompletedRecordsDao

    abstract fun runCadenceSummaryDao(): RunCadenceSummaryDao

    abstract fun weightRecordDao(): WeightRecordDao

    abstract fun runResultViewDao(): RunResultViewDao

    abstract fun runCompletionOriginDao(): RunCompletionOriginDao

    abstract fun recordsDao(): RecordsDao

    abstract fun xpAwardDao(): XpAwardDao

    abstract fun streakDao(): StreakDao

    abstract fun notificationSettingsDao(): NotificationSettingsDao

    abstract fun reminderDao(): ReminderDao

    abstract fun runArrivalDao(): RunArrivalDao
}

/** 닫힌 DB에 닿은 쿼리가 끝나는 예외인지. 시점에 따라 IllegalStateException이나 SQLException(SQLiteException 포함)이다. */
internal fun Throwable.isClosedDatabaseError(): Boolean = this is IllegalStateException || this is SQLException
