package com.learnrun.core.data.db

import android.content.Context
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.learnrun.core.domain.model.Experience
import com.learnrun.core.domain.onboarding.OnboardingStep
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * 30→31: 온보딩 맞춤 질문 제거. 프로필 답 열과 진행 상태 선택지 열이 빠지고, RUN_ANSWER까지 저장한 진행 상태와
 * 보내지 않은 온보딩 outbox 본문은 EXPERIENCE로 바뀐다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RunAnswerRemovalMigrationTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun `30에서 31로 올리면 맞춤 질문 열이 빠지고 진행 상태는 경험 단계로 남는다`() =
        runTest {
            val name = "learnrun-run-answer-removal-migration-test.db"
            context.deleteDatabase(name)
            val schema = JSONObject(File("$SCHEMA_DIR/30.json").readText()).getJSONObject("database")
            oldDatabase(name, schema).use { helper ->
                val db = helper.writableDatabase
                db.execSQL(
                    """
                    INSERT INTO user_profiles (user_id, experience, continuous_run_answer_minutes, current_weight_kg, default_run_mode,
                        notification_days, watch_connected, weekly_report_notification_receive)
                    VALUES ('u-1', 'PAST', 5, 70.2, 'PHONE', '[]', 0, 1)
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    INSERT INTO onboarding_progress (user_id, last_saved_step, started_at, last_saved_at, run_answer_choice)
                    VALUES ('u-1', 'RUN_ANSWER', 1792368000000, 1792368020000, 'FROM_5_TO_10')
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    INSERT INTO outbox (mutation_id, user_id, entity_id, kind, section, base_revision, local_revision,
                        payload, state, attempts)
                    VALUES ('m-1', 'u-1', 'u-1', 'REGISTERED', 'ONBOARDING_PROGRESS', -1, 0,
                        '{"mutationId":"m-1","baseRevision":-1,"progress":{"lastSavedStep":"RUN_ANSWER","runAnswerChoice":"FROM_5_TO_10"}}',
                        'PENDING', 0)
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
                assertEquals(32, db.version)
                assertFalse("continuous_run_answer_minutes" in columns(db, "user_profiles"))
                assertFalse("run_answer_choice" in columns(db, "onboarding_progress"))

                val profile = database.userProfileDao().get("u-1")!!
                assertEquals(Experience.PAST, profile.experience)
                assertEquals(70.2, profile.currentWeightKg!!, 0.0)
                assertEquals(OnboardingStep.EXPERIENCE, database.onboardingProgressDao().get("u-1")!!.lastSavedStep)
                db.query("SELECT payload FROM outbox WHERE mutation_id = 'm-1'").use {
                    it.moveToFirst()
                    assertTrue(it.getString(0).contains("\"lastSavedStep\":\"EXPERIENCE\""))
                }
            } finally {
                database.close()
                context.deleteDatabase(name)
            }
        }

    private fun columns(
        db: SupportSQLiteDatabase,
        table: String,
    ): List<String> =
        db.query("PRAGMA table_info($table)").use { cursor ->
            buildList { while (cursor.moveToNext()) add(cursor.getString(cursor.getColumnIndexOrThrow("name"))) }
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
