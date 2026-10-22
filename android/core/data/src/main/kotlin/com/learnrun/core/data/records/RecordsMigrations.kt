package com.learnrun.core.data.records

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

object RecordsMigrations {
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
