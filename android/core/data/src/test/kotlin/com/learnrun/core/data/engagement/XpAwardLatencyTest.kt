package com.learnrun.core.data.engagement

import androidx.test.core.app.ApplicationProvider
import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.domain.common.RandomIdGenerator
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.fixtures.SampleRunGenerator
import com.learnrun.core.fixtures.SampleScenario
import com.learnrun.core.fixtures.fake.FixedClock
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

/**
 * T017: 판정 확정(측정은 측정 결과 저장) 뒤 1초 안에 [DefaultXpRepository.observeRunAward]가 행을 내보낸다(plan Performance Goals).
 * 서버 없이 Room만 쓰므로 offline에서도 같다. 배지 표시는 feature:engagement XpEarnedBadgeTest가 본다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class XpAwardLatencyTest {
    private val clock = FixedClock(Instant.parse("2026-10-22T03:00:00Z"), ZoneId.of("Asia/Seoul"))
    private val owner = Id(UUID.fromString("11111111-1111-4111-8111-111111111111"))
    private lateinit var databases: UserDatabaseProvider

    @Before
    fun setUp() {
        databases = UserDatabaseProvider(ApplicationProvider.getApplicationContext())
    }

    @After
    fun tearDown() = runBlocking { databases.delete(owner) }

    @Test
    fun `기록 유지 판정 확정 뒤 1초 안에 +10 XP가 보인다`() =
        runBlocking {
            val run = stageRun()
            assertWithinOneSecond(run, measurement = null, expected = 10)
        }

    @Test
    fun `측정 결과 저장 뒤 1초 안에 +10 XP가 보인다`() =
        runBlocking {
            val bundle = SampleRunGenerator.generate(SampleScenario.FIRST_VALID, 12L, clock, owner)
            val run = bundle.runs.single { it.kind == RunKind.ASSESSMENT }
            assertWithinOneSecond(run, bundle.measurements.single(), expected = 10)
        }

    private suspend fun assertWithinOneSecond(
        run: RunRecord,
        measurement: com.learnrun.core.domain.model.stage.MeasurementResult?,
        expected: Int,
    ) {
        val db = databases.open(owner)
        val repository = DefaultXpRepository(databases)
        val writer = XpAwardWriter(XpAwardStore(), RandomIdGenerator, clock)

        val started = System.nanoTime()
        writer.record(db, run, measurement)
        val award = withTimeout(LIMIT_MS) { repository.observeRunAward(run.id).filterNotNull().first() }
        val elapsedMs = (System.nanoTime() - started) / 1_000_000

        assertEquals(expected, award.amount)
        assertTrue("판정 확정부터 ${elapsedMs}ms", elapsedMs < LIMIT_MS)
    }

    private fun stageRun(): RunRecord =
        SampleRunGenerator
            .generate(SampleScenario.MAINTENANCE, 12L, clock, owner)
            .runs
            .single { it.kind == RunKind.MAINTENANCE }
            .let { it.copy(tracking = it.tracking.copy(completed = true)) }

    private companion object {
        const val LIMIT_MS = 1_000L
    }
}
