package com.learnrun.core.data.records

import androidx.room.withTransaction
import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.repository.observeAccount
import com.learnrun.core.data.repository.write
import com.learnrun.core.data.sync.SyncScheduler
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.IdGenerator
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.records.ComparisonPhrase
import com.learnrun.core.domain.records.ComparisonPhraseFormatter
import com.learnrun.core.domain.records.ComparisonTargetCatalog
import com.learnrun.core.domain.records.CumulativeDistanceCard
import com.learnrun.core.domain.records.DistanceMilestoneRepository
import com.learnrun.core.domain.records.MilestoneForRun
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import java.time.Duration
import kotlin.random.Random

class DistanceMilestoneRepositoryImpl(
    private val databases: UserDatabaseProvider,
    private val clock: Clock,
    private val ids: IdGenerator,
    private val random: Random = Random.Default,
    private val scheduler: SyncScheduler? = null,
) : DistanceMilestoneRepository {
    override fun observeCumulative(): Flow<CumulativeDistanceCard> =
        databases.observeAccount(flowOf(emptyCard())) { db, userId ->
            db
                .distanceMilestoneDao()
                .observeTotal(userId.toString())
                .distinctUntilChanged()
                .map { CumulativeDistanceCard(it, phrasesFor(it, null), it == 0.0) }
        }

    override fun phrasesFor(
        totalMeters: Double,
        previousFirstKey: String?,
    ): List<ComparisonPhrase> = ComparisonPhraseFormatter.select(totalMeters, previousFirstKey, random)

    override fun observeForRun(runId: Id): Flow<List<MilestoneForRun>> =
        databases
            .observeAccount(flowOf(emptyList())) { db, userId ->
                db
                    .distanceMilestoneDao()
                    .observeForRun(userId.toString(), runId.toString())
                    .map { rows ->
                        rows.mapNotNull { row ->
                            ComparisonTargetCatalog
                                .find(
                                    row.targetKey,
                                )?.let { MilestoneForRun(it.key, it.name, it.distanceMeters, row.celebratedAt) }
                        }
                    }
            }.distinctUntilChanged()

    override suspend fun markCelebrated(
        runId: Id,
        targetKey: String,
    ): DomainResult<Unit> =
        databases.write { db, userId ->
            val opened = databases.current.value
            var inserted = false
            db
                .withTransaction {
                    val run = db.runDao().getRun(runId.toString())
                    val row = db.distanceMilestoneDao().get(userId.toString(), targetKey)
                    if (run == null || row == null || run.userId != userId.toString() || row.runId != runId.toString()) {
                        return@withTransaction DomainResult.Failure(DomainError.Conflict("RUN_NOT_FOUND"))
                    }
                    val now = clock.now()
                    if (db.distanceMilestoneDao().celebrate(row.id, now) == 1) {
                        db.enqueueMilestone(row.copy(celebratedAt = now), ids.newId(), "MARK_CELEBRATED")
                        inserted = true
                    }
                    DomainResult.Success(Unit)
                }.also {
                    if (inserted && databases.current.value === opened) scheduler?.enqueue(userId, Duration.ofSeconds(1))
                }
        }

    private fun emptyCard() = CumulativeDistanceCard(0.0, emptyList(), true)
}
