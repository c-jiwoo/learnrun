package com.learnrun.support

import org.junit.jupiter.api.Test
import org.springframework.dao.DataAccessException
import org.springframework.jdbc.core.JdbcTemplate
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * V1~V5 migration을 Docker 없이 실제 PostgreSQL 16(embedded)에 적용하고 핵심 제약을 확인한다.
 */
class MigrationEmbeddedPostgresTest {
    @Test
    fun `V1부터 V5까지 PostgreSQL 16에 적용된다`() {
        val ds = EmbeddedPostgresSupport.newDatabase()
        val result = EmbeddedPostgresSupport.flyway(ds).migrate()

        assertTrue(EmbeddedPostgresSupport.serverVersion.startsWith("16."), EmbeddedPostgresSupport.serverVersion)
        assertEquals(listOf("1", "2", "3", "4", "5"), result.migrations.map { it.version }.take(5))
        val tables =
            JdbcTemplate(ds).queryForList(
                "SELECT table_name FROM information_schema.tables WHERE table_schema = 'public' ORDER BY table_name",
                String::class.java,
            )
        val expected =
            listOf(
                "auth_sessions",
                "change_log",
                "check_ins",
                "consent_documents",
                "consent_records",
                "goal_change_reservations",
                "ladder_replacement_history",
                "ladder_reservations",
                "measurement_results",
                "run_calorie_estimates",
                "run_target_distance_measurements",
                "runs",
                "stage_states",
                "sync_mutations",
                "user_profiles",
                "users",
            )
        assertTrue(tables.containsAll(expected), tables.toString())
    }

    @Test
    fun `동의 문구 seed는 종류별 1_0_0이고 AI 피드백만 가입 필수다`() {
        val jdbc = JdbcTemplate(EmbeddedPostgresSupport.migratedDatabase())

        val rows = jdbc.queryForList("SELECT kind, text_version, required_for_signup FROM consent_documents ORDER BY kind")

        assertEquals(listOf("AI_FEEDBACK", "TRAINING"), rows.map { it["kind"] })
        assertEquals(listOf(true, false), rows.map { it["required_for_signup"] })
        assertEquals(setOf("1.0.0"), rows.map { it["text_version"] }.toSet())
    }

    @Test
    fun `1_1_0 이전에 만든 계정에도 accountHint가 채워진다`() {
        val ds = EmbeddedPostgresSupport.newDatabase()
        EmbeddedPostgresSupport.flyway(ds, target = "3").migrate()
        val jdbc = JdbcTemplate(ds)
        val userId = UUID.randomUUID()
        insertUser(jdbc, userId, withHint = false)

        EmbeddedPostgresSupport.flyway(ds).migrate()

        val hint = jdbc.queryForObject("SELECT account_hint FROM users WHERE id = ?", String::class.java, userId)!!
        assertTrue(Regex("^[0-9a-f]{16}$").matches(hint), hint)
    }

    @Test
    fun `1_1_0 nullable 열과 contractVersion 허용값을 적용한다`() {
        val jdbc = JdbcTemplate(EmbeddedPostgresSupport.migratedDatabase())
        val userId = UUID.randomUUID()
        insertUser(jdbc, userId)
        jdbc.update(
            "INSERT INTO user_profiles (user_id, default_phone_position, updated_at) VALUES (?, NULL, now())",
            userId,
        )
        val runId = insertRun(jdbc, userId, contractVersion = "1.0.0")
        insertRun(jdbc, userId, contractVersion = "1.1.0")
        assertFailsWith<DataAccessException> { insertRun(jdbc, userId, contractVersion = "2.0.0") }

        val measurementId = UUID.randomUUID()
        jdbc.update(
            """
            INSERT INTO measurement_results (id, user_id, run_id, type, configuration, sustained_ms, distance_meters, end_reason,
                perceived_exertion, valid, measured_at, axis, estimated_target_time_ms, revision, updated_at)
            VALUES (?, ?, ?, 'FIRST', 'COMFORTABLE', 1000, 3000, 'USER', 3, true, now(), 'RECORD', 1950000, 1, now())
            """.trimIndent(),
            measurementId,
            userId,
            runId,
        )
        jdbc.update(
            """
            INSERT INTO stage_states (user_id, current_stage_number, reached_at, axis, maintenance_goal, challenge_goal, target_pace,
                ladder_id, first_stage_number, first_stage_goal, assessment_id, weekly_completed_runs, belonging_week, revision, updated_at)
            VALUES (?, 1, now(), 'RECORD', '{"axis":"RECORD","distanceMeters":3000}', NULL, '{"fastSecPerKm":360,"slowSecPerKm":420}',
                ?, 1, '{"axis":"RECORD","distanceMeters":3000}', ?, 0, DATE '2026-10-12', 1, now())
            """.trimIndent(),
            userId,
            UUID.randomUUID(),
            measurementId,
        )
        jdbc.update(
            "INSERT INTO check_ins (run_id, pain, fatigue, recorded_at, pain_areas) VALUES (?, true, 2, now(), ARRAY['KNEE', 'ANKLE'])",
            runId,
        )

        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM stage_states WHERE challenge_goal IS NULL", Int::class.java))
        assertFailsWith<DataAccessException> {
            jdbc.update("UPDATE check_ins SET pain = false WHERE run_id = ?", runId)
        }
    }

