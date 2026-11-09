package com.learnrun.core.data.stage

import androidx.room.withTransaction
import com.learnrun.core.data.db.mapper.toAggregate
import com.learnrun.core.data.db.mapper.toEntity
import com.learnrun.core.data.repository.TestAccount
import com.learnrun.core.data.stage.room.toEntity
import com.learnrun.core.domain.model.stage.StageState
import com.learnrun.core.fixtures.SampleBundle
import java.time.Instant

/** stage-2.0.0 여정 표본(사다리·001 Journey·상태·주간 안내·기록)을 실제 Room에 한 트랜잭션으로 넣는다. */
internal suspend fun TestAccount.seedJourneySample(
    sample: SampleBundle,
    state: StageState = requireNotNull(sample.stageState),
    profileRevision: Long? = null,
    profileUpdatedAt: Instant? = null,
) {
    db.withTransaction {
        db.userProfileDao().upsert(sample.profile.toEntity(profileRevision, profileUpdatedAt))
        db.stageDao().upsertMeasurements(sample.measurements.map { it.toEntity() })
        db.stageDao().upsertReservations(sample.ladderReservations.map { it.toEntity() })
        sample.runs.forEach { db.runDao().upsertAggregate(it.toAggregate()) }
        sample.stageLadders.forEach { db.stageLadderDao().insert(it.toEntity()) }
        db.journeyDao().upsertJourneys(sample.journeys.map { it.toEntity() })
        sample.weeklyRunGuides.forEach { db.weeklyRunGuideDao().merge(it.toEntity()) }
        db.stageDao().upsertStage(state.toEntity())
    }
}

/** 실패 뒤 일부 저장값만 바뀌는 문제도 잡도록 여정 관련 표의 모든 열을 읽는다. */
internal fun TestAccount.journeyRows(): Map<String, List<List<String?>>> =
    listOf(
        "user_profiles",
        "goal_change_reservations",
        "stage_states",
        "measurement_results",
        "ladder_reservations",
        "stage_ladders",
        "journeys",
        "ladder_replacement_history",
        "weekly_run_guides",
        "weekly_run_guide_runs",
        "stage_rule_cursor",
        "runs",
        "outbox",
    ).associateWith { table ->
        db.openHelper.readableDatabase.query("SELECT * FROM $table ORDER BY rowid").use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    add((0 until cursor.columnCount).map { if (cursor.isNull(it)) null else cursor.getString(it) })
                }
            }
        }
    }
