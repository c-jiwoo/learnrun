package com.learnrun.core.domain.watch

import com.learnrun.core.domain.tracking.TrackingPhrases
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/** S15P31E104-622: 휴대폰이 재생한 페이스 음성 안내를 워치 진동 세 종류로 바꾼다. */
class WatchPaceCuesTest {
    @Test
    fun `빠름과 초반 천천히는 빠름 진동이다`() {
        assertEquals(WatchPaceCueKind.FAST, WatchPaceCues.fromPhrase(TrackingPhrases.FAST))
        assertEquals(WatchPaceCueKind.FAST, WatchPaceCues.fromPhrase(TrackingPhrases.FIRST_KM))
    }

    @Test
    fun `속도를 올리라는 안내는 느림 진동이다`() {
        assertEquals("속도를 조금만 올리세요", TrackingPhrases.text(TrackingPhrases.SLOW_EXIT))
        assertEquals(WatchPaceCueKind.SLOW, WatchPaceCues.fromPhrase(TrackingPhrases.SLOW_EXIT))
    }

    @Test
    fun `범위 안과 범위 복귀는 범위 안 진동이다`() {
        assertEquals(WatchPaceCueKind.IN_RANGE, WatchPaceCues.fromPhrase(TrackingPhrases.IN_RANGE))
        assertEquals(WatchPaceCueKind.IN_RANGE, WatchPaceCues.fromPhrase(TrackingPhrases.BACK_IN_RANGE))
    }

    @Test
    fun `흔들림 구간 절반 카운트다운 등 다른 안내는 진동하지 않는다`() {
        val others =
            listOf(
                TrackingPhrases.SWAY,
                TrackingPhrases.SPLIT_KM,
                TrackingPhrases.GOAL_HALF,
                TrackingPhrases.GOAL_COMPLETED,
                TrackingPhrases.FIRST_KM_OVERLOAD,
                TrackingPhrases.LOCATION_LOST,
                TrackingPhrases.countdown(5),
            )
        others.forEach { assertNull(WatchPaceCues.fromPhrase(it), it) }
    }
}
