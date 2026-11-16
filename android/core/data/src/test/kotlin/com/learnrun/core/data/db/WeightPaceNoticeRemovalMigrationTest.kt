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

/** 29→30: 주간 감량 속도 안내(011 FR-026) 제거. weight_pace_notices 표만 빠지고 체중 기록은 그대로다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WeightPaceNoticeRemovalMigrationTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun `29에서 30으로 올리면 감량 속도 안내 표가 빠지고 체중 기록은 남는다`() =
        runTest {
            val name = "learnrun-weight-pace-notice-removal-migration-test.db"
            context.deleteDatabase(name)
            val schema = JSONObject(File("$SCHEMA_DIR/29.json").readText()).getJSONObject("database")
            oldDatabase(name, schema).use { helper ->
                val db = helper.writableDatabase
                db.execSQL(
                    """
                    INSERT INTO weight_records (id, user_id, measured_at, zone_id, local_date, weight_kg,
                        source, entry_point, created_at, sync_state)
                    VALUES ('old-weight', 'u-1', 1792368000000, 'Asia/Seoul', '2026-10-19', 70.2,
                        'MANUAL', 'RECORDS', 1792368000000, 'SYNCED')
                    """.trimIndent(),
                )
                db.execSQL(
                    "INSERT INTO weight_pace_notices (user_id, belonging_week, shown_at, loss_kg) " +
                        "VALUES ('u-1', '2026-10-19', 1792368000000, 1.5)",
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
                db.query("SELECT name FROM sqlite_master WHERE type = 'table' AND name = 'weight_pace_notices'").use {
                    assertFalse(it.moveToFirst())
                }
                db.query("SELECT weight_kg FROM weight_records WHERE id = 'old-weight'").use {
                    it.moveToFirst()
                    assertEquals(70.2, it.getDouble(0), 0.0)
                }
            } finally {
                database.close()
                context.deleteDatabase(name)
            }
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
