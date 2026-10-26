package com.learnrun.core.data.engagement

import com.learnrun.core.data.db.LearnRunDatabase
import com.learnrun.core.data.engagement.room.RunArrivalEntity
import com.learnrun.core.domain.model.Id
import java.time.Instant
import java.util.UUID
import javax.inject.Inject

/**
 * run이 이 기기에 처음 들어온 시각(research R5, T038). 연속 기록 판정이 004 인정 run을 처음 볼 때 그 시각을 남긴다.
 * 판정은 판정 확정 트랜잭션(휴대폰 run·워치 수신 run)과 복원·앱 시작 때 돌므로, 워치에서 늦게 넘어온 run은 넘어온 시각,
 * 서버에서 복원된 run은 복원 시각이 남는다. 한 번 남긴 시각은 바꾸지 않는다.
 */
class RunArrivalRecorder
    @Inject
    constructor() {
        suspend fun arrivals(
            db: LearnRunDatabase,
            runIds: Collection<Id>,
            now: Instant,
        ): Map<Id, Instant> {
            if (runIds.isEmpty()) return emptyMap()
            val dao = db.runArrivalDao()
            runIds.forEach { dao.insertIfAbsent(RunArrivalEntity(it.toString(), now)) }
            return dao
                .byRuns(runIds.map { it.toString() })
                .associate { Id(UUID.fromString(it.runId)) to it.firstSeenAt }
        }
    }
