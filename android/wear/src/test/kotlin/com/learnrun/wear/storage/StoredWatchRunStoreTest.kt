package com.learnrun.wear.storage

import com.learnrun.core.data.watch.StoredWatchRun
import com.learnrun.core.data.watch.StoredWatchRunCodec
import com.learnrun.core.data.watch.StoredWatchRunState
import com.learnrun.core.domain.model.run.Tracking
import com.learnrun.core.domain.watch.WatchPrepEnvelope
import com.learnrun.core.fixtures.watch.WatchScenarios
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class StoredWatchRunStoreTest {
    @Test
    fun `연속 거리 체크포인트와 여정은 새 저장소 인스턴스로 복구해도 같다`() {
        val checkpoint =
            com.learnrun.core.data.watch.WearCheckpoint(
                WatchScenarios.STARTED_AT,
                60_000,
                60_000,
                200.0,
                0,
                0,
                0,
                null,
                null,
                null,
                null,
                null,
                currentContinuousDistanceMeters = 80.0,
                maxContinuousDistanceMeters = 120.0,
            )
        val snapshot =
            initial.prep.snapshot.copy(
                journeyId = initial.prep.snapshot.ladderId,
                journeyKind = com.learnrun.core.domain.model.stage.JourneyKind.HOLD,
                stageRuleVersion = "stage-2.0.0",
            )
        val run =
            initial.copy(
                prep = initial.prep.copy(snapshot = snapshot),
                checkpoint = checkpoint,
                tracking = initial.tracking.copy(distanceMeters = 200.0, maxContinuousDistanceMeters = 120.0),
            )
        assertTrue(StoredWatchRunStore(directory).save(run))
        assertEquals(run, StoredWatchRunStore(directory).get(run.runId))
        val legacy =
            StoredWatchRunCodec
                .encode(run)
                .decodeToString()
                .replace(Regex(",?\"(?:currentContinuousDistanceMeters|maxContinuousDistanceMeters)\":(?:null|[0-9.]+)"), "")
        assertEquals(
            run.copy(
                checkpoint = checkpoint.copy(currentContinuousDistanceMeters = null, maxContinuousDistanceMeters = null),
                tracking = run.tracking.copy(maxContinuousDistanceMeters = null),
            ),
            StoredWatchRunCodec.decode(legacy.toByteArray()),
        )
    }

    @TempDir
    lateinit var directory: File

    private val prep = WatchScenarios.watchPrep()
    private val initial =
        StoredWatchRun(
            WatchPrepEnvelope(prep.request, prep.snapshot, WatchScenarios.STARTED_AT),
            WatchScenarios.STARTED_AT,
            StoredWatchRunState.RECORDING,
            Tracking.empty(),
            null,
        )

    @Test
    fun `같은 기록 번호로 새 기록을 만들 수 없고 전송 삭제 뒤에도 사용 표시가 남는다`() {
        val store = StoredWatchRunStore(directory)
        assertTrue(store.create(initial))
        val completed = initial.copy(state = StoredWatchRunState.COMPLETED, tracking = Tracking.empty().copy(endedAt = initial.startedAt))
        assertTrue(store.save(completed))
        assertFalse(StoredWatchRunStore(directory).create(initial))
        assertEquals(completed, store.get(initial.runId))

        store.delete(initial.runId)
        val reloaded = StoredWatchRunStore(directory)
        assertNull(reloaded.get(initial.runId))
        assertTrue(reloaded.wasStarted(initial.runId))
        assertTrue(reloaded.list().isEmpty())
        assertFalse(reloaded.create(initial))
    }

    @Test
    fun `예전 버전의 기록도 사용한 준비로 보고 전송 삭제할 때 사용 표시를 남긴다`() {
        val original = File(directory, "${initial.runId}.json")
        original.writeBytes(StoredWatchRunCodec.encode(initial))
        val store = StoredWatchRunStore(directory)
        assertTrue(store.wasStarted(initial.runId))
        assertEquals(listOf(initial), store.list())
        store.delete(initial.runId)
        assertTrue(StoredWatchRunStore(directory).wasStarted(initial.runId))

        // 읽지 않고 ACK로 삭제하는 경로도 이전 형식의 기록을 보호한다.
        directory.listFiles()!!.forEach { it.delete() }
        original.writeBytes(StoredWatchRunCodec.encode(initial))
        store.delete(initial.runId)
        assertFalse(original.exists())
        assertTrue(StoredWatchRunStore(directory).wasStarted(initial.runId))
    }

    @Test
    fun `손상된 기록을 정리한 뒤에도 사용한 번호로 다시 시작하지 않는다`() {
        val original = File(directory, "${initial.runId}.json")
        original.writeText("broken")
        val store = StoredWatchRunStore(directory)

        assertTrue(store.list().isEmpty())

        assertFalse(original.exists())
        assertTrue(StoredWatchRunStore(directory).wasStarted(initial.runId))
        assertFalse(store.create(initial))
    }

    @Test
    fun `사용 표시를 저장할 수 없으면 기존 기록을 지우거나 덮어쓰지 않는다`() {
        val original = File(directory, "${initial.runId}.json")
        val bytes = StoredWatchRunCodec.encode(initial)
        original.writeBytes(bytes)
        File(directory, "${initial.runId}.used").mkdir()
        val store = StoredWatchRunStore(directory)

        // 사용 표시를 못 남겨도 기존 기록은 읽혀야 전송·복구가 이어진다.
        assertEquals(initial, store.get(initial.runId))
        assertEquals(listOf(initial), store.list())

        store.delete(initial.runId)

        assertTrue(original.exists())
        assertTrue(original.readBytes().contentEquals(bytes))
        assertFalse(store.save(initial.copy(tracking = Tracking.empty().copy(elapsedMs = 1_000))))
        assertTrue(original.readBytes().contentEquals(bytes))
    }

    @Test
    fun `손상된 기록의 사용 표시를 남길 수 없으면 본문을 지우지 않고 시작을 막는다`() {
        val original = File(directory, "${initial.runId}.json")
        original.writeText("broken")
        File(directory, "${initial.runId}.used").mkdir()
        val store = StoredWatchRunStore(directory)

        assertTrue(store.list().isEmpty())

        assertTrue(original.exists())
        assertTrue(store.wasStarted(initial.runId))
        assertFalse(store.create(initial))
    }

    @Test
    fun `실패한 센서 시작의 초기 기록만 취소하고 갱신된 기록은 유지한다`() {
        val store = StoredWatchRunStore(directory)
        assertTrue(store.create(initial))
        assertTrue(store.discardFailedStart(initial))
        assertFalse(StoredWatchRunStore(directory).wasStarted(initial.runId))
        assertTrue(store.create(initial))
        val updated = initial.copy(tracking = Tracking.empty().copy(elapsedMs = 1_000))
        assertTrue(store.save(updated))

        assertFalse(store.discardFailedStart(initial))
        assertFalse(store.discardFailedStart(updated))
        assertEquals(updated, store.get(initial.runId))
        assertTrue(store.wasStarted(initial.runId))
    }

    @Test
    fun `초기 기록 저장에 실패해도 사용 여부가 불명확한 번호는 재사용하지 않는다`() {
        // 임시 파일 경로가 디렉터리면 본문 저장에 실패한다.
        File(directory, "${initial.runId}.json.tmp").mkdir()
        val store = StoredWatchRunStore(directory)

        assertFalse(store.create(initial))

        assertTrue(StoredWatchRunStore(directory).wasStarted(initial.runId))
        assertNull(store.get(initial.runId))
        assertFalse(store.create(initial))
    }

    @Test
    fun `계정 삭제는 사용한 준비 번호까지 지우고 반복해도 성공한다`() {
        val store = StoredWatchRunStore(directory)
        store.create(initial)
        store.delete(initial.runId)
        assertTrue(store.wasStarted(initial.runId))

        assertTrue(store.clear())
        assertTrue(store.clear())

        assertFalse(StoredWatchRunStore(directory).wasStarted(initial.runId))
        assertTrue(directory.listFiles()!!.isEmpty())
    }
}
