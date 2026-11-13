package com.learnrun.core.domain.tracking

import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.run.FatigueSignal
import com.learnrun.core.domain.model.run.FatigueSignalKind
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.math.roundToLong

/**
 * 페이스 상태 판정과 페이스 안내(FR-017~020, FR-041, research 5·6절, T060·T190·T191). 1초마다 [update]를 부른다.
 *
 * - 매초 지금 페이스를 느림·범위 안·빠름으로 나누고, 같은 상태가 10초 이어지면 확정한다. 게이지와 상태 확정 이벤트는 이 값을 쓴다.
 * - 빠름 확정: 처음 1km 안이면 "초반에는 조금 천천히 달리세요"(한 번), 그 밖에는 "속도를 조금 줄이세요". 빠름이 이어지면 60초마다 다시 말한다.
 * - 범위 밖에서 범위 안으로 확정: "좋아요, 지금 속도를 유지하세요". 느린 쪽에서 들어올 때는 느린 쪽 경계보다 여유(5초/km)만큼 빠른 상태가 10초 이어져야 한다.
 * - 느린 쪽 이탈: 느린 쪽 경계 + 여유보다 느린 상태가 15초 이어지면 "속도를 조금만 올리세요"를 말하고, 지속되면 60초마다 다시 알린다.
 *   그 뒤 범위로 돌아오면 "좋아요, 지금 속도를 유지하세요" 대신 "좋아요, 다시 알맞은 속도로 돌아왔어요"라고 말한다.
 *   러닝 시작부터 안내하되, 피로·과강도 신호 중과 종료 뒤 60초, [PaceCue.SLOW]가 없는 정책(측정)에서는 이탈 안내를 하지 않는다.
 * - 흔들림: 범위 안으로 확정된 상태에서 최근 60초 안 10초 평균이 목표 범위 폭 이상 두 번 오르내리면 안내한다.
 * - 목표를 채운 뒤에는 말하지 않는다(FR-025). 코칭 음소거면 상태만 확정하고 말하지 않는다(FR-041).
 * - 일반 페이스 안내 사이 20초, 빠름·느림·흔들림의 같은 문구 사이 60초를 실제 발화 기준으로 센다.
 *   한 번에 한 요청만 내며 [onGuidanceResult]로 발화·생략 결과를 받아야 다음 안내를 고른다. 생략 뒤에는 20초 후 다시 판단한다.
 */
