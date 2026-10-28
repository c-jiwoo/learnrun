package com.learnrun.feature.foundation.consent

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.consent.ConsentDocument
import com.learnrun.core.domain.model.consent.ConsentKind
import com.learnrun.core.domain.model.consent.ConsentStatus
import com.learnrun.core.domain.port.ConsentRepository
import com.learnrun.core.domain.port.SyncCoordinator
import com.learnrun.core.domain.port.SyncReason
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate

/** 설정 "개인정보·동의"의 한 항목. */
data class ConsentItemUi(
    val kind: ConsentKind,
    val status: ConsentStatus,
    val consentId: Id?,
    // offline 철회가 아직 서버에 반영되지 않았다.
    val awaitingSync: Boolean,
    val document: ConsentDocument?,
    // 지금 동의의 동의한 날. 동의 기록 시각을 넘기기 전에는 null이고 화면이 테스트용 값을 쓴다.
    val agreedOn: LocalDate? = null,
) {
    // 효력이 남았거나 재동의를 기다리는 동의만 철회할 수 있다.
    val canWithdraw: Boolean
        get() = consentId != null && (status == ConsentStatus.GRANTED || status == ConsentStatus.RECONSENT_REQUIRED)

    // 현재 문구를 알아야 그 버전으로 동의를 남길 수 있다.
    val canAgree: Boolean get() = document != null && status != ConsentStatus.GRANTED
}

enum class ConsentMessage {
    VERSION_CHANGED,
    FAILED,
}

data class ConsentSettingsUiState(
    val items: List<ConsentItemUi> = emptyList(),
    val message: ConsentMessage? = null,
)

/** 설정에서 항목별로 철회·재동의한다(FR-016). 철회해도 앱 사용은 막지 않는다. */
class ConsentSettingsViewModel(
    private val consents: ConsentRepository,
    private val sync: SyncCoordinator,
) : ViewModel() {
    private val message = MutableStateFlow<ConsentMessage?>(null)

    val state: StateFlow<ConsentSettingsUiState> =
        combine(consents.observeEffective(), consents.observeDocuments(), message) { effective, documents, current ->
            val items =
                ConsentKind.entries.map { kind ->
                    val item = effective.of(kind)
                    ConsentItemUi(kind, item.status, item.consentId, item.awaitingSync, documents.firstOrNull { it.kind == kind })
                }
            ConsentSettingsUiState(items, current)
        }.stateIn(viewModelScope, SharingStarted.Eagerly, ConsentSettingsUiState())

    init {
        // 재동의 버튼이 현재 문구 버전을 쓰도록 화면을 열 때 다시 받는다. 못 받으면 마지막 값을 쓴다.
        viewModelScope.launch { consents.refreshDocuments() }
    }

    fun withdraw(kind: ConsentKind) {
        val consentId = item(kind)?.takeIf { it.canWithdraw }?.consentId ?: return
        viewModelScope.launch { handle(consents.withdraw(consentId)) }
    }

    fun agree(kind: ConsentKind) {
        val document = item(kind)?.takeIf { it.canAgree }?.document ?: return
        viewModelScope.launch { handle(consents.record(kind, document.textVersion)) }
    }

    fun dismissMessage() {
        message.value = null
    }

    private fun item(kind: ConsentKind): ConsentItemUi? = state.value.items.firstOrNull { it.kind == kind }

    private suspend fun handle(result: DomainResult<*>) {
        when (result) {
            is DomainResult.Success -> {
                message.value = null
                sync.requestSync(SyncReason.LOCAL_CHANGE)
            }

            is DomainResult.Failure -> {
                val versionChanged = (result.error as? DomainError.Conflict)?.code == VERSION_CHANGED_CODE
                message.value = if (versionChanged) ConsentMessage.VERSION_CHANGED else ConsentMessage.FAILED
                if (versionChanged) consents.refreshDocuments()
            }
        }
    }

    internal companion object {
        const val VERSION_CHANGED_CODE = "CONSENT_VERSION_CHANGED"
    }
}
