package com.learnrun.core.data.records

import com.learnrun.core.data.db.LearnRunDatabase
import com.learnrun.core.data.db.mapper.toAggregate
import com.learnrun.core.data.db.mapper.toEntity
import com.learnrun.core.fixtures.records.RecordsFixture

internal suspend fun LearnRunDatabase.seedRecords(fixture: RecordsFixture) {
    userProfileDao().upsert(fixture.foundation.profile.toEntity(revision = null, updatedAt = null))
    fixture.foundation.stageState?.let { stageDao().upsertStage(it.toEntity()) }
    fixture.foundation.runs.forEach { runDao().upsertAggregate(it.toAggregate()) }
    stageDao().upsertMeasurements(fixture.foundation.measurements.map { it.toEntity() })
    stageDao().upsertReservations(fixture.foundation.ladderReservations.map { it.toEntity() })
}
