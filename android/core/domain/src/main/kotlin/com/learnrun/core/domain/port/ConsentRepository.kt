package com.learnrun.core.domain.port

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.consent.ConsentKind
import com.learnrun.core.domain.model.consent.ConsentRecord
import com.learnrun.core.domain.model.consent.ConsentSnapshot
import com.learnrun.core.domain.model.consent.ConsentState
import kotlinx.coroutines.flow.Flow

/** 동의 port. offline 철회는 즉시 차단하고 이전 run에 새 동의를 소급하지 않는다. */
interface ConsentRepository {
    fun observeEffective(): Flow<ConsentState>

    suspend fun record(
        kind: ConsentKind,
        textVersion: String,
    ): DomainResult<ConsentRecord>

    suspend fun withdraw(consentId: Id): DomainResult<ConsentRecord>

    /** 달리기 시작 때 RunStartSnapshot에 복사할 동의 참조. */
    suspend fun snapshotAtStart(): ConsentSnapshot
}
