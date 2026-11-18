package com.learnrun.core.data.db

import androidx.room.Room
import androidx.room.migration.Migration
import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * T133: Room migration 테스트. 2는 온보딩, 3은 체크인, 4는 달리기 재개, 5는 스테이지 표, 6은 009 리포트 보조값 표, 7은 009 짧은 기록 전송 보류 표, 8은 010 AI 피드백 표, 9는 004 적용한 프로필 목표 열, 10은 009 기록 카드 표 추가다.
 * schemas/의 export JSON으로 옛 version DB를 만들고, 앱이 쓰는 builder로 다시 열어 Room schema 검증을 통과하는지 본다.
 *
 * version을 올릴 때:
 * 1. `LearnRunDatabase.version`을 올리고 빌드해서 schemas/에 새 JSON을 만든다(이전 JSON은 지우지 않는다).
 * 2. 수동 migration이면 [LearnRunMigrations.ALL]에 넣는다. 앱 builder와 이 테스트가 같은 목록을 쓴다.
 * 3. 아래 `migrate_1_to_2` 예시처럼 version별 테스트를 더한다: 이전 version으로 행을 넣고
 *    `runMigrationsAndValidate`로 올린 뒤 값이 그대로인지(outbox·미동기화 run 유실 0) 확인한다.
 */
