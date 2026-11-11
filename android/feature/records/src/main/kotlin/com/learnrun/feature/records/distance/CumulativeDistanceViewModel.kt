package com.learnrun.feature.records.distance

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.learnrun.core.domain.records.CumulativeDistanceCard
import com.learnrun.core.domain.records.DistanceMilestoneRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch

/**
 * [runFromMeters]는 장면을 지난번에 보여 줬을 때의 누적 거리다. 지금 거리보다 작을 때만 채우고, 카드가 그 위치에서
 * 지금 위치까지 마스코트를 달리게 한다. 처음 보는 계정이거나 늘어나지 않았으면 null이다.
 */
data class CumulativeDistanceState(
    val card: CumulativeDistanceCard? = null,
    val failed: Boolean = false,
    val runFromMeters: Double? = null,
)

class CumulativeDistanceViewModel(
    private val repository: DistanceMilestoneRepository,
    private var lastShown: LastShownDistanceStore? = null,
) : ViewModel() {
    private val mutableState = MutableStateFlow(CumulativeDistanceState())
    val state = mutableState.asStateFlow()
    private var observation: Job? = null
    private var previousFirstKey: String? = null

    /** 앱 내비게이션은 저장소 없이 만들므로 화면이 Hilt에서 꺼낸 저장소를 붙인다. 이미 있으면 그대로 둔다. */
    fun attachLastShownStore(store: LastShownDistanceStore?) {
        if (lastShown == null) lastShown = store
    }

    fun onEnter() {
        observation?.cancel()
        mutableState.value = CumulativeDistanceState()
        observation =
            viewModelScope.launch {
                // 화면을 보는 동안 거리가 늘면(동기화 완료 등) 직전 값에서 달려온다.
                var shownInThisVisit: Double? = null
                repository
                    .observeCumulative()
                    .catch {
                        mutableState.value = CumulativeDistanceState(failed = true)
                    }.collect { incoming ->
                        // 같은 거리의 재발행은 현재 문구를 유지한다. 재진입은 최신 값으로 다시 고른다.
                        if (mutableState.value.card?.totalMeters != incoming.totalMeters) {
                            val from = shownInThisVisit ?: lastShown?.read()
                            shownInThisVisit = incoming.totalMeters
                            lastShown?.write(incoming.totalMeters)
                            show(incoming, from?.takeIf { it >= 0 && it < incoming.totalMeters })
                        }
                    }
            }
    }

    fun onExit() {
        observation?.cancel()
        observation = null
    }

    fun rotate() {
        state.value.card?.let { show(it, null) }
    }

    private fun show(
        card: CumulativeDistanceCard,
        runFrom: Double?,
    ) {
        val phrases = repository.phrasesFor(card.totalMeters, previousFirstKey)
        previousFirstKey = phrases.firstOrNull()?.targetKey
        mutableState.value = CumulativeDistanceState(card.copy(phrases = phrases), runFromMeters = runFrom)
    }
}
