package com.learnrun.core.data.db

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.learnrun.core.data.db.mapper.toDomain
import com.learnrun.core.data.db.mapper.toEntity
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.stage.Journey
import com.learnrun.core.domain.model.stage.JourneyEndReason
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.model.stage.JourneyStartBasis
import com.learnrun.core.domain.model.stage.LadderReplacementHistory
import com.learnrun.core.domain.model.stage.LadderReplacementReason
import com.learnrun.core.fixtures.SampleRunGenerator
import com.learnrun.core.fixtures.SampleScenario
import com.learnrun.core.fixtures.fake.FixedClock
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class JourneyContractMigrationTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun id(n: Int) = Id(UUID.fromString("00000000-0000-4000-8000-${n.toString().padStart(12, '0')}"))

    private val at = Instant.parse("2026-11-06T00:00:00Z")

    private fun journey(n: Int = 1) =
        Journey(
            id(n),
            id(99),
            JourneyKind.EXTEND,
            Axis.DURATION,
            Goal(Axis.DURATION, durationMs = 1_800_000),
            Goal(Axis.DURATION, durationMs = 1_800_000, distanceMeters = 5000.0),
            id(88),
            17,
            JourneyStartBasis.MEASUREMENT,
            id(77),
            at,
            null,
            null,
        )

    @Test
    fun `여정이 왕복하고 진행 중 여정은 사용자당 하나만 둔다`() =
        runTest {
            val db = Room.inMemoryDatabaseBuilder(context, LearnRunDatabase::class.java).build()
            try {
                val dao = db.journeyDao()
                dao.upsertJourneys(listOf(journey().toEntity()))
                assertEquals(journey(), dao.getJourney(id(1).toString())!!.toDomain())
                try {
                    dao.upsertJourneys(listOf(journey(2).toEntity()))
                    fail("진행 중인 여정 두 개를 저장했다")
                } catch (_: IllegalArgumentException) {
                    assertNull(dao.getJourney(id(2).toString()))
                }
                val ended = journey().copy(endedAt = at.plusSeconds(1), endReason = JourneyEndReason.NEXT_JOURNEY)
                dao.upsertJourneys(listOf(journey(2).toEntity(), ended.toEntity()))
                assertEquals(ended, dao.getJourney(id(1).toString())!!.toDomain())
                assertEquals(2, dao.listJourneys(id(99).toString()).size)
            } finally {
                db.close()
            }
        }

    @Test
    fun `스테이지와 예약과 전환 이력의 여정 필드가 왕복한다`() =
        runTest {
            val db = Room.inMemoryDatabaseBuilder(context, LearnRunDatabase::class.java).build()
            try {
                val bundle = SampleRunGenerator.generate(SampleScenario.FIRST_VALID, 42, FixedClock(at, ZoneId.of("Asia/Seoul")), id(99))
                val state = bundle.stageState!!.copy(journeyId = id(1), journeyKind = JourneyKind.EXTEND)
                val reservation = bundle.ladderReservations.single().copy(appliedJourneyId = id(1), journeyKind = JourneyKind.EXTEND)
                val history =
                    LadderReplacementHistory(
                        id(2),
                        id(99),
                        id(3),
                        id(4),
                        LadderReplacementReason.NEXT_JOURNEY,
                        id(5),
                        null,
                        at,
                        at,
                        LocalDate.parse("2026-11-02"),
                        30,
                        1,
                        Axis.DURATION,
                        journey().finalGoal,
                        previousJourneyId = id(6),
                        newJourneyId = id(1),
                        newJourneyKind = JourneyKind.EXTEND,
                        referenceMeasurementId = id(7),
                    )
                val dao = db.stageDao()
                dao.upsertMeasurements(bundle.measurements.map { it.toEntity() })
                dao.upsertStage(state.toEntity())
                dao.upsertReservations(listOf(reservation.toEntity()))
                dao.insertHistory(listOf(history.toEntity()))
                assertEquals(state, dao.getStage(id(99).toString())!!.toDomain())
                assertEquals(reservation, dao.getReservation(reservation.id.toString())!!.toDomain())
                assertEquals(history, dao.getHistory(id(2).toString())!!.toDomain())
            } finally {
                db.close()
            }
        }

    @Test
    fun `23에서 24로 올려도 이전 기록 수치와 새 필드 null은 그대로다`() {
        val name = "journey-contract-migration.db"
        context.deleteDatabase(name)
        oldDatabase(name).use { helper ->
            val db = helper.writableDatabase
            val values =
                mutableMapOf<String, Any>(
                    "id" to "old-run",
                    "user_id" to "old-user",
                    "moving_ms" to 1_500_000L,
                    "distance_meters" to 3100.0,
                )
            db.query("PRAGMA table_info(runs)").use { cursor ->
                while (cursor.moveToNext()) {
                    val column = cursor.getString(1)
                    if (cursor.getInt(3) == 1 && cursor.isNull(4) && column !in values) {
                        values[column] = if (cursor.getString(2) == "TEXT") "" else 0
                    }
                }
            }
            db.execSQL(
                "INSERT INTO runs (${values.keys.joinToString()}) VALUES (${values.keys.joinToString { "?" }})",
                values.values.toTypedArray(),
            )
        }
        val database = Room.databaseBuilder(context, LearnRunDatabase::class.java, name).addMigrations(*LearnRunMigrations.ALL).build()
        try {
            val db = database.openHelper.writableDatabase
            assertEquals(28, db.version)
            db
                .query(
                    "SELECT moving_ms, distance_meters, journey_id, journey_kind, stage_rule_version, max_continuous_distance_meters FROM runs WHERE id = 'old-run'",
                ).use {
                    it.moveToFirst()
                    assertEquals(1_500_000L, it.getLong(0))
                    assertEquals(3100.0, it.getDouble(1), 0.0)
                    for (column in 2..5) assertEquals(true, it.isNull(column))
                }
            db.query("SELECT COUNT(*) FROM journeys").use {
                it.moveToFirst()
                assertEquals(0, it.getInt(0))
            }
            db.query("SELECT COUNT(*) FROM run_fixed_time_distance_measurements").use {
                it.moveToFirst()
                assertEquals(0, it.getInt(0))
            }
        } finally {
            database.close()
            context.deleteDatabase(name)
        }
    }

    private fun oldDatabase(name: String): SupportSQLiteOpenHelper {
        val schema = JSONObject(File("schemas/com.learnrun.core.data.db.LearnRunDatabase/23.json").readText()).getJSONObject("database")
        return FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration
                .builder(context)
                .name(name)
                .callback(
                    object : SupportSQLiteOpenHelper.Callback(23) {
                        override fun onCreate(db: SupportSQLiteDatabase) {
                            val entities = schema.getJSONArray("entities")
                            for (i in 0 until entities.length()) {
                                val entity = entities.getJSONObject(i)
                                val table = entity.getString("tableName")
                                db.execSQL(entity.getString("createSql").replace("\${TABLE_NAME}", table))
                                val indices = entity.optJSONArray("indices") ?: continue
                                for (j in 0 until indices.length()) {
                                    db.execSQL(
                                        indices.getJSONObject(j).getString("createSql").replace("\${TABLE_NAME}", table),
                                    )
                                }
                            }
                            val views = schema.getJSONArray("views")
                            for (i in 0 until views.length()) {
                                val view = views.getJSONObject(i)
                                db.execSQL(view.getString("createSql").replace("\${VIEW_NAME}", view.getString("viewName")))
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
    }
}
