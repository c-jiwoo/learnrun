package com.learnrun.core.data.tracking

import android.content.Context
import android.database.sqlite.SQLiteConstraintException
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.learnrun.core.data.db.LearnRunDatabase
import com.learnrun.core.data.prerun.room.PRE_RUN_MIGRATION_2_3
import com.learnrun.core.data.records.RecordsMigrations
import com.learnrun.core.data.stage.room.StageMigrations
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

// T012: run_sessions 등록, 진행 중 세션 1개 제약, schema 1 → 현재 version migration.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RunSessionsSchemaTest {
    private lateinit var store: TrackingStore

    @Before
    fun setUp() {
        store = TrackingStore()
    }

    @After
    fun tearDown() = store.close()

    @Test
    fun `세션 행은 휴대폰에 하나만 만들 수 있다`() =
        runTest {
            val first = store.startRun()
            val second = store.startRun(TrackingStore.OTHER_RUN_ID)
            val dao = store.account.db.runSessionDao()
            dao.insert(store.session(first).toEntity())

            assertThrows(SQLiteConstraintException::class.java) {
                runBlocking { dao.insert(store.session(second).toEntity()) }
            }
            assertEquals(first, dao.active()?.toDomain()?.runId)
        }

    @Test
    fun `run을 지우면 세션 행도 지워진다`() =
        runTest {
            val runId = store.startRun()
            val db = store.account.db
            db.runSessionDao().insert(store.session(runId).toEntity())

            db.openHelper.writableDatabase.execSQL("DELETE FROM runs WHERE id = '$runId'")

            assertNull(db.runSessionDao().active())
        }

    @Test
    fun `schema 1 DB를 열면 run_sessions가 생기고 기존 표는 그대로다`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "migration-test.db"
        context.deleteDatabase(name)
        createVersion1(context.getDatabasePath(name))

        val migrated =
            Room
                .databaseBuilder(context, LearnRunDatabase::class.java, name)
                .addMigrations(
                    PRE_RUN_MIGRATION_2_3,
                    StageMigrations.MIGRATION_4_5,
                    StageMigrations.MIGRATION_8_9,
                    RecordsMigrations.MIGRATION_10_11,
                    RecordsMigrations.MIGRATION_11_12,
                    RecordsMigrations.MIGRATION_12_13,
                    StageMigrations.MIGRATION_18_19,
                ).allowMainThreadQueries()
                .build()
        try {
            val tables = mutableListOf<String>()
            migrated.openHelper.readableDatabase.query("SELECT name FROM sqlite_master WHERE type = 'table'").use { cursor ->
                while (cursor.moveToNext()) tables += cursor.getString(0)
            }
            assertEquals(true, "run_sessions" in tables)
            assertEquals(true, "runs" in tables)
            assertEquals(true, "prerun_drafts" in tables)
            assertEquals(24, migrated.openHelper.readableDatabase.version)
        } finally {
            migrated.close()
            context.deleteDatabase(name)
        }
    }

    /** export된 schema 1(schemas/…/1.json)의 생성 SQL로 version 1 DB를 만든다. */
    private fun createVersion1(file: File) {
        val schema =
            Json
                .parseToJsonElement(File(SCHEMA_1).readText())
                .jsonObject
                .getValue("database")
                .jsonObject
        file.parentFile?.mkdirs()
        val db = SQLiteDatabase.openOrCreateDatabase(file, null)
        try {
            schema.getValue("entities").jsonArray.forEach { entity ->
                val table =
                    entity.jsonObject
                        .getValue("tableName")
                        .jsonPrimitive.content
                db.execSQL(
                    entity.jsonObject
                        .getValue("createSql")
                        .jsonPrimitive.content
                        .replace("\${TABLE_NAME}", table),
                )
                entity.jsonObject["indices"]?.jsonArray?.forEach { index ->
                    db.execSQL(
                        index.jsonObject
                            .getValue("createSql")
                            .jsonPrimitive.content
                            .replace("\${TABLE_NAME}", table),
                    )
                }
            }
            schema.getValue("setupQueries").jsonArray.forEach { db.execSQL(it.jsonPrimitive.content) }
            db.version = 1
        } finally {
            db.close()
        }
    }

    private companion object {
        const val SCHEMA_1 = "schemas/com.learnrun.core.data.db.LearnRunDatabase/1.json"
    }
}
