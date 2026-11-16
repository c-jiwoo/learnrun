package com.learnrun.feature.records.growth

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.records.GrowthJourney
import com.learnrun.core.domain.records.GrowthSeriesBuilder
import com.learnrun.core.domain.records.GrowthView
import com.learnrun.core.domain.records.RecordsReadRepository
import com.learnrun.core.domain.stage.StageRuleConfig
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import java.time.Instant

/** [past]가 있으면 화면은 이전 목표 기록을 보인다. 성장세 화면 안 상태라 따로 화면 경로를 두지 않는다. */
data class GrowthState(
    val view: GrowthView? = null,
    val failed: Boolean = false,
    val past: GrowthPastState? = null,
)

/**
 * 바꾸기 전 목표 하나의 기록. [view]는 그 여정([journey])의 점만 남긴 성장세이고, 불러오는 중이면 null이다.
 * [lastStageNumber]는 목표를 바꿀 때 그 여정에서 어디까지 갔는지다(이력의 `previousLastStageNumber`).
 */
data class GrowthPastState(
    val journey: GrowthJourney,
    val axis: Axis,
    val lastStageNumber: Int?,
    val endedAt: Instant?,
    val view: GrowthView? = null,
    val failed: Boolean = false,
)

private data class PastRequest(
    val journey: GrowthJourney,
    val lastStageNumber: Int?,
    val endedAt: Instant?,
)

@OptIn(ExperimentalCoroutinesApi::class)
class GrowthViewModel(
    private val records: RecordsReadRepository,
) : ViewModel() {
    private val attempt = MutableStateFlow(0)

    // 이전 목표 조회만 다시 부를 때 올린다. 지금 성장세는 그대로 두어 화면이 불러오는 중으로 깜빡이지 않게 한다.
    private val pastAttempt = MutableStateFlow(0)
    private val pastJourneyId = MutableStateFlow<Id?>(null)

    // 지금 여정 기준 성장세. 축·거리·고정 시간은 저장소가 지금 여정으로 정하고, 조회로 사다리를 갱신하지 않는다.
    private val main: StateFlow<GrowthState> =
        attempt
            .flatMapLatest {
                flow { emitAll(records.observeGrowth(null, null, null)) }
                    .map { GrowthState(it) }
                    .catch { emit(GrowthState(failed = true)) }
            }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), GrowthState())

    private val past: Flow<GrowthPastState?> =
        combine(pastJourneyId, main) { id, state ->
            val view = state.view ?: return@combine null
            val journey = id?.let { view.journeys[it] } ?: return@combine null
            val change = view.ladderHistory.firstOrNull { it.previousJourneyId == journey.id }
            PastRequest(journey, change?.previousLastStageNumber, journey.endedAt ?: change?.appliedAt)
        }.distinctUntilChanged()
            .let { requests -> combine(requests, pastAttempt) { request, _ -> request } }
            .flatMapLatest { request -> request?.let(::observePast) ?: flowOf(null) }

    val state: StateFlow<GrowthState> =
        combine(main, past) { state, past -> state.copy(past = past) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), GrowthState())

    private fun observePast(request: PastRequest): Flow<GrowthPastState> {
        val journey = request.journey
        val axis = GrowthSeriesBuilder.growthAxis(journey.axis, journey.kind, StageRuleConfig.RULE_VERSION)
        val base = GrowthPastState(journey, axis, request.lastStageNumber, request.endedAt)
        // 그 여정의 고정 목표로 계열을 고르고, 그 여정에서 남긴 점만 남긴다.
        val distance = journey.fixedGoal.distanceMeters.takeIf { axis == Axis.RECORD }
        val duration = journey.fixedGoal.durationMs.takeIf { axis == Axis.DURATION }
        return flow { emitAll(records.observeGrowth(axis, distance, duration)) }
            .map { view -> base.copy(view = view.onlyJourney(journey.id)) }
            .onStart { emit(base) }
            .catch { emit(base.copy(failed = true)) }
    }

    /** 목표를 바꾼 기록의 한 줄을 눌렀을 때. 저장된 여정이 없으면 열지 않는다. */
    fun openPastGoal(journeyId: Id) {
        if (state.value.view
                ?.journeys
                ?.containsKey(journeyId) == true
        ) {
            pastJourneyId.value = journeyId
        }
    }

    fun closePastGoal() {
        pastJourneyId.value = null
    }

    /** 이전 목표 기록을 열어 둔 채 그 조회가 실패했으면 그것만 다시 부르고, 아니면 지금 성장세를 다시 부른다. */
    fun retry() {
        if (state.value.past?.failed == true) {
            pastAttempt.update { it + 1 }
        } else {
            attempt.update { it + 1 }
        }
    }
}

internal fun GrowthView.onlyJourney(journeyId: Id): GrowthView =
    copy(series = series.map { line -> line.copy(points = line.points.filter { it.journeyId == journeyId }) })
