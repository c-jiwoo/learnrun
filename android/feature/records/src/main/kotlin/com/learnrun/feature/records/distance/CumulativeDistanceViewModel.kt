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

data class CumulativeDistanceState(
    val card: CumulativeDistanceCard? = null,
    val failed: Boolean = false,
)

class CumulativeDistanceViewModel(
    private val repository: DistanceMilestoneRepository,
) : ViewModel() {
    private val mutableState = MutableStateFlow(CumulativeDistanceState())
    val state = mutableState.asStateFlow()
    private var observation: Job? = null
    private var previousFirstKey: String? = null

    fun onEnter() {
        observation?.cancel()
        mutableState.value = CumulativeDistanceState()
        observation =
            viewModelScope.launch {
                repository
                    .observeCumulative()
                    .catch {
                        mutableState.value = CumulativeDistanceState(failed = true)
                    }.collect { incoming ->
                        // 같은 거리의 재발행은 현재 문구를 유지한다. 재진입은 최신 값으로 다시 고른다.
                        if (mutableState.value.card?.totalMeters != incoming.totalMeters) {
                            show(incoming)
                        }
                    }
            }
    }

    fun onExit() {
        observation?.cancel()
        observation = null
    }

    fun rotate() {
        state.value.card?.let(::show)
    }

    private fun show(card: CumulativeDistanceCard) {
        val phrases = repository.phrasesFor(card.totalMeters, previousFirstKey)
        previousFirstKey = phrases.firstOrNull()?.targetKey
        mutableState.value = CumulativeDistanceState(card.copy(phrases = phrases))
    }
}
