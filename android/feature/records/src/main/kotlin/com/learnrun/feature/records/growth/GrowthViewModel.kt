package com.learnrun.feature.records.growth

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.records.GrowthView
import com.learnrun.core.domain.records.RecordsReadRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transform
import kotlinx.coroutines.flow.update

data class GrowthState(
    val view: GrowthView? = null,
    val failed: Boolean = false,
)

private data class GrowthSelection(
    val axis: Axis? = null,
    val distance: Double? = null,
    val fixedDurationMs: Long? = null,
    val attempt: Int = 0,
)

@OptIn(ExperimentalCoroutinesApi::class)
class GrowthViewModel(
    records: RecordsReadRepository,
) : ViewModel() {
    private val selection = MutableStateFlow(GrowthSelection())

    // null 선택은 저장소가 지금 여정을 기준으로 정한다. 조회로 사다리를 갱신하지 않고 저장값만 읽는다.
    val state =
        selection
            .flatMapLatest { selected ->
                flow { emitAll(records.observeGrowth(selected.axis, selected.distance, selected.fixedDurationMs)) }
                    .transform { view ->
                        when {
                            selected.axis != null && selected.axis !in view.availableAxes -> {
                                selection.update { it.copy(axis = null, distance = null, fixedDurationMs = null) }
                            }

                            selected.distance != null && selected.distance !in view.availableTargetDistancesMeters -> {
                                selection.update { it.copy(distance = null) }
                            }

                            selected.fixedDurationMs != null && selected.fixedDurationMs !in view.availableFixedDurationsMs -> {
                                selection.update { it.copy(fixedDurationMs = null) }
                            }

                            else -> {
                                emit(GrowthState(view))
                            }
                        }
                    }.catch { emit(GrowthState(failed = true)) }
            }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), GrowthState())

    fun selectAxis(axis: Axis) {
        if (axis != Axis.WEIGHT && axis in
            state.value.view
                ?.availableAxes
                .orEmpty()
        ) {
            val sameAxis = state.value.view?.axis == axis
            selection.update {
                it.copy(axis = axis, distance = it.distance.takeIf { sameAxis }, fixedDurationMs = it.fixedDurationMs.takeIf { sameAxis })
            }
        }
    }

    /** 거리 고정(1.6.0 전 `RECORD`와 새 규칙 거리 고정 전체)의 목표 거리를 고른다. */
    fun selectTargetDistance(distance: Double) {
        if (state.value.view?.axis == Axis.RECORD && distance in
            state.value.view
                ?.availableTargetDistancesMeters
                .orEmpty()
        ) {
            selection.update { it.copy(axis = Axis.RECORD, distance = distance) }
        }
    }

    /** 시간 고정 늘리기 계열의 고정 시간을 고른다. 고른 값은 저장소로 넘기고 화면에서 다시 계산하지 않는다. */
    fun selectFixedDuration(fixedDurationMs: Long) {
        val view = state.value.view ?: return
        if (view.axis == Axis.DURATION && fixedDurationMs in view.availableFixedDurationsMs) {
            selection.update { it.copy(axis = Axis.DURATION, fixedDurationMs = fixedDurationMs) }
        }
    }

    fun retry() {
        selection.update { it.copy(attempt = it.attempt + 1) }
    }
}
