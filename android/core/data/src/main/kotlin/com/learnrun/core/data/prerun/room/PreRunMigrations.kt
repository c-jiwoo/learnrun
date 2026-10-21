package com.learnrun.core.data.prerun.room

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/** 005의 서버 미동기화 준비 초안·날씨 캐시 표를 추가한다. */
val PRE_RUN_MIGRATION_2_3: Migration =
    object : Migration(2, 3) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `prerun_drafts` (
                    `user_id` TEXT NOT NULL,
                    `draft_id` TEXT NOT NULL,
                    `mode` TEXT NOT NULL,
                    `assessment_type` TEXT,
                    `selection_kind` TEXT,
                    `selection_lower_stage` INTEGER,
                    `pain` INTEGER,
                    `pain_areas` TEXT NOT NULL,
                    `fatigue` INTEGER,
                    `check_in_completed_at` INTEGER,
                    `run_mode` TEXT,
                    `phone_position` TEXT,
                    `pain_notice_shown_at` INTEGER,
                    `wind_notice_shown_at` INTEGER,
                    `gps_jump_notice_shown_at` INTEGER,
                    `created_at` INTEGER NOT NULL,
                    `updated_at` INTEGER NOT NULL,
                    PRIMARY KEY(`user_id`)
                )
                """.trimIndent(),
            )
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `weather_cache` (
                    `user_id` TEXT NOT NULL,
                    `fetched_at` INTEGER NOT NULL,
                    `query_latitude` REAL NOT NULL,
                    `query_longitude` REAL NOT NULL,
                    `issued_at` INTEGER NOT NULL,
                    `hours` TEXT NOT NULL,
                    PRIMARY KEY(`user_id`)
                )
                """.trimIndent(),
            )
        }
    }
