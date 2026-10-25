package com.learnrun.core.data.watch

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.common.validationFailure
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.port.RunRepository
import com.learnrun.core.domain.port.TrackingSupplement
import com.learnrun.core.domain.watch.HeartRateReading
import com.learnrun.core.domain.watch.WatchSampleMerge
import com.learnrun.core.fixtures.SampleRunGenerator
import com.learnrun.core.fixtures.SampleScenario
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.InMemoryRunRepository
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

class WatchHeartRateWriterTest {
    private val owner = Id(UUID.fromString("0a6b1d4e-2f8c-4e71-8c55-3b9d00000352"))
    private val clock = FixedClock(Instant.parse("2026-10-23T06:00:00Z"), ZoneId.of("Asia/Seoul"))
    private val runs = InMemoryRunRepository(owner, clock, SeededIdGenerator(352))
    private val run =
        SampleRunGenerator
            .generate(SampleScenario.MAINTENANCE, 352, clock, owner)
            .runs
            .first { !it.inProgress }
            .let { it.copy(report = null, tracking = it.tracking.copy(heartRateSamples = emptyList())) }

    private fun retry(
        latest: RunRecord,
        seconds: Long,
    ) = WatchSampleMerge.addWatchRetry(
        latest.tracking.heartRateSamples.orEmpty(),
        listOf(HeartRateReading(latest.startedAt.plusSeconds(seconds), 150)),
    )

    @Test
    fun `seq만 다시 매긴 병합 결과는 저장하지 않는다`() =
        runTest {
            check(runs.restore(run) is DomainResult.Success)
            check(runs.supplementTracking(run.id, TrackingSupplement.HeartRate(retry(run, 100))) is DomainResult.Success)
            var calls = 0
            val counting =
                object : RunRepository by runs {
                    override suspend fun supplementTracking(
                        id: RunId,
                        supplement: TrackingSupplement,
                    ): DomainResult<Unit> {
                        calls++
                        return runs.supplementTracking(id, supplement)
                    }
                }

            val result =
                WatchHeartRateWriter(counting).write(run.id) { latest ->
                    latest.tracking.heartRateSamples
                        .orEmpty()
                        .map { it.copy(seq = it.seq + 10) }
                }

            assertEquals(DomainResult.Success(false), result)
            assertEquals(0, calls)
        }

    @Test
    fun `읽은 뒤 다른 쓰기가 끼어 NOT_ALLOWED이면 최신 표본과 다시 병합한다`() =
        runTest {
            check(runs.restore(run) is DomainResult.Success)
            var calls = 0
            val racing =
                object : RunRepository by runs {
                    override suspend fun supplementTracking(
                        id: RunId,
                        supplement: TrackingSupplement,
                    ): DomainResult<Unit> {
                        calls++
                        if (calls == 1) {
                            check(runs.supplementTracking(id, TrackingSupplement.HeartRate(retry(run, 100))) is DomainResult.Success)
                            return validationFailure(ValidationCodes.NOT_ALLOWED, "heartRateSamples")
                        }
                        return runs.supplementTracking(id, supplement)
                    }
                }

            assertEquals(DomainResult.Success(true), WatchHeartRateWriter(racing).write(run.id) { retry(it, 200) })
            assertEquals(2, calls)
            assertEquals(
                2,
                runs
                    .observe(run.id)
                    .first()!!
                    .tracking.heartRateSamples!!
                    .size,
            )
        }

    @Test
    fun `동시 워치와 Health Connect 보충은 저장 완료 뒤 최신 기록을 읽는다`() =
        runTest {
            check(runs.restore(run) is DomainResult.Success)
            val saving = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            var calls = 0
            val delayed =
                object : RunRepository by runs {
                    override suspend fun supplementTracking(
                        id: RunId,
                        supplement: TrackingSupplement,
                    ): DomainResult<Unit> {
                        calls++
                        if (calls == 1) {
                            saving.complete(Unit)
                            release.await()
                        }
                        return runs.supplementTracking(id, supplement)
                    }
                }
            val writer = WatchHeartRateWriter(delayed)
            val watch = async { writer.write(run.id) { retry(it, 100) } }
            saving.await()
            val health =
                async {
                    writer.write(run.id) {
                        WatchSampleMerge.addHealthConnect(
                            it.tracking.heartRateSamples.orEmpty(),
                            listOf(HeartRateReading(it.startedAt.plusSeconds(200), 140)),
                            it.startedAt,
                            checkNotNull(it.tracking.endedAt),
                        )
                    }
                }
            runCurrent()
            assertEquals(1, calls)
            release.complete(Unit)

            assertTrue(watch.await() is DomainResult.Success)
            assertTrue(health.await() is DomainResult.Success)
            assertEquals(
                2,
                runs
                    .observe(run.id)
                    .first()!!
                    .tracking.heartRateSamples!!
                    .size,
            )
        }
}
