package com.learnrun.core.data.db

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.learnrun.core.data.prerun.room.PRE_RUN_MIGRATION_2_3
import com.learnrun.core.data.records.RecordsMigrations
import com.learnrun.core.data.stage.room.StageMigrations

/**
 * 앱 builder가 붙이는 수동 migration 목록. 나머지 version 사이는 [LearnRunDatabase]의 AutoMigration이 맡는다.
 * 수동 migration을 더하면 여기에만 넣는다. `UserDatabaseProvider`와 migration 테스트가 이 목록을 같이 쓴다.
 */
object LearnRunMigrations {
    /** 여정 계약과 004·006·009의 보조 열을 한 번에 더한다. 이전 기록은 다시 계산하지 않는다. */
    val MIGRATION_23_24: Migration =
        object : Migration(23, 24) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS journeys (
                        id TEXT NOT NULL PRIMARY KEY, user_id TEXT NOT NULL, kind TEXT NOT NULL, axis TEXT NOT NULL,
                        fixed_goal_axis TEXT NOT NULL, fixed_goal_duration_ms INTEGER, fixed_goal_distance_meters REAL,
                        fixed_goal_target_time_ms INTEGER, fixed_goal_target_weight_kg REAL, fixed_goal_period_weeks INTEGER,
                        final_goal_axis TEXT NOT NULL, final_goal_duration_ms INTEGER, final_goal_distance_meters REAL,
                        final_goal_target_time_ms INTEGER, final_goal_target_weight_kg REAL, final_goal_period_weeks INTEGER,
                        ladder_id TEXT NOT NULL, stage_count INTEGER NOT NULL, start_basis TEXT NOT NULL, start_basis_id TEXT,
                        started_at INTEGER NOT NULL, ended_at INTEGER, end_reason TEXT
                    )
                    """.trimIndent(),
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_journeys_user_id_ended_at ON journeys(user_id, ended_at)")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS run_fixed_time_distance_measurements (
                        run_id TEXT NOT NULL PRIMARY KEY, fixed_duration_ms INTEGER NOT NULL, distance_meters REAL NOT NULL,
                        reached_at INTEGER NOT NULL, calculated_at INTEGER NOT NULL, rule_version TEXT NOT NULL,
                        FOREIGN KEY(run_id) REFERENCES runs(id) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent(),
                )
                addColumns(db, "stage_states", "journey_id TEXT", "journey_kind TEXT")
                addColumns(db, "measurement_results", "stage_rule_version TEXT")
                addColumns(db, "ladder_reservations", "applied_journey_id TEXT", "journey_kind TEXT")
                addColumns(
                    db,
                    "ladder_replacement_history",
                    "previous_journey_id TEXT",
                    "new_journey_id TEXT",
                    "new_journey_kind TEXT",
                    "reference_measurement_id TEXT",
                )
                addColumns(
                    db,
                    "runs",
                    "journey_id TEXT",
                    "journey_kind TEXT",
                    "stage_rule_version TEXT",
                    "max_continuous_distance_meters REAL",
                    "recommendation_level_guidance_kind TEXT",
                    "recommendation_level_guidance_stage_number INTEGER",
                )
                addColumns(
                    db,
                    "stage_ladders",
                    "journey_id TEXT",
                    "journey_index INTEGER",
                    "kind TEXT",
                    "fixed_duration_ms INTEGER",
                    "final_target_distance_meters REAL",
                    "final_target_record_ms INTEGER",
                    "journey_goal_axis TEXT",
                    "journey_goal_duration_ms INTEGER",
                    "journey_goal_distance_meters REAL",
                    "journey_goal_target_time_ms INTEGER",
                    "journey_goal_target_weight_kg REAL",
                    "journey_goal_period_weeks INTEGER",
                    "intermediate_goal INTEGER",
                    "previous_ladder_id TEXT",
                    "start_vdot REAL",
                    "first_gap REAL",
                )
                addColumns(db, "run_sessions", "current_continuous_distance_meters REAL", "max_continuous_distance_meters REAL")
                addColumns(db, "run_report_details", "level_basis_kind TEXT", "level_basis_value REAL")
            }
        }

    private fun addColumns(
        db: SupportSQLiteDatabase,
        table: String,
        vararg columns: String,
    ) {
        columns.forEach { db.execSQL("ALTER TABLE $table ADD COLUMN $it") }
    }

    val ALL: Array<Migration> =
        arrayOf(
            PRE_RUN_MIGRATION_2_3,
            StageMigrations.MIGRATION_4_5,
            StageMigrations.MIGRATION_8_9,
            RecordsMigrations.MIGRATION_10_11,
            RecordsMigrations.MIGRATION_11_12,
            RecordsMigrations.MIGRATION_12_13,
            StageMigrations.MIGRATION_18_19,
            MIGRATION_23_24,
        )
}
