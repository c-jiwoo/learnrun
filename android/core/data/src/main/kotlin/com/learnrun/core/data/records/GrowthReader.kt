package com.learnrun.core.data.records

import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.db.entity.run.RunAggregate
import com.learnrun.core.data.db.mapper.toDomain
import com.learnrun.core.data.repository.observeAccount
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.records.GrowthSeriesBuilder
import com.learnrun.core.domain.records.GrowthView
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import javax.inject.Inject

/** 004의 준비·교체 경로를 부르지 않고 적용된 상태와 이력을 관찰한다. */
class GrowthReader
    @Inject
    constructor(
        private val databases: UserDatabaseProvider,
    ) {
        private val builder = GrowthSeriesBuilder()

        fun observe(
            axis: Axis?,
            targetDistanceMeters: Double?,
        ): Flow<GrowthView> =
            databases
                .observeAccount { db, userId ->
                    val owner = userId.toString()
                    combine(
                        db.recordsDao().observeGrowthRuns(owner),
                        db.stageDao().observeMeasurements(owner),
                        db.stageDao().observeStage(owner),
                        db.stageDao().observeHistory(owner),
                    ) { runs, measurements, stage, history ->
                        builder.build(
                            runs.map { it.growthInput().toDomain() },
                            measurements.map { it.toDomain() },
                            stage?.toDomain(),
                            history.map { it.toDomain() },
                            axis,
                            targetDistanceMeters,
                        )
                    }
                }.distinctUntilChanged()
    }

/** 기존 mapper를 쓰되 성장 계산에 쓰지 않는 하위 표를 로드하지 않는다. 저장용 aggregate가 아니다. */
private fun GrowthRunRow.growthInput(): RunAggregate =
    RunAggregate(
        run = run,
        checkIn = null,
        routePoints = emptyList(),
        splits = emptyList(),
        cadenceSamples = emptyList(),
        heartRateSamples = emptyList(),
        pauses = emptyList(),
        weather = emptyList(),
        segments = emptyList(),
        signals = emptyList(),
        voiceLogs = emptyList(),
        intervals = emptyList(),
        calorieEstimate = null,
        targetDistanceMeasurement = targetDistanceMeasurement,
        intervalSummary = null,
        intervalAdjustments = emptyList(),
        fatigueEvaluation = null,
        elevationProfile = null,
    )
