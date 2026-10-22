package com.learnrun.core.domain.stage

import java.time.LocalDate

interface NextRunKindReader {
    /** 스테이지·안내가 없으면 null, 최고 단계의 기본 도전은 기록 유지로 안내한다. */
    suspend fun nextDefaultKind(today: LocalDate): RunKindOfDay?
}

enum class RunKindOfDay {
    MAINTENANCE,
    CHALLENGE,
    INTERVAL,
}
