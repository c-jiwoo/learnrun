package com.learnrun.core.data.records

import androidx.room.withTransaction
import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.sync.SyncScheduler
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.IdGenerator
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.SyncState
import com.learnrun.core.domain.port.CompletionOrigin
import com.learnrun.core.domain.records.ComparisonTargetCatalog
import com.learnrun.core.domain.records.MilestoneDetector
import java.time.Duration
import javax.inject.Inject

class MilestoneOnRunCompleted
    @Inject
    constructor(
        private val databases: UserDatabaseProvider,
        private val clock: Clock,
        private val ids: IdGenerator,
        private val scheduler: SyncScheduler? = null,
    ) {
        suspend fun apply(
            opened: UserDatabaseProvider.OpenedDatabase,
            runId: String,
            origin: CompletionOrigin,
        ) {
            if (origin == CompletionOrigin.SYNC_RESTORE || databases.current.value !== opened) return
            val db = opened.database
            var inserted = false
            db.withTransaction {
                if (databases.current.value !== opened) return@withTransaction
                val run = db.runDao().getRun(runId) ?: return@withTransaction
                if (run.userId != opened.userId.toString() || run.tracking.endedAt == null) return@withTransaction
                if (db.runUploadHoldDao().exists(runId)) return@withTransaction
                if (db.runCompletionOriginDao().get(runId)?.origin != origin) return@withTransaction
                val dao = db.distanceMilestoneDao()
                // hot 이벤트와 시작 시 복구가 겹쳐도 미처리 완료를 같은 순서로 반영한다.
                for (pendingId in dao.unprocessed(run.userId)) {
                    val pending = db.runDao().getRun(pendingId) ?: continue
                    val before = dao.processedTotal(run.userId)
                    if (dao.markProcessed(MilestoneCompletionEntity(pendingId)) == -1L) continue
                    // 무효 측정은 처리만 하고 누적 거리에 더하지 않는다. 카드 누적 거리와 같은 기준이다(S15P31E104-579).
                    if (pending.kind == RunKind.ASSESSMENT && db.stageDao().getMeasurementByRun(pendingId)?.valid == false) continue
                    val after = before + pending.tracking.distanceMeters
                    for (key in MilestoneDetector.detect(before, after, ComparisonTargetCatalog, dao.keys(run.userId).toSet())) {
                        val row =
                            DistanceMilestoneEntity(
                                ids.newId().toString(),
                                run.userId,
                                key,
                                ComparisonTargetCatalog.version,
                                pendingId,
                                before,
                                after,
                                clock.now(),
                                null,
                                null,
                                null,
                                null,
                                SyncState.PENDING,
                            )
                        dao.insert(row)
                        db.enqueueMilestone(row, ids.newId(), "CREATE")
                        inserted = true
                    }
                }
            }
            if (inserted && databases.current.value === opened) scheduler?.enqueue(opened.userId, Duration.ofSeconds(1))
        }
    }
