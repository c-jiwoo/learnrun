package com.learnrun.feature.records.distance

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.learnrun.core.domain.records.CumulativeDistanceCard
import com.learnrun.core.domain.records.DistanceMilestoneRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * [runFromMeters]는 장면을 지난번에 보여 줬을 때의 누적 거리다. 지금 거리보다 작을 때만 채우고, 카드가 그 위치에서
 * 지금 위치까지 마스코트를 달리게 한다. 처음 보는 계정이거나 늘어나지 않았으면 null이다.
 * [entryPlayed]는 이번 방문에 이 거리의 등장 연출을 이미 시작했는지다. 목록에서 카드가 스크롤로 나갔다 돌아오면
 * 끝난 모습으로 보여 주고, 탭을 떠났다 오면(새 방문) 다시 재생한다. 카드가 연출을 시작할 때 [onEntryStart]를 부른다.
 * [stale]은 [card]가 미리 받아 두거나 지난 방문에 남긴 값이고 이번 방문 조회가 아직 오지 않았는지다. 카드는 장면 자리를
 * 그대로 그리되 등장 연출은 조회가 온 뒤에 시작한다. 그 사이 거리가 늘었으면 옛 거리 장면으로 연출하다 바뀌지 않고
 * 새 거리 장면에서 지난번 위치부터 달려온다.
 */
data class CumulativeDistanceState(
    val card: CumulativeDistanceCard? = null,
    val failed: Boolean = false,
    val runFromMeters: Double? = null,
    val onShown: () -> Unit = {},
    val entryPlayed: Boolean = false,
    val onEntryStart: () -> Unit = {},
    val stale: Boolean = false,
)

class CumulativeDistanceViewModel(
    private val repository: DistanceMilestoneRepository,
    private var lastShown: LastShownDistanceStore? = null,
) : ViewModel() {
    private val mutableState = MutableStateFlow(CumulativeDistanceState())
    val state = mutableState.asStateFlow()
    private var observation: Job? = null
    private var prefetchJob: Job? = null
    private var previousFirstKey: String? = null
    private var visit = 0
    private var shownMeters: Double? = null
    private var playedMeters: Double? = null

    /** 앱 내비게이션은 저장소 없이 만들므로 화면이 Hilt에서 꺼낸 저장소를 붙인다. 이미 있으면 그대로 둔다. */
    fun attachLastShownStore(store: LastShownDistanceStore?) {
        if (lastShown == null) lastShown = store
    }

    /**
     * 기록 탭에 들어가기 전(앱을 켜고 홈에 있는 동안) 카드를 한 번 미리 받아 둔다. 처음 기록 탭을 열 때도 첫 프레임부터
     * 장면이 보이게 한다. 이미 카드가 있거나 탭을 보는 중이면 아무것도 하지 않는다. 문구 고르기와 등장 연출은 [onEnter]가 한다.
     */
    fun prefetch() {
        if (observation != null || prefetchJob != null || mutableState.value.card != null) return
        prefetchJob =
            viewModelScope.launch {
                val card =
                    try {
                        repository.observeCumulative().first()
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        // 실패로 남겨 앱 시작 로딩 화면이 3초를 다 기다리지 않게 한다. 탭에 들어가면 [onEnter]가 다시 조회한다.
                        if (observation == null && mutableState.value.card == null) {
                            mutableState.value = CumulativeDistanceState(failed = true)
                        }
                        return@launch
                    }
                if (observation == null && mutableState.value.card == null) mutableState.value = CumulativeDistanceState(card, stale = true)
            }
    }

    fun onEnter() {
        prefetchJob?.cancel()
        observation?.cancel()
        val currentVisit = ++visit
        shownMeters = null
        playedMeters = null
        // 탭에 다시 들어오면 직전 카드를 둔 채 다시 조회한다. 빈 상태로 지우면 한 프레임 동안 "불러오는 중" 카드가 보였다가
        // 장면 카드로 커지면서 아래 카드가 밀린다. 새 방문이라 등장 연출은 다시 하고, 지난 방문의 달려오기 시작점은 버린다.
        mutableState.value =
            mutableState.value.card?.let { kept ->
                CumulativeDistanceState(
                    kept,
                    onShown = { onShown(currentVisit, kept.totalMeters) },
                    onEntryStart = { onEntryStart(currentVisit, kept.totalMeters) },
                    stale = true,
                )
            } ?: CumulativeDistanceState()
        var first = true
        observation =
            viewModelScope.launch {
                // 화면을 보는 동안 거리가 늘면(동기화 완료 등) 직전 값에서 달려온다.
                // 늦은 조회를 '저장값 없음'으로 취급하면 아직 못 본 구간을 덮어쓰게 된다.
                val saved =
                    try {
                        lastShown?.read()
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        mutableState.value = CumulativeDistanceState(failed = true)
                        return@launch
                    }
                repository
                    .observeCumulative()
                    .catch {
                        mutableState.value = CumulativeDistanceState(failed = true)
                    }.collect { incoming ->
                        // 같은 거리의 재발행은 현재 문구를 유지한다. 재진입은 남겨 둔 카드와 거리가 같아도 최신 값으로 다시 고른다.
                        if (first || mutableState.value.card?.totalMeters != incoming.totalMeters) {
                            first = false
                            val from = shownMeters ?: saved
                            show(incoming, from?.takeIf { it >= 0 && it < incoming.totalMeters })
                            mutableState.value =
                                mutableState.value.copy(
                                    onShown = { onShown(currentVisit, incoming.totalMeters) },
                                    onEntryStart = { onEntryStart(currentVisit, incoming.totalMeters) },
                                )
                        }
                    }
            }
    }

    fun onExit() {
        visit++
        observation?.cancel()
        observation = null
        // 다음 방문 첫 프레임이 지난 방문 값(등장 끝남·달려오기 시작점)으로 장면을 만들지 않게 한다. 카드는 남겨 둔다.
        mutableState.value =
            mutableState.value.copy(runFromMeters = null, entryPlayed = false, onShown = {}, onEntryStart = {}, stale = true)
    }

    private fun onShown(
        currentVisit: Int,
        meters: Double,
    ) {
        if (visit != currentVisit || state.value.card?.totalMeters != meters || shownMeters == meters) return
        shownMeters = meters
        viewModelScope.launch { lastShown?.write(meters) }
    }

    private fun onEntryStart(
        currentVisit: Int,
        meters: Double,
    ) {
        if (visit != currentVisit || state.value.card?.totalMeters != meters || playedMeters == meters) return
        playedMeters = meters
        mutableState.value = mutableState.value.copy(entryPlayed = true)
    }

    fun rotate() {
        val current = state.value
        current.card?.let {
            show(it, current.runFromMeters)
            mutableState.value = mutableState.value.copy(onShown = current.onShown, onEntryStart = current.onEntryStart)
        }
    }

    private fun show(
        card: CumulativeDistanceCard,
        runFrom: Double?,
    ) {
        val phrases = repository.phrasesFor(card.totalMeters, previousFirstKey)
        previousFirstKey = phrases.firstOrNull()?.targetKey
        mutableState.value =
            CumulativeDistanceState(
                card.copy(phrases = phrases),
                runFromMeters = runFrom,
                entryPlayed = playedMeters == card.totalMeters,
            )
    }
}
