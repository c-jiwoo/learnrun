package com.learnrun.core.data.stage

import com.learnrun.core.data.db.LearnRunDatabase
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.stage.MeasurementResult

/**
 * 004가 판정을 확정한 로컬 트랜잭션, 003 측정 결과를 저장한 로컬 트랜잭션 안에서 다른 spec이 이어서 쓰는 자리(012 T021).
 * 같은 트랜잭션이라 hook이 쓴 행도 함께 커밋·롤백된다. 같은 run으로 여러 번 불릴 수 있으니 멱등이어야 한다.
 * 측정 run은 측정 결과가 저장된 뒤에만 [measurement]가 채워진다.
 */
fun interface RunFinalizedHook {
    suspend fun onFinalized(
        db: LearnRunDatabase,
        run: RunRecord,
        measurement: MeasurementResult?,
    )
}
