package com.learnrun.core.data.report

import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.db.mapper.toDomain
import com.learnrun.core.data.repository.transact
import com.learnrun.core.data.repository.write
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.model.run.JudgementStatus
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.report.ResultLevelGuideSource
import com.learnrun.core.domain.stage.ResultLevelGuide
import com.learnrun.core.domain.stage.ResultLevelRule
import javax.inject.Inject

/** 승급 후 상태와 같은 여정의 사다리를 한 트랜잭션으로 읽어 004 규칙에 넘긴다. */
class ResultLevelGuideSourceImpl
    @Inject
    constructor(
        private val databases: UserDatabaseProvider,
    ) : ResultLevelGuideSource {
        override suspend fun evaluate(
            run: RunRecord,
            paceCriteriaMet: Boolean,
        ): ResultLevelGuide? =
            databases
                .write { db, owner ->
                    db.transact {
                        val latest = db.runDao().getAggregate(run.id.toString())?.toDomain()
                        val state = db.stageDao().getStage(owner.toString())?.toDomain()
                        val ladder = state?.let { db.stageLadderDao().get(it.ladderId.toString())?.toDomain() }
                        val guide =
                            if (latest == null || latest.judgement.status == JudgementStatus.PENDING || state == null ||
                                ladder == null
                            ) {
                                null
                            } else {
                                ResultLevelRule().evaluate(ladder, state, latest, paceCriteriaMet)
                            }
                        DomainResult.Success(guide)
                    }
                }.getOrNull()
    }
