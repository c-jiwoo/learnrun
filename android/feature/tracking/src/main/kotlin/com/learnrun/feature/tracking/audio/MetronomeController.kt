package com.learnrun.feature.tracking.audio

import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.tracking.MetronomeOutcome
import com.learnrun.core.domain.tracking.MetronomeRequests
import com.learnrun.core.domain.tracking.MetronomeSetting
import com.learnrun.core.domain.tracking.MetronomeSource
import com.learnrun.core.domain.tracking.MetronomeState
import com.learnrun.core.domain.tracking.MetronomeTargetSource
import com.learnrun.core.domain.tracking.TrackingRuleConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

/**
 * 메트로놈 켜기·끄기와 008 요청 처리(FR-027·FR-028, contracts/voice-guidance.md, T070).
 * 사용자가 이번 달리기에서 직접 끄면 그 뒤 008 요청은 켜지 않고 제안만 한다(SuggestedOnly). 음성 안내 동안 gain을 0.3으로 낮춘다.
 * 바뀐 설정은 [onChange]로 엔진에 넘겨 `run_sessions.metronome`에 중간 저장한다.
 */
class MetronomeController(
    private val sound: MetronomeSound,
    speaking: StateFlow<Boolean>,
    scope: CoroutineScope,
    private val config: TrackingRuleConfig = TrackingRuleConfig.DEFAULT,
) : MetronomeRequests {
    private val stateFlow = MutableStateFlow(MetronomeState(false, config.metronomeDefaultSpm, MetronomeTargetSource.DEFAULT, false))
    private val suggestionFlow = MutableStateFlow(false)

    override val state: StateFlow<MetronomeState> = stateFlow.asStateFlow()

    /** 008 요청을 켜지 않고 제안만 했으면 true. 화면이 켜기 제안 카드를 보이고 사용자가 고르면 지운다. */
    val suggestion: StateFlow<Boolean> = suggestionFlow.asStateFlow()

    /** 엔진이 바뀐 설정을 받아 저장한다. */
    @Volatile var onChange: (MetronomeSetting) -> Unit = {}

    init {
        scope.launch { speaking.collect { sound.setGain(if (it) config.metronomeDuckGain else 1f) } }
    }

    /** 달리기를 시작하거나 이어 갈 때 저장된 설정으로 맞춘다. */
    @Synchronized
    fun configure(setting: MetronomeSetting) {
        stateFlow.value = MetronomeState(setting.enabled, setting.targetSpm, setting.targetSource, setting.userTurnedOff)
        suggestionFlow.value = false
        if (setting.enabled) sound.start(setting.targetSpm) else sound.stop()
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
        sound.stop()
        stateFlow.value = stateFlow.value.copy(enabled = false)
        suggestionFlow.value = false
    }

    private fun update(next: MetronomeState) {
        val before = stateFlow.value
        stateFlow.value = next
        if (next.enabled && !before.enabled) sound.start(next.targetSpm)
        if (!next.enabled && before.enabled) sound.stop()
        onChange(MetronomeSetting(next.enabled, next.targetSpm, next.targetSource, next.userTurnedOff))
    }
}
