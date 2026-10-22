package com.learnrun.core.data.report

import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.repository.observeAccount
import com.learnrun.core.data.repository.transact
import com.learnrun.core.data.repository.write
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.common.validationFailure
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.report.card.CardKind
import com.learnrun.core.domain.report.card.RecordCard
import com.learnrun.core.domain.report.card.RecordCardRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import java.time.Instant
import javax.inject.Inject

/** Room `record_cards` 저장소(T070). 서버 동기화가 없어 outbox를 만들지 않는다. */
class RecordCardRepositoryImpl
    @Inject
    constructor(
        private val databases: UserDatabaseProvider,
    ) : RecordCardRepository {
        override fun observe(runId: RunId): Flow<List<RecordCard>> =
            databases
                .observeAccount(flowOf(emptyList())) { db, _ ->
                    db.recordCardDao().observe(runId.toString()).map { rows -> rows.map { it.toDomain() } }
                }.distinctUntilChanged()

        override suspend fun get(
            runId: RunId,
            kind: CardKind,
        ): DomainResult<RecordCard?> =
            databases.write { db, _ -> DomainResult.Success(db.recordCardDao().get(runId.toString(), kind)?.toDomain()) }

        override suspend fun save(card: RecordCard): DomainResult<RecordCard?> =
            databases.write { db, userId ->
                val invalid = card.validate()
                if (invalid is DomainResult.Failure) return@write invalid
                if (card.userId != userId) return@write validationFailure(ValidationCodes.MISMATCH, "userId")
                db.transact {
                    val dao = db.recordCardDao()
                    if (!dao.runExists(card.runId.toString())) return@transact validationFailure(ValidationCodes.REQUIRED, "runId")
                    // 기록당 종류별 1개. 다른 id로 새로 만들면 이전 행을 지우고 돌려준다.
                    val replaced = dao.get(card.runId.toString(), card.kind)?.takeIf { it.id != card.id.toString() }
                    replaced?.let { dao.delete(it.id) }
                    dao.upsert(card.toEntity())
                    DomainResult.Success(replaced?.toDomain())
                }
            }

        override suspend fun markShared(
            id: Id,
            sharedAt: Instant,
        ): DomainResult<Unit> =
            databases.write { db, _ ->
                if (db.recordCardDao().markShared(id.toString(), sharedAt) == 0) {
                    validationFailure(ValidationCodes.REQUIRED, "id")
                } else {
                    DomainResult.Success(Unit)
                }
            }
    }
