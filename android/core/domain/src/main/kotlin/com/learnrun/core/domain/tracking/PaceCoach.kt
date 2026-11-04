package com.learnrun.core.domain.tracking

import com.learnrun.core.domain.model.PaceRange
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * 페이스 상태 판정과 페이스 안내(FR-017~020, research 5·6절, T060). 1초마다 [update]를 부른다.
 *
 * - 매초 지금 페이스를 느림·범위 안·빠름으로 나누고, 같은 상태가 10초 이어지면 확정한다.
 * - 빠름 확정: 처음 1km 안이면 "처음 1km는 참아요"(한 번), 그 밖에는 "조금 빨라요". 빠름이 이어지면 60초마다 다시 말한다.
 * - 범위 밖에서 범위 안으로 확정: "목표 페이스예요".
 * - 흔들림: 최근 60초 안 10초 평균 페이스가 목표 범위 폭 이상 오르내리면(두 번 이상 방향이 바뀌면) "페이스를 고르게 가요".
 * - 느림은 게이지에만 보이고 말하지 않는다(FR-018). 목표를 채운 뒤에는 말하지 않는다(FR-025). 코칭 음소거면 상태만 확정한다(FR-041).
 * - 같은 문구는 60초 안에 다시 말하지 않는다(FR-020). 요청에는 7초 만료와 재생 직전 상태 재확인을 담는다.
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

    /** [nowMs]는 단조 시각(ms). [paceSecPerKm]가 null이면(멈춤·신호 불량·일시정지) 확정 상태는 두고, 다음 확정은 페이스가 돌아온 뒤 10초를 새로 센다. */
    fun update(
        nowMs: Long,
        paceSecPerKm: Double?,
        target: PaceRange?,
        distanceMeters: Double,
        cues: Set<PaceCue>,
        goalCompleted: Boolean,
    ): Output {
        if (target == null) {
            reset()
            return Output(null, null, emptyList())
        }
        if (paceSecPerKm == null) {
            // 공백(멈춤·신호 불량·일시정지)이 끼면 10초 확정을 처음부터 다시 센다(FR-018 "10초 이어지면"). 확정 상태는 그대로 둔다.
            // 흔들림 창은 nowMs로 잘라 내므로 공백 뒤에도 최근 10초·60초 안 값만 쓴다.
            raw = null
            return Output(confirmed, null, emptyList())
        }
        val state = classify(paceSecPerKm, target)
        if (state != raw) {
            raw = state
            rawSinceMs = nowMs
        }
        trackSway(nowMs, paceSecPerKm)
        val previous = confirmed
        val newly =
            if (state != previous && nowMs - rawSinceMs + SECOND_MS >= config.paceConfirmMs) {
                confirmed = state
                state
            } else {
                null
            }
        if (goalCompleted || cues.isEmpty() || muted) return Output(confirmed, newly, emptyList())
        val keys = mutableListOf<String>()
        when {
            newly == PaceState.FAST && distanceMeters < config.firstKilometerMeters && PaceCue.FIRST_KM in cues && !firstKmSpoken -> {
                firstKmSpoken = true
                keys += TrackingPhrases.FIRST_KM
                // 빠름 반복 간격도 여기서 센다. 처음 1km 안내 바로 뒤에 "조금 빨라요"가 이어지지 않게 한다.
                lastSpokenMs[TrackingPhrases.FAST] = nowMs
            }

            newly == PaceState.FAST && PaceCue.FAST in cues -> {
                keys += TrackingPhrases.FAST
            }

            // 빠름이 이어지면 60초마다 다시 알린다.
            newly == null && confirmed == PaceState.FAST && PaceCue.FAST in cues && repeatDue(TrackingPhrases.FAST, nowMs) -> {
                keys +=
                    TrackingPhrases.FAST
            }

            newly == PaceState.IN_RANGE && previous != null && previous != PaceState.IN_RANGE && PaceCue.IN_RANGE in cues -> {
                keys += TrackingPhrases.IN_RANGE
            }
        }
        if (PaceCue.SWAY in cues && swaying(target)) keys += TrackingPhrases.SWAY
        val requests =
            keys
                .filter { repeatDue(it, nowMs) }
                .map { key ->
                    lastSpokenMs[key] = nowMs
                    request(key)
                }
        return Output(confirmed, newly, requests)
    }

    /** 이어 달리기용 직렬화. 상태별 확정, 처음 1km 안내 여부, phraseKey별 마지막 요청 시각. */
    fun encode(): String = Json.encodeToString(Saved.serializer(), Saved(confirmed, firstKmSpoken, lastSpokenMs.toMap(), muted))

    fun restore(text: String?) {
        val saved = text?.let { runCatching { Json.decodeFromString(Saved.serializer(), it) }.getOrNull() } ?: return
        confirmed = saved.confirmed
        firstKmSpoken = saved.firstKmSpoken
        lastSpokenMs.clear()
        lastSpokenMs += saved.lastSpokenMs
        muted = saved.muted
    }

    /** 단조 시각 기준이 바뀌면(재부팅 뒤 이어 달리기) 반복 간격 기준도 옮긴다. */
    fun shiftClock(byMs: Long) {
        lastSpokenMs.replaceAll { _, at -> at + byMs }
    }

    private fun request(key: String): GuidanceRequest {
        val state = confirmed
        val sway = key == TrackingPhrases.SWAY
        return GuidanceRequest(
            phraseKey = key,
            source = GuidanceSource.TRACKING,
            expiresAfterMs = config.paceCueExpiresMs,
            // 재생 직전에 상태가 바뀌었으면 버린다(FR-020). 흔들림은 상태와 무관하다.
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
        paces.clear()
        averages.clear()
    }

    private companion object {
        const val SECOND_MS = 1_000L
    }
}
