package com.learnrun.core.data.db

import androidx.room.DeleteColumn
import androidx.room.migration.AutoMigrationSpec
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * 22→23: 자동 일시정지 제거(2026-11-06, S15P31E104-459). 프로필·시작 조건·진행 중 세션의 자동 일시정지 열은 AutoMigration이 지운다.
 * 이미 저장된 자동 일시정지는 그때 시간을 뺀 일시정지라 거리·시간을 그대로 둔 채 종류만 MANUAL로 바꾼다. 멈춤(판정 제외)으로 바꾸지 않는다.
 */
@DeleteColumn.Entries(
    DeleteColumn(tableName = "user_profiles", columnName = "auto_pause"),
    DeleteColumn(tableName = "runs", columnName = "auto_pause"),
    DeleteColumn(tableName = "run_sessions", columnName = "auto_pause_enabled"),
)
class AutoPauseRemovalMigrationSpec : AutoMigrationSpec {
    override fun onPostMigrate(db: SupportSQLiteDatabase) = AutoPauseRemoval.convert(db)
}

internal object AutoPauseRemoval {
    private const val REMOVED_KEY = "autoPause"
    private val json = Json

    fun convert(db: SupportSQLiteDatabase) {
        db.execSQL("UPDATE run_pauses SET kind = 'MANUAL' WHERE kind = 'AUTO'")
        // 자동 일시정지 중이던 세션은 수동 일시정지로 이어진다. 사용자가 재개 버튼을 눌러야 다시 간다.
        db.execSQL("UPDATE run_sessions SET pause_kind = 'MANUAL' WHERE pause_kind = 'AUTO'")
        rewriteOutbox(db)
    }

    // 보내지 않은 outbox 본문: 프로필 patch·run start의 autoPause 키를 빼고, tracking pauses의 AUTO를 MANUAL로 바꾼다.
    // 서버는 모르는 키를 받지 않으므로(V44) 키가 남으면 그 행은 계속 400으로 실패한다.
    private fun rewriteOutbox(db: SupportSQLiteDatabase) {
        val rows = mutableListOf<Pair<String, String>>()
        db.query("SELECT mutation_id, payload FROM outbox WHERE kind IN ('PROFILE', 'RUN')").use { cursor ->
            while (cursor.moveToNext()) {
                val payload = cursor.getString(1)
                if (payload.contains(REMOVED_KEY) || payload.contains("\"AUTO\"")) rows += cursor.getString(0) to payload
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
                JsonObject(
                    element
                        .filterKeys { it != REMOVED_KEY }
                        .mapValues { (key, value) -> if (key == "pauses") pauses(value) else clean(value) },
                )
            }

            is JsonArray -> {
                JsonArray(element.map(::clean))
            }

            is JsonPrimitive -> {
                element
            }
        }

    private fun pauses(element: JsonElement): JsonElement {
        if (element !is JsonArray) return element
        return JsonArray(
            element.map { pause ->
                if (pause is JsonObject && pause["kind"] == JsonPrimitive("AUTO")) {
                    JsonObject(pause + ("kind" to JsonPrimitive("MANUAL")))
                } else {
                    pause
                }
            },
        )
    }
}
