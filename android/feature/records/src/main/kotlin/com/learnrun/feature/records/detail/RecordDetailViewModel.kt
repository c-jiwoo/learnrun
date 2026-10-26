package com.learnrun.feature.records.detail

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.records.RecordDetail
import com.learnrun.core.domain.records.RecordsReadRepository
import com.learnrun.core.domain.records.ResultSeenRepository
import com.learnrun.core.domain.records.ViewOrigin
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

data class RecordDetailState(
    val detail: RecordDetail? = null,
    val loading: Boolean = true,
    val failed: Boolean = false,
    val saving: Boolean = false,
    val message: String? = null,
)

class RecordDetailViewModel(
    private val runId: Id,
    private val records: RecordsReadRepository,
    private val seen: ResultSeenRepository,
    private val updatePerceivedExertion: suspend (Id, Int) -> DomainResult<Unit>,
) : ViewModel() {
    private val mutableState = MutableStateFlow(RecordDetailState())
    val state = mutableState.asStateFlow()
    private var observing: kotlinx.coroutines.Job? = null

    fun stopObserving() {
        observing?.cancel()
        observing = null
        mutableState.value = RecordDetailState()
    }

    /** 재진입과 재시도 모두 영속 port를 거친다. insert-or-ignore는 data가 보장한다. */
    fun reload() {
        observing?.cancel()
        mutableState.value = RecordDetailState()
        observing =
            viewModelScope.launch {
                try {
                    records.observeDetail(runId).collectLatest { detail ->
                        // 삭제되거나 계정이 바뀐 기록의 이전 값을 남기지 않는다.
                        if (detail == null || detail.runId != runId) {
                            mutableState.value = RecordDetailState(loading = false)
                        } else {
                            mutableState.value = mutableState.value.copy(detail = detail, loading = false, failed = false)
                        }
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    mutableState.value = RecordDetailState(loading = false, failed = true)
                }
            }
        markSeen()
    }

    private fun markSeen() {
        viewModelScope.launch {
            try {
                if (seen.markSeen(runId, ViewOrigin.RECORD_DETAIL) is DomainResult.Failure) {
                    mutableState.value = mutableState.value.copy(message = "열람 표시를 저장하지 못했어요. 다시 시도해 주세요")
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                mutableState.value = mutableState.value.copy(message = "열람 표시를 저장하지 못했어요. 다시 시도해 주세요")
            }
        }
    }

    fun savePerceivedExertion(level: Int) {
        val current = mutableState.value
        val detail = current.detail ?: return
        // 003 측정 입력은 일반 report writer에 보내지 않는다. 저장 전 report도 009가 거절한다.
        if (current.saving || detail.kind == RunKind.ASSESSMENT || detail.report == null || level !in 1..5) return
        mutableState.value = current.copy(saving = true, message = null)
        viewModelScope.launch {
            try {
                val result = updatePerceivedExertion(runId, level)
                mutableState.value =
                    mutableState.value.copy(
                        saving = false,
                        message = if (result is DomainResult.Failure) "체감 강도를 저장하지 못했어요" else "체감 강도를 저장했어요",
                    )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                mutableState.value = mutableState.value.copy(saving = false, message = "체감 강도를 저장하지 못했어요")
            }
        }
    }
}