class PaceCoach(
    private val config: TrackingRuleConfig = TrackingRuleConfig.DEFAULT,
) {
    @Serializable
    private data class Saved(
        val confirmed: PaceState? = null,
        val firstKmSpoken: Boolean = false,
        val lastSpokenMs: Map<String, Long> = emptyMap(),
        val muted: Boolean = false,
        val slowExitSpoken: Boolean = false,
        val lastPaceCueMs: Long? = null,
        val lastFatigueMs: Long? = null,
        val activeFatigueIds: Set<String> = emptySet(),
    )

    data class Output(
        val confirmed: PaceState?,
        // 이번 tick에 새로 확정된 상태. PaceStateConfirmed 이벤트를 같은 tick에 낸다.
        val newlyConfirmed: PaceState?,
        val requests: List<GuidanceRequest>,
    )

    var confirmed: PaceState? = null
        private set

    /** 코칭 음소거(FR-041). 켜져 있으면 상태 확정은 하고 안내 요청만 내지 않는다. 다시 켰을 때 밀린 안내를 몰아 말하지 않게 반복 간격 기록도 남기지 않는다. */
    var muted: Boolean = false
        set(value) {
            field = value
            refreshPlayback()
        }
    private var raw: PaceState? = null
    private var rawSinceMs = 0L
    private var firstKmSpoken = false
    private val lastSpokenMs = mutableMapOf<String, Long>()
    private val paces = ArrayDeque<Pair<Long, Double>>()
    private val averages = ArrayDeque<Pair<Long, Double>>()

    // 느린 쪽 이탈·복귀(FR-018). 게이지 상태([confirmed])와 따로 경계 여유를 두고 센다.
    private var slowExitSpoken = false
    private var arrivalPending = false
    private var arrivalFromFast = false
    private var deepSlowSinceMs: Long? = null
    private var deepInSinceMs: Long? = null
    private var lastPaceCueMs: Long? = null
    private var lastFatigueMs: Long? = null
    private val activeFatigueIds = mutableSetOf<String>()
    private var pending: GuidanceRequest? = null
    private var requestedAtMs = 0L
    private var retryAtMs = 0L
    private var nowMs = 0L
    private var currentPace: Double? = null
    private var currentTarget: PaceRange? = null
    private var currentCues: Set<PaceCue> = emptySet()
    private var guidanceAllowed = false

    private data class PlaybackSnapshot(
        val request: GuidanceRequest?,
        val state: PaceState?,
        val allowed: Boolean,
    )

    // 큐 스레드는 컬렉션·가변 판정 상태를 읽지 않고 엔진이 발행한 불변 값만 읽는다.
    @Volatile private var playback = PlaybackSnapshot(null, null, false)

    /** 피로·과강도 신호의 열림·종료 뒤 [TrackingRuleConfig.paceExitAfterFatigueQuietMs] 동안 가속 안내를 하지 않는다. */
    fun noteFatigue(nowMs: Long) {
        lastFatigueMs = nowMs
        refreshPlayback()
    }

    /** 008이 신호를 열고 닫는 동안 가속 안내를 막는다. 재시작 때는 저장된 신호로 다시 맞춘다. */
    fun onFatigueSignal(
        signal: FatigueSignal,
        nowMs: Long,
    ) {
        if (signal.kind == FatigueSignalKind.DRIFT) return
        if (signal.endedAt == null) activeFatigueIds += signal.id.toString() else activeFatigueIds -= signal.id.toString()
        noteFatigue(nowMs)
    }

    fun restoreFatigue(signals: List<FatigueSignal>) {
        activeFatigueIds.clear()
        signals.filter { it.endedAt == null && it.kind != FatigueSignalKind.DRIFT }.forEach { activeFatigueIds += it.id.toString() }
        refreshPlayback()
    }

    /** 구간·목표 등 다른 안내 직후에도 일반 페이스 안내가 연달아 나오지 않게 한다. */
    fun noteOtherGuidance(atMs: Long) {
        lastPaceCueMs = maxOf(lastPaceCueMs ?: atMs, atMs)
        refreshPlayback()
    }

    /** 실제 재생을 시작했을 때만 반복 간격과 복귀 상태를 기록한다. 만료·재생 실패는 횟수에 넣지 않는다. */
    fun onGuidanceResult(
        request: GuidanceRequest,
        result: GuidanceResult,
        atMs: Long,
    ) {
        if (result is GuidanceResult.Spoken) {
            // 엔진이 바빠 만료 확인 뒤 결과를 받았더라도 실제로 재생된 안내의 간격은 남긴다.
            onStarted(request, atMs)
            return
        }
        if (pending !== request) return
        pending = null
        retryAtMs = atMs + config.paceCueMinGapMs
        refreshPlayback()
    }

    /** 휴대폰 발화 시작 또는 워치 단독 진동 전달을 확인한 시각. 음성 로그를 새로 만들지는 않는다. */
    fun onStarted(
        request: GuidanceRequest,
        atMs: Long,
    ) {
        if (pending === request) pending = null
        val key = request.phraseKey
        val lastBoundaryMs =
            maxOf(
                lastSpokenMs[TrackingPhrases.SLOW_EXIT] ?: Long.MIN_VALUE,
                lastSpokenMs[TrackingPhrases.IN_RANGE] ?: Long.MIN_VALUE,
                lastSpokenMs[TrackingPhrases.BACK_IN_RANGE] ?: Long.MIN_VALUE,
            )
        // 결과 수신 순서가 실제 발화 순서와 달라도 최근 안내의 간격·복귀 상태를 되돌리지 않는다.
        lastSpokenMs[key] = maxOf(lastSpokenMs[key] ?: atMs, atMs)
        lastPaceCueMs = maxOf(lastPaceCueMs ?: atMs, atMs)
        when (key) {
            TrackingPhrases.FIRST_KM -> {
                firstKmSpoken = true
                lastSpokenMs[TrackingPhrases.FAST] = maxOf(lastSpokenMs[TrackingPhrases.FAST] ?: atMs, atMs)
            }

            TrackingPhrases.SLOW_EXIT -> {
                if (atMs >= lastBoundaryMs) slowExitSpoken = true
            }

            TrackingPhrases.IN_RANGE, TrackingPhrases.BACK_IN_RANGE -> {
                if (atMs >= lastBoundaryMs) {
                    arrivalPending = false
                    slowExitSpoken = false
                }
            }
        }
        refreshPlayback()
    }

    /** 멈춤·일시정지·신호 공백 전후를 이어서 상태나 흔들림을 확정하지 않는다. */
    fun interrupt() {
        pending = null
        retryAtMs = 0L
        raw = null
        currentPace = null
        arrivalPending = false
        deepSlowSinceMs = null
        deepInSinceMs = null
        paces.clear()
        averages.clear()
        refreshPlayback()
    }

    /**
     * [nowMs]는 단조 시각(ms). [paceSecPerKm]가 null이면(멈춤·신호 불량·일시정지) 확정 상태는 두고, 다음 확정은 페이스가 돌아온 뒤 10초를 새로 센다.
     */
    fun update(
        nowMs: Long,
        paceSecPerKm: Double?,
        target: PaceRange?,
        distanceMeters: Double,
        cues: Set<PaceCue>,
        goalCompleted: Boolean,
        allowRequests: Boolean = true,
    ): Output {
        try {
            this.nowMs = nowMs
            currentPace = paceSecPerKm
            currentTarget = target
            currentCues = cues
            guidanceAllowed = allowRequests && !goalCompleted
            if (target == null) {
                reset()
                return Output(null, null, emptyList())
            }
            if (paceSecPerKm == null) {
                interrupt()
                return Output(confirmed, null, emptyList())
            }
            val state = classify(paceSecPerKm, target)
            if (state != raw) {
                raw = state
                rawSinceMs = nowMs
            }
            trackSway(nowMs, paceSecPerKm)
            trackSlowSide(nowMs, paceSecPerKm, target)
            val previous = confirmed
            val newly =
                if (state != previous && nowMs - rawSinceMs + SECOND_MS >= config.paceConfirmMs) {
                    confirmed = state
                    state
                } else {
                    null
                }
            when {
                newly == PaceState.IN_RANGE && previous != null -> {
                    arrivalPending = true
                    arrivalFromFast = previous == PaceState.FAST
                }

                newly != null -> {
                    arrivalPending = false
                }
            }
            // 빠름으로 넘어갔으면 느린 쪽 이탈은 끝난 것이다. 빠름 안내가 대신한다.
            if (newly == PaceState.FAST) slowExitSpoken = false
            // 결과를 잃은 큐에 영구히 묶이지 않는다. 같은 요청은 유효성 검사에서도 즉시 만료된다.
            if (pending != null && nowMs - requestedAtMs > config.paceCueExpiresMs) {
                pending = null
                retryAtMs = nowMs + config.paceCueMinGapMs
            }
            if (!guidanceAllowed || cues.isEmpty() || muted || pending != null || !gapDue(nowMs) || nowMs < retryAtMs || !stable()) {
                return Output(confirmed, newly, emptyList())
            }
            val key =
                when {
                    confirmed == PaceState.FAST && repeatDue(TrackingPhrases.FAST, nowMs) -> {
                        when {
                            distanceMeters < config.firstKilometerMeters && PaceCue.FIRST_KM in cues && !firstKmSpoken -> {
                                TrackingPhrases.FIRST_KM
                            }

                            PaceCue.FAST in cues -> {
                                TrackingPhrases.FAST
                            }

                            else -> {
                                null
                            }
                        }
                    }

                    else -> {
                        boundaryCue(nowMs, cues)
                            ?: TrackingPhrases.SWAY.takeIf {
                                confirmed == PaceState.IN_RANGE && PaceCue.SWAY in cues && swaying(target) &&
                                    repeatDue(it, nowMs)
                            }
                    }
                }
            val request = key?.let(::request)
            pending = request
            requestedAtMs = nowMs
            return Output(confirmed, newly, listOfNotNull(request))
        } finally {
            refreshPlayback()
        }
    }

    /** 이어 달리기용 직렬화. 실제 발화 간격·음소거·열린 피로 신호를 보존하고 미재생 요청은 저장하지 않는다. */
    fun encode(): String =
        Json.encodeToString(
            Saved.serializer(),
            Saved(
                confirmed,
                firstKmSpoken,
                lastSpokenMs.toMap(),
                muted,
                slowExitSpoken,
                lastPaceCueMs,
                lastFatigueMs,
                activeFatigueIds.toSet(),
            ),
        )

    fun restore(text: String?) {
        val saved = text?.let { runCatching { Json.decodeFromString(Saved.serializer(), it) }.getOrNull() } ?: return
        confirmed = saved.confirmed
        firstKmSpoken = saved.firstKmSpoken
        lastSpokenMs.clear()
        lastSpokenMs += saved.lastSpokenMs
        muted = saved.muted
        slowExitSpoken = saved.slowExitSpoken
        lastPaceCueMs = saved.lastPaceCueMs
        // tracking-3까지는 느림 안내의 개별 발화 시각을 저장하지 않았다. 복원 직후 즉시 반복하지 않게 보수적으로 이관한다.
        if (saved.slowExitSpoken) saved.lastPaceCueMs?.let { lastSpokenMs.putIfAbsent(TrackingPhrases.SLOW_EXIT, it) }
        lastFatigueMs = saved.lastFatigueMs
        activeFatigueIds.clear()
        activeFatigueIds += saved.activeFatigueIds
        pending = null
        interrupt()
    }

    /** 단조 시각 기준이 바뀌면(재부팅 뒤 이어 달리기) 반복 간격 기준도 옮긴다. */
    fun shiftClock(byMs: Long) {
        lastSpokenMs.replaceAll { _, at -> at + byMs }
        lastPaceCueMs = lastPaceCueMs?.plus(byMs)
        lastFatigueMs = lastFatigueMs?.plus(byMs)
        retryAtMs += byMs
        refreshPlayback()
    }

    // 도달·복귀는 범위 안 확정 뒤 기다리는 안내, 이탈은 느린 쪽 여유 밖이 이어질 때의 안내다. 말할 게 없으면 null.
    private fun boundaryCue(
        nowMs: Long,
        cues: Set<PaceCue>,
    ): String? {
        if (arrivalPending && confirmed == PaceState.IN_RANGE) {
            // 빠른 쪽에서 들어오면 바로, 느린 쪽에서 들어오면 경계보다 여유만큼 빠른 상태가 10초 이어져야 한다.
            val ready = arrivalFromFast || deepInSinceMs?.let { nowMs - it + SECOND_MS >= config.paceConfirmMs } == true
            if (!ready) return null
            val back = slowExitSpoken
            return if (back) {
                TrackingPhrases.BACK_IN_RANGE.takeIf { PaceCue.SLOW in cues }
            } else {
                TrackingPhrases.IN_RANGE.takeIf { PaceCue.IN_RANGE in cues }
            }
        }
        val exitDue =
            PaceCue.SLOW in cues &&
                activeFatigueIds.isEmpty() &&
                repeatDue(TrackingPhrases.SLOW_EXIT, nowMs) &&
                lastFatigueMs?.let { nowMs - it < config.paceExitAfterFatigueQuietMs } != true &&
                deepSlowSinceMs?.let { nowMs - it + SECOND_MS >= config.paceExitConfirmMs } == true
        if (!exitDue) return null
        return TrackingPhrases.SLOW_EXIT
    }

    private fun gapDue(nowMs: Long): Boolean = lastPaceCueMs?.let { nowMs - it >= config.paceCueMinGapMs } ?: true

    // 느린 쪽 경계에서 여유만큼 벗어난(깊은 느림) 시각과 여유만큼 안쪽(깊은 범위 안)에 들어온 시각을 센다.
    private fun trackSlowSide(
        nowMs: Long,
        pace: Double,
        target: PaceRange,
    ) {
        val margin = config.paceSlowMarginSecPerKm
        // 상태 판정([paceSide])과 같이 화면에 보이는 초 단위 값으로 비교한다(S15P31E104-574).
        val shown = pace.roundToLong().toDouble()
        val fast = target.fastSecPerKm.roundToLong().toDouble()
        val slow = target.slowSecPerKm.roundToLong().toDouble()
        if (shown > slow + margin) {
            if (deepSlowSinceMs == null) deepSlowSinceMs = nowMs
        } else {
            deepSlowSinceMs = null
        }
        if (shown <= slow - margin && shown >= fast) {
            if (deepInSinceMs == null) deepInSinceMs = nowMs
        } else {
            deepInSinceMs = null
        }
    }

    private fun request(key: String): GuidanceRequest {
        val state = confirmed
        lateinit var request: GuidanceRequest
        request =
            GuidanceRequest(
                phraseKey = key,
                source = GuidanceSource.TRACKING,
                expiresAfterMs = config.paceCueExpiresMs,
                isStillValid = {
                    val snapshot = playback
                    snapshot.request === request && snapshot.state == state && snapshot.allowed
                },
                dedupeKey = "pace.state",
            )
        return request
    }

    private fun refreshPlayback() {
        val request = pending
        val key = request?.phraseKey
        val allowed =
            request != null && nowMs - requestedAtMs <= config.paceCueExpiresMs &&
                guidanceAllowed && !muted && currentPace != null && stable() && gapDue(nowMs) && cueEnabled(request.phraseKey) &&
                (
                    key != TrackingPhrases.SLOW_EXIT || (
                        activeFatigueIds.isEmpty() &&
                            lastFatigueMs?.let { nowMs - it < config.paceExitAfterFatigueQuietMs } != true && deepSlowSinceMs != null
                    )
                ) &&
                (key != TrackingPhrases.SWAY || currentTarget?.let(::swaying) == true)
        playback = PlaybackSnapshot(request, confirmed, allowed)
    }

    private fun stable(): Boolean = raw != null && raw == confirmed && nowMs - rawSinceMs + SECOND_MS >= config.paceConfirmMs

    private fun cueEnabled(key: String): Boolean =
        when (key) {
            TrackingPhrases.FIRST_KM -> PaceCue.FIRST_KM
            TrackingPhrases.FAST -> PaceCue.FAST
            TrackingPhrases.SLOW_EXIT, TrackingPhrases.BACK_IN_RANGE -> PaceCue.SLOW
            TrackingPhrases.IN_RANGE -> PaceCue.IN_RANGE
            else -> PaceCue.SWAY
        } in currentCues

    private fun classify(
        pace: Double,
        target: PaceRange,
    ): PaceState = paceSide(pace, target)

    private fun repeatDue(
        key: String,
        nowMs: Long,
    ): Boolean = lastSpokenMs[key]?.let { nowMs - it >= config.phraseRepeatMs } ?: true

    // 매초 최근 10초 평균 페이스를 남기고 60초 창을 유지한다.
    private fun trackSway(
        nowMs: Long,
        pace: Double,
    ) {
        paces.addLast(nowMs to pace)
        while (paces.isNotEmpty() && nowMs - paces.first().first >= config.swayAverageMs) paces.removeFirst()
        if (nowMs - (paces.firstOrNull()?.first ?: nowMs) + SECOND_MS >= config.swayAverageMs) {
            averages.addLast(nowMs to paces.map { it.second }.average())
        }
        while (averages.isNotEmpty() && nowMs - averages.first().first >= config.swayWindowMs) averages.removeFirst()
    }

    // "오르내리면"(FR-018): 범위 폭 이상 오른 뒤 내리거나 내린 뒤 오른 경우만 흔들림이다. 한 번 바뀐 페이스는 흔들림이 아니다.
    private fun swaying(target: PaceRange): Boolean {
        if (averages.size < 3) return false
        val width = target.slowSecPerKm - target.fastSecPerKm
        var swings = 0
        var direction = 0
        var anchor = averages.first().second
        averages.drop(1).forEach { (_, value) ->
            when {
                direction >= 0 && value > anchor && direction == 1 -> {
                    anchor = value
                }

                direction <= 0 && value < anchor && direction == -1 -> {
                    anchor = value
                }

                direction != 1 && value - anchor >= width -> {
                    direction = 1
                    anchor = value
                    swings += 1
                }

                direction != -1 && anchor - value >= width -> {
                    direction = -1
                    anchor = value
                    swings += 1
                }
            }
        }
        return swings >= 2
    }

    private fun reset() {
        confirmed = null
        interrupt()
    }

    private companion object {
        const val SECOND_MS = 1_000L
    }
}
