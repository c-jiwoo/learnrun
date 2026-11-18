package com.learnrun.core.data.records

import com.learnrun.core.data.db.LearnRunDatabase
import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.db.entity.LadderReplacementHistoryEntity
import com.learnrun.core.data.db.entity.MeasurementResultEntity
import com.learnrun.core.data.db.entity.StageStateEntity
import com.learnrun.core.data.db.entity.run.RunAggregate
import com.learnrun.core.data.db.mapper.toDomain
import com.learnrun.core.data.db.mapper.toId
import com.learnrun.core.data.repository.observeAccount
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.records.GrowthBodySignals
import com.learnrun.core.domain.records.GrowthBodySignalsCalculator
import com.learnrun.core.domain.records.GrowthSeriesBuilder
import com.learnrun.core.domain.records.GrowthTotals
import com.learnrun.core.domain.records.GrowthView
import com.learnrun.core.domain.records.RunCadenceSummary
import com.learnrun.core.domain.records.SevenDaySummaryCalculator
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import javax.inject.Inject

/**
 * 004의 준비·교체 경로를 부르지 않고 적용된 상태와 이력을 관찰한다.
 * 기본 축은 지금 여정(`journeys`)의 축이고, run·측정에 저장된 규칙 버전과 여정 필드를 그대로 넘긴다.
 */
class GrowthReader
    @Inject
    constructor(
        private val databases: UserDatabaseProvider,
    ) {
        private val builder = GrowthSeriesBuilder()
        private val bodySignals = GrowthBodySignalsCalculator()

        /**
         * 성장세를 관찰한다. 세 인자가 모두 null이면 메인 화면 호출로 보고 지금 여정 기준 성장세에 누적(`totals`)과
         * 첫 달·최근 달 몸 신호(`bodySignals`)를 같이 채운다.
         * 하나라도 null이 아니면 지난 여정 목표 보기 호출이다. 이때는 누적·몸 신호를 화면에 쓰지 않으므로
         * 해당 쿼리(run 집계·누적 거리·케이던스 캐시)를 아예 구독하지 않고 두 값을 null로 둔다.
         */
        fun observe(
            axis: Axis?,
            targetDistanceMeters: Double?,
            fixedDurationMs: Long? = null,
        ): Flow<GrowthView> {
            val pastGoal = axis != null || targetDistanceMeters != null || fixedDurationMs != null
            return databases
                .observeAccount { db, userId ->
                    val owner = userId.toString()
                    val stored =
                        combine(
                            db.recordsDao().observeGrowthRuns(owner),
                            db.stageDao().observeMeasurements(owner),
                            db.stageDao().observeStage(owner),
                            db.stageDao().observeHistory(owner),
                        ) { runs, measurements, stage, history -> GrowthRows(runs, measurements, stage, history) }
                    val summary: Flow<GrowthSummary?> =
                        if (pastGoal) {
                            flowOf(null)
                        } else {
                            combine(
                                db.recordsDao().observeGrowthActivity(owner),
                                db.distanceMilestoneDao().observeTotal(owner),
                            ) { runs, totalMeters ->
                                GrowthSummary(
                                    totals = GrowthTotals(runs.size, totalMeters, runs.count { it.promotionApplied }),
                                    bodySignals = db.bodySignals(owner, runs),
                                )
                            }
                        }
                    combine(
                        stored,
                        db.journeyDao().observeJourneys(owner),
                        summary,
                    ) { rows, journeys, activity ->
                        builder
                            .build(
                                rows.runs.map { it.growthInput().toDomain() },
                                rows.measurements.map { it.toDomain() },
                                rows.stage?.toDomain(),
                                rows.history.map { it.toDomain() },
                                axis,
                                targetDistanceMeters,
                                fixedDurationMs,
                                journeys.map { it.toDomain() },
                            ).copy(
                                bodySignals = activity?.bodySignals,
                                totals = activity?.totals,
                            )
                    }
                }.distinctUntilChanged()
        }

        /**
         * 저장된 케이던스 캐시만 읽고 계산·저장은 하지 않는다(`CadenceSummaryProjector`를 부르지 않는다).
         * 캐시가 없거나 revision이 맞지 않는 run은 케이던스 없이 페이스만 셈한다.
         */
        private suspend fun LearnRunDatabase.bodySignals(
            owner: String,
            runs: List<GrowthActivityRow>,
        ): GrowthBodySignals? {
            val cadences =
                runs
                    .map { it.id }
                    .distinct()
                    .chunked(BIND_CHUNK)
                    .flatMap { runCadenceSummaryDao().getCurrentBatch(owner, it) }
                    .associateBy { it.runId }
            return bodySignals.calculate(
                runs.map { row ->
                    val cadence =
                        cadences[row.id]
                            ?.takeIf { row.cadenceValid != false }
                            ?.let { RunCadenceSummary(row.id.toId(), it.avgSpm, it.validMs, it.trackingRevision) }
                    GrowthBodySignalsCalculator.Entry(
                        row.localDate,
                        SevenDaySummaryCalculator.Entry(row.distanceMeters, row.movingMs, cadence),
                    )
                },
            )
        }

        private companion object {
            // SQLite bind 한도(999) 안에서 나눠 읽는다. `CadenceSummaryProjector`와 같은 크기다.
            const val BIND_CHUNK = 900
        }
    }

private data class GrowthSummary(
    val totals: GrowthTotals,
    val bodySignals: GrowthBodySignals?,
)

private data class GrowthRows(
    val runs: List<GrowthRunRow>,
    val measurements: List<MeasurementResultEntity>,
    val stage: StageStateEntity?,
    val history: List<LadderReplacementHistoryEntity>,
)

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
        calorieEstimate = null,
        targetDistanceMeasurement = targetDistanceMeasurement,
        fatigueEvaluation = null,
        elevationProfile = null,
        fixedTimeDistanceMeasurement = fixedTimeDistanceMeasurement,
    )
