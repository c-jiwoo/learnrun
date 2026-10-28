package com.learnrun.wear.connection

import com.learnrun.core.data.watch.StoredWatchRun
import com.learnrun.core.data.watch.StoredWatchRunState
import com.learnrun.core.data.watch.WatchRecordChunks
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.run.RoutePoint
import com.learnrun.core.domain.model.run.Tracking
import com.learnrun.core.domain.model.run.TrackingEndReason
import com.learnrun.core.domain.tracking.RunStartRequest
import com.learnrun.core.domain.watch.WatchMessage
import com.learnrun.core.domain.watch.WatchPrepEnvelope
import com.learnrun.core.domain.watch.WatchRecordAckResult
import com.learnrun.core.domain.watch.WatchRunRecord
import com.learnrun.core.domain.watch.WatchRunRecordAck
import com.learnrun.core.domain.watch.WatchRunRecordPart
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.tracking.TrackingStarts
import com.learnrun.wear.storage.StoredWatchRunStore
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

/** 013 US6 T037(워치 쪽): 시작 순서 전송, phone 저장 ACK 전 보존과 ACK 뒤 삭제, 실패 backoff, 거절. */
class WearRunTransferSenderTest {
    @TempDir
    lateinit var dir: File

    private val firstRun = Id(UUID.fromString("0a6b1d4e-2f8c-4e71-8c55-3b9d00000a42"))
    private val secondRun = Id(UUID.fromString("0a6b1d4e-2f8c-4e71-8c55-3b9d00000b42"))
    private val base: Instant = Instant.parse("2026-10-20T06:00:00Z")
    private val clock = FixedClock(base.plusSeconds(7_200), ZoneId.of("Asia/Seoul"))
    private val outbox = FakeOutbox()
    private val store by lazy { StoredWatchRunStore(File(dir, StoredWatchRunStore.DIRECTORY)) }
    private val sender by lazy { WearRunTransferSender(outbox, store, clock) }

    private fun stored(
        runId: RunId,
        startedAt: Instant,
        finished: Boolean = true,
    ): StoredWatchRun {
        val start =
            TrackingStarts.maintenance25Min(
                startedAt = startedAt,
                runId = runId,
                mode = com.learnrun.core.domain.model.RunMode.WATCH,
            )
        val prep =
            WatchPrepEnvelope(
                RunStartRequest(start.copy(startSnapshot = null)),
                requireNotNull(start.startSnapshot),
                startedAt.minusSeconds(30),
            )
        val tracking =
            Tracking.empty().copy(
                endedAt = if (finished) startedAt.plusSeconds(600) else null,
                elapsedMs = 600_000,
                movingMs = 600_000,
                distanceMeters = 2_000.0,
                trackingEndReason = TrackingEndReason.USER.takeIf { finished },
                trackingRuleVersion = "tracking-1",
            )
        return StoredWatchRun(
            prep,
            startedAt,
            if (finished) StoredWatchRunState.COMPLETED else StoredWatchRunState.RECORDING,
            tracking,
            null,
        )
    }

    private fun sentRunIds() = outbox.sent.filterIsInstance<WatchRunRecord>().map { it.runId }

    @Test
    fun `끝낸 기록을 시작 순서대로 보내고 ACK 전에는 지우지 않는다`() =
        runTest {
            store.save(stored(secondRun, base.plusSeconds(3_600)))
            store.save(stored(firstRun, base))
            store.save(stored(Id(UUID.fromString("0a6b1d4e-2f8c-4e71-8c55-3b9d00000c42")), base.plusSeconds(7_000), finished = false))

            assertEquals(2, sender.flush())

            assertEquals(listOf(firstRun, secondRun), sentRunIds())
            assertEquals(3, store.list().size)
            assertEquals(StoredWatchRunState.TRANSFER_PENDING, store.get(firstRun)?.state)
        }

    @Test
    fun `phone 저장 ACK를 받은 기록만 지운다`() =
        runTest {
            store.save(stored(firstRun, base))
            store.save(stored(secondRun, base.plusSeconds(3_600)))
            sender.flush()

            sender.onAck(WatchRunRecordAck(firstRun, WatchRecordAckResult.SAVED))

            assertNull(store.get(firstRun))
            assertNotNull(store.get(secondRun))
            assertTrue(sender.hasPending())
        }

