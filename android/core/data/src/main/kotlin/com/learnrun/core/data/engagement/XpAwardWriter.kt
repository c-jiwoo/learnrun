package com.learnrun.core.data.engagement

import com.learnrun.core.data.db.LearnRunDatabase
import com.learnrun.core.data.stage.RunFinalizedHook
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.IdGenerator
import com.learnrun.core.domain.engagement.XpRules
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.stage.MeasurementResult
import javax.inject.Inject

/**
 * 판정 확정 직후 XP 임시 행을 만든다(research R1, T021). 004 판정 확정·003 측정 저장 트랜잭션 안에서 [RunFinalizedHook]으로 불린다.
 * 규칙은 [XpRules] 하나이고 012가 완료 여부를 다시 계산하지 않는다. 이미 행이 있으면(서버 확정 행 포함) 그대로 둔다.
 */
class XpAwardWriter
    @Inject
    constructor(
        private val store: XpAwardStore,
        private val idGenerator: IdGenerator,
        private val clock: Clock,
    ) : RunFinalizedHook {
        override suspend fun onFinalized(
            db: LearnRunDatabase,
            run: RunRecord,
            measurement: MeasurementResult?,
        ) = record(db, run, measurement)

        suspend fun record(
            db: LearnRunDatabase,
            run: RunRecord,
            measurement: MeasurementResult?,
        ) {
            val draft = XpRules.award(run, measurement) ?: return
            store.insertProvisional(db, run.userId, idGenerator.newId(), draft, clock.now())
        }
    }
