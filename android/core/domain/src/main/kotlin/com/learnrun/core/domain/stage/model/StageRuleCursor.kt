package com.learnrun.core.domain.stage.model

import com.learnrun.core.domain.model.Id
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** 마지막 주간 평가 경계. 저장소가 보관하는 로컬 값이며 Room 타입에 의존하지 않는다. */
data class StageRuleCursor(
    val userId: Id,
    val lastEvaluatedAt: Instant,
    val lastEvaluatedWeek: LocalDate,
    val zoneId: ZoneId,
)
