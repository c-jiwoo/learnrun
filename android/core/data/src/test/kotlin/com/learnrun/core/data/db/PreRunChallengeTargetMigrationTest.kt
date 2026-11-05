package com.learnrun.core.data.db

import android.content.Context
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.prerun.PainArea
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** 19→20 AutoMigration. 남아 있던 준비 초안은 그대로 두고 홈에서 고른 도전 단계는 null로 시작한다(004 FR-019). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PreRunChallengeTargetMigrationTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun `19에서 20으로 올리면 준비 초안을 지키고 도전 단계는 null이다`() =
        runTest {
            val name = "learnrun-prerun-challenge-target-migration-test.db"
            context.deleteDatabase(name)
            val schema = JSONObject(File("$SCHEMA_DIR/19.json").readText()).getJSONObject("database")
            oldDatabase(name, schema).use { helper ->
                helper.writableDatabase.execSQL(
                    """
                    INSERT INTO prerun_drafts (user_id, draft_id, mode, assessment_type, selection_kind, selection_lower_stage,
                        pain, pain_areas, fatigue, created_at, updated_at)
                    VALUES ('$USER', '$DRAFT', 'STAGE', NULL, 'CHALLENGE', NULL, 1, '["KNEE"]', 3, 1792368000000, 1792368060000)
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
                assertEquals(21, database.openHelper.writableDatabase.version)
                val migrated = database.preRunDraftDao().get(USER)!!
                assertEquals(RunKind.CHALLENGE, migrated.selectionKind)
                assertEquals(true, migrated.pain)
                assertEquals(setOf(PainArea.KNEE), migrated.painAreas)
                assertEquals(3, migrated.fatigue)
                assertNull(migrated.selectionChallengeTarget)

                database.preRunDraftDao().upsert(migrated.copy(selectionChallengeTarget = 8))
                assertEquals(8, database.preRunDraftDao().get(USER)!!.selectionChallengeTarget)
                assertEquals(
                    8,
                    database
                        .preRunDraftDao()
                        .get(USER)!!
                        .toDomain()
                        .selectionChallengeTarget,
                )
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
        const val USER = "00000000-0000-0000-0000-000000000001"
        const val DRAFT = "00000000-0000-0000-0000-000000000002"
    }
}
