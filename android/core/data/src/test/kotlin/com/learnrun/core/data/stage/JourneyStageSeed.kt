package com.learnrun.core.data.stage

import androidx.room.withTransaction
import com.learnrun.core.data.db.mapper.toAggregate
import com.learnrun.core.data.db.mapper.toEntity
import com.learnrun.core.data.repository.TestAccount
import com.learnrun.core.data.stage.room.toEntity
import com.learnrun.core.domain.model.stage.LadderChoice
import com.learnrun.core.domain.model.stage.StageState
import com.learnrun.core.domain.stage.DefaultJourneyRules
import com.learnrun.core.domain.stage.LadderCalculator
import com.learnrun.core.domain.stage.ProfileStageTarget
import com.learnrun.core.domain.stage.StageRuleEngineImpl
import com.learnrun.core.domain.stage.model.AppliedProfileGoal
import com.learnrun.core.fixtures.SampleBundle
import com.learnrun.core.fixtures.fake.FixedClock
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

/**
 * `stage-1.x` 사다리 표본(예: `STAGE_WEEK_3X_FRESH`)을 같은 현재 단계의 stage-2.0.0 첫 여정 계정으로 바꾼다.
 * 표본이 아직 이전 사다리라서, 조회가 기존 계정 처리(FR-043)로 1단계 여정을 새로 만들지 않게 할 때 쓴다.
 * 첫 여정은 표본 측정과 지금 프로필로 `createInitialLadder`가 만든 값이고, 현재 단계는 여정 단계 수 안으로 자른다.
 */
internal fun SampleBundle.asJourneyAccount(): SampleBundle {
    val state = requireNotNull(stageState)
    val old = stageLadders.single { it.id == state.ladderId }
    if (old.isJourney) return this
    val measurement = measurements.single { it.id == state.assessmentId }
    val profileGoal = AppliedProfileGoal.forJourney(requireNotNull(ProfileStageTarget.of(profile)))
    val preview = DefaultJourneyRules().firstJourney(measurement, ProfileStageTarget(profileGoal.axis, profileGoal.goal, null))
    val origin = ladderReservations.single { it.appliedLadderId == old.id }
    val reservation =
        origin.copy(
            axis = profileGoal.axis,
            goal = profileGoal.goal,
            recommendedFirstGoal = preview.firstStageGoal,
            selectedFirstGoal = preview.firstStageGoal,
            recommendedPace = preview.firstPaceRange,
            journeyKind = preview.kind,
        )
    val appliedAt = requireNotNull(origin.appliedAt)
    val zone = weeklyRunGuides.firstOrNull()?.zoneId ?: deviceZone
    val initial =
        StageRuleEngineImpl().createInitialLadder(
            reservation,
            LadderChoice.DEFAULT,
            requireNotNull(profile.weeklyFrequency),
            FixedClock(appliedAt, zone),
            journeyGoal = preview.journeyGoal.takeIf { preview.intermediateGoal },
        )
    val ladder = initial.ladder
    val journey = requireNotNull(initial.journey)
    val stage = minOf(state.currentStageNumber, ladder.maxStageNumber)
    val step = requireNotNull(LadderCalculator().stepAt(ladder, stage))
    return copy(
        stageLadders = stageLadders.map { if (it.id == old.id) ladder else it },
        journeys = listOf(journey),
        ladderReservations =
            ladderReservations.map {
                if (it.id == origin.id) reservation.copy(appliedLadderId = ladder.id, appliedJourneyId = journey.id) else it
            },
        stageState =
            state.copy(
                currentStageNumber = stage,
                axis = ladder.axis,
                ladderId = ladder.id,
                firstStageNumber = 1,
                firstStageGoal = ladder.firstStageGoal,
                maintenanceGoal = step.maintenanceGoal,
                challengeGoal = step.challengeGoal,
                targetPace = step.paceRange,
                journeyId = journey.id,
                journeyKind = journey.kind,
            ),
    )
}
