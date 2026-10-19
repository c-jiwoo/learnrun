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
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * 문구가 바뀌어 다시 동의를 받아야 하는 항목. [consentId]는 옛 문구에 한 동의다.
 * 옛 문구라 서버가 거절해 지운 동의는 철회할 행이 없어 null이다.
 */
data class ReconsentItem(
    val kind: ConsentKind,
    val consentId: Id?,
    val textVersion: String,
    val text: String,
)

data class ReconsentUiState(
    // 문구 확인을 마친 계정. 지금 로그인한 계정과 다르면 아직 확인 중이다.
    val account: Id? = null,
    val items: List<ReconsentItem> = emptyList(),
) {
    val visible: Boolean get() = items.isNotEmpty()
}

/**
 * 앱 실행 때(계정마다 한 번) 현재 문구를 받아 바뀐 항목의 재동의를 받는다(FR-015).
 * 거절하면 옛 동의를 철회해 철회와 같이 처리한다. 어느 쪽이든 앱은 계속 쓸 수 있다.
 * 확인할 때 재동의가 필요했던 항목만 묻는다. 그 뒤 설정 화면 등에서 새 문구를 받으면 설정에서 다시 동의하고,
 * 재동의 화면은 다음 실행에 띄운다. 쓰던 화면에서 갑자기 전체 화면으로 끌려가지 않게 한다.
 */
class ReconsentViewModel(
    private val consents: ConsentRepository,
    private val sync: SyncCoordinator,
    private val checkTimeout: Duration = CHECK_TIMEOUT,
) : ViewModel() {
    // [prompted]는 확인 때 재동의가 필요했던 항목, [skipped]는 처리에 실패해 이번 실행에서 더 묻지 않는 항목이다.
    private data class Check(
        val account: Id,
        val done: Boolean = false,
        val prompted: Set<ConsentKind> = emptySet(),
        val skipped: Set<ConsentKind> = emptySet(),
    )

    private val check = MutableStateFlow<Check?>(null)
    private var checking: Job? = null

    val state: StateFlow<ReconsentUiState> =
        combine(consents.observeEffective(), consents.observeDocuments(), check) { effective, documents, current ->
            if (current == null || !current.done) return@combine ReconsentUiState()
            val items =
                documents.mapNotNull { document ->
                    val now = effective.of(document.kind)
                    val pending =
                        document.kind in current.prompted &&
                            document.kind !in current.skipped &&
                            now.status == ConsentStatus.RECONSENT_REQUIRED
                    if (pending) ReconsentItem(document.kind, now.consentId, document.textVersion, document.text) else null
                }
            ReconsentUiState(current.account, items.sortedBy { it.kind.ordinal })
        }.stateIn(viewModelScope, SharingStarted.Eagerly, ReconsentUiState())

    /** 로그인한 계정으로 문구를 확인한다. 계정이 바뀌면 이전 계정의 확인 결과와 건너뛴 항목을 버리고 다시 받는다. */
    fun bind(userId: Id) {
        if (check.value?.account == userId) return
        checking?.cancel()
        check.value = Check(userId)
        checking =
            viewModelScope.launch {
                // 못 받거나(offline) 오래 걸리면 마지막으로 받은 문구로 판단하고, 서버가 최종 판단한다.
                // 받기는 끝까지 해서 설정 화면이 새 문구를 쓰게 한다.
                val refresh = launch { consents.refreshDocuments() }
                withTimeoutOrNull(checkTimeout) { refresh.join() }
                val effective = consents.observeEffective().first()
                val prompted = ConsentKind.entries.filter { effective.of(it).status == ConsentStatus.RECONSENT_REQUIRED }.toSet()
                check.update { if (it?.account == userId) it.copy(done = true, prompted = prompted) else it }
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
            // 지운 동의는 철회할 행이 없어 재동의 표시만 지운다.
            val consentId = item.consentId ?: return@launch consents.clearReconsent(kind)
            when (consents.withdraw(consentId)) {
                is DomainResult.Success -> sync.requestSync(SyncReason.LOCAL_CHANGE)
                is DomainResult.Failure -> skip(kind)
            }
        }
    }

    private fun skip(kind: ConsentKind) = check.update { it?.copy(skipped = it.skipped + kind) }

    private fun item(kind: ConsentKind): ReconsentItem? = state.value.items.firstOrNull { it.kind == kind }

    private companion object {
        val CHECK_TIMEOUT = 3.seconds
    }
}
