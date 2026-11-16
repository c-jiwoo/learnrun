package com.learnrun.core.domain.watch

import com.learnrun.core.domain.tracking.TrackingPhrases

/**
 * 휴대폰이 재생한 페이스 음성 안내를 워치 진동 종류로 바꾼다(S15P31E104-622).
 *
 * - 빠름([TrackingPhrases.FAST])과 초반 천천히([TrackingPhrases.FIRST_KM])는 [WatchPaceCueKind.FAST]다.
 * - 느림 이탈([TrackingPhrases.SLOW_EXIT], "속도를 조금만 올리세요")은 [WatchPaceCueKind.SLOW]다.
 * - 범위 안([TrackingPhrases.IN_RANGE])과 범위 복귀([TrackingPhrases.BACK_IN_RANGE])는 [WatchPaceCueKind.IN_RANGE]다.
 * - 흔들림·구간·목표·피로 등 나머지 안내는 진동을 보내지 않는다(null).
 */
object WatchPaceCues {
    fun fromPhrase(phraseKey: String): WatchPaceCueKind? =
        when (phraseKey) {
            TrackingPhrases.FAST, TrackingPhrases.FIRST_KM -> WatchPaceCueKind.FAST
            TrackingPhrases.SLOW_EXIT -> WatchPaceCueKind.SLOW
            TrackingPhrases.IN_RANGE, TrackingPhrases.BACK_IN_RANGE -> WatchPaceCueKind.IN_RANGE
            else -> null
        }
}
