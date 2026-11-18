package com.learnrun.feature.stage.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.stage.TodayRunPlanReadException
import com.learnrun.core.domain.stage.TodayRunPlanReader
import com.learnrun.core.domain.stage.model.TodayRunPlan
import com.learnrun.feature.stage.usecase.MarkLowerStageSuggested
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.flow.stateIn
import java.util.logging.Level
import java.util.logging.Logger
import javax.inject.Inject

@HiltViewModel
@OptIn(ExperimentalCoroutinesApi::class)
class StageHomeViewModel
    @Inject
    constructor(
        reader: TodayRunPlanReader,
        private val markLowerStageSuggested: MarkLowerStageSuggested? = null,
    ) : ViewModel() {
        private val retryRequests = MutableStateFlow(0L)
        private var lastFailure: Pair<String, String?>? = null

        val loadState: StateFlow<StageHomeLoadState> =
            retryRequests
                .flatMapLatest {
                    var consecutiveFailures = 0
                    flow<StageHomeLoadState> {
                        emit(StageHomeLoadState.Loading)
                        emitAll(
                            reader.observe().map {
                                consecutiveFailures = 0
                                lastFailure = null
                                StageHomeLoadState.Ready(it)
                            },
                        )
                    }.retryWhen { cause, _ ->
                        if (cause is CancellationException || cause !is Exception) throw cause
                        consecutiveFailures++
                        logFailure(cause)
                        val failure = failureState(cause)
                        emit(failure)
                        if (failure.conflict || consecutiveFailures >= 3) {
                            false
                        } else {
                            // 일시적인 DB 오류만 최대 두 번 재시도한다. 영구 실패로 CPU·DB를 계속 사용하지 않는다.
                            delay(consecutiveFailures * 1_000L)
                            true
                        }
                    }.catch { cause ->
                        if (cause is CancellationException || cause !is Exception) throw cause
                        // 오류는 화면에 남기되 바깥 요청 흐름을 유지해 수동 재시도를 받을 수 있게 한다.
                        emit(failureState(cause))
                    }
                }.stateIn(
                    viewModelScope,
                    SharingStarted.WhileSubscribed(stopTimeoutMillis = 5_000, replayExpirationMillis = 0),
                    StageHomeLoadState.Loading,
                )

        // 홈 외 기존 소비자에는 계획이 준비되지 않았음을 null로 전달한다. 실패를 다른 잠금 사유로 만들지 않는다.
        val plan: StateFlow<TodayRunPlan?> =
            loadState.map { (it as? StageHomeLoadState.Ready)?.plan }.stateIn(
                viewModelScope,
                // 원본 loadState가 5초 유예를 맡는다. 변환 흐름에도 유예하면 실제 관찰이 10초 뒤에 끝난다.
                SharingStarted.WhileSubscribed(stopTimeoutMillis = 0, replayExpirationMillis = 0),
                null,
            )

        fun retry() {
            if (loadState.value is StageHomeLoadState.Error) retryRequests.value += 1
        }

        private fun failureState(cause: Throwable): StageHomeLoadState.Error {
            val error = (cause as? TodayRunPlanReadException)?.error
            val conflict =
                error == DomainError.Validation("STAGE_LADDER_CONFLICT") || error == DomainError.Conflict("STAGE_LADDER_CONFLICT")
            return StageHomeLoadState.Error(conflict)
        }

        private fun logFailure(cause: Throwable) {
            val signature = cause.javaClass.name to cause.message
            if (lastFailure != signature) Logger.getLogger("StageHome").log(Level.WARNING, "홈 계획 조회 실패", cause)
            lastFailure = signature
        }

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

/** 첫 조회 대기와 조회 실패를 구분하고, 오류 상태에 이전 계획을 남기지 않는다. */
sealed interface StageHomeLoadState {
    data object Loading : StageHomeLoadState

    data class Ready(
        val plan: TodayRunPlan,
    ) : StageHomeLoadState

    data class Error(
        val conflict: Boolean,
    ) : StageHomeLoadState
}
