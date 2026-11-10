package com.learnrun.core.data.db

import android.content.Context
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.learnrun.core.data.db.mapper.toDomain
import com.learnrun.core.domain.model.run.RunKind
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * 21→22: 007 인터벌 러닝 제거(2026-11-05). 저장된 인터벌 러닝은 거리·시간·결과를 그대로 둔 기록 유지가 되고,
 * 구간 표는 지워지며 이미 받은 XP 금액은 바뀌지 않는다. 보내지 않은 outbox 본문에서도 인터벌 값을 지운다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class IntervalRemovalMigrationTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun `21에서 22로 올리면 인터벌 러닝은 구간 없이 기록 유지로 남는다`() =
        runTest {
            val name = "learnrun-interval-removal-migration-test.db"
            context.deleteDatabase(name)
            val schema = JSONObject(File("$SCHEMA_DIR/21.json").readText()).getJSONObject("database")
            oldDatabase(name, schema).use { helper ->
                IntervalRemovalFixture.insertVersion21(helper.writableDatabase)
            }

            val database =
                Room
                    .databaseBuilder(context, LearnRunDatabase::class.java, name)
                    .setJournalMode(RoomDatabase.JournalMode.TRUNCATE)
                    .addMigrations(*LearnRunMigrations.ALL)
                    .build()
            try {
                val db = database.openHelper.writableDatabase
                assertEquals(26, db.version)
                IntervalRemovalFixture.assertVersion22(db)

                // Room이 바뀐 행을 그대로 읽는다. 거리·이동 시간·결과 통과 값은 그대로다.
                val run = database.runDao().getAggregate(IntervalRemovalFixture.RUN)!!.toDomain()
                assertEquals(RunKind.MAINTENANCE, run.kind)
                assertEquals(3_100.0, run.tracking.distanceMeters, 0.0)
                assertEquals(1_560_000L, run.tracking.movingMs)
                assertEquals(true, run.tracking.completed)
                val other = database.runDao().getAggregate(IntervalRemovalFixture.OTHER_RUN)!!.toDomain()
                assertEquals(RunKind.CHALLENGE, other.kind)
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
