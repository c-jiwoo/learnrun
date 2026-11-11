package com.learnrun.core.domain.tracking

import com.learnrun.core.domain.model.PaceRange
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * 페이스 상태 판정과 페이스 안내(FR-017~020, FR-041, research 5·6절, T060·T190·T191). 1초마다 [update]를 부른다.
 *
 * - 매초 지금 페이스를 느림·범위 안·빠름으로 나누고, 같은 상태가 10초 이어지면 확정한다. 게이지와 상태 확정 이벤트는 이 값을 쓴다.
 * - 빠름 확정: 처음 1km 안이면 "초반에는 조금 천천히 달리세요"(한 번), 그 밖에는 "속도를 조금 줄이세요". 빠름이 이어지면 60초마다 다시 말한다.
 * - 범위 밖에서 범위 안으로 확정: "좋아요, 지금 속도를 유지하세요". 느린 쪽에서 들어올 때는 느린 쪽 경계보다 여유(5초/km)만큼 빠른 상태가 10초 이어져야 한다.
 * - 느린 쪽 이탈(2026-11-04): 느린 쪽 경계 + 여유보다 느린 상태가 15초 이어지면 "속도를 조금만 올리세요"를 한 번 말하고,
 *   그 뒤 범위로 돌아오면 "좋아요, 지금 속도를 유지하세요" 대신 "좋아요, 다시 알맞은 속도로 돌아왔어요"라고 말한다.
 *   처음 3분, 008 안내 뒤 60초, [PaceCue.SLOW]가 없는 정책(측정)에서는 이탈 안내를 하지 않는다.
 * - 흔들림: 최근 60초 안 10초 평균 페이스가 목표 범위 폭 이상 오르내리면(두 번 이상 방향이 바뀌면) "일정한 속도로 달리세요".
 * - 목표를 채운 뒤에는 말하지 않는다(FR-025). 코칭 음소거면 상태만 확정하고 말하지 않는다(FR-041).
 * - 같은 문구는 60초 안에 다시 말하지 않는다(FR-020). 도달·이탈·복귀는 이 제한 대신 페이스 안내 사이 최소 20초를 지킨다.
 *   20초에 막힌 안내는 조건이 이어지는 동안 다음 tick에 다시 본다. 요청에는 7초 만료와 재생 직전 상태 재확인을 담는다.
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

    /** 008 피로·과강도 안내가 나갔다. 그 뒤 [TrackingRuleConfig.paceExitAfterFatigueQuietMs] 동안 이탈 안내를 하지 않는다. */
    fun noteFatigue(nowMs: Long) {
        lastFatigueMs = nowMs
    }

    /**
     * [nowMs]는 단조 시각(ms). [paceSecPerKm]가 null이면(멈춤·신호 불량·일시정지) 확정 상태는 두고, 다음 확정은 페이스가 돌아온 뒤 10초를 새로 센다.
     * [movingMs]는 이동 시간이다. 처음 3분에는 이탈 안내를 하지 않는다.
     */
    fun update(
        nowMs: Long,
        paceSecPerKm: Double?,
        target: PaceRange?,
        distanceMeters: Double,
        cues: Set<PaceCue>,
        goalCompleted: Boolean,
        movingMs: Long = Long.MAX_VALUE,
    ): Output {
        if (target == null) {
            reset()
            return Output(null, null, emptyList())
        }
        if (paceSecPerKm == null) {
            // 공백(멈춤·신호 불량·일시정지)이 끼면 10초 확정을 처음부터 다시 센다(FR-018 "10초 이어지면"). 확정 상태는 그대로 둔다.
            // 흔들림 창은 nowMs로 잘라 내므로 공백 뒤에도 최근 10초·60초 안 값만 쓴다. 느린 쪽 여유도 공백 뒤에 새로 센다.
            raw = null
            deepSlowSinceMs = null
            deepInSinceMs = null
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
        if (goalCompleted || cues.isEmpty() || muted) return Output(confirmed, newly, emptyList())
        val keys = mutableListOf<String>()
        when {
            newly == PaceState.FAST && distanceMeters < config.firstKilometerMeters && PaceCue.FIRST_KM in cues && !firstKmSpoken -> {
                firstKmSpoken = true
                keys += TrackingPhrases.FIRST_KM
                // 빠름 반복 간격도 여기서 센다. 처음 1km 안내 바로 뒤에 "속도를 조금 줄이세요"가 이어지지 않게 한다.
                lastSpokenMs[TrackingPhrases.FAST] = nowMs
            }

            newly == PaceState.FAST && PaceCue.FAST in cues -> {
                keys += TrackingPhrases.FAST
            }

            // 빠름이 이어지면 60초마다 다시 알린다.
            newly == null && confirmed == PaceState.FAST && PaceCue.FAST in cues && repeatDue(TrackingPhrases.FAST, nowMs) -> {
                keys += TrackingPhrases.FAST
            }
        }
        if (PaceCue.SWAY in cues && swaying(target)) keys += TrackingPhrases.SWAY
        val requests =
            keys
                .filter { repeatDue(it, nowMs) }
                .map { key ->
                    lastSpokenMs[key] = nowMs
                    lastPaceCueMs = nowMs
                    request(key)
                }.toMutableList()
        // 도달·이탈·복귀는 60초 반복 금지 대신 최소 간격만 본다(FR-020). 같은 tick에 다른 안내가 나갔으면 다음 tick에 다시 본다.
        if (requests.isEmpty() && gapDue(nowMs)) {
            boundaryCue(nowMs, cues, movingMs)?.let { key ->
                lastPaceCueMs = nowMs
                requests += request(key)
            }
        }
        return Output(confirmed, newly, requests)
    }

    /** 이어 달리기용 직렬화. 상태별 확정, 처음 1km 안내 여부, phraseKey별 마지막 요청 시각, 음소거, 이탈 안내 상태. */
    fun encode(): String =
        Json.encodeToString(
            Saved.serializer(),
            Saved(confirmed, firstKmSpoken, lastSpokenMs.toMap(), muted, slowExitSpoken, lastPaceCueMs, lastFatigueMs),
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
        lastFatigueMs = saved.lastFatigueMs
    }

    /** 단조 시각 기준이 바뀌면(재부팅 뒤 이어 달리기) 반복 간격 기준도 옮긴다. */
    fun shiftClock(byMs: Long) {
        lastSpokenMs.replaceAll { _, at -> at + byMs }
        lastPaceCueMs = lastPaceCueMs?.plus(byMs)
        lastFatigueMs = lastFatigueMs?.plus(byMs)
    }

    // 도달·복귀는 범위 안 확정 뒤 기다리는 안내, 이탈은 느린 쪽 여유 밖이 이어질 때의 안내다. 말할 게 없으면 null.
    private fun boundaryCue(
        nowMs: Long,
        cues: Set<PaceCue>,
        movingMs: Long,
    ): String? {
        if (arrivalPending && confirmed == PaceState.IN_RANGE) {
            // 빠른 쪽에서 들어오면 바로, 느린 쪽에서 들어오면 경계보다 여유만큼 빠른 상태가 10초 이어져야 한다.
            val ready = arrivalFromFast || deepInSinceMs?.let { nowMs - it + SECOND_MS >= config.paceConfirmMs } == true
            if (!ready) return null
            val back = slowExitSpoken
            arrivalPending = false
            slowExitSpoken = false
            return if (back) {
                TrackingPhrases.BACK_IN_RANGE.takeIf { PaceCue.SLOW in cues }
            } else {
                TrackingPhrases.IN_RANGE.takeIf { PaceCue.IN_RANGE in cues }
            }
        }
        val exitDue =
            !slowExitSpoken &&
                PaceCue.SLOW in cues &&
                movingMs >= config.paceExitStartQuietMs &&
                lastFatigueMs?.let { nowMs - it < config.paceExitAfterFatigueQuietMs } != true &&
                deepSlowSinceMs?.let { nowMs - it + SECOND_MS >= config.paceExitConfirmMs } == true
        if (!exitDue) return null
        slowExitSpoken = true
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
        if (pace > target.slowSecPerKm + margin) {
            if (deepSlowSinceMs == null) deepSlowSinceMs = nowMs
        } else {
            deepSlowSinceMs = null
        }
        if (pace <= target.slowSecPerKm - margin && pace >= target.fastSecPerKm) {
            if (deepInSinceMs == null) deepInSinceMs = nowMs
        } else {
            deepInSinceMs = null
        }
    }

    private fun request(key: String): GuidanceRequest {
        val state = confirmed
        val sway = key == TrackingPhrases.SWAY
        return GuidanceRequest(
            phraseKey = key,
            source = GuidanceSource.TRACKING,
            expiresAfterMs = config.paceCueExpiresMs,
            // 재생 직전에 상태가 바뀌었으면 버린다(FR-020). 흔들림은 상태와 무관하다.
            // 이탈 안내는 이탈 확정(15초)이 상태 확정(10초)보다 길어 요청할 때 확정 상태가 SLOW다.
            isStillValid = if (sway) null else ({ confirmed == state }),
            dedupeKey = key,
        )
    }

    private fun classify(
        pace: Double,
        target: PaceRange,
    ): PaceState =
        when {
            pace < target.fastSecPerKm -> PaceState.FAST
            pace > target.slowSecPerKm -> PaceState.SLOW
            else -> PaceState.IN_RANGE
        }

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
        raw = null
        arrivalPending = false
        deepSlowSinceMs = null
        deepInSinceMs = null
        paces.clear()
        averages.clear()
    }

    private companion object {
        const val SECOND_MS = 1_000L
    }
}
