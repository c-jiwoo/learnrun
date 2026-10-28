package com.learnrun.feature.feedback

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
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

/** AI 피드백 동의 효력만 바꾸는 테스트용 동의 저장소. 기본값은 철회 상태다. */
internal class FakeAiConsent(
    granted: Boolean = false,
) : ConsentRepository {
    val granted = MutableStateFlow(granted)

    override fun observeEffective(): Flow<ConsentState> =
        granted.map { on ->
            val status = if (on) ConsentStatus.GRANTED else ConsentStatus.WITHDRAWN
            ConsentState(mapOf(ConsentKind.AI_FEEDBACK to EffectiveConsent(ConsentKind.AI_FEEDBACK, status, null, false)))
        }

    override suspend fun record(
        kind: ConsentKind,
        textVersion: String,
    ): DomainResult<ConsentRecord> = error("사용하지 않는다")

    override suspend fun withdraw(consentId: Id): DomainResult<ConsentRecord> = error("사용하지 않는다")

    override suspend fun clearReconsent(kind: ConsentKind) = Unit

    override suspend fun snapshotAtStart(): ConsentSnapshot = ConsentSnapshot(null, null)

    override fun observeDocuments(): Flow<List<ConsentDocument>> = flowOf(emptyList())

    override suspend fun refreshDocuments(): DomainResult<List<ConsentDocument>> = DomainResult.Success(emptyList())
}
