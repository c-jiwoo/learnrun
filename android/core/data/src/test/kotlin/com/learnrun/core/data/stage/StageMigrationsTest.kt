package com.learnrun.core.data.stage

import android.content.Context
import android.database.sqlite.SQLiteConstraintException
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.db.entity.GoalColumns
import com.learnrun.core.data.db.entity.PaceRangeColumns
import com.learnrun.core.data.stage.room.StageLadderEntity
import com.learnrun.core.data.stage.room.StageRuleCursorEntity
import com.learnrun.core.data.stage.room.WeeklyRunGuideAggregate
import com.learnrun.core.data.stage.room.WeeklyRunGuideEntity
import com.learnrun.core.data.stage.room.toEntity
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.stage.model.LadderSource
import com.learnrun.core.domain.stage.model.RunSlotKind
import com.learnrun.core.domain.stage.model.StageLadder
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class StageMigrationsTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun schema2MigratesWithAppBuilderAndPreservesRows() = verifyMigration(2)

    @Test
    fun schema1MigratesThroughAllVersionsWithAppBuilder() = verifyMigration(1)

    @Test
    fun schema3MigratesWithAppBuilderAndPreservesPreRunRows() = verifyMigration(3)

    @Test
    fun schema4MigratesWithAppBuilderAndPreservesRunSessionRows() = verifyMigration(4)

    @Test
    fun schema8PreservesLadderAndHistoryWithUnknownProfileBasis() =
        runTest {
            val userId = Id(UUID.randomUUID())
            val name = UserDatabaseProvider.fileName(userId)
            val provider = UserDatabaseProvider(context)
            try {
                oldDatabase(name, 8).use { helper ->
                    val db = helper.writableDatabase
                    seedOldRows(db, 8)
                    db.execSQL(
                        """
                        INSERT INTO stage_ladders (id, user_id, axis, source, ladder_reservation_id, basis_measurement_id,
                            first_stage_number, first_stage_goal_axis, first_stage_goal_duration_ms,
                            first_pace_range_fast_sec_per_km, first_pace_range_slow_sec_per_km,
                            max_stage_number, rule_version, created_at, applied_at, revision, updated_at)
                        VALUES ('legacy-ladder', ?, 'DURATION', 'FIRST_ASSESSMENT', 'reservation', 'measurement',
                            1, 'DURATION', 1200000, 345, 375, 30, 'stage-1.0.0', 1, 1, 7, 1)
                        """.trimIndent(),
                        arrayOf(userId.toString()),
                    )
                    db.execSQL(
                        """
                        INSERT INTO ladder_replacement_history (id, user_id, previous_ladder_id, new_ladder_id,
                            reason, goal_change_reservation_id, selected_at, applied_at, applied_week,
                            previous_last_stage_number, new_start_stage_number, new_axis, new_goal_axis, new_goal_duration_ms)
                        VALUES ('legacy-history', ?, 'previous', 'next', 'GOAL_CHANGE', 'genuine-reservation',
                            1, 1, '2026-10-19', 8, 9, 'DURATION', 'DURATION', 1200000)
                        """.trimIndent(),
                        arrayOf(userId.toString()),
                    )
                }
                val database = provider.open(userId)
                val ladder = requireNotNull(database.stageLadderDao().get("legacy-ladder"))
                assertEquals(33, database.openHelper.readableDatabase.version)
                assertEquals(7L, ladder.revision)
                assertEquals(1200000L, ladder.firstStageGoal.durationMs)
                assertNull(ladder.profileChangeId)
                assertNull(ladder.appliedProfileGoal)
                database.openHelper.readableDatabase
                    .query(
                        "SELECT goal_change_reservation_id, profile_change_id FROM ladder_replacement_history",
                    ).use {
                        it.moveToFirst()
                        assertEquals("genuine-reservation", it.getString(0))
                        assertEquals(true, it.isNull(1))
                    }
                provider.lock()
                val reopened = provider.open(userId)
                assertEquals(ladder, reopened.stageLadderDao().get("legacy-ladder"))
                reopened.openHelper.readableDatabase
                    .query("SELECT goal_change_reservation_id, profile_change_id FROM ladder_replacement_history")
                    .use {
                        it.moveToFirst()
                        assertEquals("genuine-reservation", it.getString(0))
                        assertEquals(true, it.isNull(1))
                    }
            } finally {
                provider.delete(userId)
            }
        }

    @Test
    fun schema23LadderReadsWithNullJourneyColumnsAndJourneyLadderRoundTrips() =
        runTest {
            val userId = Id(UUID.randomUUID())
            val name = UserDatabaseProvider.fileName(userId)
            val provider = UserDatabaseProvider(context)
            val legacyId = Id(UUID(0, 11))
            try {
                oldDatabase(name, 23).use { helper ->
                    helper.writableDatabase.execSQL(
                        """
                        INSERT INTO stage_ladders (id, user_id, axis, target_distance_meters, source, ladder_reservation_id,
                            basis_measurement_id, first_stage_number, first_stage_goal_axis, first_stage_goal_distance_meters,
                            first_stage_goal_target_time_ms, first_pace_range_fast_sec_per_km, first_pace_range_slow_sec_per_km,
                            max_stage_number, rule_version, created_at, applied_at, revision, updated_at)
                        VALUES (?, ?, 'RECORD', 5000, 'REASSESSMENT', ?, ?, 9, 'RECORD', 5000, 2100000, 400, 440,
                            20, 'stage-1.0.0', 1, 1, 3, 1)
                        """.trimIndent(),
                        arrayOf(legacyId.toString(), userId.toString(), UUID(0, 12).toString(), UUID(0, 13).toString()),
                    )
                }
                val database = provider.open(userId)
                assertEquals(33, database.openHelper.readableDatabase.version)

                // stage-1.x 행은 여정 열이 모두 null인 채로 도메인 값이 된다.
                val legacy = requireNotNull(database.stageLadderDao().get(legacyId.toString())).toDomain()
                assertEquals("stage-1.0.0", legacy.ruleVersion)
                assertEquals(9, legacy.firstStageNumber)
                assertEquals(
                    listOf(null, null, null, null, null, null, null, null, null, null, null),
                    with(legacy) {
                        listOf(
                            journeyId,
                            journeyIndex,
                            kind,
                            fixedDurationMs,
                            finalTargetDistanceMeters,
                            finalTargetRecordMs,
                            journeyGoal,
                            intermediateGoal,
                            previousLadderId,
                            startVdot,
                            firstGap,
                        )
                    },
                )
                assertTrue(legacy.validate() is DomainResult.Success)
                assertEquals(legacy, legacy.toEntity().toDomain())

                val at = Instant.parse("2026-11-06T00:00:00Z")
                val journey =
                    StageLadder(
                        id = Id(UUID(0, 21)),
                        userId = userId,
                        axis = Axis.DURATION,
                        targetDistanceMeters = null,
                        source = LadderSource.LEGACY_RESET,
                        ladderReservationId = null,
                        goalChangeReservationId = null,
                        basisRunId = null,
                        basisMeasurementId = Id(UUID(0, 13)),
                        firstStageNumber = 1,
                        firstStageGoal = Goal(Axis.DURATION, durationMs = 1_800_000L, distanceMeters = 4000.0),
                        firstPaceRange = PaceRange(420.0, 480.0),
                        maxStageNumber = 12,
                        ruleVersion = "stage-2.0.0",
                        createdAt = at,
                        appliedAt = at,
                        revision = 0L,
                        updatedAt = at,
                        journeyId = Id(UUID(0, 22)),
                        journeyIndex = 1,
                        kind = JourneyKind.EXTEND,
                        fixedDurationMs = 1_800_000L,
                        finalTargetDistanceMeters = 5000.0,
                        journeyGoal = Goal(Axis.DURATION, durationMs = 1_800_000L, distanceMeters = 5000.0),
                        intermediateGoal = false,
                        startVdot = 30.5,
                        firstGap = 0.5,
                    )
                assertTrue(journey.validate() is DomainResult.Success)
                database.stageLadderDao().insert(journey.toEntity())
                assertEquals(journey, database.stageLadderDao().get(journey.id.toString())?.toDomain())
                assertEquals(journey, database.stageLadderDao().getByJourney(UUID(0, 22).toString())?.toDomain())

                provider.lock()
                val reopened = provider.open(userId).stageLadderDao()
                assertEquals(listOf(legacy, journey), reopened.list(userId.toString()).map { it.toDomain() })
            } finally {
                provider.delete(userId)
            }
        }

    @Test
    fun schema5MigratesWithAppBuilderAndAddsReportDetails() = verifyMigration(5)

    @Test
    fun schema6MigratesWithAppBuilderAndAddsUploadHolds() = verifyMigration(6)

    // 010: 7→8은 feedback_results·feedback_reactions 표만 늘어난다(AutoMigration).
    @Test
    fun schema7MigratesWithAppBuilderAndAddsFeedbackTables() = verifyMigration(7)

    @Test
    fun schema8MigratesWithAppBuilderAndPreservesFeedbackRows() = verifyMigration(8)

    // 009: 9→10은 record_cards 표만 늘어난다(AutoMigration).
    @Test
    fun schema9MigratesWithAppBuilderAndAddsRecordCards() = verifyMigration(9)

    // 012: 13→14는 xp_awards·streak_weeks 등 012 표만 늘어난다(AutoMigration).
    @Test
    fun schema13MigratesWithAppBuilderAndAddsEngagementTables() = verifyMigration(13)

    // 018: 20→21은 feedback_results·user_profiles에 기본값 있는 열과 weekly_reports 표만 늘어난다(AutoMigration).
    @Test
    fun schema20MigratesWithAppBuilderAndAddsWeeklyReports() = verifyMigration(20)

    private fun verifyMigration(oldVersion: Int) =
        runTest {
            val userId = Id(UUID.randomUUID())
            val name = UserDatabaseProvider.fileName(userId)
            val provider = UserDatabaseProvider(context)
            try {
                val before =
                    oldDatabase(name, oldVersion).use { helper ->
                        val old = helper.writableDatabase
                        seedOldRows(old, oldVersion)
                        snapshots(old, oldVersion)
                    }

                // 실제 앱 builder를 통과해야 migration 누락과 Room의 entity 불일치를 함께 잡는다.
                val database = provider.open(userId)
                val migrated = database.openHelper.writableDatabase
                assertEquals(33, migrated.version)
                assertEquals(before, snapshots(migrated, oldVersion))
                val emptyTables =
                    buildList {
                        addAll(listOf("stage_ladders", "weekly_run_guides", "weekly_run_guide_runs", "stage_rule_cursor"))
                        if (oldVersion < 6) add("run_report_details")
                        // 기존 짧은 기록을 소급해 보류하지 않는다.
                        if (oldVersion < 7) add("run_upload_holds")
                        // 010: 기존 기록에 피드백 결과·반응을 소급해 만들지 않는다.
                        if (oldVersion < 8) addAll(listOf("feedback_results", "feedback_reactions"))
                        add("record_cards")
                        // 012: 기존 기록에 XP·연속 기록·알림 상태를 소급해 만들지 않는다.
                        addAll(ENGAGEMENT_TABLES)
                        // 018: 주간 리포트는 서버에서 받아야 생긴다.
                        add("weekly_reports")
                    }
                emptyTables.forEach { table ->
                    migrated.query("SELECT COUNT(*) FROM $table").use { cursor ->
                        cursor.moveToFirst()
                        assertEquals("기존 상태로 임의 사다리나 안내를 만들지 않는다: $table", 0, cursor.getInt(0))
                    }
                }
                // 018: 기존 피드백 결과는 문장형으로 남는다.
                if (oldVersion >= 8) {
                    migrated.query("SELECT format_version, sections, sentences FROM feedback_results").use { cursor ->
                        cursor.moveToFirst()
                        assertEquals("SENTENCES_V1", cursor.getString(0))
                        assertEquals(true, cursor.isNull(1))
                        assertEquals("[\"saved\"]", cursor.getString(2))
                    }
                }

                val now = Instant.parse("2026-10-19T00:00:00Z")
                val week = LocalDate.parse("2026-10-19")
                val zone = ZoneId.of("Asia/Seoul")
                val ladder =
                    StageLadderEntity(
                        id = "new-ladder",
                        userId = userId.toString(),
                        axis = Axis.DURATION,
                        targetDistanceMeters = null,
                        source = LadderSource.FIRST_ASSESSMENT,
                        ladderReservationId = "reservation",
                        goalChangeReservationId = null,
                        basisRunId = null,
                        basisMeasurementId = "measurement",
                        firstStageNumber = 1,
                        firstStageGoal = GoalColumns(Axis.DURATION, 1_200_000, null, null, null, null),
                        firstPaceRange = PaceRangeColumns(345.0, 375.0),
                        maxStageNumber = 30,
                        ruleVersion = "stage-1.0.0",
                        createdAt = now,
                        appliedAt = now,
                        revision = 0,
                        updatedAt = now,
                    )
                database.stageLadderDao().insert(ladder)
                assertEquals(ladder, database.stageLadderDao().get(ladder.id))

                val guide =
                    WeeklyRunGuideAggregate(
                        WeeklyRunGuideEntity(
                            userId.toString(),
                            week,
                            zone,
                            3,
                            Axis.DURATION,
                            listOf(RunSlotKind.MAINTENANCE, RunSlotKind.MAINTENANCE, RunSlotKind.CHALLENGE),
                            null,
                            now,
                            0,
                            now,
                        ),
                        setOf("old-run"),
                    )
                database.weeklyRunGuideDao().merge(guide)
                database.weeklyRunGuideDao().addRecognizedRuns(userId.toString(), week, setOf("old-run"))
                assertEquals(guide, database.weeklyRunGuideDao().get(userId.toString(), week))

                val cursor = StageRuleCursorEntity(userId.toString(), now, week, zone)
                database.stageRuleCursorDao().upsert(cursor)
                assertEquals(cursor, database.stageRuleCursorDao().get(userId.toString()))
                assertThrows(SQLiteConstraintException::class.java) {
                    migrated.execSQL(
                        "INSERT INTO weekly_run_guide_runs (user_id, week_start, run_id) VALUES ('missing', '2026-10-19', 'run')",
                    )
                }

                provider.lock()
                val reopened = provider.open(userId)
                assertEquals(ladder, reopened.stageLadderDao().get(ladder.id))
                assertEquals(guide, reopened.weeklyRunGuideDao().get(userId.toString(), week))
                assertEquals(cursor, reopened.stageRuleCursorDao().get(userId.toString()))
                assertEquals(before, snapshots(reopened.openHelper.readableDatabase, oldVersion))
            } finally {
                provider.delete(userId)
            }
        }

    private fun oldDatabase(
        name: String,
        version: Int,
    ): SupportSQLiteOpenHelper {
        val schema =
            JSONObject(File("schemas/com.learnrun.core.data.db.LearnRunDatabase/$version.json").readText())
                .getJSONObject("database")
        return FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration
                .builder(context)
                .name(name)
                .callback(
                    object : SupportSQLiteOpenHelper.Callback(version) {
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
                            // 11부터 있는 view(011 completed_records)도 만든다. AutoMigration이 view를 지우고 다시 만든다.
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
                        ) = error("옛 DB 생성에는 upgrade를 쓰지 않는다")
                    },
                ).build(),
        )
    }

    private fun seedOldRows(
        db: SupportSQLiteDatabase,
        version: Int,
    ) {
        db.execSQL(
            """
            INSERT INTO users (id, provider, nickname, created_at, status, account_hint)
            VALUES ('old-user', 'GOOGLE', '러너', 1792368000000, 'ACTIVE', '0123456789abcdef')
            """.trimIndent(),
        )
        db.execSQL(
            """
            INSERT INTO stage_states (user_id, current_stage_number, reached_at, axis, ladder_id, first_stage_number,
                assessment_id, weekly_completed_runs, belonging_week, maintenance_goal_axis, maintenance_goal_duration_ms,
                challenge_goal_axis, challenge_goal_duration_ms, target_pace_fast_sec_per_km, target_pace_slow_sec_per_km,
                first_stage_goal_axis, first_stage_goal_duration_ms)
            VALUES ('old-user', 5, 1792368000000, 'DURATION', 'old-ladder', 1, 'assessment', 2, '2026-10-19',
                'DURATION', 1200000, 'DURATION', 1320000, 345, 375, 'DURATION', 720000)
            """.trimIndent(),
        )
        db.execSQL(
            """
            INSERT INTO runs (id, user_id, kind, mode, started_at, sync_state, supplemented_groups, goal_snapshot_kind,
                goal_snapshot_ladder_id, goal_snapshot_stage_number, goal_snapshot_goal_axis, goal_snapshot_goal_duration_ms,
                start_axis, start_ladder_id, start_current_stage_number, start_selected_stage_number, start_zone_id,
                start_local_date, start_belonging_week, start_weight_kg, start_weight_source, ended_at, elapsed_ms, moving_ms,
                distance_meters, heart_rate_collected, intervals_present, completed, judgement_status, promotion_applied,
                contract_version, start_local_revision, tracking_local_revision, report_local_revision, judgement_local_revision)
            VALUES ('old-run', 'old-user', 'MAINTENANCE', 'PHONE', 1792368000000, 'PENDING', '[]', 'STAGE',
                'old-ladder', 5, 'DURATION', 1200000, 'DURATION', 'old-ladder', 5, 5, 'Asia/Seoul',
                '2026-10-19', '2026-10-19', 65, 'DEFAULT', 1792369200000, 1200000, 1200000,
                3200, 0, 0, 1, 'NOT_APPLICABLE', 0, '1.1.0', 1, 2, 0, 1)
            """.trimIndent(),
        )
        db.execSQL(
            """
            INSERT INTO outbox (mutation_id, user_id, entity_id, kind, section, base_revision, local_revision,
                payload, state, attempts, next_attempt_at, last_error)
            VALUES ('mutation', 'old-user', 'old-run', 'RUN', 'tracking', 0, 2,
                '{"completed":true}', 'RETRY', 3, 1792370000000, 'offline')
            """.trimIndent(),
        )
        if (version >= 2) {
            db.execSQL(
                "INSERT INTO onboarding_progress (user_id, last_saved_step, started_at) VALUES ('old-user', 'EXPERIENCE', 1792368000000)",
            )
        }
        if (version >= 3) {
            db.execSQL(
                """
                INSERT INTO prerun_drafts (user_id, draft_id, mode, pain_areas, created_at, updated_at)
                VALUES ('old-user', 'draft', 'STAGE', '["KNEE"]', 1792368000000, 1792368000001)
                """.trimIndent(),
            )
            db.execSQL(
                """
                INSERT INTO weather_cache (user_id, fetched_at, query_latitude, query_longitude, issued_at, hours)
                VALUES ('old-user', 1792368000000, 37.5, 127.0, 1792364400000, '[]')
                """.trimIndent(),
            )
        }
        if (version >= 4) {
            db.execSQL(
                """
                INSERT INTO run_sessions (run_id, slot, policy, kind, mode, state, auto_pause_enabled, started_at,
                    start_elapsed_nanos, boot_count, last_checkpoint_at, last_checkpoint_elapsed_nanos, elapsed_ms,
                    moving_ms, distance_meters, current_continuous_ms, next_split_index, last_point_seq,
                    last_cadence_seq, last_heart_rate_seq, last_segment_seq, metronome_enabled, metronome_target_spm,
                    metronome_target_source, metronome_user_turned_off, warning_battery_low, warning_pause_long,
                    warning_no_cadence, rule_version, app_gap_ms)
                VALUES ('old-run', 0, 'STAGE', 'MAINTENANCE', 'PHONE', 'RUNNING', 1, 1792368000000,
                    1000000, 3, 1792369200000, 1200001000000, 1200000,
                    1200000, 3200, 1200000, 4, 1200,
                    100, 0, 1, 1, 170,
                    'DEFAULT', 0, 0, 0,
                    0, 'tracking-1.0.0', 0)
                """.trimIndent(),
            )
        }
        if (version >= 6) {
            db.execSQL(
                "INSERT INTO run_report_details (run_id, judgement_skipped_reason, finalized_at) VALUES ('old-run', 'TOO_SHORT', 1792369300000)",
            )
        }
        if (version >= 7) {
            db.execSQL("INSERT INTO run_upload_holds (run_id, held_at) VALUES ('old-run', 1792369300000)")
        }
        if (version >= 8) {
            db.execSQL(
                """
                INSERT INTO feedback_results (run_id, status, sentences, display_on_result, revision, updated_at)
                VALUES ('old-run', 'GENERATED', '["saved"]', 1, 2, 1792369300000)
                """.trimIndent(),
            )
            db.execSQL(
                """
                INSERT INTO feedback_reactions (run_id, result_opened_at, shown_on_result_at, helpful_at)
                VALUES ('old-run', 1792369300000, 1792369301000, 1792369302000)
                """.trimIndent(),
            )
        }
    }

    private fun snapshots(
        db: SupportSQLiteDatabase,
        version: Int,
    ): Map<String, List<List<String?>>> {
        val tables =
            buildList {
                addAll(listOf("users", "stage_states", "runs", "outbox"))
                if (version >= 2) add("onboarding_progress")
                if (version >= 3) addAll(listOf("prerun_drafts", "weather_cache"))
                if (version >= 4) add("run_sessions")
                if (version >= 6) add("run_report_details")
                if (version >= 7) add("run_upload_holds")
                if (version >= 8) addAll(listOf("feedback_results", "feedback_reactions"))
            }
        return tables.associateWith { table ->
            db.query("SELECT * FROM $table").use { cursor ->
                buildList {
                    // 나중 version에서 nullable로 더한 열은 이전 schema에 없고, 지운 열은 새 schema에 없으니 비교에서 뺀다.
                    val columns =
                        (0 until cursor.columnCount).filter {
                            cursor.getColumnName(it) !in LATER_COLUMNS && cursor.getColumnName(it) !in REMOVED_COLUMNS
                        }
                    while (cursor.moveToNext()) {
                        add(columns.map { if (cursor.isNull(it)) null else cursor.getString(it) })
                    }
                }
            }
        }
    }

    private companion object {
        // 20: prerun_drafts.selection_challenge_target(홈에서 고른 기록 도전 단계)
        // 21: feedback_results.format_version(기본 SENTENCES_V1)·sections(018)
        // 24: 공통 계약 1.6.0 여정 열. stage_states·runs의 journey_*, runs의 stage_rule_version·연속 거리·수준 안내,
        //     run_sessions 연속 거리(006), run_report_details 수준 근거(009). 기존 행은 null로 남는다.
        // 25: feedback_results의 추천 이유와 근거(018 US7). 26: 결과 수준 안내 이유의 안내 단계(018 T120).
        // 27: 첫 측정 배치 요약 표시(018 T131). 기존 행은 null 또는 기본값으로 남는다.
        // 29: users.avatar_url(019 FR-019 본인 프로필 사진 주소). 기존 행은 null로 남는다.
        val LATER_COLUMNS =
            setOf(
                "selection_challenge_target",
                "format_version",
                "sections",
                "journey_id",
                "journey_kind",
                "stage_rule_version",
                "max_continuous_distance_meters",
                "recommendation_level_guidance_kind",
                "recommendation_level_guidance_stage_number",
                "current_continuous_distance_meters",
                "level_basis_kind",
                "level_basis_value",
                "recommendation_reason",
                "recommendation_basis_kind",
                "recommendation_basis_reasons",
                "recommendation_basis_level_stage",
                "placement",
                "avatar_url",
            )

        // 22: 007 인터벌 제거로 지운 runs.intervals_present. 23: 자동 일시정지 제거로 지운 auto_pause·auto_pause_enabled
        val REMOVED_COLUMNS =
            setOf(
                "intervals_present",
                "auto_pause",
                "auto_pause_enabled",
                "continuous_run_answer_minutes",
                "run_answer_choice",
                "watch_connected",
                "heading_degrees",
                "headwind_mps",
                "announced",
            )

        val ENGAGEMENT_TABLES =
            listOf(
                "xp_awards",
                "streak_weeks",
                "streak_state",
                "notification_settings",
                "reminder_schedule",
                "reminder_logs",
                "run_arrivals",
            )
    }
}
