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
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** 32→33: 맞바람 구간 저장 제거. run_segments의 맞바람 열과 HEADWIND 행만 빠지고 다른 구간은 그대로다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class HeadwindSegmentRemovalMigrationTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun `32에서 33으로 올리면 맞바람 구간과 열이 빠지고 다른 구간은 남는다`() =
        runTest {
            val name = "learnrun-headwind-segment-removal-migration-test.db"
            context.deleteDatabase(name)
            val schema = JSONObject(File("$SCHEMA_DIR/32.json").readText()).getJSONObject("database")
            oldDatabase(name, schema).use { helper ->
                val db = helper.writableDatabase
                insertRun(db, schema, "old-run")
                db.execSQL(
                    """
                    INSERT INTO run_segments (run_id, seq, kind, started_at, ended_at, heading_degrees, headwind_mps, announced)
                    VALUES ('old-run', 0, 'SIGNAL_LOST', 1792368000000, 1792368010000, NULL, NULL, 0),
                        ('old-run', 1, 'HEADWIND', 1792368020000, 1792368030000, 270.0, 6.0, 1)
                    """.trimIndent(),
                )
            }

            val database =
                Room
                    .databaseBuilder(context, LearnRunDatabase::class.java, name)
                    .setJournalMode(RoomDatabase.JournalMode.TRUNCATE)
                    .addMigrations(*LearnRunMigrations.ALL)
                    .build()
            try {
                val db = database.openHelper.writableDatabase
                assertEquals(33, db.version)
                val columns =
                    db.query("PRAGMA table_info(run_segments)").use { cursor ->
                        buildList { while (cursor.moveToNext()) add(cursor.getString(cursor.getColumnIndexOrThrow("name"))) }
                    }
                assertFalse(columns.any { it in listOf("heading_degrees", "headwind_mps", "announced") })
                val kinds =
                    db.query("SELECT kind FROM run_segments WHERE run_id = 'old-run' ORDER BY seq").use { cursor ->
                        buildList { while (cursor.moveToNext()) add(cursor.getString(0)) }
                    }
                assertEquals(listOf("SIGNAL_LOST"), kinds)
            } finally {
                database.close()
                context.deleteDatabase(name)
            }
        }

    // 구간 표가 runs를 참조하므로 NOT NULL 열만 형식에 맞는 값으로 채운 run 하나를 넣는다.
    private fun insertRun(
        db: SupportSQLiteDatabase,
        schema: JSONObject,
        id: String,
    ) {
        val entities = schema.getJSONArray("entities")
        val runs = (0 until entities.length()).map { entities.getJSONObject(it) }.single { it.getString("tableName") == "runs" }
        val fields = runs.getJSONArray("fields")
        val names = mutableListOf<String>()
        val values = mutableListOf<Any>()
        for (i in 0 until fields.length()) {
            val field = fields.getJSONObject(i)
            val column = field.getString("columnName")
            if (column != "id" && !field.optBoolean("notNull")) continue
            names += column
            values +=
                when {
                    column == "id" -> id
                    field.getString("affinity") == "TEXT" -> "x"
                    else -> 0
                }
        }
        db.execSQL(
            "INSERT INTO runs (${names.joinToString { "`$it`" }}) VALUES (${names.joinToString { "?" }})",
            values.toTypedArray(),
        )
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

    private companion object {
        const val SCHEMA_DIR = "schemas/com.learnrun.core.data.db.LearnRunDatabase"
    }
}
