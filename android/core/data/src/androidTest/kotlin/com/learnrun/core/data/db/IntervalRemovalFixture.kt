package com.learnrun.core.data.db

import androidx.sqlite.db.SupportSQLiteDatabase
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue

/** 21 schema에 인터벌 러닝과 그 흔적을 넣고, 22로 올린 뒤 SQL로 확인한다. androidTest에도 같은 파일이 있다. */
internal object IntervalRemovalFixture {
    const val USER = "00000000-0000-0000-0000-000000000001"
    const val RUN = "00000000-0000-0000-0000-0000000000a1"
    const val OTHER_RUN = "00000000-0000-0000-0000-0000000000a2"
    private const val STARTED_AT = 1_793_588_400_000L
    private const val WEEKLY_PICKS_V21 =
        """[{"role":"BEST","runId":"$RUN","localDate":"2026-10-28","kind":"INTERVAL","distanceMeters":3100.0,"verdict":"PASSED"},""" +
            """{"role":"WORST","runId":"$OTHER_RUN","localDate":"2026-10-30","kind":"CHALLENGE","distanceMeters":4000.0,"verdict":"FAILED"}]"""

    fun insertVersion21(db: SupportSQLiteDatabase) {
        run(db, RUN, "INTERVAL")
        run(db, OTHER_RUN, "CHALLENGE")
        insert(db, "run_intervals", mapOf("run_id" to RUN, "interval_index" to 0, "kind" to "FAST", "planned_ms" to 60_000))
        insert(db, "run_interval_summaries", mapOf("run_id" to RUN, "passed" to 1, "completed" to 1))
        insert(db, "run_interval_adjustments", mapOf("run_id" to RUN, "position" to 0, "reason" to "OVERLOAD"))
        insert(db, "run_report_details", mapOf("run_id" to RUN, "judgement_skipped_reason" to "INTERVAL", "finalized_at" to STARTED_AT))
        insert(db, "run_report_details", mapOf("run_id" to OTHER_RUN, "judgement_skipped_reason" to null, "finalized_at" to STARTED_AT))
        insert(
            db,
            "xp_awards",
            mapOf(
                "id" to "xp-1",
                "user_id" to USER,
                "run_id" to RUN,
                "run_kind" to "INTERVAL",
                "lines" to """[{"reason":"INTERVAL_COMPLETE","amount":10}]""",
                "amount" to 10,
                "belonging_week" to "2026-11-02",
                "rule_version" to "1.0.0",
                "source" to "CONFIRMED",
            ),
        )
        insert(
            db,
            "weekly_run_guides",
            mapOf(
                "user_id" to USER,
                "week_start" to "2026-11-02",
                "zone_id" to "Asia/Seoul",
                "weekly_frequency" to 3,
                "axis" to "DURATION",
                "slot_kinds" to """["MAINTENANCE","INTERVAL","CHALLENGE"]""",
            ),
        )
        insert(
            db,
            "prerun_drafts",
            mapOf(
                "user_id" to USER,
                "draft_id" to "d-1",
                "mode" to "STAGE",
                "selection_kind" to "INTERVAL",
                "pain_areas" to "[]",
            ),
        )
        insert(
            db,
            "reminder_logs",
            mapOf(
                "user_id" to USER,
                "device_id" to "dev",
                "local_date" to "2026-11-03",
                "outcome" to "POSTED",
                "run_kind_shown" to "INTERVAL",
            ),
        )
        insert(
            db,
            "weekly_reports",
            mapOf(
                "week_start" to "2026-10-26",
                "summary" to "{}",
                "picks" to WEEKLY_PICKS_V21,
                "ai_status" to "PENDING",
                "aggregated_at" to "0",
                "has_later_runs" to "0",
                "revision" to "3",
                "updated_at" to "0",
            ),
        )
        insert(
            db,
            "outbox",
            mapOf(
                "mutation_id" to "m-1",
                "user_id" to USER,
                "entity_id" to RUN,
                "kind" to "RUN",
                "section" to "tracking",
                "payload" to """{"distanceMeters":3100.0,"intervals":[{"index":0}],"intervalSummary":{"passed":true},"completed":true}""",
                "state" to "PENDING",
            ),
        )
        insert(
            db,
            "outbox",
            mapOf(
                "mutation_id" to "m-2",
                "user_id" to USER,
                "entity_id" to RUN,
                "kind" to "RUN",
                "section" to "start",
                "payload" to """{"kind":"INTERVAL","goalSnapshot":{"kind":"STAGE"}}""",
                "state" to "PENDING",
            ),
        )
        insert(
            db,
            "outbox",
            mapOf(
                "mutation_id" to "m-3",
                "user_id" to USER,
                "entity_id" to RUN,
                "kind" to "RUN",
                "section" to "report",
                "payload" to """{"perceivedExertion":3,"inRangeTimeRatio":null,"passed":true}""",
                "state" to "PENDING",
            ),
        )
    }

