package com.learnrun.core.data.db

import androidx.sqlite.db.SupportSQLiteDatabase
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue

/** 22 schema에 자동 일시정지 흔적을 넣고, 23으로 올린 뒤 SQL로 확인한다. androidTest에도 같은 파일이 있다. */
internal object AutoPauseRemovalFixture {
    const val USER = "00000000-0000-0000-0000-000000000001"
    const val RUN = "00000000-0000-0000-0000-0000000000b1"
    private const val STARTED_AT = 1_793_588_400_000L

    fun insertVersion22(db: SupportSQLiteDatabase) {
        insert(
            db,
            "user_profiles",
            mapOf(
                "user_id" to USER,
                "default_run_mode" to "PHONE",
                "auto_pause" to 0,
                "notification_days" to "[]",
                "current_weight_kg" to 65.0,
            ),
        )
        insert(
            db,
            "runs",
            mapOf(
                "id" to RUN,
                "user_id" to USER,
                "kind" to "MAINTENANCE",
                "goal_snapshot_kind" to "STAGE",
                "mode" to "PHONE",
                "started_at" to STARTED_AT,
                "ended_at" to STARTED_AT + 1_620_000,
                "elapsed_ms" to 1_620_000,
                "moving_ms" to 1_500_000,
                "distance_meters" to 3_100.0,
                "completed" to 1,
                "heart_rate_collected" to 0,
                "judgement_status" to "NOT_APPLICABLE",
                "sync_state" to "SYNCED",
                "supplemented_groups" to "[]",
                "start_axis" to "DURATION",
                "start_zone_id" to "Asia/Seoul",
                "start_local_date" to "2026-11-03",
                "start_belonging_week" to "2026-11-02",
                "start_weight_kg" to 65.0,
                "start_weight_source" to "PROFILE",
                "contract_version" to "1.1.0",
                "auto_pause" to 1,
            ),
        )
        insert(
            db,
            "run_pauses",
            mapOf(
                "run_id" to RUN,
                "position" to 0,
                "started_at" to STARTED_AT + 300_000,
                "ended_at" to STARTED_AT + 360_000,
                "kind" to "AUTO",
            ),
        )
        insert(
            db,
            "run_pauses",
            mapOf(
                "run_id" to RUN,
                "position" to 1,
                "started_at" to STARTED_AT + 900_000,
                "ended_at" to STARTED_AT + 960_000,
                "kind" to "MANUAL",
            ),
        )
        insert(
            db,
            "run_sessions",
            mapOf(
                "run_id" to RUN,
                "policy" to "STAGE",
                "kind" to "MAINTENANCE",
                "mode" to "PHONE",
                "state" to "PAUSED",
                "pause_kind" to "AUTO",
                "paused_at" to STARTED_AT + 1_600_000,
                "auto_pause_enabled" to 1,
                "started_at" to STARTED_AT,
                "last_checkpoint_at" to STARTED_AT + 1_600_000,
                "elapsed_ms" to 1_600_000,
                "moving_ms" to 1_500_000,
                "distance_meters" to 3_100.0,
                "last_point_seq" to -1,
                "last_cadence_seq" to -1,
                "last_heart_rate_seq" to -1,
                "last_segment_seq" to -1,
                "metronome_target_source" to "NONE",
                "rule_version" to "tracking-1.0.0",
            ),
        )
        outbox(db, "m-1", "PROFILE", "profile", """{"currentWeightKg":61.5,"autoPause":false}""")
        outbox(db, "m-2", "RUN", "start", """{"kind":"MAINTENANCE","goalSnapshot":{"kind":"STAGE"},"autoPause":true}""")
        outbox(
            db,
            "m-3",
            "RUN",
            "tracking",
            """{"distanceMeters":3100.0,"pauses":[{"startedAt":"2026-11-03T00:05:00Z","endedAt":"2026-11-03T00:06:00Z","kind":"AUTO"},""" +
                """{"startedAt":"2026-11-03T00:15:00Z","endedAt":"2026-11-03T00:16:00Z","kind":"MANUAL"}],"completed":true}""",
        )
    }

