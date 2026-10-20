package com.learnrun.core.domain.tracking

import com.learnrun.core.domain.model.Id
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import java.time.Instant

// 음성 안내·메트로놈 요청 계약(contracts/voice-guidance.md). 003·007·008은 요청만 보내고 TTS·오디오 포커스를 다루지 않는다.

/** 기본 우선순위를 정한다. 작을수록 먼저다. */
enum class GuidanceSource(
    val defaultPriority: Int,
) {
    ASSESSMENT(0),
    INTERVAL(1),
    FATIGUE(2),
    TRACKING(3),
}

/**
 * 음성 요청. [phraseKey]는 각 spec이 `PhraseSource`로 등록한 키이고, [args]는 문구의 `{이름}` 자리 값이다.
 * [expiresAfterMs]가 null이면 만료 없이 기다린다. 006은 INTERVAL·FATIGUE 요청을 자기 기준(7초·상태 재확인)으로 버리지 않는다(FR-020).
 */
data class GuidanceRequest(
    val phraseKey: String,
    val source: GuidanceSource,
    val args: Map<String, String> = emptyMap(),
    val priority: Int? = null,
    // INTERVAL 전환만 true를 쓸 수 있다. 다른 source가 보내면 무시한다.
    val interruptLower: Boolean = false,
    val expiresAfterMs: Long? = null,
    // 재생 직전에 불러 false면 STALE로 버린다.
    val isStillValid: (() -> Boolean)? = null,
    // 재생 직전에 불러 args를 바꾼다.
    val refreshArgs: (() -> Map<String, String>)? = null,
    val triggerSignalId: Id? = null,
    val metronomeRequested: Boolean = false,
    // 같은 키 요청이 큐에 있으면 새 요청으로 바꾼다.
    val dedupeKey: String? = null,
) {
    val effectivePriority: Int get() = priority ?: source.defaultPriority
}

@JvmInline
value class GuidanceTicket(
    val id: Long,
)

enum class SkipReason {
    EXPIRED,
    STALE,
    IN_CALL,
    FOCUS_DENIED,
    VOICE_DISABLED,
    TTS_UNAVAILABLE,
    REPEAT_SUPPRESSED,
    NO_SESSION,
    UNKNOWN_PHRASE,
}

/** 요청마다 한 번. Spoken만 001 voiceLogs에 남는다. */
sealed interface GuidanceResult {
    val ticket: GuidanceTicket

    data class Spoken(
        override val ticket: GuidanceTicket,
        val at: Instant,
        val text: String,
    ) : GuidanceResult

    data class Skipped(
        override val ticket: GuidanceTicket,
        val reason: SkipReason,
    ) : GuidanceResult
}

interface VoiceGuidance {
    /** 큐에 넣고 바로 돌아온다. 결과는 [results]로 한 번 나온다. */
    fun request(req: GuidanceRequest): GuidanceTicket

    val results: SharedFlow<GuidanceResult>
}

enum class MetronomeSource {
    USER,
    FATIGUE,
}

enum class MetronomeTargetSource {
    RECENT,
    DEFAULT,
}

sealed interface MetronomeOutcome {
    data class TurnedOn(
        val targetSpm: Int,
    ) : MetronomeOutcome

    data object AlreadyOn : MetronomeOutcome

    // 사용자가 이번 달리기에서 직접 껐으면 켜지 않고 제안만 한다(FR-028).
    data object SuggestedOnly : MetronomeOutcome
}

data class MetronomeState(
    val enabled: Boolean,
    val targetSpm: Int,
    val targetSource: MetronomeTargetSource,
    val userTurnedOff: Boolean,
)

interface MetronomeRequests {
    /** 008 케이던스 하락 요청. [signalId]는 008 신호 id다. */
    fun requestOn(
        source: MetronomeSource,
        signalId: Id?,
    ): MetronomeOutcome

    val state: StateFlow<MetronomeState>
}
