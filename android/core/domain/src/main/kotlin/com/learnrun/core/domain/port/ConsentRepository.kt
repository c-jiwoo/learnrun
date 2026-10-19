package com.learnrun.core.domain.port

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.consent.ConsentDocument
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

    /**
     * 옛 문구라 서버가 거절해 지운 동의(동의 id 없는 RECONSENT_REQUIRED)의 재동의를 거절했을 때 그 표시만 지운다.
     * 철회할 동의 행이 없어 NOT_GRANTED가 된다. 현재 문구로 [record]하면 표시는 저절로 지워진다.
     */
    suspend fun clearReconsent(kind: ConsentKind)

    /** 달리기 시작 때 RunStartSnapshot에 복사할 동의 참조. */
    suspend fun snapshotAtStart(): ConsentSnapshot

    /** 마지막으로 받은 현재 문구. 아직 못 받았으면 빈 목록이고 [observeEffective]는 버전을 비교하지 않는다. */
    fun observeDocuments(): Flow<List<ConsentDocument>>

    /**
     * 현재 문구를 서버에서 다시 받는다(앱 실행 때, FR-015). 버전이 바뀐 동의는 [observeEffective]에서 RECONSENT_REQUIRED가 된다.
     * 받지 못하면 Offline·Unavailable이고 이전에 받은 문구를 그대로 둔다.
     */
    suspend fun refreshDocuments(): DomainResult<List<ConsentDocument>>
}
