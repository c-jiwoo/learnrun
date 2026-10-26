package com.learnrun.app.watch

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.learnrun.core.data.watch.WatchLiveDataSource
import com.learnrun.core.data.watch.WatchMessageCodec
import com.learnrun.core.data.watch.WatchMessageInbox
import com.learnrun.core.data.watch.WatchRecordImporter
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.RandomIdGenerator
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.run.Tracking
import com.learnrun.core.domain.model.run.TrackingEndReason
import com.learnrun.core.domain.tracking.WatchLiveSample
import com.learnrun.core.domain.watch.WatchClockSync
import com.learnrun.core.domain.watch.WatchLivePacket
import com.learnrun.core.domain.watch.WatchMessage
import com.learnrun.core.domain.watch.WatchPrepEnvelope
import com.learnrun.core.domain.watch.WatchRecordAckResult
import com.learnrun.core.domain.watch.WatchRunRecord
import com.learnrun.core.domain.watch.WatchRunRecordAck
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.InMemoryRunRepository
import com.learnrun.core.fixtures.watch.WatchScenarios
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

/**
 * T045 장시간 재생. 6시간(1초 간격 21,600개) live packet을 실제 코덱 바이트를 거쳐 [WatchLiveDataSource]에 넣고
 * 메모리 증가, 순서, 중복, 처리 지연을 잰다. 수치는 logcat `WatchLongRunTest`에 남긴다.
 *
 * 워치에 쌓인 미전송 종료 기록 여러 개를 시작 순서로 재생해 001 저장 지연·순서·중복(재전송)을 잰다.
 */
@RunWith(AndroidJUnit4::class)
class WatchLongRunTest {
    private val scope = CoroutineScope(Dispatchers.Default)
    private val owner = Id(UUID.fromString("7a1c2e3d-4b5f-4a6e-9d8c-000000000045"))

    @After
    fun tearDown() {
        scope.cancel()
    }

    @Test
    fun sixHoursOfLivePacketsArriveInOrderWithoutDuplicatesOrMemoryGrowth() =
        runBlocking {
            val packets = MutableSharedFlow<WatchMessage>(extraBufferCapacity = 1_024)
            val source =
                WatchLiveDataSource(
                    object : WatchMessageInbox {
                        override fun messages(): Flow<WatchMessage> = packets
                    },
                )
            val received = ArrayList<WatchLiveSample>(SIX_HOURS_SECONDS)
            val collecting = scope.launch { source.samples(WatchScenarios.RUN_ID).collect { received += it } }
            source.open(WatchScenarios.RUN_ID, WatchClockSync(offsetNanos = 0, roundTripNanos = 0))
            delay(200)

            val before = usedHeapBytes()
            val startedAt = System.nanoTime()
            // 세 개 중 하나는 워치 재전송처럼 두 번 보낸다. 같은 seq는 한 번만 반영돼야 한다.
            var sent = 0
            repeat(SIX_HOURS_SECONDS) { second ->
                val packet =
                    WatchLivePacket(
                        runId = WatchScenarios.RUN_ID,
                        seq = second.toLong(),
                        watchElapsedRealtimeNanos = second * NANOS_PER_SECOND,
                        cadenceSpm = 160.0 + second % 20,
                        heartRateBpm = 130 + second % 40,
                        trusted = true,
                    )
                val wire = checkNotNull(WatchMessageCodec.decode(checkNotNull(WatchMessageCodec.encode(packet))))
                packets.emit(wire)
                sent++
                if (second % 3 == 0) {
                    packets.emit(wire)
                    sent++
                }
            }
            withTimeout(60_000) {
                while (received.size < SIX_HOURS_SECONDS) delay(20)
            }
            val elapsedMs = (System.nanoTime() - startedAt) / 1_000_000
            delay(300)
            val after = usedHeapBytes()
            source.close(WatchScenarios.RUN_ID)
            collecting.cancel()

            val growthMb = (after - before) / 1_048_576.0
            Log.i(TAG, "packets sent=$sent received=${received.size} elapsedMs=$elapsedMs heapGrowthMb=${"%.1f".format(growthMb)}")

            assertEquals(SIX_HOURS_SECONDS, received.size)
            received.zipWithNext().forEach { (prev, next) ->
                assertTrue(
                    "순서 ${prev.elapsedRealtimeNanos} -> ${next.elapsedRealtimeNanos}",
                    next.elapsedRealtimeNanos > prev.elapsedRealtimeNanos,
                )
            }
            assertEquals(SIX_HOURS_SECONDS, received.map { it.elapsedRealtimeNanos }.toSet().size)
            assertTrue("6시간 packet 처리에 ${elapsedMs}ms", elapsedMs < 60_000)
            // 받은 표본 목록 자체(약 1MB)를 빼고도 seq 집합 등 수신기 상태가 수십 MB로 자라지 않아야 한다.
            assertTrue("heap +${"%.1f".format(growthMb)}MB", growthMb < 48.0)
        }

