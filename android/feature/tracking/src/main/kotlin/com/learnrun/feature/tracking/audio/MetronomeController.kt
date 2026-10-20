package com.learnrun.feature.tracking.audio

import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.tracking.MetronomeOutcome
import com.learnrun.core.domain.tracking.MetronomeRequests
import com.learnrun.core.domain.tracking.MetronomeSetting
import com.learnrun.core.domain.tracking.MetronomeSource
import com.learnrun.core.domain.tracking.MetronomeState
import com.learnrun.core.domain.tracking.MetronomeTargetSource
import com.learnrun.core.domain.tracking.TrackingRuleConfig
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

/**
 * 메트로놈 켜기·끄기와 008 요청 처리(FR-027·FR-028, contracts/voice-guidance.md, T070).
 * 사용자가 이번 달리기에서 직접 끄면 그 뒤 008 요청은 켜지 않고 제안만 한다(SuggestedOnly). 음성 안내 동안 gain을 0.3으로 낮춘다.
 * 바뀐 설정은 [onChange]로 엔진에 넘겨 `run_sessions.metronome`에 중간 저장한다. [onChange]는 락 안에서 바뀐 순서대로 부른다.
 *
 * 락 안에서는 상태만 바꾸고, 소리 시작·정지(AudioTrack 생성·스레드 join)는 [audioDispatcher](한 스레드)에서 최신 상태만 골라 처리한다.
 * 그래서 화면(메인 스레드)·엔진·008 호출이 오디오 때문에 막히지 않는다.
 * 소리를 시작하지 못하면 켜짐을 되돌리고 [onChange]로 저장한다. 사용자가 끈 것으로는 남기지 않는다.
 * 008 요청은 그 전에 [MetronomeOutcome.TurnedOn]을 이미 받았을 수 있다(계약에 실패 결과가 없다).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class MetronomeController(
    private val sound: MetronomeSound,
    speaking: StateFlow<Boolean>,
    scope: CoroutineScope,
    private val config: TrackingRuleConfig = TrackingRuleConfig.DEFAULT,
    audioDispatcher: CoroutineDispatcher = Dispatchers.IO.limitedParallelism(1),
) : MetronomeRequests {
    // 소리가 따라가야 할 상태. 연달아 바뀌면 마지막 값만 처리한다.
    private data class Playback(
        val enabled: Boolean,
        val spm: Int,
    )

    private val stateFlow = MutableStateFlow(MetronomeState(false, config.metronomeDefaultSpm, MetronomeTargetSource.DEFAULT, false))
    private val suggestionFlow = MutableStateFlow(false)
    private val playback = MutableStateFlow(Playback(false, config.metronomeDefaultSpm))

    // audioDispatcher에서만 읽고 쓴다. 지금 재생 중인 SPM, 멈췄으면 null.
    private var playingSpm: Int? = null

    override val state: StateFlow<MetronomeState> = stateFlow.asStateFlow()

    /** 008 요청을 켜지 않고 제안만 했으면 true. 화면이 켜기 제안 카드를 보이고 사용자가 고르면 지운다. */
    val suggestion: StateFlow<Boolean> = suggestionFlow.asStateFlow()

    /** 엔진이 바뀐 설정을 받아 저장한다. */
    @Volatile var onChange: (MetronomeSetting) -> Unit = {}

    init {
        scope.launch { speaking.collect { sound.setGain(if (it) config.metronomeDuckGain else 1f) } }
        scope.launch(audioDispatcher) { playback.collect(::play) }
    }

    /** 달리기를 시작하거나 이어 갈 때 저장된 설정으로 맞춘다. */
    @Synchronized
    fun configure(setting: MetronomeSetting) {
        stateFlow.value = MetronomeState(setting.enabled, setting.targetSpm, setting.targetSource, setting.userTurnedOff)
        suggestionFlow.value = false
        playback.value = Playback(setting.enabled, setting.targetSpm)
    }

    /** 사용자 조작. 끄면 이번 달리기에서 직접 끈 것으로 남긴다(FR-028). */
    @Synchronized
    fun setEnabled(enabled: Boolean) {
        val current = stateFlow.value
        update(current.copy(enabled = enabled, userTurnedOff = current.userTurnedOff || !enabled))
        suggestionFlow.value = false
    }

    @Synchronized
    override fun requestOn(
        source: MetronomeSource,
        signalId: Id?,
    ): MetronomeOutcome {
        val current = stateFlow.value
        return when {
            current.enabled -> {
                MetronomeOutcome.AlreadyOn
            }

            current.userTurnedOff && source == MetronomeSource.FATIGUE -> {
                suggestionFlow.value = true
                MetronomeOutcome.SuggestedOnly
            }

            else -> {
                update(current.copy(enabled = true))
                MetronomeOutcome.TurnedOn(current.targetSpm)
            }
        }
    }

    /** 달리기가 끝나면 끈다. 사용자 끔 기록은 남기지 않는다. */
    @Synchronized
    fun stop() {
        stateFlow.value = stateFlow.value.copy(enabled = false)
        suggestionFlow.value = false
        playback.value = playback.value.copy(enabled = false)
    }

    private fun update(next: MetronomeState) {
        stateFlow.value = next
        // 저장 순서가 상태 순서와 같도록 소리 처리(시작 실패 시 되돌림)를 넘기기 전에 알린다.
        onChange(MetronomeSetting(next.enabled, next.targetSpm, next.targetSource, next.userTurnedOff))
        playback.value = Playback(next.enabled, next.targetSpm)
    }

    // audioDispatcher에서 돈다.
    private fun play(target: Playback) {
        if (!target.enabled) {
            if (playingSpm != null) sound.stop()
            playingSpm = null
            return
        }
        if (playingSpm == target.spm) return
        if (sound.start(target.spm)) {
            playingSpm = target.spm
        } else {
            playingSpm = null
            startFailed(target)
        }
    }

    // 그 사이 사용자가 끄거나 다른 달리기로 바뀌지 않았을 때만 켜짐을 되돌린다.
    @Synchronized
    private fun startFailed(target: Playback) {
        if (playback.value != target) return
        val current = stateFlow.value
        update(current.copy(enabled = false))
    }
}
