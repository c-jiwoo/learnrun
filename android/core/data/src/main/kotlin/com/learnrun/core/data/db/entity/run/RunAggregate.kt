package com.learnrun.core.data.db.entity.run

import androidx.room.Embedded
import androidx.room.Relation

/**
 * run 한 건과 하위 표 전체. 읽기는 @Relation으로 한 번에 받고, 쓰기는 [com.learnrun.core.data.db.dao.RunDao.upsertAggregate]로 한 트랜잭션에 넣는다.
 * @Relation은 순서를 보장하지 않으므로 mapper가 seq·index·position으로 정렬한다.
 */
data class RunAggregate(
    @Embedded val run: RunEntity,
    @Relation(parentColumn = "id", entityColumn = "run_id")
    val checkIn: CheckInEntity?,
    @Relation(parentColumn = "id", entityColumn = "run_id")
    val routePoints: List<RunRoutePointEntity>,
    @Relation(parentColumn = "id", entityColumn = "run_id")
    val splits: List<RunSplitEntity>,
    @Relation(parentColumn = "id", entityColumn = "run_id")
    val cadenceSamples: List<RunCadenceSampleEntity>,
    @Relation(parentColumn = "id", entityColumn = "run_id")
    val heartRateSamples: List<RunHeartRateSampleEntity>,
    @Relation(parentColumn = "id", entityColumn = "run_id")
    val pauses: List<RunPauseEntity>,
    @Relation(parentColumn = "id", entityColumn = "run_id")
    val weather: List<RunWeatherEntity>,
    @Relation(parentColumn = "id", entityColumn = "run_id")
    val segments: List<RunSegmentEntity>,
    @Relation(parentColumn = "id", entityColumn = "run_id")
    val signals: List<RunSignalEntity>,
    @Relation(parentColumn = "id", entityColumn = "run_id")
    val voiceLogs: List<RunVoiceLogEntity>,
    @Relation(parentColumn = "id", entityColumn = "run_id")
    val intervals: List<RunIntervalEntity>,
    @Relation(parentColumn = "id", entityColumn = "run_id")
    val calorieEstimate: RunCalorieEstimateEntity?,
    @Relation(parentColumn = "id", entityColumn = "run_id")
    val targetDistanceMeasurement: RunTargetDistanceMeasurementEntity?,
    @Relation(parentColumn = "id", entityColumn = "run_id")
    val intervalSummary: RunIntervalSummaryEntity?,
    @Relation(parentColumn = "id", entityColumn = "run_id")
    val intervalAdjustments: List<RunIntervalAdjustmentEntity>,
    @Relation(parentColumn = "id", entityColumn = "run_id")
    val fatigueEvaluation: RunFatigueEvaluationEntity?,
    @Relation(parentColumn = "id", entityColumn = "run_id")
    val elevationProfile: RunElevationProfileEntity?,
)
