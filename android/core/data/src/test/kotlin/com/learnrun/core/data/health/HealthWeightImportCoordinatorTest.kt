package com.learnrun.core.data.health

import androidx.test.core.app.ApplicationProvider
import com.learnrun.core.data.records.WeightRecordRepositoryImpl
import com.learnrun.core.data.records.WeightTrendReader
import com.learnrun.core.data.repository.TestAccount
import com.learnrun.core.data.stage.ClockTicker
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.records.HcImportResult
import com.learnrun.core.domain.records.HealthConnectWeight
import com.learnrun.core.domain.records.ManualWeightInput
import com.learnrun.core.domain.records.WeightEntryPoint
import com.learnrun.core.domain.records.WeightRecordRepository
import com.learnrun.core.domain.records.WeightRecordSource
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.UUID

/** 013 Health Connect 가져오기를 011의 실제 체중 저장소에 연결해 중복·현재 체중·재시도를 확인한다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class HealthWeightImportCoordinatorTest {
    private val owner = Id(UUID.fromString("0a6b1d4e-2f8c-4e71-8c55-3b9d00000427"))
    private val zone = ZoneId.of("Asia/Seoul")
    private val seoul = ZoneOffset.ofHours(9)

    // 2026-10-23 15:00 KST
    private val now = Instant.parse("2026-10-23T06:00:00Z")
    private val clock = FixedClock(now, zone)
    private lateinit var account: TestAccount
    private lateinit var records: WeightRecordRepositoryImpl
    private var failure: DomainResult.Failure? = null
    private val source = FakeSource()
    private val permissions = HealthConnectPermissionStore(source)
    private val store = HealthConnectSyncStore()
    private val reader = FakeReader()
    private lateinit var coordinator: HealthWeightImportCoordinator

    @Before
    fun setUp() {
        account = TestAccount.open(owner)
        val ids = SeededIdGenerator(427)
        records = WeightRecordRepositoryImpl(account.databases, OutboxWriter(ids), clock, ids)
        val writes =
            object : WeightRecordRepository by records {
                override suspend fun upsertFromHealthConnect(items: List<HealthConnectWeight>): DomainResult<HcImportResult> =
                    failure ?: records.upsertFromHealthConnect(items)
            }
        coordinator = HealthWeightImportCoordinator(reader, store, writes, permissions)
    }

    @After
    fun tearDown() = account.close()

    private fun weight(
        id: String,
        hoursAgo: Long,
        kg: Double,
    ) = HealthConnectWeight(id, now.minusSeconds(hoursAgo * 3_600), seoul, kg)

    private suspend fun currentWeight() =
        account.db
            .userProfileDao()
            .get(owner.toString())
            ?.currentWeightKg

    @Test
    fun `어제와 오늘 체중을 읽으면 둘 다 추이에 남고 가장 최근 값이 현재 체중이 된다`() =
        runTest {
            reader.next = WeightChanges(listOf(weight("y", 24, 70.2), weight("t", 1, 69.8)), "t1")

            assertEquals(WeightImportOutcome.IMPORTED, coordinator.import(owner))

            assertEquals(listOf(70.2, 69.8), records.observeAll().first().map { it.weightKg })
            assertEquals(69.8, currentWeight())
            val trend =
                WeightTrendReader(
                    account.databases,
                    clock,
                    ClockTicker(ApplicationProvider.getApplicationContext(), clock),
                ).observe().first()
            assertEquals(listOf(LocalDate.of(2026, 10, 22), LocalDate.of(2026, 10, 23)), trend.points.map { it.localDate })
            assertEquals(listOf(70.2, 69.8), trend.points.map { it.weightKg })
            assertEquals(listOf(WeightRecordSource.HEALTH_CONNECT, WeightRecordSource.HEALTH_CONNECT), trend.points.map { it.source })
            assertEquals("t1", store.weightToken(owner))
            assertEquals(listOf<String?>(null), reader.tokens)
        }

    @Test
    fun `같은 원본을 두 번 읽어도 한 번만 남는다`() =
        runTest {
            reader.next = WeightChanges(listOf(weight("t", 1, 69.8)), "t1")
            coordinator.import(owner)
            reader.next = WeightChanges(listOf(weight("t", 1, 69.8)), "t2")

            assertEquals(WeightImportOutcome.NOTHING_NEW, coordinator.import(owner))

            assertEquals(1, records.observeAll().first().size)
            assertEquals("t2", store.weightToken(owner))
            assertEquals(listOf(null, "t1"), reader.tokens)
        }

    @Test
    fun `30kg 미만이나 200kg 초과는 넣지 않는다`() =
        runTest {
            reader.next = WeightChanges(listOf(weight("low", 3, 29.9), weight("high", 2, 200.1), weight("ok", 1, 200.0)), "t1")

            coordinator.import(owner)

            assertEquals(listOf(200.0), records.observeAll().first().map { it.weightKg })
            assertEquals(200.0, currentWeight())
        }

    @Test
    fun `같은 날 직접 입력이 있으면 현재 체중은 직접 입력을 우선하고 원본은 둘 다 남는다`() =
        runTest {
            records.addManual(ManualWeightInput(now.minusSeconds(5 * 3_600), zone, 70.5), WeightEntryPoint.RECORDS)
            reader.next = WeightChanges(listOf(weight("t", 1, 70.1)), "t1")

            coordinator.import(owner)

            assertEquals(listOf(70.5, 70.1), records.observeAll().first().map { it.weightKg })
            assertEquals(70.5, currentWeight())
            val trend =
                WeightTrendReader(
                    account.databases,
                    clock,
                    ClockTicker(ApplicationProvider.getApplicationContext(), clock),
                ).observe().first()
            assertEquals(1, trend.points.size)
            val point = trend.points.single()
            assertEquals(LocalDate.of(2026, 10, 23), point.localDate)
            assertEquals(70.5, point.weightKg)
            assertEquals(WeightRecordSource.MANUAL, point.source)
            assertEquals(
                records
                    .observeAll()
                    .first()
                    .single { it.source == WeightRecordSource.MANUAL }
                    .id,
                point.recordId,
            )
        }

    @Test
    fun `체중 읽기 권한이 없으면 읽지 않고 토큰도 남기지 않는다`() =
        runTest {
            source.granted = setOf(HealthConnectPermissionStore.READ_HEART_RATE)
            reader.next = WeightChanges(listOf(weight("t", 1, 69.8)), "t1")

            assertEquals(WeightImportOutcome.NO_PERMISSION, coordinator.import(owner))

            assertEquals(emptyList<String?>(), reader.tokens)
            assertNull(store.weightToken(owner))
        }

    @Test
    fun `저장에 실패하면 토큰을 남기지 않아 다음에 같은 구간을 다시 읽는다`() =
        runTest {
            failure = DomainResult.Failure(DomainError.Offline)
            reader.next = WeightChanges(listOf(weight("t", 1, 69.8)), "t1")

            assertEquals(WeightImportOutcome.FAILED, coordinator.import(owner))
            assertNull(store.weightToken(owner))

            failure = null
            assertEquals(WeightImportOutcome.IMPORTED, coordinator.import(owner))
            assertEquals(listOf(null, null), reader.tokens)
        }

    @Test
    fun `읽기가 실패해도 예외를 밖으로 내지 않는다`() =
        runTest {
            reader.failure = IllegalStateException("provider busy")

            assertEquals(WeightImportOutcome.FAILED, coordinator.import(owner))
            assertNull(store.weightToken(owner))
        }

    private class FakeReader : HealthWeightChangesReader {
        var next = WeightChanges(emptyList(), "none")
        var failure: Exception? = null
        val tokens = mutableListOf<String?>()

        override suspend fun readSince(token: String?): WeightChanges {
            failure?.let { throw it }
            tokens += token
            return next
        }
    }

    private class FakeSource : HealthConnectPermissionSource {
        var granted: Set<String> = setOf(HealthConnectPermissionStore.READ_WEIGHT)

        override fun isAvailable(): Boolean = true

        override suspend fun grantedPermissions(): Set<String> = granted
    }
}
