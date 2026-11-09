package com.learnrun.core.data.watch

import com.learnrun.core.data.network.dto.TrackingDto
import com.learnrun.core.data.network.dto.toDomainTracking
import com.learnrun.core.data.network.dto.toDto
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.run.PauseKind
import com.learnrun.core.domain.model.run.Tracking
import com.learnrun.core.domain.watch.WatchPrepEnvelope
import com.learnrun.core.domain.watch.WatchRunRecord
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.time.Instant

/** WATCH 기록의 진행 상태(013 data-model 11절). TRANSFERRED는 원본을 지우므로 저장하지 않는다. */
enum class StoredWatchRunState {
    RECORDING,
    PAUSED,
    COMPLETED,
    TRANSFER_PENDING,
}

/**
 * 강제 종료 뒤 이어 달리기에 필요한 엔진 상태(013 T040). 006 `RunSessionRecord`의 워치판이다.
 * 시각은 워치 단조 시각이 아니라 벽시계로 남긴다. 다시 켠 뒤 단조 시각은 이어지지 않는다.
 */
data class WearCheckpoint(
    val at: Instant,
    val elapsedMs: Long,
    val movingMs: Long,
    val distanceMeters: Double,
    val nextSplitIndex: Int,
    val splitStartMovingMs: Long,
    val currentContinuousMs: Long,
    val maxContinuousMovingMs: Long?,
    val durationGoalAchieved: Boolean?,
    val goalCompletedAt: Instant?,
    val pauseKind: PauseKind?,
    val paceCoachState: String?,
    val currentContinuousDistanceMeters: Double? = null,
    val maxContinuousDistanceMeters: Double? = null,
)

/** 워치에 보관하는 WATCH 기록 하나. [tracking]은 중간 저장이거나 끝난 값이다. */
data class StoredWatchRun(
    val prep: WatchPrepEnvelope,
    val startedAt: Instant,
    val state: StoredWatchRunState,
    val tracking: Tracking,
    val checkpoint: WearCheckpoint?,
    val transferAttempts: Int = 0,
    val nextTransferAt: Instant? = null,
    val lastTransferError: String? = null,
    // phone이 REJECTED로 답한 기록. 다시 보내지 않고 요약만 보여 준다.
    val rejected: Boolean = false,
) {
    val runId: RunId get() = prep.snapshot.runId

    /** phone에 보낼 기록. 끝난 기록만 만든다. */
    fun toRecord(): WatchRunRecord? = if (tracking.endedAt == null) null else WatchRunRecord(prep, startedAt, tracking)
}

/** [StoredWatchRun]을 파일 바이트로 바꾼다. 준비값은 [WatchMessageCodec] 형식 그대로, tracking은 001 업로드 DTO를 쓴다. */
object StoredWatchRunCodec {
    private val json = Json { ignoreUnknownKeys = true }

    @Serializable
    private data class Wire(
        val prep: String,
        val startedAt: String,
        val state: StoredWatchRunState,
        val tracking: TrackingDto,
        val checkpoint: CheckpointWire?,
        val transferAttempts: Int = 0,
        val nextTransferAt: String? = null,
        val lastTransferError: String? = null,
        val rejected: Boolean = false,
    )

    @Serializable
    private data class CheckpointWire(
        val at: String,
        val elapsedMs: Long,
        val movingMs: Long,
        val distanceMeters: Double,
        val nextSplitIndex: Int,
        val splitStartMovingMs: Long,
        val currentContinuousMs: Long,
        val maxContinuousMovingMs: Long?,
        val durationGoalAchieved: Boolean?,
        val goalCompletedAt: String?,
        @SerialName("pauseKind") val pauseKind: PauseKind?,
        val paceCoachState: String?,
        val currentContinuousDistanceMeters: Double? = null,
        val maxContinuousDistanceMeters: Double? = null,
    )

    fun encode(run: StoredWatchRun): ByteArray {
        val prep = requireNotNull(WatchMessageCodec.encode(run.prep)) { "준비값을 직렬화할 수 없다" }.decodeToString()
        val wire =
            Wire(
                prep = prep,
                startedAt = run.startedAt.toString(),
                state = run.state,
                tracking = run.tracking.toDto(),
                checkpoint =
                    run.checkpoint?.let {
                        CheckpointWire(
                            it.at.toString(),
                            it.elapsedMs,
                            it.movingMs,
                            it.distanceMeters,
                            it.nextSplitIndex,
                            it.splitStartMovingMs,
                            it.currentContinuousMs,
                            it.maxContinuousMovingMs,
                            it.durationGoalAchieved,
                            it.goalCompletedAt?.toString(),
                            it.pauseKind,
                            it.paceCoachState,
                            it.currentContinuousDistanceMeters,
                            it.maxContinuousDistanceMeters,
                        )
                    },
                transferAttempts = run.transferAttempts,
                nextTransferAt = run.nextTransferAt?.toString(),
                lastTransferError = run.lastTransferError,
                rejected = run.rejected,
            )
        return json.encodeToString(Wire.serializer(), wire).toByteArray()
    }

    /** 깨진 파일은 null이다. 호출하는 쪽이 지운다. */
    fun decode(bytes: ByteArray): StoredWatchRun? =
        try {
            val wire = json.decodeFromString(Wire.serializer(), bytes.decodeToString())
            val prep = WatchMessageCodec.decode(wire.prep.toByteArray()) as? WatchPrepEnvelope ?: return null
            val tracking =
                when (val result = wire.tracking.toDomainTracking()) {
                    is DomainResult.Success -> result.value
                    is DomainResult.Failure -> return null
                }
            StoredWatchRun(
                prep = prep,
                startedAt = Instant.parse(wire.startedAt),
                state = wire.state,
                tracking = tracking,
                checkpoint =
                    wire.checkpoint?.let {
                        WearCheckpoint(
                            Instant.parse(it.at),
                            it.elapsedMs,
                            it.movingMs,
                            it.distanceMeters,
                            it.nextSplitIndex,
                            it.splitStartMovingMs,
                            it.currentContinuousMs,
                            it.maxContinuousMovingMs,
                            it.durationGoalAchieved,
                            it.goalCompletedAt?.let(Instant::parse),
                            it.pauseKind,
                            it.paceCoachState,
                            it.currentContinuousDistanceMeters,
                            it.maxContinuousDistanceMeters,
                        )
                    },
                transferAttempts = wire.transferAttempts,
                nextTransferAt = wire.nextTransferAt?.let(Instant::parse),
                lastTransferError = wire.lastTransferError,
                rejected = wire.rejected,
            )
        } catch (_: SerializationException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        } catch (_: java.time.DateTimeException) {
            null
        }
}
