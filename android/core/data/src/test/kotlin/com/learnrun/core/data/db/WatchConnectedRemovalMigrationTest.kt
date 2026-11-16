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

/** 31→32: 프로필 워치 연결 이력 제거. user_profiles.watch_connected 열만 빠지고 나머지 프로필 값은 그대로다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WatchConnectedRemovalMigrationTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun `31에서 32로 올리면 워치 연결 이력 열이 빠지고 프로필은 남는다`() =
        runTest {
            val name = "learnrun-watch-connected-removal-migration-test.db"
            context.deleteDatabase(name)
            val schema = JSONObject(File("$SCHEMA_DIR/31.json").readText()).getJSONObject("database")
            oldDatabase(name, schema).use { helper ->
                helper.writableDatabase.execSQL(
                    """
                    INSERT INTO user_profiles (user_id, current_weight_kg, birth_year, default_run_mode,
                        notification_days, watch_connected, weekly_report_notification_receive)
                    VALUES ('u-1', 70.2, 1995, 'PHONE', '[]', 1, 0)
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
                    db.query("PRAGMA table_info(user_profiles)").use { cursor ->
                        buildList { while (cursor.moveToNext()) add(cursor.getString(cursor.getColumnIndexOrThrow("name"))) }
                    }
                assertFalse("watch_connected" in columns)

                val profile = database.userProfileDao().get("u-1")!!
                assertEquals(70.2, profile.currentWeightKg!!, 0.0)
                assertEquals(1995, profile.birthYear)
                assertEquals(false, profile.weeklyReportNotificationReceive)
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
