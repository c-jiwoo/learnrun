package com.learnrun.wear.run

import com.learnrun.core.domain.watch.WatchPaceCueKind

/** 워치 진동 종류. 휴대폰+워치 달리는 중 휴대폰이 보낸 페이스 안내 신호로 울린다(S15P31E104-622). */
enum class WearHaptic {
    FAST,
    SLOW,
    IN_RANGE,
    ;

    companion object {
        fun of(kind: WatchPaceCueKind): WearHaptic =
            when (kind) {
                WatchPaceCueKind.FAST -> FAST
                WatchPaceCueKind.SLOW -> SLOW
                WatchPaceCueKind.IN_RANGE -> IN_RANGE
            }
    }
}
