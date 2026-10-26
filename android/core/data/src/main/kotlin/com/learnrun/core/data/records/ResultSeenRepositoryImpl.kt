package com.learnrun.core.data.records

import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.db.mapper.toId
import com.learnrun.core.data.repository.observeAccount
import com.learnrun.core.data.repository.write
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.records.ResultSeenRepository
import com.learnrun.core.domain.records.ViewOrigin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import javax.inject.Inject

class ResultSeenRepositoryImpl
    @Inject
    constructor(
        private val databases: UserDatabaseProvider,
        private val clock: Clock,
    ) : ResultSeenRepository {
        override suspend fun markSeen(
            runId: Id,
            origin: ViewOrigin,
        ): DomainResult<Unit> =
            databases.write { db, userId ->
                db.runResultViewDao().markSeen(userId.toString(), runId.toString(), clock.now(), origin)
                DomainResult.Success(Unit)
            }

        override fun observeNewResultIds(): Flow<Set<Id>> =
            databases
                .observeAccount(flowOf(emptySet())) { db, userId ->
                    db.runResultViewDao().observeNewResultIds(userId.toString()).map { ids -> ids.map { it.toId() }.toSet() }
                }.distinctUntilChanged()
    }
