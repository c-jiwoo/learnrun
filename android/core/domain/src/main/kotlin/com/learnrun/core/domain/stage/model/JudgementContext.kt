package com.learnrun.core.domain.stage.model

import java.time.Instant

/** 판정 트랜잭션에서 읽은 불변 사다리와 run의 소속 주 안내. 시각은 호출 측에서 고정한다. */
data class JudgementContext(
    val ladder: StageLadder?,
    val guide: WeeklyRunGuide?,
    val now: Instant,
)
