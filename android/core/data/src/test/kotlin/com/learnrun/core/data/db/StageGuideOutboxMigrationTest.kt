package com.learnrun.core.data.db

import android.content.Context
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** 18→19 수동 migration. -405 수정 전에 판정보다 먼저 보내 거절된 주간 안내 행만 지운다(S15P31E104-410). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class StageGuideOutboxMigrationTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun `18에서 19로 올리면 규칙 위반으로 거절된 주간 안내 행만 지운다`() =
        runTest {
            val name = "learnrun-stage-guide-outbox-migration-test.db"
            context.deleteDatabase(name)
            val schema = JSONObject(File("$SCHEMA_DIR/18.json").readText()).getJSONObject("database")
            oldDatabase(name, schema).use { helper ->
                val db = helper.writableDatabase
                db.outbox("stuck-guide", "stage-guide", "CONFLICT", "REJECTED:STAGE_RULE_VIOLATION")
                db.outbox("other-rejected-guide", "stage-guide", "CONFLICT", "REJECTED:VALIDATION_FAILED")
                db.outbox("revision-conflict-guide", "stage-guide", "CONFLICT", "CONFLICT:REVISION_CONFLICT")
                db.outbox("pending-guide", "stage-guide", "PENDING", null)
                db.outbox("rejected-ladder", "stage-ladder", "CONFLICT", "REJECTED:STAGE_RULE_VIOLATION")
            }

            val database =
                Room
                    .databaseBuilder(context, LearnRunDatabase::class.java, name)
                    .setJournalMode(RoomDatabase.JournalMode.TRUNCATE)
                    .addMigrations(*LearnRunMigrations.ALL)
                    .build()
            try {
                assertEquals(30, database.openHelper.writableDatabase.version)
                assertEquals(
                    setOf("other-rejected-guide", "revision-conflict-guide", "pending-guide", "rejected-ladder"),
                    database
                        .outboxDao()
                        .listAll()
                        .map { it.mutationId }
                        .toSet(),
                )
            } finally {
                database.close()
                context.deleteDatabase(name)
            }
        }

    private fun SupportSQLiteDatabase.outbox(
        mutationId: String,
        section: String,
        state: String,
        lastError: String?,
    ) = execSQL(
        """
        INSERT INTO outbox (mutation_id, user_id, entity_id, kind, section, base_revision, local_revision, payload,
            state, attempts, next_attempt_at, last_error)
        VALUES (?, 'u-1', ?, 'REGISTERED', ?, 0, 0, '{}', ?, 1, NULL, ?)
        """.trimIndent(),
        arrayOf(mutationId, "entity-$mutationId", section, state, lastError),
    )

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

    private companion object {
        const val SCHEMA_DIR = "schemas/com.learnrun.core.data.db.LearnRunDatabase"
    }
}
