package com.learnrun.wear.run

import com.learnrun.core.domain.watch.WatchPaceCue
import com.learnrun.core.domain.watch.WatchPaceCueKind
import com.learnrun.core.fixtures.watch.WatchScenarios
import com.learnrun.wear.ui.WearHaptics
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/** S15P31E104-622: 휴대폰이 보낸 페이스 안내 신호를 측정 중인 run에서만 서로 다른 진동으로 바꾼다. */
class WearPaceHapticTest {
    private val display = PhoneWatchDisplay { 0L }

    @Test
    fun `신호 종류마다 진동 종류가 정해진다`() {
        assertEquals(WearHaptic.FAST, WearHaptic.of(WatchPaceCueKind.FAST))
        assertEquals(WearHaptic.SLOW, WearHaptic.of(WatchPaceCueKind.SLOW))
        assertEquals(WearHaptic.IN_RANGE, WearHaptic.of(WatchPaceCueKind.IN_RANGE))
    }

    @Test
    fun `세 진동 패턴은 서로 다르다`() {
        val patterns = WearHaptic.entries.map { WearHaptics.timings(it).toList() }
        assertEquals(patterns.size, patterns.toSet().size)
        assertEquals(listOf(0L, 120L, 150L, 500L), WearHaptics.timings(WearHaptic.SLOW).toList())
    }

    @Test
    fun `측정 중인 run의 신호만 진동으로 바꾼다`() {
        val cue = WatchPaceCue(WatchScenarios.RUN_ID, WatchPaceCueKind.FAST)
        assertNull(display.paceCue(cue))

        display.start(runId = WatchScenarios.RUN_ID)
        assertEquals(WearHaptic.FAST, display.paceCue(cue))
        assertEquals(WearHaptic.IN_RANGE, display.paceCue(cue.copy(kind = WatchPaceCueKind.IN_RANGE)))
        assertNull(display.paceCue(cue.copy(runId = WatchScenarios.OTHER_RUN_ID)))
        assertNull(display.paceCue(cue.copy(protocolVersion = "2.0")))

        display.finish()
        assertNull(display.paceCue(cue))
    }
}
