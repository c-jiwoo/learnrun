package com.learnrun.core.fixtures.fake

import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.IdGenerator
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.UserId
import com.learnrun.core.domain.model.consent.ConsentDocument
import com.learnrun.core.domain.model.consent.ConsentKind
import com.learnrun.core.domain.model.consent.ConsentRecord
import com.learnrun.core.domain.model.consent.ConsentSnapshot
import com.learnrun.core.domain.model.consent.ConsentState
import com.learnrun.core.domain.port.ConsentRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import java.time.Instant

/**
 * 순수 단위 테스트용 [ConsentRepository]. [online]이 false면 철회를 기기 시각(withdrawalObservedAt)만 남기고
 * 서버 효력 시각(withdrawnAt)은 비워 둔다. 그래도 바로 철회로 본다(data-model 14절).
 */
class InMemoryConsentRepository(
    private val owner: UserId,
    private val clock: Clock,
    private val idGenerator: IdGenerator,
    currentVersions: Map<ConsentKind, String>,
) : ConsentRepository {
    private val store = MutableStateFlow<List<ConsentRecord>>(emptyList())
    private val versions = MutableStateFlow(currentVersions)
    private val reconsent = MutableStateFlow<Map<ConsentKind, Instant>>(emptyMap())

    var online: Boolean = true

    fun records(): List<ConsentRecord> = store.value

    fun put(records: List<ConsentRecord>) {
        store.value = records
    }

    /** 새 문구 버전 발효. 이전 행은 지우지 않고 RECONSENT_REQUIRED로 읽힌다. */
    fun publishVersion(
        kind: ConsentKind,
        textVersion: String,
    ) {
        versions.value = versions.value + (kind to textVersion)
    }

    /** 옛 문구라 서버가 거절해 지운 동의(SyncCoordinatorImpl 409 CONSENT_VERSION_CHANGED)를 흉내 낸다. */
    fun dropStale(
        kind: ConsentKind,
        agreedAt: Instant,
    ) {
        reconsent.value = reconsent.value + (kind to agreedAt)
    }

    override fun observeEffective(): Flow<ConsentState> =
        combine(store, versions, reconsent) { records, current, dropped -> ConsentState.from(records, current, dropped) }

    override suspend fun record(
        kind: ConsentKind,
        textVersion: String,
    ): DomainResult<ConsentRecord> {
        // 같은 종류·버전의 활성 행은 하나뿐이다.
        store.value.firstOrNull { it.kind == kind && it.textVersion == textVersion && !it.withdrawn }?.let {
            reconsent.value = reconsent.value - kind
            return DomainResult.Success(it)
        }
        val now = clock.now()
        val record = ConsentRecord(idGenerator.newId(), owner, kind, textVersion, now, null, null, now)
        store.value = store.value + record
        reconsent.value = reconsent.value - kind
        return DomainResult.Success(record)
    }

    override suspend fun clearReconsent(kind: ConsentKind) {
        reconsent.value = reconsent.value - kind
    }

    override suspend fun withdraw(consentId: Id): DomainResult<ConsentRecord> {
        val target = store.value.firstOrNull { it.id == consentId } ?: return DomainResult.Failure(DomainError.Conflict(CONSENT_NOT_FOUND))
        if (target.withdrawn) return DomainResult.Success(target)
        val now = clock.now()
        val withdrawn = target.copy(withdrawalObservedAt = now, withdrawnAt = if (online) now else null)
        store.value = store.value.map { if (it.id == consentId) withdrawn else it }
        return DomainResult.Success(withdrawn)
    }

    override suspend fun snapshotAtStart(): ConsentSnapshot = ConsentState.from(store.value, versions.value, reconsent.value).snapshot()

    override fun observeDocuments(): Flow<List<ConsentDocument>> =
        versions.map { current -> current.map { (kind, version) -> document(kind, version) } }

    override suspend fun refreshDocuments(): DomainResult<List<ConsentDocument>> {
        if (!online) return DomainResult.Failure(DomainError.Offline)
        return DomainResult.Success(versions.value.map { (kind, version) -> document(kind, version) })
    }

    private fun document(
        kind: ConsentKind,
        version: String,
    ) = ConsentDocument(kind, version, clock.now(), requiredForSignup = kind == ConsentKind.AI_FEEDBACK, text = "${kind.name} $version")

    companion object {
        const val CONSENT_NOT_FOUND = "CONSENT_NOT_FOUND"
    }
}