@RunWith(AndroidJUnit4::class)
class LearnRunDatabaseMigrationTest {
    @get:Rule
    val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), LearnRunDatabase::class.java)

    @Test
    fun migrate23To24AddsJourneyContract() {
        helper.createDatabase(DB_NAME, 23).close()
        helper.runMigrationsAndValidate(DB_NAME, 24, true, *MIGRATIONS).use { db ->
            db.query("SELECT journey_id, journey_kind, stage_rule_version, max_continuous_distance_meters FROM runs").close()
            db.query("SELECT COUNT(*) FROM journeys").use { cursor ->
                cursor.moveToFirst()
                assertEquals(0, cursor.getInt(0))
            }
            db.query("SELECT COUNT(*) FROM run_fixed_time_distance_measurements").use { cursor ->
                cursor.moveToFirst()
                assertEquals(0, cursor.getInt(0))
            }
        }
    }

    @Test
    fun schema1OpensWithAppBuilder() {
        helper.createDatabase(DB_NAME, 1).use { db ->
            db.execSQL(
                "INSERT INTO users (id, provider, nickname, created_at, status, account_hint) " +
                    "VALUES ('u-1', 'GOOGLE', '러너', 1793588400000, 'ACTIVE', '0123456789abcdef')",
            )
        }

        // export된 schema 1과 현재 entity가 다르면 Room이 identity hash 검사에서 실패한다.
        helper.runMigrationsAndValidate(DB_NAME, 1, true, *MIGRATIONS).close()

        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val database =
            Room
                .databaseBuilder(context, LearnRunDatabase::class.java, DB_NAME)
                .addMigrations(*MIGRATIONS)
                .build()
        try {
            database.openHelper.readableDatabase.query("SELECT nickname, account_hint FROM users WHERE id = 'u-1'").use { cursor ->
                assertEquals(1, cursor.count)
                cursor.moveToFirst()
                assertEquals("러너", cursor.getString(0))
                assertEquals("0123456789abcdef", cursor.getString(1))
            }
        } finally {
            database.close()
        }
    }

    @Test
    fun migrate1To2KeepsRowsAndAddsOnboardingProgress() {
        helper.createDatabase(DB_NAME, 1).use { db ->
            db.execSQL(
                "INSERT INTO outbox (mutation_id, user_id, entity_id, kind, section, base_revision, local_revision, payload, " +
                    "state, attempts) VALUES ('m-1', 'u-1', 'u-1', 'PROFILE', 'patch', 0, 0, '{}', 'PENDING', 0)",
            )
        }

        // 002: onboarding_progress 표만 늘어난다(AutoMigration). 기존 outbox 행은 그대로다.
        helper.runMigrationsAndValidate(DB_NAME, 2, true, *MIGRATIONS).use { db ->
            db.query("SELECT payload FROM outbox WHERE mutation_id = 'm-1'").use { cursor ->
                assertEquals(1, cursor.count)
            }
            db.execSQL(
                "INSERT INTO onboarding_progress (user_id, last_saved_step, started_at) VALUES ('u-1', 'EXPERIENCE', 1793588400000)",
            )
            db.query("SELECT last_saved_step FROM onboarding_progress WHERE user_id = 'u-1'").use { cursor ->
                cursor.moveToFirst()
                assertEquals("EXPERIENCE", cursor.getString(0))
            }
        }
    }

    @Test
    fun migrate2To3KeepsRowsAndAddsPreRunTables() {
        helper.createDatabase(DB_NAME, 2).use { db ->
            db.execSQL(
                "INSERT INTO onboarding_progress (user_id, last_saved_step, started_at) " +
                    "VALUES ('u-1', 'EXPERIENCE', 1793588400000)",
            )
        }

        helper.runMigrationsAndValidate(DB_NAME, 3, true, *MIGRATIONS).use { db ->
            db.query("SELECT last_saved_step FROM onboarding_progress WHERE user_id = 'u-1'").use { cursor ->
                cursor.moveToFirst()
                assertEquals("EXPERIENCE", cursor.getString(0))
            }
            db.execSQL(
                "INSERT INTO prerun_drafts " +
                    "(user_id, draft_id, mode, pain_areas, created_at, updated_at) " +
                    "VALUES ('u-1', 'd-1', 'STAGE', '[]', 1793588400000, 1793588400000)",
            )
            db.execSQL(
                "INSERT INTO weather_cache " +
                    "(user_id, fetched_at, query_latitude, query_longitude, issued_at, hours) " +
                    "VALUES ('u-1', 1793588400000, 37.5, 127.0, 1793584800000, '[]')",
            )
        }
    }

    @Test
    fun migrate3To4KeepsRowsAndAddsRunSessions() {
        helper.createDatabase(DB_NAME, 3).use { db ->
            db.execSQL(
                "INSERT INTO prerun_drafts " +
                    "(user_id, draft_id, mode, pain_areas, created_at, updated_at) " +
                    "VALUES ('u-1', 'd-1', 'STAGE', '[]', 1793588400000, 1793588400000)",
            )
        }

        helper.runMigrationsAndValidate(DB_NAME, 4, true, *MIGRATIONS).use { db ->
            db.query("SELECT draft_id FROM prerun_drafts WHERE user_id = 'u-1'").use { cursor ->
                cursor.moveToFirst()
                assertEquals("d-1", cursor.getString(0))
            }
            db.query("SELECT COUNT(*) FROM run_sessions").use { cursor ->
                cursor.moveToFirst()
                assertEquals(0, cursor.getInt(0))
            }
        }
    }

    @Test
    fun migrate4To5KeepsRowsAndAddsStageTables() {
        helper.createDatabase(DB_NAME, 4).use { db ->
            db.execSQL(
                "INSERT INTO outbox (mutation_id, user_id, entity_id, kind, section, base_revision, local_revision, payload, " +
                    "state, attempts) VALUES ('m-4', 'u-1', 'u-1', 'PROFILE', 'patch', 0, 1, '{\"saved\":true}', 'PENDING', 2)",
            )
            db.execSQL(
                "INSERT INTO onboarding_progress (user_id, last_saved_step, started_at) VALUES ('u-1', 'EXPERIENCE', 1793588400000)",
            )
            db.execSQL(
                "INSERT INTO prerun_drafts (user_id, draft_id, mode, pain_areas, created_at, updated_at) " +
                    "VALUES ('u-1', 'd-1', 'STAGE', '[]', 1793588400000, 1793588400000)",
            )
        }

        helper.runMigrationsAndValidate(DB_NAME, 5, true, *MIGRATIONS).use { db ->
            db.query("SELECT payload, state, attempts FROM outbox WHERE mutation_id = 'm-4'").use { cursor ->
                assertEquals(1, cursor.count)
                cursor.moveToFirst()
                assertEquals("{\"saved\":true}", cursor.getString(0))
                assertEquals("PENDING", cursor.getString(1))
                assertEquals(2, cursor.getInt(2))
            }
            db.query("SELECT last_saved_step FROM onboarding_progress WHERE user_id = 'u-1'").use { cursor ->
                cursor.moveToFirst()
                assertEquals("EXPERIENCE", cursor.getString(0))
            }
            db.query("SELECT draft_id FROM prerun_drafts WHERE user_id = 'u-1'").use { cursor ->
                cursor.moveToFirst()
                assertEquals("d-1", cursor.getString(0))
            }
            listOf("stage_ladders", "weekly_run_guides", "weekly_run_guide_runs", "stage_rule_cursor").forEach { table ->
                db.query("SELECT COUNT(*) FROM $table").use { cursor ->
                    cursor.moveToFirst()
                    assertEquals(0, cursor.getInt(0))
                }
            }
        }
    }

    @Test
    fun migrate5To6KeepsRowsAndAddsReportDetails() {
        helper.createDatabase(DB_NAME, 5).use { db ->
            db.execSQL(
                "INSERT INTO outbox (mutation_id, user_id, entity_id, kind, section, base_revision, local_revision, payload, " +
                    "state, attempts) VALUES ('m-5', 'u-1', 'r-1', 'RUN', 'report', 0, 1, '{\"passed\":true}', 'PENDING', 0)",
            )
        }

        // 009: run_report_details 표만 늘어난다(AutoMigration). 기존 outbox 행은 그대로다.
        helper.runMigrationsAndValidate(DB_NAME, 6, true, *MIGRATIONS).use { db ->
            db.query("SELECT payload FROM outbox WHERE mutation_id = 'm-5'").use { cursor ->
                assertEquals(1, cursor.count)
                cursor.moveToFirst()
                assertEquals("{\"passed\":true}", cursor.getString(0))
            }
            db.query("SELECT COUNT(*) FROM run_report_details").use { cursor ->
                cursor.moveToFirst()
                assertEquals(0, cursor.getInt(0))
            }
        }
    }

    @Test
    fun migrate6To7KeepsRowsAndAddsUploadHolds() {
        helper.createDatabase(DB_NAME, 6).use { db ->
            db.execSQL(
                "INSERT INTO outbox (mutation_id, user_id, entity_id, kind, section, base_revision, local_revision, payload, " +
                    "state, attempts) VALUES ('m-6', 'u-1', 'r-1', 'RUN', 'tracking', 0, 1, '{\"endedAt\":1}', 'PENDING', 0)",
            )
        }

        // 009: run_upload_holds 표만 늘어난다(AutoMigration). 기존 outbox 행은 그대로이고 기존 기록을 소급해 보류하지 않는다.
        helper.runMigrationsAndValidate(DB_NAME, 7, true, *MIGRATIONS).use { db ->
            db.query("SELECT payload FROM outbox WHERE mutation_id = 'm-6'").use { cursor ->
                assertEquals(1, cursor.count)
                cursor.moveToFirst()
                assertEquals("{\"endedAt\":1}", cursor.getString(0))
            }
            db.query("SELECT COUNT(*) FROM run_upload_holds").use { cursor ->
                cursor.moveToFirst()
                assertEquals(0, cursor.getInt(0))
            }
        }
    }

    @Test
    fun migrate7To8KeepsRowsAndAddsFeedbackTables() {
        helper.createDatabase(DB_NAME, 7).use { db ->
            db.execSQL(
                "INSERT INTO outbox (mutation_id, user_id, entity_id, kind, section, base_revision, local_revision, payload, " +
                    "state, attempts) VALUES ('m-7', 'u-1', 'r-1', 'RUN', 'report', 0, 1, '{\"passed\":true}', 'PENDING', 0)",
            )
        }

        // 010: feedback_results·feedback_reactions 표만 늘어난다(AutoMigration). 기존 outbox 행은 그대로다.
        helper.runMigrationsAndValidate(DB_NAME, 8, true, *MIGRATIONS).use { db ->
            db.query("SELECT payload FROM outbox WHERE mutation_id = 'm-7'").use { cursor ->
                assertEquals(1, cursor.count)
                cursor.moveToFirst()
                assertEquals("{\"passed\":true}", cursor.getString(0))
            }
            db.query("SELECT (SELECT COUNT(*) FROM feedback_results) + (SELECT COUNT(*) FROM feedback_reactions)").use { cursor ->
                cursor.moveToFirst()
                assertEquals(0, cursor.getInt(0))
            }
        }
    }

    @Test
    fun migrate8To9KeepsLegacyLadderAndAddsNullableBasis() {
        helper.createDatabase(DB_NAME, 8).use { db ->
            db.execSQL(
                """
                INSERT INTO stage_ladders (id, user_id, axis, source, ladder_reservation_id, basis_measurement_id,
                    first_stage_number, first_stage_goal_axis, first_stage_goal_duration_ms,
                    first_pace_range_fast_sec_per_km, first_pace_range_slow_sec_per_km, max_stage_number,
                    rule_version, created_at, applied_at, revision, updated_at)
                VALUES ('legacy', 'u-1', 'DURATION', 'FIRST_ASSESSMENT', 'reservation', 'measurement',
                    1, 'DURATION', 1200000, 345, 375, 30, 'stage-1.0.0', 1, 1, 7, 1)
                """.trimIndent(),
            )
        }
        helper.runMigrationsAndValidate(DB_NAME, 9, true, *MIGRATIONS).use { db ->
            db.query("SELECT first_stage_goal_duration_ms, revision, profile_change_id, applied_profile_axis FROM stage_ladders").use {
                it.moveToFirst()
                assertEquals(1200000L, it.getLong(0))
                assertEquals(7L, it.getLong(1))
                assertEquals(true, it.isNull(2))
                assertEquals(true, it.isNull(3))
            }
        }
    }

    @Test
    fun migrate9To10KeepsRowsAndAddsRecordCards() {
        helper.createDatabase(DB_NAME, 9).use { db ->
            db.execSQL(
                "INSERT INTO outbox (mutation_id, user_id, entity_id, kind, section, base_revision, local_revision, payload, " +
                    "state, attempts) VALUES ('m-9', 'u-1', 'r-1', 'RUN', 'report', 0, 1, '{\"passed\":true}', 'PENDING', 0)",
            )
        }

        // 009: record_cards 표만 늘어난다(AutoMigration). 기존 outbox 행은 그대로다.
        helper.runMigrationsAndValidate(DB_NAME, 10, true, *MIGRATIONS).use { db ->
            db.query("SELECT payload FROM outbox WHERE mutation_id = 'm-9'").use { cursor ->
                assertEquals(1, cursor.count)
                cursor.moveToFirst()
                assertEquals("{\"passed\":true}", cursor.getString(0))
            }
            db.query("SELECT COUNT(*) FROM record_cards").use { cursor ->
                cursor.moveToFirst()
                assertEquals(0, cursor.getInt(0))
            }
        }
    }

    @Test
    fun migrate21To22TurnsIntervalRunsIntoMaintenanceAndDropsIntervalData() {
        helper.createDatabase(DB_NAME, 21).use { db -> IntervalRemovalFixture.insertVersion21(db) }

        // 007 인터벌 제거: 인터벌 표·runs.intervals_present를 지우고 저장된 인터벌은 기록 유지로 남긴다. XP 금액은 그대로다.
        helper.runMigrationsAndValidate(DB_NAME, 22, true, *MIGRATIONS).use { db ->
            IntervalRemovalFixture.assertVersion22(db)
        }
    }

    @Test
    fun migrate22To23DropsAutoPauseColumnsAndTurnsAutoPausesIntoManual() {
        helper.createDatabase(DB_NAME, 22).use { db -> AutoPauseRemovalFixture.insertVersion22(db) }

        // 자동 일시정지 제거: 프로필·시작 조건·세션의 열을 지우고 저장된 AUTO 일시정지는 시간을 그대로 둔 MANUAL로 남긴다.
        helper.runMigrationsAndValidate(DB_NAME, 23, true, *MIGRATIONS).use { db ->
            AutoPauseRemovalFixture.assertVersion23(db)
        }
    }

    private companion object {
        const val DB_NAME = "migration-test.db"

        // 앱 builder(`UserDatabaseProvider`)와 같은 수동 migration 목록.
        val MIGRATIONS: Array<Migration> = LearnRunMigrations.ALL
    }
}
