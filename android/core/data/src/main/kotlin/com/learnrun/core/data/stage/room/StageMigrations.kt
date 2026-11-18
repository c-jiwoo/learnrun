package com.learnrun.core.data.stage.room

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

object StageMigrations {
    /**
     * S15P31E104-405 수정 전에는 주간 안내가 인정한 run의 판정보다 먼저 가서 서버가 영구 거절했고, 그 행이 CONFLICT로 남아
     * 같은 주의 새 안내 행을 막았다. 그 행만 한 번 지워 다음 동기화에서 현재 안내로 다시 만들어 보내게 한다.
     * 정말 규칙에 맞지 않는 안내면 다시 거절돼 CONFLICT로 남는다.
     */
    val MIGRATION_18_19: Migration =
        object : Migration(18, 19) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "DELETE FROM `outbox` WHERE `section` = 'stage-guide' AND `state` = 'CONFLICT' " +
                        "AND `last_error` = 'REJECTED:STAGE_RULE_VIOLATION'",
                )
            }
        }

    /** 기존 행은 근거 예약으로 복구하기 전까지 미확인(null)으로 둔다. */
    val MIGRATION_8_9: Migration =
        object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `stage_ladders` ADD COLUMN `profile_change_id` TEXT")
                db.execSQL("ALTER TABLE `ladder_replacement_history` ADD COLUMN `profile_change_id` TEXT")
                listOf(
                    "axis" to "TEXT",
                    "goal_axis" to "TEXT",
                    "goal_duration_ms" to "INTEGER",
                    "goal_distance_meters" to "REAL",
                    "goal_target_time_ms" to "INTEGER",
                    "goal_target_weight_kg" to "REAL",
                    "goal_period_weeks" to "INTEGER",
                    "target_distance_meters" to "REAL",
                ).forEach { (name, type) ->
                    db.execSQL("ALTER TABLE `stage_ladders` ADD COLUMN `applied_profile_$name` $type")
                }
            }
        }

    /** 004 표만 추가한다. 기존 상태·기록·outbox는 바꾸거나 사다리로 역산하지 않는다. */
    val MIGRATION_4_5: Migration =
        object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `stage_ladders` (
                        `id` TEXT NOT NULL,
                        `user_id` TEXT NOT NULL,
                        `axis` TEXT NOT NULL,
                        `target_distance_meters` REAL,
                        `source` TEXT NOT NULL,
                        `ladder_reservation_id` TEXT,
                        `goal_change_reservation_id` TEXT,
                        `basis_run_id` TEXT,
                        `basis_measurement_id` TEXT,
                        `first_stage_number` INTEGER NOT NULL,
                        `first_stage_goal_axis` TEXT NOT NULL,
                        `first_stage_goal_duration_ms` INTEGER,
                        `first_stage_goal_distance_meters` REAL,
                        `first_stage_goal_target_time_ms` INTEGER,
                        `first_stage_goal_target_weight_kg` REAL,
                        `first_stage_goal_period_weeks` INTEGER,
                        `first_pace_range_fast_sec_per_km` REAL NOT NULL,
                        `first_pace_range_slow_sec_per_km` REAL NOT NULL,
                        `max_stage_number` INTEGER NOT NULL,
                        `rule_version` TEXT NOT NULL,
                        `created_at` INTEGER NOT NULL,
                        `applied_at` INTEGER NOT NULL,
                        `revision` INTEGER NOT NULL,
                        `updated_at` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_stage_ladders_user_id_applied_at` ON `stage_ladders` (`user_id`, `applied_at`)",
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `weekly_run_guides` (
                        `user_id` TEXT NOT NULL,
                        `week_start` TEXT NOT NULL,
                        `zone_id` TEXT NOT NULL,
                        `weekly_frequency` INTEGER NOT NULL,
                        `axis` TEXT NOT NULL,
                        `slot_kinds` TEXT NOT NULL,
                        `lower_stage_suggested_at` INTEGER,
                        `created_at` INTEGER NOT NULL,
                        `revision` INTEGER NOT NULL,
                        `updated_at` INTEGER NOT NULL,
                        PRIMARY KEY(`user_id`, `week_start`)
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `weekly_run_guide_runs` (
                        `user_id` TEXT NOT NULL,
                        `week_start` TEXT NOT NULL,
                        `run_id` TEXT NOT NULL,
                        PRIMARY KEY(`user_id`, `week_start`, `run_id`),
                        FOREIGN KEY(`user_id`, `week_start`) REFERENCES `weekly_run_guides`(`user_id`, `week_start`)
                            ON UPDATE NO ACTION ON DELETE NO ACTION
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `stage_rule_cursor` (
                        `user_id` TEXT NOT NULL,
                        `last_evaluated_at` INTEGER NOT NULL,
                        `last_evaluated_week` TEXT NOT NULL,
                        `zone_id` TEXT NOT NULL,
                        PRIMARY KEY(`user_id`)
                    )
                    """.trimIndent(),
                )
            }
        }
}
