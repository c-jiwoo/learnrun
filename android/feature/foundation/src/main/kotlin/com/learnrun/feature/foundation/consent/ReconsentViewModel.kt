package com.learnrun.feature.foundation.consent

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Id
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
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** 문구가 바뀌어 다시 동의를 받아야 하는 항목. [consentId]는 옛 문구에 한 동의다. */
data class ReconsentItem(
    val kind: ConsentKind,
    val consentId: Id,
    val textVersion: String,
    val text: String,
)

data class ReconsentUiState(
    val items: List<ReconsentItem> = emptyList(),
) {
    val visible: Boolean get() = items.isNotEmpty()
}

/**
 * 앱 실행 때 현재 문구를 받아 바뀐 항목의 재동의를 받는다(FR-015).
 * 거절하면 옛 동의를 철회해 철회와 같이 처리한다. 어느 쪽이든 앱은 계속 쓸 수 있다.
 */
class ReconsentViewModel(
    private val consents: ConsentRepository,
    private val sync: SyncCoordinator,
) : ViewModel() {
    // 이번 실행에서 문구를 확인했는지. 확인 전에는 옛 값으로 화면을 띄우지 않는다.
    private val checked = MutableStateFlow(false)

    // 처리에 실패해 이번 실행에서는 더 묻지 않는 항목. 재동의 화면이 앱 사용을 막지 않게 한다.
    private val skipped = MutableStateFlow(emptySet<ConsentKind>())

    val state: StateFlow<ReconsentUiState> =
        combine(consents.observeEffective(), consents.observeDocuments(), checked, skipped) { effective, documents, ready, skip ->
            if (!ready) return@combine ReconsentUiState()
            val items =
                documents.mapNotNull { document ->
                    val current = effective.of(document.kind)
                    val consentId = current.consentId
                    if (current.status != ConsentStatus.RECONSENT_REQUIRED || consentId == null || document.kind in skip) {
                        null
                    } else {
                        ReconsentItem(document.kind, consentId, document.textVersion, document.text)
                    }
                }
            ReconsentUiState(items.sortedBy { it.kind.ordinal })
        }.stateIn(viewModelScope, SharingStarted.Eagerly, ReconsentUiState())

    init {
        viewModelScope.launch {
            // 못 받아도(offline) 마지막으로 받은 문구로 판단하고, 서버가 최종 판단한다.
            consents.refreshDocuments()
            checked.value = true
        }
    }

    fun agree(kind: ConsentKind) {
        val item = item(kind) ?: return
        viewModelScope.launch {
            when (val result = consents.record(kind, item.textVersion)) {
                is DomainResult.Success -> {
                    sync.requestSync(SyncReason.LOCAL_CHANGE)
                }

                is DomainResult.Failure -> {
                    // 그사이 문구가 또 바뀌었으면 새 문구로 다시 묻는다.
                    if ((result.error as? DomainError.Conflict)?.code == ConsentSettingsViewModel.VERSION_CHANGED_CODE) {
                        consents.refreshDocuments()
                    } else {
                        skip(kind)
                    }
                }
            }
        }
    }

    fun decline(kind: ConsentKind) {
        val item = item(kind) ?: return
        viewModelScope.launch {
            when (consents.withdraw(item.consentId)) {
                is DomainResult.Success -> sync.requestSync(SyncReason.LOCAL_CHANGE)
                is DomainResult.Failure -> skip(kind)
            }
        }
    }

    private fun skip(kind: ConsentKind) = skipped.update { it + kind }

    private fun item(kind: ConsentKind): ReconsentItem? = state.value.items.firstOrNull { it.kind == kind }
}
