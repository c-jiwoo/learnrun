package com.learnrun.core.data.records

import androidx.room.withTransaction
import com.learnrun.core.data.db.LearnRunDatabase
import com.learnrun.core.data.db.entity.run.RunCadenceSampleEntity
import com.learnrun.core.data.db.entity.run.RunPauseEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import java.time.Duration

/**
 * 완료 기록의 파생 캐시. 조회 시 [refresh], 원본 변경을 계속 받을 때는 [observe]를 쓴다.
 * 원본 읽기와 요약 교체를 한 트랜잭션으로 묶어 이전 revision의 계산 결과가 덮어쓰지 않게 한다.
 */
class CadenceSummaryProjector(
    private val database: LearnRunDatabase,
) {
    suspend fun refresh(
        userId: String,
        runId: String,
    ): RunCadenceSummaryEntity? =
        database.withTransaction {
            val dao = database.runCadenceSummaryDao()
            dao.getCurrent(userId, runId)?.let { return@withTransaction it }
            val input = dao.getInput(userId, runId) ?: return@withTransaction null
            val summary =
                calculate(
                    runId,
                    input.run.sync.trackingRevision ?: 0,
                    input.run.sync.trackingLocalRevision,
                    input.samples,
                    input.pauses,
                )
            if (summary == null) dao.delete(userId, runId) else dao.upsert(summary)
            summary
        }

    fun observe(
        userId: String,
        runId: String,
    ): Flow<RunCadenceSummaryEntity?> =
        database
            .runCadenceSummaryDao()
            .observeInput(userId, runId)
            .map { refresh(userId, runId) }
            .distinctUntilChanged()

    companion object {
        /** research §4의 임시값. 006의 표본 간격 계약이 확정되면 함께 바꾼다. */
        const val MAX_SAMPLE_INTERVAL_MS: Long = 10_000

        /** 앞 표본의 SPM을 다음 표본까지 적용한다. 일시정지와 겹친 간격은 전체를 뺀다. */
        internal fun calculate(
            runId: String,
            trackingRevision: Long,
            trackingLocalRevision: Long,
            samples: List<RunCadenceSampleEntity>,
            pauses: List<RunPauseEntity>,
        ): RunCadenceSummaryEntity? {
            var validMs = 0L
            var weightedSpm = 0.0
            for ((left, right) in samples.sortedBy { it.seq }.zipWithNext()) {
                val intervalMs = Duration.between(left.at, right.at).toMillis()
                if (intervalMs !in 1..MAX_SAMPLE_INTERVAL_MS || !left.spm.isFinite() || left.spm < 0) continue
                val overlapsPause =
                    pauses.any { pause ->
                        val end = pause.endedAt
                        (end == null || end > pause.startedAt) &&
                            pause.startedAt < right.at && (end == null || end > left.at)
                    }
                if (overlapsPause) continue
                validMs += intervalMs
                weightedSpm += left.spm * intervalMs
            }
            if (validMs == 0L) return null
            return RunCadenceSummaryEntity(runId, weightedSpm / validMs, validMs, trackingRevision, trackingLocalRevision)
        }
    }
}
