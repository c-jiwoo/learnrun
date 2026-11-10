package com.learnrun.core.data.db

import android.content.Context
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.learnrun.core.data.db.mapper.toDomain
import com.learnrun.core.domain.model.run.PauseKind
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * 22→23: 자동 일시정지 제거(2026-11-06). 프로필·시작 조건·세션의 자동 일시정지 열이 빠지고,
 * 저장된 AUTO 일시정지는 시간을 그대로 둔 MANUAL이 되며, 보내지 않은 outbox 본문에서도 autoPause 키와 AUTO 값이 사라진다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AutoPauseRemovalMigrationTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun `22에서 23으로 올리면 자동 일시정지 열이 빠지고 저장된 AUTO 일시정지는 MANUAL이 된다`() =
        runTest {
            val name = "learnrun-auto-pause-removal-migration-test.db"
            context.deleteDatabase(name)
            val schema = JSONObject(File("$SCHEMA_DIR/22.json").readText()).getJSONObject("database")
            oldDatabase(name, schema).use { helper ->
                AutoPauseRemovalFixture.insertVersion22(helper.writableDatabase)
            }

            val database =
                Room
                    .databaseBuilder(context, LearnRunDatabase::class.java, name)
                    .setJournalMode(RoomDatabase.JournalMode.TRUNCATE)
                    .addMigrations(*LearnRunMigrations.ALL)
                    .build()
            try {
                val db = database.openHelper.writableDatabase
                assertEquals(27, db.version)
                AutoPauseRemovalFixture.assertVersion23(db)

                // Room이 바뀐 행을 그대로 읽는다. 일시정지 시각은 그대로고 종류만 MANUAL이다.
                val run = database.runDao().getAggregate(AutoPauseRemovalFixture.RUN)!!.toDomain()
                assertEquals(1_500_000L, run.tracking.movingMs)
                assertEquals(listOf(PauseKind.MANUAL, PauseKind.MANUAL), run.tracking.pauses.map { it.kind })
                assertEquals(60_000L, run.tracking.pauses[0].let { it.endedAt!!.toEpochMilli() - it.startedAt.toEpochMilli() })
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
