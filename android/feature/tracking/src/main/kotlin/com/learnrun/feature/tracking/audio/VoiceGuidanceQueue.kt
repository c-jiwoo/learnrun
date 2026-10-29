package com.learnrun.feature.tracking.audio

import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.model.run.VoiceLog
import com.learnrun.core.domain.port.PhraseRegistry
import com.learnrun.core.domain.tracking.GuidanceRequest
import com.learnrun.core.domain.tracking.GuidanceResult
import com.learnrun.core.domain.tracking.GuidanceSource
import com.learnrun.core.domain.tracking.GuidanceTicket
import com.learnrun.core.domain.tracking.RunWaiter
import com.learnrun.core.domain.tracking.SkipReason
import com.learnrun.core.domain.tracking.TrackingPhrases
import com.learnrun.core.domain.tracking.VoiceGuidance
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** 실제로 소리를 내는 쪽. TTS(TtsVoiceOutput)와 테스트 fake가 구현한다. */
interface VoiceOutput {
    /** [text]를 재생하고 끝나면 돌아온다. 소리가 나기 시작하면 [onStarted]를 한 번 부른다. */
    suspend fun speak(
        text: String,
        onStarted: () -> Unit,
    ): SpeakOutcome

    /** 재생 중인 문장을 끊는다(INTERVAL 전환). */
    fun stop()
}

enum class SpeakOutcome {
    DONE,
    INTERRUPTED,
    IN_CALL,
    FOCUS_DENIED,
    TTS_UNAVAILABLE,
}

/**
 * 006 음성 큐(contracts/voice-guidance.md, research 11절). 한 번에 한 문장, 우선순위가 작은 것부터, 같으면 먼저 온 순서로 재생한다.
 * 밀린 요청은 요청에 담긴 [GuidanceRequest.expiresAfterMs]·isStillValid·refreshArgs만 보고 처리한다(006 기준을 다른 spec 요청에 덧씌우지 않는다).
 * 실제로 재생을 시작한 발화만 [drainVoiceLogs]로 001 voiceLogs에 넘긴다(FR-024).
 */
