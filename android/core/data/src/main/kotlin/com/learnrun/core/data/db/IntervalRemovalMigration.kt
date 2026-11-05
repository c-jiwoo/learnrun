package com.learnrun.core.data.db

import androidx.room.DeleteColumn
import androidx.room.DeleteTable
import androidx.room.migration.AutoMigrationSpec
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * 21→22: 007 인터벌 러닝 제거(2026-11-05). 인터벌 표 세 개와 `runs.intervals_present` 열은 AutoMigration이 지운다.
 * 저장된 인터벌 러닝은 거리·시간·페이스·경로·결과를 그대로 둔 기록 유지 러닝이 되고, 이미 받은 완료 수·XP는 다시 계산하지 않는다.
 */
@DeleteTable.Entries(
    DeleteTable(tableName = "run_intervals"),
    DeleteTable(tableName = "run_interval_summaries"),
    DeleteTable(tableName = "run_interval_adjustments"),
)
@DeleteColumn(tableName = "runs", columnName = "intervals_present")
class IntervalRemovalMigrationSpec : AutoMigrationSpec {
    override fun onPostMigrate(db: SupportSQLiteDatabase) = IntervalRemoval.convert(db)
}

internal object IntervalRemoval {
    // 보내지 않은 outbox 본문에서 지우는 필드와 바꾸는 값. XP 사유도 금액(10)이 같은 기록 유지 완료로 바꾼다.
    private val REMOVED_KEYS = setOf("intervals", "intervalSummary", "intervalStyle")
    private val RENAMED = mapOf("INTERVAL" to "MAINTENANCE", "INTERVAL_COMPLETE" to "MAINTENANCE_COMPLETE")
    private val json = Json

    fun convert(db: SupportSQLiteDatabase) {
        val intervalRuns = ids(db, "SELECT id FROM runs WHERE kind = 'INTERVAL'")
        // 보내지 않은 run 본문은 종류를 바꾸기 전에 고친다. report 영역 본문에는 인터벌 글자가 없어 run id로 찾는다.
        rewriteOutbox(db, intervalRuns)
        // 통과 값은 007 빠른 구간 달성률로 낸 판정이다. 기록 유지는 전체 비율 없이 통과 값을 둘 수 없어 같이 비운다(서버 V42와 같다).
        db.execSQL("UPDATE runs SET passed = NULL WHERE kind = 'INTERVAL' AND in_range_time_ratio IS NULL")
        db.execSQL("UPDATE runs SET kind = 'MAINTENANCE' WHERE kind = 'INTERVAL'")
        db.execSQL("UPDATE run_sessions SET kind = 'MAINTENANCE' WHERE kind = 'INTERVAL'")
        // 진행 중이던 인터벌은 구간 상태 없이 기록 유지 정책으로 이어 달린다.
        db.execSQL("UPDATE run_sessions SET policy = 'STAGE', policy_state = NULL WHERE policy = 'INTERVAL'")
        // 인터벌 판정 사유가 남은 기기 보조값은 지운다. 결과 화면은 이 행이 없어도 001 report로 그린다.
        db.execSQL("DELETE FROM run_report_details WHERE judgement_skipped_reason = 'INTERVAL'")
        db.execSQL(
            "UPDATE weekly_run_guides SET slot_kinds = REPLACE(slot_kinds, 'INTERVAL', 'MAINTENANCE') WHERE slot_kinds LIKE '%INTERVAL%'",
        )
        db.execSQL("UPDATE prerun_drafts SET selection_kind = 'MAINTENANCE' WHERE selection_kind = 'INTERVAL'")
        db.execSQL("UPDATE xp_awards SET run_kind = 'MAINTENANCE' WHERE run_kind = 'INTERVAL'")
        db.execSQL(
            "UPDATE xp_awards SET lines = REPLACE(lines, 'INTERVAL_COMPLETE', 'MAINTENANCE_COMPLETE') WHERE lines LIKE '%INTERVAL_COMPLETE%'",
        )
        db.execSQL("UPDATE reminder_logs SET run_kind_shown = 'MAINTENANCE' WHERE run_kind_shown = 'INTERVAL'")
        // 018 주간 리포트 짚어보기 카드(서버 JSON 그대로). 판정·거리는 두고 종류만 바꾼다. revision은 그대로 둬서 서버 V43이 올린 값을 받는다.
        db.execSQL(
            "UPDATE weekly_reports SET picks = REPLACE(picks, '\"kind\":\"INTERVAL\"', '\"kind\":\"MAINTENANCE\"') " +
                "WHERE picks LIKE '%\"kind\":\"INTERVAL\"%'",
        )
    }

    private fun ids(
        db: SupportSQLiteDatabase,
        sql: String,
    ): Set<String> =
        buildSet {
            db.query(sql).use { cursor ->
                while (cursor.moveToNext()) add(cursor.getString(0))
            }
        }

    private fun rewriteOutbox(
        db: SupportSQLiteDatabase,
        intervalRuns: Set<String>,
    ) {
        val rows = mutableListOf<Pair<String, String>>()
        // LIKE는 ASCII 대소문자를 가리지 않아 INTERVAL 값과 intervals 키를 함께 찾는다.
        db.query("SELECT mutation_id, payload, entity_id FROM outbox").use { cursor ->
            while (cursor.moveToNext()) {
                val payload = cursor.getString(1)
                if (cursor.getString(2) in intervalRuns || payload.contains("interval", ignoreCase = true)) {
                    rows += cursor.getString(0) to payload
                }
            }
        }
        rows.forEach { (mutationId, payload) ->
            val parsed = runCatching { json.parseToJsonElement(payload) }.getOrNull() ?: return@forEach
            val cleaned = clean(parsed)
            if (cleaned != parsed) {
                db.execSQL(
                    "UPDATE outbox SET payload = ? WHERE mutation_id = ?",
                    arrayOf<Any>(json.encodeToString(JsonElement.serializer(), cleaned), mutationId),
                )
            }
        }
    }

    private fun clean(element: JsonElement): JsonElement =
        when (element) {
            is JsonObject -> {
                val kept = element.filterKeys { it !in REMOVED_KEYS }.mapValues { clean(it.value) }
                // report 영역: 전체 비율이 없으면 통과 값도 없다.
                if (kept["inRangeTimeRatio"] == JsonNull && kept["passed"].let { it != null && it != JsonNull }) {
                    JsonObject(kept + ("passed" to JsonNull))
                } else {
                    JsonObject(kept)
                }
            }

            is JsonArray -> {
                JsonArray(element.map(::clean))
            }

            is JsonPrimitive -> {
                if (element.isString) RENAMED[element.content]?.let(::JsonPrimitive) ?: element else element
            }
        }
}
