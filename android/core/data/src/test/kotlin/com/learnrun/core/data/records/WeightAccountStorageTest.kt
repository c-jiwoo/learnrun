package com.learnrun.core.data.records

import android.content.Context
import android.content.ContextWrapper
import android.database.DatabaseErrorHandler
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import app.cash.turbine.test
import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.records.HcImportResult
import com.learnrun.core.domain.records.HealthConnectWeight
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.nio.file.Files
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WeightAccountStorageTest {
    @Test
    fun `WEIGHT_ACCOUNT live query switches accounts and purge removes weights with their outbox`() =
        runTest {
            val directory = Files.createTempDirectory("weight-").toFile()
            val context = DatabaseContext(ApplicationProvider.getApplicationContext(), directory)
            val databases = UserDatabaseProvider(context)
            val first = Id(UUID.randomUUID())
            val second = Id(UUID.randomUUID())
            val ids = SeededIdGenerator(1119)
            val clock = FixedClock(Instant.parse("2026-10-23T12:00:00Z"), ZoneId.of("Asia/Seoul"))
            val repository = WeightRecordRepositoryImpl(databases, OutboxWriter(ids), clock, ids)
            val input = HealthConnectWeight("same-external-id", clock.now(), ZoneOffset.ofHours(9), 70.123)
            try {
                repository.observeAll().test {
                    assertTrue(awaitItem().isEmpty())
                    // DB를 먼저 열어 파일 오류가 DomainResult.Unavailable로 가려지지 않게 한다.
                    databases.open(first).openHelper.writableDatabase
                    // 첫 계정의 빈 결과는 직전의 잠금 상태와 같아 distinctUntilChanged에서 생략된다.
                    assertEquals(DomainResult.Success(HcImportResult(1, 0, 0)), repository.upsertFromHealthConnect(listOf(input)))
                    val firstRecords = awaitItem()
                    assertEquals(first, firstRecords.single().userId)
                    val firstOutbox = databases.require().outboxDao().listAll()
                    databases.lock()
                    assertTrue(awaitItem().isEmpty())
                    databases.open(second).openHelper.writableDatabase
                    assertEquals(
                        DomainResult.Success(HcImportResult(1, 0, 0)),
                        repository.upsertFromHealthConnect(listOf(input.copy(weightKg = 80.123))),
                    )
                    assertEquals(second, awaitItem().single().userId)
                    databases.lock()
                    assertTrue(awaitItem().isEmpty())
                    databases.open(first)
                    assertEquals(firstRecords, awaitItem())
                    assertEquals(firstOutbox, databases.require().outboxDao().listAll())
                    databases.delete(first)
                    assertTrue(awaitItem().isEmpty())
                    assertFalse(context.getDatabasePath(UserDatabaseProvider.fileName(first)).exists())
                    databases.open(first)
                    assertTrue(
                        databases
                            .require()
                            .weightRecordDao()
                            .listAll(first.toString())
                            .isEmpty(),
                    )
                    assertTrue(
                        databases
                            .require()
                            .outboxDao()
                            .listAll()
                            .isEmpty(),
                    )
                    databases.open(second)
                    assertEquals(second, awaitItem().single().userId)
                    assertEquals(
                        80.123,
                        databases
                            .require()
                            .userProfileDao()
                            .get(second.toString())!!
                            .currentWeightKg!!,
                        0.0,
                    )
                    cancelAndIgnoreRemainingEvents()
                }
            } finally {
                databases.delete(first)
                databases.delete(second)
                directory.delete()
            }
        }

    /** 긴 테스트 이름이 포함된 Robolectric 경로 대신 짧은 임시 폴더에서 실제 DB 파일을 연다. */
    private class DatabaseContext(
        base: Context,
        private val directory: File,
    ) : ContextWrapper(base) {
        override fun getApplicationContext(): Context = this

        override fun getDatabasePath(name: String): File = File(directory, name)

        override fun openOrCreateDatabase(
            name: String,
            mode: Int,
            factory: SQLiteDatabase.CursorFactory?,
        ): SQLiteDatabase = openOrCreateDatabase(name, mode, factory, null)

        override fun openOrCreateDatabase(
            name: String,
            mode: Int,
            factory: SQLiteDatabase.CursorFactory?,
            errorHandler: DatabaseErrorHandler?,
        ): SQLiteDatabase =
            SQLiteDatabase.openOrCreateDatabase(getDatabasePath(name).absolutePath, factory, errorHandler).also { database ->
                if (mode and MODE_ENABLE_WRITE_AHEAD_LOGGING != 0) database.enableWriteAheadLogging()
            }

        override fun deleteDatabase(name: String): Boolean = SQLiteDatabase.deleteDatabase(getDatabasePath(name))
    }
}