    fun assertVersion22(db: SupportSQLiteDatabase) {
        assertEquals("MAINTENANCE", text(db, "SELECT kind FROM runs WHERE id = '$RUN'"))
        assertEquals("CHALLENGE", text(db, "SELECT kind FROM runs WHERE id = '$OTHER_RUN'"))
        assertEquals(3100.0, text(db, "SELECT distance_meters FROM runs WHERE id = '$RUN'")!!.toDouble(), 0.0)
        assertEquals("1560000", text(db, "SELECT moving_ms FROM runs WHERE id = '$RUN'"))
        // 구간 달성률로 낸 통과 값은 전체 비율이 없어 비운다. 원래 기록 도전의 통과 값은 그대로다.
        assertNull(text(db, "SELECT passed FROM runs WHERE id = '$RUN'"))
        assertEquals("1", text(db, "SELECT passed FROM runs WHERE id = '$OTHER_RUN'"))
        listOf("run_intervals", "run_interval_summaries", "run_interval_adjustments").forEach { table ->
            assertEquals("0", text(db, "SELECT COUNT(*) FROM sqlite_master WHERE type = 'table' AND name = '$table'"))
        }
        assertFalse(columns(db, "runs").contains("intervals_present"))
        assertEquals("0", text(db, "SELECT COUNT(*) FROM run_report_details WHERE run_id = '$RUN'"))
        assertEquals("1", text(db, "SELECT COUNT(*) FROM run_report_details WHERE run_id = '$OTHER_RUN'"))
        assertEquals("MAINTENANCE", text(db, "SELECT run_kind FROM xp_awards WHERE id = 'xp-1'"))
        assertEquals("""[{"reason":"MAINTENANCE_COMPLETE","amount":10}]""", text(db, "SELECT lines FROM xp_awards WHERE id = 'xp-1'"))
        assertEquals("10", text(db, "SELECT amount FROM xp_awards WHERE id = 'xp-1'"))
        assertEquals("1.0.0", text(db, "SELECT rule_version FROM xp_awards WHERE id = 'xp-1'"))
        assertEquals("""["MAINTENANCE","MAINTENANCE","CHALLENGE"]""", text(db, "SELECT slot_kinds FROM weekly_run_guides"))
        assertEquals("MAINTENANCE", text(db, "SELECT selection_kind FROM prerun_drafts"))
        assertEquals("MAINTENANCE", text(db, "SELECT run_kind_shown FROM reminder_logs"))
        // 주간 리포트 카드는 종류만 바뀌고 판정·revision은 그대로다.
        assertEquals(WEEKLY_PICKS_V21.replace("\"INTERVAL\"", "\"MAINTENANCE\""), text(db, "SELECT picks FROM weekly_reports"))
        assertEquals("3", text(db, "SELECT revision FROM weekly_reports"))
        val tracking = JSONObject(text(db, "SELECT payload FROM outbox WHERE mutation_id = 'm-1'")!!)
        assertFalse(tracking.has("intervals"))
        assertFalse(tracking.has("intervalSummary"))
        assertEquals(3100.0, tracking.getDouble("distanceMeters"), 0.0)
        assertTrue(tracking.getBoolean("completed"))
        val start = JSONObject(text(db, "SELECT payload FROM outbox WHERE mutation_id = 'm-2'")!!)
        assertEquals("MAINTENANCE", start.getString("kind"))
        assertEquals("STAGE", start.getJSONObject("goalSnapshot").getString("kind"))
        assertNull(text(db, "SELECT last_error FROM outbox WHERE mutation_id = 'm-2'"))
        val report = JSONObject(text(db, "SELECT payload FROM outbox WHERE mutation_id = 'm-3'")!!)
        assertTrue(report.isNull("passed"))
        assertEquals(3, report.getInt("perceivedExertion"))
    }

    private fun run(
        db: SupportSQLiteDatabase,
        id: String,
        kind: String,
    ) = insert(
        db,
        "runs",
        mapOf(
            "id" to id,
            "user_id" to USER,
            "kind" to kind,
            "goal_snapshot_kind" to "STAGE",
            "mode" to "PHONE",
            "started_at" to STARTED_AT,
            "ended_at" to STARTED_AT + 1_620_000,
            "elapsed_ms" to 1_620_000,
            "moving_ms" to 1_560_000,
            "distance_meters" to 3_100.0,
            "completed" to 1,
            "intervals_present" to if (kind == "INTERVAL") 1 else 0,
            "heart_rate_collected" to 0,
            "passed" to 1,
            "report_rule_version" to "report-1.2.0",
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
