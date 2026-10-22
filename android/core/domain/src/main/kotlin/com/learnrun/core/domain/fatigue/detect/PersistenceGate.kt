package com.learnrun.core.domain.fatigue.detect

import com.learnrun.core.domain.fatigue.FatigueRuleSet
import java.time.Instant

/**
 * 조건 하나의 지속 판정(research 4절). 시간은 이동 시간으로 센다.
 *
 * - 참이 [requiredMs] 이상 이어지면 신호를 연다. `startedAt`은 참이 시작된 시각이다.
 * - 열기 전: [spikeIgnoreMs] 이하로 거짓이 끼었다가 다시 참이면 이어진 것으로 본다. 그보다 길게 거짓이면 버린다.
 * - 연 뒤: 거짓이 [closeMs] 이상 이어지면 닫는다. `endedAt`은 거짓이 시작된 시각이다. 그 사이 [spikeIgnoreMs] 이하로만 참이면 무시한다.
 */
class PersistenceGate(
    private val spikeIgnoreMs: Long,
    private val closeMs: Long,
) {
    constructor(rules: FatigueRuleSet) : this(rules.spikeIgnoreMs, rules.signalCloseMs)

    sealed interface Event {
        data class Opened(
            val startedAt: Instant,
        ) : Event

        data class Closed(
            val startedAt: Instant,
            val endedAt: Instant,
        ) : Event
    }

    private data class Mark(
        val at: Instant,
        val movingMs: Long,
    )

    private var trueSince: Mark? = null
    private var falseSince: Mark? = null
    private var blipSince: Mark? = null
    private var openedAt: Instant? = null

    val isOpen: Boolean get() = openedAt != null

    /** 열려 있는 신호의 `startedAt`. */
    val startedAt: Instant? get() = openedAt

    /** tick 하나의 조건 값을 넣는다. 신호가 열리거나 닫히면 이벤트를 돌려준다. */
    fun update(
        at: Instant,
        movingMs: Long,
        condition: Boolean,
        requiredMs: Long,
    ): Event? {
        val now = Mark(at, movingMs)
        return if (isOpen) whileOpen(now, condition) else whileClosed(now, condition, requiredMs)
    }

    /** 달리기가 끝났을 때 열린 신호를 [endedAt]으로 닫는다. 열려 있지 않으면 null. */
    fun close(endedAt: Instant): Event.Closed? {
        val started = openedAt ?: return null
        reset()
        return Event.Closed(started, maxOf(started, endedAt))
    }

    fun reset() {
        trueSince = null
        falseSince = null
        blipSince = null
        openedAt = null
    }

    private fun whileClosed(
        now: Mark,
        condition: Boolean,
        requiredMs: Long,
    ): Event? {
        val start = trueSince
        if (condition) {
            falseSince = null
            if (start == null) {
                trueSince = now
                return openIfLongEnough(now, now, requiredMs)
            }
            return openIfLongEnough(start, now, requiredMs)
        }
        if (start == null) return null
        val since = falseSince ?: now.also { falseSince = it }
        if (now.movingMs - since.movingMs > spikeIgnoreMs) {
            trueSince = null
            falseSince = null
        }
        return null
    }

    private fun openIfLongEnough(
        start: Mark,
        now: Mark,
        requiredMs: Long,
    ): Event? {
        if (now.movingMs - start.movingMs < requiredMs) return null
        openedAt = start.at
        trueSince = null
        return Event.Opened(start.at)
    }

    private fun whileOpen(
        now: Mark,
        condition: Boolean,
    ): Event? {
        val falseStart = falseSince
        if (condition) {
            // 거짓 사이에 낀 참. 30초를 넘으면 회복으로 보고, 그 전에는 닫지도 되살리지도 않는다.
            if (falseStart == null) return null
            val blip = blipSince ?: now.also { blipSince = it }
            if (now.movingMs - blip.movingMs > spikeIgnoreMs) {
                falseSince = null
                blipSince = null
            }
            return null
        }
        blipSince = null
        if (falseStart == null) {
            falseSince = now
            return null
        }
        if (now.movingMs - falseStart.movingMs < closeMs) return null
        val started = openedAt!!
        reset()
        return Event.Closed(started, falseStart.at)
    }

    companion object {
        /** 피로 조건의 지속 시간. 민감 기준이면 [FatigueRuleSet.sensitivePersistMs], GAP이 없으면 배수를 곱한다(research 5절). */
        fun fatigueRequiredMs(
            rules: FatigueRuleSet,
            sensitive: Boolean,
            gapAvailable: Boolean,
        ): Long {
            val base = if (sensitive) rules.sensitivePersistMs else rules.persistMs
            return if (gapAvailable) base else base * rules.noGapPersistMultiplier
        }
    }
}
