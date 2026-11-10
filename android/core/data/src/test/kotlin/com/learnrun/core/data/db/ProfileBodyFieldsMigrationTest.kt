package com.learnrun.core.data.db

import android.content.Context
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.learnrun.core.domain.model.Sex
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** 17→18 AutoMigration. 기존 프로필 행은 그대로 두고 height_cm·sex는 null로 시작한다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ProfileBodyFieldsMigrationTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun `17에서 18로 올리면 기존 프로필을 지키고 신장·성별은 null이다`() =
        runTest {
            val name = "learnrun-profile-body-migration-test.db"
            context.deleteDatabase(name)
            val schema = JSONObject(File("$SCHEMA_DIR/17.json").readText()).getJSONObject("database")
            oldDatabase(name, schema).use { helper ->
                helper.writableDatabase.execSQL(
                    """
                    INSERT INTO user_profiles (user_id, current_weight_kg, birth_year, default_run_mode, auto_pause,
                        notification_days, watch_connected, friend_notification_public, friend_notification_receive)
                    VALUES ('u-1', 70.2, 1995, 'PHONE', 1, '[]', 0, 1, 0)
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
                assertEquals(26, database.openHelper.writableDatabase.version)
                val migrated = database.userProfileDao().get("u-1")!!
                assertEquals(70.2, migrated.currentWeightKg!!, 0.0)
                assertEquals(1995, migrated.birthYear)
                assertEquals(true, migrated.friendNotificationPublic)
                assertEquals(false, migrated.friendNotificationReceive)
                assertNull(migrated.heightCm)
                assertNull(migrated.sex)

                database.userProfileDao().upsert(migrated.copy(heightCm = 172.5, sex = Sex.UNSPECIFIED))
                val saved = database.userProfileDao().get("u-1")!!
                assertEquals(172.5, saved.heightCm!!, 0.0)
                assertEquals(Sex.UNSPECIFIED, saved.sex)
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
