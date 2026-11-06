package com.learnrun.core.data.db.mapper

import com.learnrun.core.data.db.entity.JourneyEntity
import com.learnrun.core.data.db.entity.toColumns
import com.learnrun.core.domain.model.stage.Journey

fun Journey.toEntity(): JourneyEntity =
    JourneyEntity(
        id.toString(),
        userId.toString(),
        kind,
        axis,
        fixedGoal.toColumns(),
        finalGoal.toColumns(),
        ladderId.toString(),
        stageCount,
        startBasis,
        startBasisId?.toString(),
        startedAt,
        endedAt,
        endReason,
    )

fun JourneyEntity.toDomain(): Journey =
    Journey(
        id.toId(),
        userId.toId(),
        kind,
        axis,
        fixedGoal.toDomain(),
        finalGoal.toDomain(),
        ladderId.toId(),
        stageCount,
        startBasis,
        startBasisId?.toId(),
        startedAt,
        endedAt,
        endReason,
    )
