package com.learnrun.core.data.db

import android.content.Context
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * 앱 builder가 쓰는 [LearnRunMigrations.ALL]과 AutoMigration으로 schema 1부터 현재 version까지 열리는지 본다.
 * 수동 migration을 목록에 빠뜨리면 Room이 "A migration from N to M was required but not found"로 실패한다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LearnRunMigrationsTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun `schema 1 opens at latest version with app migration list`() {
        val name = "learnrun-migrations-test.db"
        context.deleteDatabase(name)
        val schema = JSONObject(File("$SCHEMA_DIR/1.json").readText()).getJSONObject("database")
        oldDatabase(name, schema).use { helper ->
            helper.writableDatabase.execSQL(
                "INSERT INTO users (id, provider, nickname, created_at, status, account_hint) " +
                    "VALUES ('u-1', 'GOOGLE', '러너', 1793588400000, 'ACTIVE', '0123456789abcdef')",
            )
        }

        // Robolectric에서 첫 open의 WAL 전환이 실패하는 경로를 피하려고 journal만 바꾼다. 목록은 앱과 같다.
        val database =
            Room
                .databaseBuilder(context, LearnRunDatabase::class.java, name)
                .setJournalMode(RoomDatabase.JournalMode.TRUNCATE)
                .addMigrations(*LearnRunMigrations.ALL)
                .build()
        try {
            val db = database.openHelper.writableDatabase
            assertEquals(latestVersion(), db.version)
            db.query("SELECT nickname, account_hint FROM users WHERE id = 'u-1'").use { cursor ->
                assertEquals(1, cursor.count)
                cursor.moveToFirst()
                assertEquals("러너", cursor.getString(0))
                assertEquals("0123456789abcdef", cursor.getString(1))
            }
        } finally {
            database.close()
            context.deleteDatabase(name)
        }
    }

    private fun latestVersion(): Int =
        File(SCHEMA_DIR)
            .listFiles()
            .orEmpty()
            .mapNotNull { it.name.removeSuffix(".json").toIntOrNull() }
            .max()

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