    @Test
    fun `보내기에 실패하면 거기서 멈추고 다음 시도 시각을 뒤로 미룬다`() =
        runTest {
            store.save(stored(firstRun, base))
            store.save(stored(secondRun, base.plusSeconds(3_600)))
            outbox.failing = true

            assertEquals(0, sender.flush())
            val delayed = store.get(firstRun)!!
            assertEquals(1, delayed.transferAttempts)
            assertEquals(clock.now().plus(WearRunTransferSender.FIRST_RETRY), delayed.nextTransferAt)
            assertTrue(sentRunIds().isEmpty())

            // 앞 기록이 다음 시도 시각을 기다리는 동안에는 뒤 기록도 먼저 보내지 않는다.
            outbox.failing = false
            assertEquals(0, sender.flush())
            assertTrue(sentRunIds().isEmpty())
            // 재연결처럼 강제하면 달린 순서대로 함께 보낸다.
            assertEquals(2, sender.flush(force = true))
            assertEquals(listOf(firstRun, secondRun), sentRunIds())
        }

    @Test
    fun `다음 시도 시각이 지나면 앞 기록부터 달린 순서대로 보낸다`() =
        runTest {
            store.save(stored(firstRun, base))
            store.save(stored(secondRun, base.plusSeconds(3_600)))
            outbox.failing = true
            sender.flush()
            outbox.failing = false

            clock.advance(WearRunTransferSender.FIRST_RETRY)

            assertEquals(2, sender.flush())
            assertEquals(listOf(firstRun, secondRun), sentRunIds())
        }

    @Test
    fun `phone이 거절한 기록은 지우지 않되 다시 보내지 않는다`() =
        runTest {
            store.save(stored(firstRun, base))
            sender.flush()

            sender.onAck(WatchRunRecordAck(firstRun, WatchRecordAckResult.REJECTED))
            outbox.sent.clear()

            assertEquals(0, sender.flush(force = true))
            assertEquals(true, store.get(firstRun)?.rejected)
        }

    @Test
    fun `한 시간 기록처럼 큰 기록은 조각으로 나눠 보내고 조각 하나가 실패하면 멈춘다`() =
        runTest {
            val points = (0 until 3_600).map { s -> RoutePoint(s, base.plusSeconds(s.toLong()), 37.5 + s * 1e-5, 126.9, 10.0, 4.0) }
            val long =
                stored(
                    firstRun,
                    base,
                ).let { it.copy(tracking = it.tracking.copy(routePoints = points, endedAt = base.plusSeconds(3_600))) }
            store.save(long)

            assertEquals(1, sender.flush())

            val parts = outbox.sent.filterIsInstance<WatchRunRecordPart>()
            assertTrue(parts.size > 1, "조각 ${parts.size}개")
            assertEquals(parts.size, parts.first().count)
            assertEquals((0 until parts.size).toList(), parts.map { it.index })
            assertTrue(outbox.sent.none { it is WatchRunRecord })
            assertEquals(
                long.tracking,
                WatchRecordChunks
                    .Assembler()
                    .let { assembler ->
                        parts.firstNotNullOf { assembler.add(it) }
                    }.tracking,
            )

            outbox.sent.clear()
            outbox.failAfter = 2
            assertEquals(0, sender.flush(force = true))
            assertEquals(2, outbox.sent.size)
            assertEquals(1, store.get(firstRun)?.transferAttempts)
        }

    @Test
    fun `보관 기록은 프로세스가 다시 떠도 같은 내용으로 읽힌다`() {
        val run = stored(firstRun, base)
        store.save(run)

        val reloaded = StoredWatchRunStore(File(dir, StoredWatchRunStore.DIRECTORY)).get(firstRun)

        assertEquals(run, reloaded)
    }

    private class FakeOutbox : WearPhoneOutbox {
        val sent = mutableListOf<WatchMessage>()
        var failing = false

        // 이 개수만큼 보낸 뒤부터 실패한다. null이면 제한 없음.
        var failAfter: Int? = null

        override suspend fun send(message: WatchMessage) {
            if (failing) error("phone not connected")
            failAfter?.let { if (sent.size >= it) error("phone not connected") }
            sent += message
        }
    }
}
