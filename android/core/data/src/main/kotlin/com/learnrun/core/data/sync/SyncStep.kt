package com.learnrun.core.data.sync

import com.learnrun.core.data.db.LearnRunDatabase
import com.learnrun.core.domain.model.Id

/**
 * 001 outbox 전송과 run 변경분 수신이 끝난 뒤 같은 전송에서 이어서 도는 기능별 동기화 단계(012 T012).
 * run이 먼저 서버에 올라간 뒤에 돌아야 하는 012 같은 기능이 Hilt `@IntoSet`으로 넣는다.
 * 실패는 단계 안에서 처리하고 던지지 않는다. 다음 전송에서 다시 돈다.
 */
fun interface SyncStep {
    suspend fun run(
        db: LearnRunDatabase,
        userId: Id,
    )
}
