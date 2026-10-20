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
import com.learnrun.core.data.onboarding.OnboardingProgressDao
import com.learnrun.core.data.onboarding.OnboardingProgressEntity
import com.learnrun.core.data.stage.room.StageLadderDao
import com.learnrun.core.data.stage.room.StageLadderEntity
import com.learnrun.core.data.stage.room.StageRuleCursorDao
import com.learnrun.core.data.stage.room.StageRuleCursorEntity
import com.learnrun.core.data.stage.room.WeeklyRunGuideDao
import com.learnrun.core.data.stage.room.WeeklyRunGuideEntity
import com.learnrun.core.data.stage.room.WeeklyRunGuideRunEntity

/**
 * 계정별 Room DB. 출시 전이라 계약 1.1.0을 포함한 schema 1로 시작한다(data-model 머리말).
 * 이후 표·열을 바꾸면 version을 올리고 schemas/에 export된 이전 schema로 migration 테스트를 한다.
 * - 2: 002 onboarding_progress 표 추가(표만 늘어 AutoMigration).
 * - 3: 004 사다리·주간 안내·인정 run·평가 cursor 표 추가(수동 2→3 migration).
 */
@Database(
    version = 3,
    exportSchema = true,
    autoMigrations = [AutoMigration(from = 1, to = 2)],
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
        OutboxEntity::class,
        SyncCursorEntity::class,
        OnboardingProgressEntity::class,
        StageLadderEntity::class,
        WeeklyRunGuideEntity::class,
        WeeklyRunGuideRunEntity::class,
        StageRuleCursorEntity::class,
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
}
