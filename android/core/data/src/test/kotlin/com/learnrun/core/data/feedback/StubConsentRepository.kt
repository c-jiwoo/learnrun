package com.learnrun.core.data.feedback

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.consent.ConsentDocument
import com.learnrun.core.domain.model.consent.ConsentKind
import com.learnrun.core.domain.model.consent.ConsentRecord
import com.learnrun.core.domain.model.consent.ConsentSnapshot
import com.learnrun.core.domain.model.consent.ConsentState
import com.learnrun.core.domain.model.consent.ConsentStatus
import com.learnrun.core.domain.model.consent.EffectiveConsent
import com.learnrun.core.domain.port.ConsentRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow

/** AI 피드백 동의 효력만 바꿔 가며 보는 테스트용 동의 저장소. 피드백 저장소가 쓰지 않는 기능은 부르면 실패한다. */
internal class StubConsentRepository(
    status: ConsentStatus = ConsentStatus.GRANTED,
) : ConsentRepository {
    val state = MutableStateFlow(stateOf(status))

    fun set(status: ConsentStatus) {
        state.value = stateOf(status)
    }

    override fun observeEffective(): Flow<ConsentState> = state

    override suspend fun record(
        kind: ConsentKind,
        textVersion: String,
    ): DomainResult<ConsentRecord> = error("unused")

    override suspend fun withdraw(consentId: Id): DomainResult<ConsentRecord> = error("unused")

    override suspend fun clearReconsent(kind: ConsentKind) = error("unused")

    override suspend fun snapshotAtStart(): ConsentSnapshot = error("unused")

    override fun observeDocuments(): Flow<List<ConsentDocument>> = error("unused")

    override suspend fun refreshDocuments(): DomainResult<List<ConsentDocument>> = error("unused")

    private fun stateOf(status: ConsentStatus) =
        ConsentState(mapOf(ConsentKind.AI_FEEDBACK to EffectiveConsent(ConsentKind.AI_FEEDBACK, status, null, false)))
}
