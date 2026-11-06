package com.learnrun.core.data.records

import android.content.Context
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.learnrun.core.data.db.LearnRunDatabase
import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.prerun.room.PRE_RUN_MIGRATION_2_3
import com.learnrun.core.data.stage.room.StageMigrations
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.records.ManualWeightInput
import com.learnrun.core.domain.records.WeightEntryPoint
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WeightPaceNoticeMigrationTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun `WEIGHT_NOTICE_MIGRATION_16_17 preserves all existing account data across reopen`() =
        runTest {
            val userId = Id(UUID.randomUUID())
            val provider = migrationProvider()
            val schema = JSONObject(File("schemas/com.learnrun.core.data.db.LearnRunDatabase/16.json").readText()).getJSONObject("database")
            val tables =
                schema
                    .getJSONArray("entities")
                    .let { rows ->
                        (0 until rows.length()).map { rows.getJSONObject(it).getString("tableName") }
                    }.filter { it !in REMOVED_TABLES }
            val columns = oldColumns(schema)
            try {
                val before =
                    oldDatabase(UserDatabaseProvider.fileName(userId), schema).use { helper ->
                        val old = helper.writableDatabase
                        seed(old, userId.toString())
                        old.execSQL(
                            """
                            INSERT INTO user_profiles (user_id, default_run_mode, auto_pause, notification_days,
                                watch_connected, friend_notification_public, friend_notification_receive, friend_share_prompted_at)
                            VALUES (?, 'PHONE', 1, '[]', 0, 1, 0, 1792368000000)
                            """.trimIndent(),
                            arrayOf(userId.toString()),
                        )
                        old.execSQL(
                            "INSERT INTO friends (peer_id, nickname, since) VALUES ('old-friend', 'runner', 1792368000000)",
                        )
                        old.execSQL(
                            "INSERT INTO friend_sync_state (id, last_synced_at, friend_limit) VALUES (1, 1792368000001, 50)",
                        )
                        old.execSQL("INSERT INTO run_result_views VALUES ('old-run', 1792368000000, 'RECORD_DETAIL')")
                        old.execSQL("INSERT INTO run_completion_origins VALUES ('old-run', 'LOCAL_FINISH')")
                        old.execSQL(
                            """
                            INSERT INTO weight_records (id, user_id, measured_at, zone_id, local_date, weight_kg,
                                source, entry_point, created_at, sync_state)
                            VALUES ('old-weight', ?, 1792368000000, 'Asia/Seoul', '2026-10-19', 70.2,
                                'MANUAL', 'RECORDS', 1792368000000, 'PENDING')
                            """.trimIndent(),
                            arrayOf(userId.toString()),
                        )
                        old.execSQL(
                            "INSERT INTO distance_milestones (id, user_id, target_key, catalog_version, run_id, cumulative_before_meters, cumulative_after_meters, reached_at, celebrated_at, sync_state) VALUES ('old-milestone', ?, 'EIFFEL_TOWER', 'draft-2026-10-19', 'old-run', 0, 3200, 1792368000000, 1792368000000, 'PENDING')",
                            arrayOf(userId.toString()),
                        )
                        old.execSQL("INSERT INTO milestone_completions VALUES ('old-run')")
                        snapshot(old, tables, columns)
                    }
                val db = provider.open(userId)
                assertEquals(24, db.openHelper.writableDatabase.version)
                assertEquals(before, snapshot(db.openHelper.readableDatabase, tables, columns))
                assertTrue(snapshot(db.openHelper.readableDatabase, listOf("weight_pace_notices")).values.single().isEmpty())
                db.weightPaceNoticeDao().insert(
                    WeightPaceNoticeEntity(
                        userId.toString(),
                        java.time.LocalDate.of(2026, 10, 19),
                        java.time.Instant.ofEpochMilli(1792368000000),
                        1.5,
                    ),
                )
                provider.lock()
                assertEquals(before, snapshot(provider.open(userId).openHelper.writableDatabase, tables, columns))
                assertTrue(
                    provider
                        .require()
                        .weightPaceNoticeDao()
                        .observeShown(userId.toString(), java.time.LocalDate.of(2026, 10, 19))
                        .first(),
                )
            } finally {
                provider.delete(userId)
            }
        }

    private fun migrationProvider(): UserDatabaseProvider =
        UserDatabaseProvider(context) { ctx, name ->
            Room
                .databaseBuilder(ctx, LearnRunDatabase::class.java, name)
                .setJournalMode(RoomDatabase.JournalMode.TRUNCATE)
                .addMigrations(
                    PRE_RUN_MIGRATION_2_3,
                    StageMigrations.MIGRATION_4_5,
                    StageMigrations.MIGRATION_8_9,
                    RecordsMigrations.MIGRATION_10_11,
                    RecordsMigrations.MIGRATION_11_12,
                    RecordsMigrations.MIGRATION_12_13,
                    StageMigrations.MIGRATION_18_19,
                ).build()
        }

    private fun oldDatabase(
        name: String,
        schema: JSONObject,
    ): SupportSQLiteOpenHelper =
        FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration
                .builder(context)
                .name(name)
                .callback(
                    object : SupportSQLiteOpenHelper.Callback(schema.getInt("version")) {
                        override fun onCreate(db: SupportSQLiteDatabase) {
                            val entities = schema.getJSONArray("entities")
                            for (i in 0 until entities.length()) {
                                val entity = entities.getJSONObject(i)
                                val table = entity.getString("tableName")
                                db.execSQL(entity.getString("createSql").replace("\${TABLE_NAME}", table))
                                val indices = entity.optJSONArray("indices") ?: continue
                                for (j in 0 until indices.length()) {
                                    db.execSQL(indices.getJSONObject(j).getString("createSql").replace("\${TABLE_NAME}", table))
                                }
                            }
                            val views = schema.optJSONArray("views")
                            if (views != null) {
                                for (i in 0 until views.length()) {
                                    val view = views.getJSONObject(i)
                                    db.execSQL(view.getString("createSql").replace("\${VIEW_NAME}", view.getString("viewName")))
                                }
                            }
                            val setup = schema.getJSONArray("setupQueries")
                            for (i in 0 until setup.length()) db.execSQL(setup.getString(i))
                        }

                        override fun onUpgrade(
                            db: SupportSQLiteDatabase,
                            oldVersion: Int,
                            newVersion: Int,
                        ) = error("old schema fixture only")
                    },
                ).build(),
        )

    private fun seed(
        db: SupportSQLiteDatabase,
        userId: String,
    ) {
        db.execSQL(
            """
            INSERT INTO runs (id, user_id, kind, mode, started_at, sync_state, supplemented_groups, goal_snapshot_kind,
                goal_snapshot_ladder_id, goal_snapshot_stage_number, goal_snapshot_goal_axis, goal_snapshot_goal_duration_ms,
                start_axis, start_ladder_id, start_current_stage_number, start_selected_stage_number, start_zone_id,
                start_local_date, start_belonging_week, start_weight_kg, start_weight_source, ended_at, elapsed_ms, moving_ms,
                distance_meters, heart_rate_collected, intervals_present, completed, judgement_status, promotion_applied,
                contract_version, start_local_revision, tracking_local_revision, report_local_revision, judgement_local_revision)
            VALUES ('old-run', ?, 'MAINTENANCE', 'PHONE', 1792368000000, 'PENDING', '[]', 'STAGE',
                'old-ladder', 5, 'DURATION', 1200000, 'DURATION', 'old-ladder', 5, 5, 'Asia/Seoul',
                '2026-10-19', '2026-10-19', 65, 'DEFAULT', 1792369200000, 1200000, 1200000,
                3200, 0, 0, 1, 'NOT_APPLICABLE', 0, '1.1.0', 1, 2, 0, 1)
            """.trimIndent(),
            arrayOf(userId),
        )
        db.execSQL(
            "INSERT INTO run_cadence_samples (run_id, seq, at, spm, source) VALUES " +
                "('old-run', 0, 1792368000000, 160, 'PHONE'), ('old-run', 1, 1792368010000, 180, 'PHONE')",
        )
        db.execSQL(
            "INSERT INTO run_pauses (run_id, position, started_at, ended_at, kind) " +
                "VALUES ('old-run', 0, 1792368020000, 1792368030000, 'MANUAL')",
        )
        db.execSQL(
            """
            INSERT INTO outbox (mutation_id, user_id, entity_id, kind, section, base_revision, local_revision,
                payload, state, attempts, next_attempt_at, last_error)
            VALUES ('mutation', ?, 'old-run', 'RUN', 'tracking', 0, 2, '{}', 'RETRY', 3, 1792370000000, 'offline')
            """.trimIndent(),
            arrayOf(userId),
        )
    }

    // 이후 version에서 기존 표에 열이 늘 수 있어 이전 schema에 있던 열만 비교한다.
    private fun oldColumns(schema: JSONObject): Map<String, List<String>> =
        schema.getJSONArray("entities").let { rows ->
            (0 until rows.length()).associate { i ->
                val entity = rows.getJSONObject(i)
                val fields = entity.getJSONArray("fields")
                entity.getString("tableName") to
                    (0 until fields.length())
                        .map { fields.getJSONObject(it).getString("columnName") }
                        // 22(007 인터벌 제거)·23(자동 일시정지 제거)에서 지운 열은 비교하지 않는다.
                        .filter { it !in REMOVED_COLUMNS }
            }
        }

    private fun snapshot(
        db: SupportSQLiteDatabase,
        tables: List<String>,
        columns: Map<String, List<String>> = emptyMap(),
    ): Map<String, List<List<String?>>> =
        tables.associateWith { table ->
            val selected = columns[table]?.joinToString { "`$it`" } ?: "*"
            db.query("SELECT $selected FROM `$table`").use { cursor ->
                assertTrue(cursor.columnCount > 0)
                buildList {
                    while (cursor.moveToNext()) {
                        add((0 until cursor.columnCount).map { if (cursor.isNull(it)) null else cursor.getString(it) })
                    }
                }
            }
        }
}

// 22에서 007 인터벌 제거로 지운 표는 비교하지 않는다.
private val REMOVED_TABLES = setOf("run_intervals", "run_interval_summaries", "run_interval_adjustments")

// 22(runs.intervals_present)·23(user_profiles.auto_pause·runs.auto_pause·run_sessions.auto_pause_enabled)에서 지운 열.
private val REMOVED_COLUMNS = setOf("intervals_present", "auto_pause", "auto_pause_enabled")
