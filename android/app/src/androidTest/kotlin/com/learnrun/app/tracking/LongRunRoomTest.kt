package com.learnrun.app.tracking

import android.content.Context
import android.util.Log
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.run.CadenceSample
import com.learnrun.core.domain.model.run.CadenceSource
import com.learnrun.core.domain.model.run.RoutePoint
import com.learnrun.core.domain.model.run.Split
import com.learnrun.core.domain.model.run.TrackingEndReason
import com.learnrun.core.domain.port.TrackingPatch
import com.learnrun.core.domain.port.TrackingResult
import com.learnrun.core.fixtures.tracking.ReplayStream
import com.learnrun.core.fixtures.tracking.TrackReplaySource
import com.learnrun.core.fixtures.tracking.TrackingStarts
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.Instant
import java.util.UUID

/**
 * T082(Room 부분): 6시간(21,600점)을 10초마다 10점씩 실제 계정 DB 파일에 중간 저장하고, 1회 쓰기 p95와 종료 뒤 Room 증가량·outbox payload 크기를 잰다.
 * 엔진 힙·추가분 저장은 JVM `LongRunReplayTest`가 본다. 여기서는 엔진 없이 엔진이 넘기는 모양의 patch를 001 저장소에 그대로 넣는다.
 * 잰 값은 logcat `LongRunRoomTest`에 남기고 specs/006-run-tracking-coach/field-test-results.md에 옮긴다.
 */
