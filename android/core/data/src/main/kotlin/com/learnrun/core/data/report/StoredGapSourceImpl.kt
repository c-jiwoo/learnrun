package com.learnrun.core.data.report

import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.repository.write
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.run.GapSource
import com.learnrun.core.domain.report.StoredGapSource
import javax.inject.Inject

/** `runs.gap_source` 열. GAP 묶음을 쓰면 report가 없어도 이 열에 출처가 남는다(RunRepositoryImpl). */
class StoredGapSourceImpl
    @Inject
    constructor(
        private val databases: UserDatabaseProvider,
    ) : StoredGapSource {
        override suspend fun read(runId: RunId): DomainResult<GapSource?> =
            databases.write { db, _ ->
                DomainResult.Success(
                    db
                        .runDao()
                        .getRun(runId.toString())
                        ?.report
                        ?.gapSource,
                )
            }
    }