    @Test
    fun manyPendingWatchRecordsAreSavedInOrderOnceWithBoundedLatency() =
        runBlocking {
            val runs =
                InMemoryRunRepository(
                    owner,
                    FixedClock(WatchScenarios.STARTED_AT.plusSeconds(RECORDS * 86_400L), ZoneId.of("Asia/Seoul")),
                    RandomIdGenerator,
                )
            val importer = WatchRecordImporter(runs)
            // 하루에 하나씩, 워치가 휴대폰 없이 RECORDS일 동안 달린 기록. runId는 각자 005가 준 값이다.
            val records =
                List(RECORDS) { day ->
                    record(
                        Id(UUID.fromString("0a6b1d4e-2f8c-4e71-8c55-%012d".format(day))),
                        WatchScenarios.STARTED_AT.plusSeconds(day * 86_400L),
                    )
                }
            val latencies = ArrayList<Long>(RECORDS * 2)

            // 재연결 뒤 한 번 보내고, ACK를 잃은 것처럼 모두 한 번 더 보낸다.
            repeat(2) {
                records.forEach { record ->
                    val wire = checkNotNull(WatchMessageCodec.decode(checkNotNull(WatchMessageCodec.encode(record)))) as WatchRunRecord
                    val started = System.nanoTime()
                    val ack = importer.import(wire)
                    latencies += (System.nanoTime() - started) / 1_000_000
                    assertEquals(DomainResult.Success(WatchRunRecordAck(record.runId, WatchRecordAckResult.SAVED)), ack)
                }
            }

            val saved = runs.records().sortedBy { it.startedAt }
            val p95 = latencies.sorted()[(latencies.size * 95) / 100 - 1]
            Log.i(TAG, "records=$RECORDS imports=${latencies.size} saved=${saved.size} p95Ms=$p95 maxMs=${latencies.max()}")
            assertEquals(records.map { it.runId }, saved.map { it.id })
            assertTrue("저장 지연 p95 ${p95}ms", p95 < 500)
        }

    private fun record(
        runId: Id,
        startedAt: Instant,
    ): WatchRunRecord {
        val prep = WatchScenarios.watchPrep(runId, startedAt)
        val tracking =
            Tracking.empty().copy(
                endedAt = startedAt.plusSeconds(1_500),
                elapsedMs = 1_500_000,
                movingMs = 1_500_000,
                distanceMeters = 5_000.0,
                trackingEndReason = TrackingEndReason.USER,
                trackingRuleVersion = "tracking-1",
            )
        return WatchRunRecord(WatchPrepEnvelope(prep.request, prep.snapshot, startedAt.minusSeconds(30)), startedAt, tracking)
    }

    private fun usedHeapBytes(): Long {
        val runtime = Runtime.getRuntime()
        repeat(2) {
            System.gc()
            Thread.sleep(100)
        }
        return runtime.totalMemory() - runtime.freeMemory()
    }

    private companion object {
        const val TAG = "WatchLongRunTest"
        const val SIX_HOURS_SECONDS = 6 * 60 * 60
        const val NANOS_PER_SECOND = 1_000_000_000L
        const val RECORDS = 30
    }
}
