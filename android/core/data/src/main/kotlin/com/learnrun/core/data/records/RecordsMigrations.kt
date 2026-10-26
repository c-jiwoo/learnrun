package com.learnrun.core.data.records

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

object RecordsMigrations {
    val MIGRATION_12_13: Migration =
        object : Migration(12, 13) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `run_completion_origins` (
                        `run_id` TEXT NOT NULL, `origin` TEXT NOT NULL,
                        PRIMARY KEY(`run_id`),
                        FOREIGN KEY(`run_id`) REFERENCES `runs`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `run_result_views` (
                        `run_id` TEXT NOT NULL, `first_viewed_at` INTEGER NOT NULL, `origin` TEXT NOT NULL,
                        PRIMARY KEY(`run_id`),
                        FOREIGN KEY(`run_id`) REFERENCES `runs`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent(),
                )
            }
        }

    val MIGRATION_11_12: Migration =
        object : Migration(11, 12) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `weight_records` (
                        `id` TEXT NOT NULL, `user_id` TEXT NOT NULL,
                        `measured_at` INTEGER NOT NULL, `zone_id` TEXT NOT NULL, `local_date` TEXT NOT NULL,
                        `weight_kg` REAL NOT NULL, `source` TEXT NOT NULL, `entry_point` TEXT,
                        `external_record_id` TEXT, `created_at` INTEGER NOT NULL,
                        `revision` INTEGER, `updated_at` INTEGER, `change_seq` INTEGER,
                        `sync_state` TEXT NOT NULL, PRIMARY KEY(`id`)
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_weight_records_user_id_source_external_record_id` " +
                        "ON `weight_records` (`user_id`, `source`, `external_record_id`)",
                )
            }
        }

    /** 원본 기록·outbox는 유지하고 조회 view와 다시 만들 수 있는 케이던스 캐시만 추가한다. */
    val MIGRATION_10_11: Migration =
        object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `run_cadence_summaries` (
                        `run_id` TEXT NOT NULL,
                        `avg_spm` REAL NOT NULL,
                        `valid_ms` INTEGER NOT NULL,
                        `tracking_revision` INTEGER NOT NULL,
                        `tracking_local_revision` INTEGER NOT NULL,
                        PRIMARY KEY(`run_id`),
                        FOREIGN KEY(`run_id`) REFERENCES `runs`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent(),
                )
                db.execSQL("CREATE VIEW `completed_records` AS $COMPLETED_RECORDS_QUERY")
                // runs(user_id, started_at)는 schema 1부터 있다. 역방향 탐색에 같은 인덱스를 쓴다.
            }
        }
}
