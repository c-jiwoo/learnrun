package com.learnrun.core.data.report

import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.db.mapper.toDomain
import com.learnrun.core.data.repository.transact
import com.learnrun.core.data.repository.write
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.run.JudgementStatus
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.report.ResultLevelGuideSource
import com.learnrun.core.domain.stage.ResultLevelGuide
import com.learnrun.core.domain.stage.ResultLevelRule
import javax.inject.Inject

/**
 * 승급 후 상태와 같은 여정의 사다리를 한 트랜잭션으로 읽어 004 규칙에 넘긴다.
 * 판정이 PENDING이거나 상태·사다리가 없으면 계산할 수 없어 Unavailable이다.
 * 결과 화면 재계산은 이 함수를 다른 트랜잭션 안에서 부르므로, 안쪽 트랜잭션에서 Failure를 돌려 바깥까지 되돌리지 않게
 * 계산 가능 여부는 값으로 받아 트랜잭션 밖에서 실패로 바꾼다.
 */
class ResultLevelGuideSourceImpl
    @Inject
    constructor(
        private val databases: UserDatabaseProvider,
    ) : ResultLevelGuideSource {
        override suspend fun evaluate(
            run: RunRecord,
            paceCriteriaMet: Boolean,
        ): DomainResult<ResultLevelGuide?> {
            val read =
                databases.write { db, owner ->
                    db.transact {
                        val latest = db.runDao().getAggregate(run.id.toString())?.toDomain()
                        val state = db.stageDao().getStage(owner.toString())?.toDomain()
                        val ladder = state?.let { db.stageLadderDao().get(it.ladderId.toString())?.toDomain() }
                        val evaluated =
                            if (latest == null || latest.judgement.status == JudgementStatus.PENDING || state == null ||
                                ladder == null
                            ) {
                                Evaluated.Unavailable
                            } else {
                                Evaluated.Guide(ResultLevelRule().evaluate(ladder, state, latest, paceCriteriaMet))
                            }
                        DomainResult.Success(evaluated)
                    }
                }
            return when (read) {
                is DomainResult.Failure -> {
                    read
                }

                is DomainResult.Success -> {
                    when (val evaluated = read.value) {
                        Evaluated.Unavailable -> DomainResult.Failure(DomainError.Unavailable())
                        is Evaluated.Guide -> DomainResult.Success(evaluated.guide)
                    }
                }
            }
        }

        private sealed interface Evaluated {
            data object Unavailable : Evaluated

            data class Guide(
                val guide: ResultLevelGuide,
            ) : Evaluated
        }
    }