    fun assertVersion23(db: SupportSQLiteDatabase) {
        assertFalse(columns(db, "user_profiles").contains("auto_pause"))
        assertFalse(columns(db, "runs").contains("auto_pause"))
        assertFalse(columns(db, "run_sessions").contains("auto_pause_enabled"))
        // 프로필·기록·세션 행은 열만 빠지고 그대로 남는다.
        assertEquals(65.0, text(db, "SELECT current_weight_kg FROM user_profiles WHERE user_id = '$USER'")!!.toDouble(), 0.0)
        assertEquals("1500000", text(db, "SELECT moving_ms FROM runs WHERE id = '$RUN'"))
        // 저장된 자동 일시정지는 시간을 그대로 둔 채 수동 일시정지가 된다.
        assertEquals("MANUAL", text(db, "SELECT kind FROM run_pauses WHERE run_id = '$RUN' AND position = 0"))
        assertEquals("MANUAL", text(db, "SELECT kind FROM run_pauses WHERE run_id = '$RUN' AND position = 1"))
        assertEquals("MANUAL", text(db, "SELECT pause_kind FROM run_sessions WHERE run_id = '$RUN'"))
        assertEquals("PAUSED", text(db, "SELECT state FROM run_sessions WHERE run_id = '$RUN'"))
        val profile = JSONObject(text(db, "SELECT payload FROM outbox WHERE mutation_id = 'm-1'")!!)
        assertFalse(profile.has("autoPause"))
        assertEquals(61.5, profile.getDouble("currentWeightKg"), 0.0)
        val start = JSONObject(text(db, "SELECT payload FROM outbox WHERE mutation_id = 'm-2'")!!)
        assertFalse(start.has("autoPause"))
        assertEquals("STAGE", start.getJSONObject("goalSnapshot").getString("kind"))
        val tracking = JSONObject(text(db, "SELECT payload FROM outbox WHERE mutation_id = 'm-3'")!!)
        val pauses = tracking.getJSONArray("pauses")
        assertEquals(2, pauses.length())
        assertEquals("MANUAL", pauses.getJSONObject(0).getString("kind"))
        assertEquals("2026-11-03T00:05:00Z", pauses.getJSONObject(0).getString("startedAt"))
        assertEquals("MANUAL", pauses.getJSONObject(1).getString("kind"))
        assertTrue(tracking.getBoolean("completed"))
    }

    private fun outbox(
        db: SupportSQLiteDatabase,
        mutationId: String,
        kind: String,
        section: String,
        payload: String,
    ) = insert(
        db,
        "outbox",
        mapOf(
            "mutation_id" to mutationId,
            "user_id" to USER,
            "entity_id" to if (kind == "RUN") RUN else USER,
            "kind" to kind,
            "section" to section,
            "payload" to payload,
            "state" to "PENDING",
        ),
    )

    /** [values]에 없는 NOT NULL 열은 형식에 맞는 빈 값으로 채운다. 읽을 때 쓰지 않는 열이다. */
    private fun insert(
        db: SupportSQLiteDatabase,
        table: String,
        values: Map<String, Any?>,
    ) {
        val row = linkedMapOf<String, Any?>()
        db.query("PRAGMA table_info(`$table`)").use { cursor ->
            while (cursor.moveToNext()) {
                val column = cursor.getString(cursor.getColumnIndexOrThrow("name"))
                val type = cursor.getString(cursor.getColumnIndexOrThrow("type"))
                val notNull = cursor.getInt(cursor.getColumnIndexOrThrow("notnull")) == 1
                row[column] =
                    when {
                        column in values -> values[column]
                        !notNull -> null
                        type == "TEXT" -> "x"
                        type == "REAL" -> 0.0
                        else -> 0
                    }
            }
        }
        require(values.keys.all { it in row }) { "$table 에 없는 열: ${values.keys - row.keys}" }
        val names = row.keys.joinToString { "`$it`" }
        val marks = row.keys.joinToString { "?" }
        db.execSQL("INSERT INTO `$table` ($names) VALUES ($marks)", row.values.toTypedArray())
    }

    private fun columns(
        db: SupportSQLiteDatabase,
        table: String,
    ): Set<String> =
        buildSet {
            db.query("PRAGMA table_info(`$table`)").use { cursor ->
                while (cursor.moveToNext()) add(cursor.getString(cursor.getColumnIndexOrThrow("name")))
            }
        }

    private fun text(
        db: SupportSQLiteDatabase,
        sql: String,
    ): String? =
        db.query(sql).use { cursor ->
            cursor.moveToFirst()
            if (cursor.isNull(0)) null else cursor.getString(0)
        }
}
