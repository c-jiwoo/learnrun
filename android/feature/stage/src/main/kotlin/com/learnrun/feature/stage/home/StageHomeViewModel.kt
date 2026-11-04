package com.learnrun.feature.stage.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.stage.TodayRunPlanReader
import com.learnrun.core.domain.stage.model.TodayRunPlan
import com.learnrun.feature.stage.usecase.MarkLowerStageSuggested
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.flow.stateIn
import java.util.logging.Level
import java.util.logging.Logger
import javax.inject.Inject

@HiltViewModel
class StageHomeViewModel
    @Inject
    constructor(
        reader: TodayRunPlanReader,
        private val markLowerStageSuggested: MarkLowerStageSuggested? = null,
    ) : ViewModel() {
        // 첫 Room 방출 전에는 단계나 잠금 사유를 추측하지 않는다.
        val plan: StateFlow<TodayRunPlan?> =
            flow<TodayRunPlan?> { emitAll(reader.observe()) }
                .retryWhen { cause, attempt ->
                    if (cause is CancellationException || cause !is Exception) throw cause
                    // 반복 오류로 로그를 채우지 않으면서 최초 실패의 원인은 남긴다.
                    if (attempt == 0L) Logger.getLogger("StageHome").log(Level.WARNING, "홈 계획 조회 실패", cause)
                    // 저장소 오류를 온보딩 상태로 바꾸지 않고, 이전 계정·단계도 화면에 남기지 않는다.
                    emit(null)
                    delay(1_000)
                    true
                }.stateIn(
                    viewModelScope,
                    SharingStarted.WhileSubscribed(stopTimeoutMillis = 5_000, replayExpirationMillis = 0),
                    null,
                )

        // 호출한 화면의 계획을 그대로 넘겨 저장소가 계정·주·현재 단계의 변경을 검사하게 한다.
        suspend fun onLowerStageSuggestionShown(displayedPlan: TodayRunPlan): DomainResult<Unit> =
            try {
                markLowerStageSuggested?.invoke(displayedPlan) ?: DomainResult.Failure(DomainError.Unavailable())
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // 표시 이력을 저장하지 못하면 다음 홈 방문에서 다시 시도한다.
                DomainResult.Failure(DomainError.Unavailable())
            }
    }