@RunWith(AndroidJUnit4::class)
class LongRunRoomTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val owner = Id(UUID.fromString("00600000-0000-4000-8000-000000000082"))
    private val graph = TrackingTestGraph(owner).graph

    @After
    fun tearDown() =
        runBlocking {
            graph.databases().delete(owner)
        }

    @Test
    fun sixHourCheckpointsStayUnder50msAtP95() =
        runBlocking {
            context.deleteDatabase(UserDatabaseProvider.fileName(owner))
            graph.databases().openNow(owner)
            val startedAt = Instant.now()
            val runs = graph.runs()
            val runId =
                (
                    runs.start(
                        TrackingStarts.maintenance25Min(startedAt = startedAt, runId = Id(UUID.randomUUID())),
                    ) as DomainResult.Success
                ).value
            val sizeBefore = databaseBytes()

            val track = TrackReplaySource.load(ReplayStream.LONG_RUN_6H)
            val points =
                track.fixes
                    .mapIndexed { seq, fix ->
                        RoutePoint(
                            seq,
                            startedAt.plusNanos(fix.elapsedRealtimeNanos),
                            fix.latitude,
                            fix.longitude,
                            fix.altitudeMeters,
                            fix.accuracyMeters,
                        )
                    }.toList()
            val durations = mutableListOf<Long>()
            var cadenceSeq = 0
            points.chunked(CHECKPOINT_POINTS).forEachIndexed { n, chunk ->
                val elapsedMs = (n + 1) * CHECKPOINT_MS
                val distance = elapsedMs / 1_000.0 * SPEED_MPS
                // 케이던스는 5초 창마다 한 값, 구간은 지금 달리는 1km 하나를 갱신해 엔진이 넘기는 patch와 크기를 맞춘다.
                val cadence =
                    List(
                        2,
                    ) { i -> CadenceSample(cadenceSeq++, startedAt.plusMillis(elapsedMs - 5_000L * (1 - i)), 170.0, CadenceSource.PHONE) }
                val split = Split((distance / 1_000).toInt(), distance % 1_000, elapsedMs % 420_000, PACE)
                val patch =
                    TrackingPatch(
                        elapsedMs = elapsedMs,
                        movingMs = elapsedMs,
                        maxContinuousMovingMs = elapsedMs,
                        durationGoalAchieved = elapsedMs >= 25 * 60_000L,
                        distanceMeters = distance,
                        averagePaceSecPerKm = PACE,
                        stepCount = elapsedMs / 1_000 * 170 / 60,
                        routePoints = chunk,
                        splits = listOf(split),
                        cadenceSamples = cadence,
                        trackingRuleVersion = "006-1",
                    )
                val started = System.nanoTime()
                val saved = runs.appendTracking(runId, patch)
                durations += (System.nanoTime() - started) / 1_000_000
                assertEquals(DomainResult.Success(Unit), saved)
            }

            val inProgress = runs.observe(runId).first()!!.tracking
            assertEquals(points.size, inProgress.routePoints.size)
            val finishStarted = System.nanoTime()
            val finished =
                runs.finish(
                    runId,
                    TrackingResult(
                        inProgress.copy(
                            endedAt = startedAt.plusMillis(inProgress.elapsedMs),
                            trackingEndReason = TrackingEndReason.USER,
                            completed = true,
                            goalCompletedAt = startedAt.plusSeconds(25 * 60),
                        ),
                    ),
                )
            val finishMs = (System.nanoTime() - finishStarted) / 1_000_000
            assertEquals(DomainResult.Success(Unit), finished)
            // payload 행을 Room으로 읽지 않고 길이만 잰다. 6시간 기록은 CursorWindow(2MB)를 넘어 행을 읽으면
            // SQLiteBlobTooBigException이 난다(2026-10-28 이 테스트에서 확인, tasks.md 다른 spec 연동).
            val payloadBytes =
                graph
                    .databases()
                    .require()
                    .openHelper.readableDatabase
                    .query(
                        "SELECT SUM(LENGTH(CAST(payload AS BLOB))) FROM outbox WHERE entity_id = ? AND section = 'tracking'",
                        arrayOf(runId.toString()),
                    ).use { cursor -> if (cursor.moveToFirst()) cursor.getLong(0) else 0L }
            val sizeAfter = databaseBytes()

            // 앞 10회는 JIT 예열로 뺀다.
            val measured = durations.drop(WARM_UP)
            val sorted = measured.sorted()
            val p50 = sorted[sorted.size / 2]
            val p95 = sorted[sorted.size * 95 / 100]
            val firstHour = measured.take(360).sorted().let { it[it.size * 95 / 100] }
            val lastHour = measured.takeLast(360).sorted().let { it[it.size * 95 / 100] }
            Log.i(
                TAG,
                "checkpoints=${durations.size} p50=${p50}ms p95=${p95}ms max=${sorted.last()}ms " +
                    "firstHourP95=${firstHour}ms lastHourP95=${lastHour}ms finish=${finishMs}ms " +
                    "dbGrowth=${(sizeAfter - sizeBefore) / 1024}KB trackingPayload=${payloadBytes / 1024}KB " +
                    "cursorWindowExceeded=${payloadBytes > CURSOR_WINDOW_BYTES}",
            )
            assertTrue("p95 ${p95}ms", p95 <= P95_LIMIT_MS)
            // 누적 점 수에 비례해 늘지 않는다. 마지막 1시간 p95가 첫 1시간의 3배를 넘지 않는다(흔들림을 넉넉히 둔다).
            assertTrue("첫 1시간 p95 ${firstHour}ms, 마지막 1시간 p95 ${lastHour}ms", lastHour <= maxOf(firstHour * 3, 10))
        }

    private fun databaseBytes(): Long {
        val main = context.getDatabasePath(UserDatabaseProvider.fileName(owner))
        return listOf(main, File("${main.path}-wal"), File("${main.path}-shm")).sumOf { if (it.exists()) it.length() else 0L }
    }

    private companion object {
        const val TAG = "LongRunRoomTest"
        const val CHECKPOINT_POINTS = 10
        const val CHECKPOINT_MS = 10_000L
        const val SPEED_MPS = 1_000.0 / 420
        const val PACE = 420.0
        const val WARM_UP = 10
        const val P95_LIMIT_MS = 50L
        const val CURSOR_WINDOW_BYTES = 2L * 1024 * 1024
    }
}