class VoiceGuidanceQueue(
    private val phrases: PhraseRegistry,
    private val output: VoiceOutput,
    private val clock: Clock,
    private val elapsedMs: () -> Long,
    private val scope: CoroutineScope,
    private val sessionActive: () -> Boolean,
    // 음성 안내 설정. 아직 읽지 못했으면 null이고, 그때 들어온 요청은 [awaitVoiceEnabled]로 값을 읽은 뒤 재생 여부를 정한다.
    private val voiceEnabled: () -> Boolean?,
    private val awaitVoiceEnabled: suspend () -> Boolean,
    private val ruleVersion: String,
    // 달리기 거리가 1km 미만이면 true. 008 과강도 안내를 처음 1km 문구로 바꾸는 데 쓴다(FR-019).
    private val firstKilometer: () -> Boolean = { false },
    // 요청 모으기·시작 대기 시간. 운영은 실제 시간, 015 시뮬레이터는 가상 시간을 넣는다.
    private val waiter: RunWaiter = RunWaiter.REAL,
) : VoiceGuidance {
    private class Entry(
        val ticket: GuidanceTicket,
        val request: GuidanceRequest,
        val enqueuedAtMs: Long,
        val order: Long,
    ) {
        val priority: Int get() = request.effectivePriority
    }

    private val lock = Any()
    private val pending = mutableListOf<Entry>()
    private val logs = mutableListOf<VoiceLog>()
    private val wake = Channel<Unit>(Channel.CONFLATED)
    private val resultFlow = MutableSharedFlow<GuidanceResult>(extraBufferCapacity = RESULT_BUFFER)
    private val speakingFlow = MutableStateFlow(false)
    private val waiting = MutableStateFlow(0)

    // 큐에서 꺼냈지만 아직 Spoken·Skipped를 내지 않은 요청이 있으면 true.
    private val deciding = MutableStateFlow(false)
    private var nextTicket = 1L
    private var nextOrder = 0L
    private var playing: Entry? = null

    override val results: SharedFlow<GuidanceResult> = resultFlow.asSharedFlow()

    private val requestFlow = MutableSharedFlow<Pair<GuidanceTicket, GuidanceRequest>>(extraBufferCapacity = RESULT_BUFFER)

    /** 받은 요청과 번호. 같은 요청의 결과보다 먼저 나온다. 015 시뮬레이터가 코칭 판정에 쓴다(관찰만 하고 큐 동작은 바꾸지 않는다). */
    val requests: SharedFlow<Pair<GuidanceTicket, GuidanceRequest>> = requestFlow.asSharedFlow()

    /** TTS가 소리를 내는 동안 true. 메트로놈이 gain을 낮추는 데 쓴다(FR-027). */
    val speaking: StateFlow<Boolean> = speakingFlow.asStateFlow()

    fun start() {
        scope.launch {
            while (isActive) {
                val next = takeNext()
                if (next == null) {
                    wake.receive()
                    // 같은 tick에 들어온 요청(007 전환·008·006)을 다 모은 뒤 우선순위대로 고른다.
                    waiter.delay(GATHER_MS)
                } else {
                    play(next)
                }
            }
        }
    }

    override fun request(original: GuidanceRequest): GuidanceTicket {
        val ticket = synchronized(lock) { GuidanceTicket(nextTicket++) }
        requestFlow.tryEmit(ticket to original)
        val req = replaceFirstKilometerOverload(original)
        val rejected =
            when {
                !sessionActive() -> SkipReason.NO_SESSION

                phrases.find(req.phraseKey) == null -> SkipReason.UNKNOWN_PHRASE

                // 꺼져 있어도 요청은 받고 결과만 돌려준다. 008·007 판정과 기록은 그대로 간다.
                voiceEnabled() == false -> SkipReason.VOICE_DISABLED

                else -> null
            }
        if (rejected != null) {
            emit(GuidanceResult.Skipped(ticket, rejected))
            return ticket
        }
        val replaced =
            synchronized(lock) {
                val old = req.dedupeKey?.let { key -> pending.filter { it.request.dedupeKey == key } }.orEmpty()
                pending.removeAll(old)
                pending += Entry(ticket, req, elapsedMs(), nextOrder++)
                waiting.value = pending.size
                old
            }
        replaced.forEach { emit(GuidanceResult.Skipped(it.ticket, SkipReason.STALE)) }
        interruptIfAllowed(req)
        wake.trySend(Unit)
        return ticket
    }

    /** 지난번 이후 재생을 시작한 발화. 중간 저장이 가져간다. */
    fun drainVoiceLogs(): List<VoiceLog> =
        synchronized(lock) {
            val drained = logs.toList()
            logs.clear()
            drained
        }

    /**
     * 큐에서 기다리는 요청이 모두 재생을 시작(또는 건너뜀)할 때까지 기다린다. 종료 확정 직전에 불러 마지막 안내(위치 잃음 등)도 로그에 남긴다.
     * [timeoutMs] 안에 끝나지 않으면 그냥 돌아온다.
     */
    suspend fun awaitStarted(timeoutMs: Long) {
        waiter.withTimeoutOrNull(timeoutMs) {
            while (waiting.value > 0 || deciding.value) {
                waiting.first { it == 0 }
                deciding.first { !it }
            }
        }
    }

    /** 달리기가 끝나면 남은 요청을 모두 버린다. */
    fun clear() {
        val dropped =
            synchronized(lock) {
                val all = pending.toList()
                pending.clear()
                waiting.value = 0
                all
            }
        dropped.forEach { emit(GuidanceResult.Skipped(it.ticket, SkipReason.NO_SESSION)) }
    }

    // 처음 1km 안의 008 과강도 안내는 "처음부터 너무 빨라요, 늦춰요"로 바꿔 한 번 재생한다. triggerSignalId와 ticket은 그대로다.
    private fun replaceFirstKilometerOverload(req: GuidanceRequest): GuidanceRequest =
        if (req.source == GuidanceSource.FATIGUE && req.phraseKey == TrackingPhrases.FATIGUE_OVERLOAD && firstKilometer()) {
            req.copy(phraseKey = TrackingPhrases.FIRST_KM_OVERLOAD)
        } else {
            req
        }

    // INTERVAL 전환만 재생 중인 낮은 우선순위 발화를 끊는다. 다른 source가 보낸 interruptLower는 무시한다.
    private fun interruptIfAllowed(req: GuidanceRequest) {
        if (!req.interruptLower || req.source != GuidanceSource.INTERVAL) return
        val current = synchronized(lock) { playing } ?: return
        if (current.priority > req.effectivePriority) output.stop()
    }

    private fun takeNext(): Entry? =
        synchronized(lock) {
            val next = pending.minWithOrNull(compareBy<Entry> { it.priority }.thenBy { it.order }) ?: return null
            pending.remove(next)
            waiting.value = pending.size
            deciding.value = true
            next
        }

    private suspend fun play(entry: Entry) {
        // 설정을 읽기 전에 들어온 요청은 읽을 때까지 기다린다. 꺼 둔 설정이 복구 직후 켜짐으로 재생되지 않게 한다.
        val enabled = voiceEnabled() ?: awaitVoiceEnabled()
        val req = entry.request
        val waited = elapsedMs() - entry.enqueuedAtMs
        val expiresAfter = req.expiresAfterMs
        when {
            expiresAfter != null && waited > expiresAfter -> return settle(GuidanceResult.Skipped(entry.ticket, SkipReason.EXPIRED))
            req.isStillValid?.invoke() == false -> return settle(GuidanceResult.Skipped(entry.ticket, SkipReason.STALE))
            !enabled -> return settle(GuidanceResult.Skipped(entry.ticket, SkipReason.VOICE_DISABLED))
        }
        val template = phrases.find(req.phraseKey)?.text ?: return settle(GuidanceResult.Skipped(entry.ticket, SkipReason.UNKNOWN_PHRASE))
        val text = fill(template, req.refreshArgs?.invoke() ?: req.args)
        synchronized(lock) { playing = entry }
        var started = false
        val outcome =
            try {
                output.speak(text) {
                    started = true
                    speakingFlow.value = true
                    val at = clock.now()
                    synchronized(
                        lock,
                    ) { logs += VoiceLog(at, req.phraseKey, text, req.triggerSignalId, req.metronomeRequested, ruleVersion) }
                    settle(GuidanceResult.Spoken(entry.ticket, at, text))
                }
            } finally {
                speakingFlow.value = false
                synchronized(lock) { playing = null }
            }
        if (started) return
        val reason =
            when (outcome) {
                SpeakOutcome.IN_CALL -> SkipReason.IN_CALL

                SpeakOutcome.FOCUS_DENIED -> SkipReason.FOCUS_DENIED

                // 시작 전에 끊겼으면 더 급한 안내에 밀린 것이라 dedupe 교체와 같이 STALE로 돌려준다.
                SpeakOutcome.INTERRUPTED -> SkipReason.STALE

                SpeakOutcome.DONE, SpeakOutcome.TTS_UNAVAILABLE -> SkipReason.TTS_UNAVAILABLE
            }
        settle(GuidanceResult.Skipped(entry.ticket, reason))
    }

    private fun settle(result: GuidanceResult) {
        emit(result)
        deciding.value = false
    }

    private fun emit(result: GuidanceResult) {
        resultFlow.tryEmit(result)
    }

    private companion object {
        const val RESULT_BUFFER = 256
        const val GATHER_MS = 50L

        /** 문구의 `{이름}` 자리를 값으로 바꾼다. */
        fun fill(
            template: String,
            args: Map<String, String>,
        ): String = args.entries.fold(template) { text, (key, value) -> text.replace("{$key}", value) }
    }
}
