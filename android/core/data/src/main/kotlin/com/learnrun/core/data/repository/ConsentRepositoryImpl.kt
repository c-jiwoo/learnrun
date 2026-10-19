package com.learnrun.core.data.repository

import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.db.mapper.toDomain
import com.learnrun.core.data.db.mapper.toEntity
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.IdGenerator
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.consent.ConsentKind
import com.learnrun.core.domain.model.consent.ConsentRecord
import com.learnrun.core.domain.model.consent.ConsentSnapshot
import com.learnrun.core.domain.model.consent.ConsentState
import com.learnrun.core.domain.port.ConsentRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import javax.inject.Inject

/**
 * Room 동의 저장소(T052). 로컬 저장·관찰·시작 snapshot만 맡는다. 문구 버전 비교·재동의·철회 서버 처리는 US5가 더한다.
 * 그 전에는 현재 문구 버전을 모르므로 버전 비교 없이 효력을 계산한다.
 */
class ConsentRepositoryImpl
    @Inject
    constructor(
        private val databases: UserDatabaseProvider,
        private val outbox: OutboxWriter,
        private val clock: Clock,
        private val idGenerator: IdGenerator,
    ) : ConsentRepository {
        override fun observeEffective(): Flow<ConsentState> =
            databases
                .observeAccount { db, userId ->
                    db.consentRecordDao().observeAll(userId.toString()).map { rows -> state(rows.map { it.toDomain() }) }
                }.distinctUntilChanged()

        override suspend fun record(
            kind: ConsentKind,
            textVersion: String,
        ): DomainResult<ConsentRecord> =
            databases.write { db, userId ->
                db.transact {
                    val dao = db.consentRecordDao()
                    // 같은 종류·버전의 활성 행은 하나뿐이다(data-model 14절).
                    dao
                        .listByKind(userId.toString(), kind)
                        .map { it.toDomain() }
                        .firstOrNull { it.textVersion == textVersion && !it.withdrawn }
                        ?.let { return@transact DomainResult.Success(it) }
                    val now = clock.now()
                    // 서버 수신 시각은 ack 때 서버 값으로 바꾼다. 그 전에는 기기 시각을 임시로 둔다.
                    val record = ConsentRecord(idGenerator.newId(), userId, kind, textVersion, now, null, null, now)
                    dao.upsert(record.toEntity())
                    outbox.consentRecord(db, record)
                    DomainResult.Success(record)
                }
            }

        /** offline이어도 기기 철회 시각을 남겨 바로 철회로 본다. 서버 효력 시각(withdrawnAt)은 ack로 채운다. */
        override suspend fun withdraw(consentId: Id): DomainResult<ConsentRecord> =
            databases.write { db, userId ->
                db.transact {
                    val dao = db.consentRecordDao()
                    val stored =
                        dao.get(consentId.toString())?.toDomain()?.takeIf { it.userId == userId }
                            ?: return@transact DomainResult.Failure(DomainError.Conflict(CONSENT_NOT_FOUND))
                    if (stored.withdrawn) return@transact DomainResult.Success(stored)
                    val observedAt = clock.now()
                    val withdrawn = stored.copy(withdrawalObservedAt = observedAt)
                    dao.upsert(withdrawn.toEntity())
                    outbox.consentWithdraw(db, withdrawn, observedAt)
                    DomainResult.Success(withdrawn)
                }
            }

        override suspend fun snapshotAtStart(): ConsentSnapshot {
            val opened = databases.current.value ?: return ConsentSnapshot(null, null)
            val records =
                opened.database
                    .consentRecordDao()
                    .listAll(opened.userId.toString())
                    .map { it.toDomain() }
            return state(records).snapshot()
        }

        private fun state(records: List<ConsentRecord>): ConsentState = ConsentState.from(records, currentVersions = emptyMap())

        companion object {
            const val CONSENT_NOT_FOUND = "CONSENT_NOT_FOUND"
        }
    }
