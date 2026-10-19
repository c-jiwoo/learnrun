package com.learnrun.core.data.repository

import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.db.mapper.toDomain
import com.learnrun.core.data.db.mapper.toEntity
import com.learnrun.core.data.sync.ConsentDocumentStore
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.IdGenerator
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.consent.ConsentDocument
import com.learnrun.core.domain.model.consent.ConsentKind
import com.learnrun.core.domain.model.consent.ConsentRecord
import com.learnrun.core.domain.model.consent.ConsentSnapshot
import com.learnrun.core.domain.model.consent.ConsentState
import com.learnrun.core.domain.port.ConsentRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import javax.inject.Inject

/**
 * Room 동의 저장소(T052·T124). 기록·철회는 Room과 outbox에 같이 쓰고 서버 반영은 SyncCoordinator가 한다.
 * 효력은 [ConsentDocumentStore]의 현재 문구 버전과 비교해 계산한다. 문구를 아직 못 받았으면 버전을 비교하지 않고
 * 서버 ConsentPolicyService가 최종 판단한다.
 */
class ConsentRepositoryImpl
    @Inject
    constructor(
        private val databases: UserDatabaseProvider,
        private val outbox: OutboxWriter,
        private val clock: Clock,
        private val idGenerator: IdGenerator,
        private val documents: ConsentDocumentStore,
    ) : ConsentRepository {
        override fun observeEffective(): Flow<ConsentState> =
            databases
                .observeAccount { db, userId ->
                    combine(
                        db.consentRecordDao().observeAll(userId.toString()),
                        documents.documents,
                        documents.reconsent.observe(userId),
                    ) { rows, current, dropped ->
                        ConsentState.from(rows.map { it.toDomain() }, current.associate { it.kind to it.textVersion }, dropped)
                    }
                }.distinctUntilChanged()

        override fun observeDocuments(): Flow<List<ConsentDocument>> = documents.documents

        override suspend fun refreshDocuments(): DomainResult<List<ConsentDocument>> = documents.refresh()

        override suspend fun record(
            kind: ConsentKind,
            textVersion: String,
        ): DomainResult<ConsentRecord> {
            // 옛 문구에 동의하면 서버가 409로 거절하므로 미리 막는다. 문구를 못 받았으면 서버에 맡긴다.
            val current = documents.currentVersions()[kind]
            if (current != null && current != textVersion) return DomainResult.Failure(DomainError.Conflict(CONSENT_VERSION_CHANGED))
            val result =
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
            // 현재 문구로 다시 동의했으니 지운 동의의 재동의 표시는 더 필요 없다.
            if (result is DomainResult.Success) documents.reconsent.clear(result.value.userId, kind)
            return result
        }

        override suspend fun clearReconsent(kind: ConsentKind) {
            val userId = databases.currentUserId() ?: return
            documents.reconsent.clear(userId, kind)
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
            return state(records, opened.userId).snapshot()
        }

        private fun state(
            records: List<ConsentRecord>,
            userId: Id,
        ): ConsentState = ConsentState.from(records, documents.currentVersions(), documents.reconsent.of(userId))

        companion object {
            const val CONSENT_NOT_FOUND = "CONSENT_NOT_FOUND"
            const val CONSENT_VERSION_CHANGED = "CONSENT_VERSION_CHANGED"
        }
    }