    @Test
    fun `다른 계정 행 참조·대기 예약 중복·교체 이력 수정을 DB가 막는다`() {
        val jdbc = JdbcTemplate(EmbeddedPostgresSupport.migratedDatabase())
        val owner = UUID.randomUUID().also { insertUser(jdbc, it) }
        val other = UUID.randomUUID().also { insertUser(jdbc, it) }
        val ownersRun = insertRun(jdbc, owner)

        assertFailsWith<DataAccessException> {
            jdbc.update(
                """
                INSERT INTO measurement_results (id, user_id, run_id, type, configuration, sustained_ms, distance_meters, end_reason,
                    perceived_exertion, valid, measured_at, axis, revision, updated_at)
                VALUES (?, ?, ?, 'FIRST', 'COMFORTABLE', 1000, 3000, 'USER', 3, true, now(), 'RECORD', 1, now())
                """.trimIndent(),
                UUID.randomUUID(),
                other,
                ownersRun,
            )
        }

        val pending =
            """
            INSERT INTO goal_change_reservations (id, user_id, field, previous_value, new_value, changed_at, effective_on, zone_id,
                status, revision, updated_at)
            VALUES (?, ?, 'WEEKLY_FREQUENCY', '3', '4', now(), DATE '2026-10-19', 'Asia/Seoul', 'PENDING', 1, now())
            """.trimIndent()
        jdbc.update(pending, UUID.randomUUID(), owner)
        assertFailsWith<DataAccessException> { jdbc.update(pending, UUID.randomUUID(), owner) }

        val historyId = UUID.randomUUID()
        jdbc.update(
            """
            INSERT INTO ladder_replacement_history (id, user_id, previous_ladder_id, new_ladder_id, reason, reference_run_id,
                selected_at, applied_at, applied_week, previous_last_stage_number, new_start_stage_number, new_axis, new_goal,
                revision, updated_at)
            VALUES (?, ?, ?, ?, 'REASSESSMENT', ?, now(), now(), DATE '2026-10-19', 3, 4, 'RECORD',
                '{"axis":"RECORD","distanceMeters":5000}', 1, now())
            """.trimIndent(),
            historyId,
            owner,
            UUID.randomUUID(),
            UUID.randomUUID(),
            ownersRun,
        )
        assertFailsWith<DataAccessException> {
            jdbc.update("UPDATE ladder_replacement_history SET new_start_stage_number = 9 WHERE id = ?", historyId)
        }
        // 계정 삭제(cascade)로는 지워진다.
        jdbc.update("DELETE FROM users WHERE id = ?", owner)
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM ladder_replacement_history", Int::class.java))
    }

    private fun insertUser(
        jdbc: JdbcTemplate,
        id: UUID,
        withHint: Boolean = true,
    ) {
        val columns = if (withHint) ", account_hint" else ""
        val values = if (withHint) ", '0123456789abcdef'" else ""
        jdbc.update(
            """
            INSERT INTO users (id, provider, provider_subject, nickname, created_at, status, age_verified_at, age_verified_on$columns)
            VALUES (?, 'GOOGLE', ?, '러너', now(), 'ACTIVE', now(), CURRENT_DATE$values)
            """.trimIndent(),
            id,
            "sub-$id",
        )
    }

    private fun insertRun(
        jdbc: JdbcTemplate,
        userId: UUID,
        contractVersion: String = "1.1.0",
    ): UUID {
        val id = UUID.randomUUID()
        jdbc.update(
            """
            INSERT INTO runs (id, user_id, contract_version, kind, mode, started_at, zone_id, local_date, belonging_week,
                start_snapshot, updated_at)
            VALUES (?, ?, ?, 'ASSESSMENT', 'PHONE', TIMESTAMPTZ '2026-10-14 00:00:00+00', 'Asia/Seoul', DATE '2026-10-14',
                DATE '2026-10-12', '{}', now())
            """.trimIndent(),
            id,
            userId,
            contractVersion,
        )
        return id
    }
}
