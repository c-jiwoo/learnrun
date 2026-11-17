package com.learnrun.feature.records.growth

import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.run.JudgementStatus
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.model.stage.LadderReplacementHistory
import com.learnrun.core.domain.model.stage.LadderReplacementReason
import com.learnrun.core.domain.records.GrowthBodySignals
import com.learnrun.core.domain.records.GrowthJourney
import com.learnrun.core.domain.records.GrowthMetric
import com.learnrun.core.domain.records.GrowthMonthlyBody
import com.learnrun.core.domain.records.GrowthPoint
import com.learnrun.core.domain.records.GrowthSeries
import com.learnrun.core.domain.records.GrowthStartGoal
import com.learnrun.core.domain.records.GrowthTotals
import com.learnrun.core.domain.records.GrowthValueState
import com.learnrun.core.domain.records.GrowthView
import com.learnrun.core.domain.records.SeriesKey
import com.learnrun.core.domain.records.StageNumbers
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.util.UUID

/** 성장세 미리보기·테스트 표본. 숫자는 시안(growth.html)의 예시를 따른다. */
internal object GrowthSamples {
    private val zone: ZoneId = ZoneId.of("Asia/Seoul")
    private const val YEAR = 2026
    private const val FIXED_30 = 1_800_000L

    val currentJourney = id(1)
    val distanceJourney = id(2)
    val olderJourney = id(3)
    val oldestJourney = id(4)

    private val durationKey = SeriesKey(Axis.DURATION, GrowthMetric.FIXED_TIME_DISTANCE, null, null, FIXED_30)
    private val recordKey = SeriesKey(Axis.RECORD, GrowthMetric.RECORD_ACTUAL, 5_000.0, null)
    private val estimateKey = SeriesKey(Axis.RECORD, GrowthMetric.RECORD_ESTIMATE, 5_000.0, null)

    fun id(index: Int): Id = Id(UUID.fromString("10000000-0000-4000-8000-${index.toString().padStart(12, '0')}"))

    fun point(
        key: SeriesKey,
        index: Int,
        date: LocalDate,
        value: Double?,
        state: GrowthValueState = GrowthValueState.VALUE,
        judgement: JudgementStatus = JudgementStatus.PASSED,
        stage: Int = 1,
        promoted: Boolean = false,
        journeyId: Id? = currentJourney,
        measurement: Boolean = false,
        goal: Goal? = null,
    ): GrowthPoint =
        GrowthPoint(
            seriesKey = key,
            sourceRunId = id(100 + index),
            measurementId = if (measurement) id(200 + index) else null,
            at = date.atTime(7, 0).atZone(zone).toInstant(),
            value = value,
            valueState = state,
            judgementState = judgement,
            isFirstValid = false,
            isLatestValid = false,
            ladderId = null,
            stageNumbers = StageNumbers(stage, stage, stage),
            goal = goal,
            challengeGoal = goal,
            promotionApplied = promoted,
            estimateSourceDistanceMeters = null,
            localDate = date,
            zoneId = zone,
            runKind = if (measurement) RunKind.ASSESSMENT else RunKind.CHALLENGE,
            journeyId = journeyId,
        )

    private fun day(
        month: Int,
        day: Int,
    ): LocalDate = LocalDate.of(YEAR, month, day)

    private fun durationGoal(meters: Double) = Goal(Axis.DURATION, durationMs = FIXED_30, distanceMeters = meters)

    private fun recordGoal(ms: Long) = Goal(Axis.RECORD, distanceMeters = 5_000.0, targetTimeMs = ms)

    val journeys: Map<Id, GrowthJourney> =
        listOf(
            GrowthJourney(currentJourney, JourneyKind.EXTEND, Axis.DURATION, durationGoal(4_150.0), instant(9, 20), null),
            GrowthJourney(
                distanceJourney,
                JourneyKind.REDUCE,
                Axis.DISTANCE,
                Goal(Axis.DISTANCE, distanceMeters = 5_000.0),
                instant(8, 23),
                instant(9, 20),
            ),
            GrowthJourney(
                olderJourney,
                JourneyKind.REDUCE,
                Axis.DISTANCE,
                Goal(Axis.DISTANCE, distanceMeters = 5_000.0),
                instant(7, 12),
                instant(8, 23),
            ),
            GrowthJourney(
                oldestJourney,
                JourneyKind.REDUCE,
                Axis.DISTANCE,
                Goal(Axis.DISTANCE, distanceMeters = 10_000.0),
                instant(6, 1),
                instant(7, 12),
            ),
        ).associateBy { it.id }

    private fun instant(
        month: Int,
        day: Int,
    ) = day(month, day).atTime(9, 0).atZone(zone).toInstant()

    private fun history(
        index: Int,
        reason: LadderReplacementReason,
        month: Int,
        dayOfMonth: Int,
        previousStage: Int,
        previous: Id,
        next: Id,
    ): LadderReplacementHistory {
        val nextJourney = journeys.getValue(next)
        return LadderReplacementHistory(
            id = id(300 + index),
            userId = id(9),
            previousLadderId = id(400 + index),
            newLadderId = id(500 + index),
            reason = reason,
            referenceRunId = null,
            goalChangeReservationId = null,
            selectedAt = instant(month, dayOfMonth),
            appliedAt = instant(month, dayOfMonth),
            appliedWeek = day(month, dayOfMonth),
            previousLastStageNumber = previousStage,
            newStartStageNumber = 1,
            newAxis = nextJourney.axis,
            newGoal = nextJourney.fixedGoal,
            previousJourneyId = previous,
            newJourneyId = next,
            newJourneyKind = nextJourney.kind,
        )
    }

    val ladderHistory =
        listOf(
            history(1, LadderReplacementReason.GOAL_CHANGE, 9, 20, 3, distanceJourney, currentJourney),
            history(2, LadderReplacementReason.REASSESSMENT, 8, 23, 5, olderJourney, distanceJourney),
            history(3, LadderReplacementReason.GOAL_CHANGE, 7, 12, 2, oldestJourney, olderJourney),
        )

    fun duration(): GrowthView {
        val values =
            listOf(
                Triple(day(9, 22), 3_620.0, JudgementStatus.PASSED),
                Triple(day(9, 29), 3_800.0, JudgementStatus.PASSED),
                Triple(day(10, 6), 3_710.0, JudgementStatus.FAILED),
                Triple(day(10, 13), 3_950.0, JudgementStatus.PASSED),
                Triple(day(10, 20), 4_020.0, JudgementStatus.PASSED),
                Triple(day(10, 27), null, JudgementStatus.FAILED),
                Triple(day(11, 3), 4_210.0, JudgementStatus.PASSED),
                Triple(day(11, 10), 4_480.0, JudgementStatus.PASSED),
            )
        val stages = listOf(1, 2, 2, 3, 3, 3, 4, 4)
        val promoted = setOf(1, 3, 6)
        val points =
            values.mapIndexed { index, (date, value, judgement) ->
                point(
                    durationKey,
                    index,
                    date,
                    value,
                    if (value == null) GrowthValueState.INCOMPLETE else GrowthValueState.VALUE,
                    judgement,
                    stages[index],
                    index in promoted,
                    goal = durationGoal(4_150.0 + stages[index] * 70.0),
                )
            }
        return GrowthView(
            axis = Axis.DURATION,
            targetDistanceMeters = null,
            availableAxes = listOf(Axis.DURATION, Axis.RECORD),
            availableTargetDistancesMeters = listOf(5_000.0),
            series = listOf(GrowthSeries(durationKey, points, true)),
            ladderHistory = ladderHistory,
            fixedDurationMs = FIXED_30,
            availableFixedDurationsMs = listOf(FIXED_30),
            journeyKinds = journeys.mapValues { it.value.kind },
            journeys = journeys,
            startGoal = GrowthStartGoal(1, durationGoal(4_150.0)),
            bodySignals =
                GrowthBodySignals(
                    GrowthMonthlyBody(YearMonth.of(YEAR, 9), 497.0, 148.0),
                    GrowthMonthlyBody(YearMonth.of(YEAR, 11), 402.0, 157.0),
                ),
            totals = GrowthTotals(14, 52_300.0, 3),
        )
    }

    fun record(): GrowthView {
        val times = listOf(2_320_000.0, 2_250_000.0, 2_280_000.0, 2_130_000.0, null, 1_992_000.0)
        val dates = listOf(day(10, 4), day(10, 11), day(10, 18), day(10, 25), day(11, 8), day(11, 15))
        val points =
            times.mapIndexed { index, value ->
                point(
                    recordKey,
                    index,
                    dates[index],
                    value,
                    if (value == null) GrowthValueState.CALCULATING else GrowthValueState.VALUE,
                    if (index == 2) JudgementStatus.FAILED else JudgementStatus.PASSED,
                    stage = 1 + index / 2,
                    promoted = index == 1 || index == 3,
                    journeyId = distanceJourney,
                    goal = recordGoal(2_400_000L - index * 60_000L),
                )
            }
        return GrowthView(
            axis = Axis.RECORD,
            targetDistanceMeters = 5_000.0,
            availableAxes = listOf(Axis.RECORD),
            availableTargetDistancesMeters = listOf(5_000.0),
            series = listOf(GrowthSeries(recordKey, points, true)),
            ladderHistory = emptyList(),
            journeys = journeys,
            startGoal = GrowthStartGoal(1, recordGoal(2_633_000L)),
            bodySignals =
                GrowthBodySignals(
                    GrowthMonthlyBody(YearMonth.of(YEAR, 10), 456.0, 152.0),
                    GrowthMonthlyBody(YearMonth.of(YEAR, 11), 411.0, 160.0),
                ),
            totals = GrowthTotals(9, 41_000.0, 2),
        )
    }

    fun emptyDuration(): GrowthView {
        val key = SeriesKey(Axis.DURATION, GrowthMetric.ASSESSMENT_SUSTAINED, null, null)
        return GrowthView(
            axis = Axis.DURATION,
            targetDistanceMeters = null,
            availableAxes = listOf(Axis.DURATION),
            availableTargetDistancesMeters = emptyList(),
            series = listOf(GrowthSeries(key, listOf(point(key, 0, day(11, 15), 720_000.0, measurement = true)), true)),
            ladderHistory = emptyList(),
            fixedDurationMs = FIXED_30,
            startGoal = GrowthStartGoal(1, durationGoal(4_150.0)),
            totals = GrowthTotals(1, 1_900.0, 0),
        )
    }

    fun beforeFinish(): GrowthView =
        GrowthView(
            axis = Axis.RECORD,
            targetDistanceMeters = 5_000.0,
            availableAxes = listOf(Axis.RECORD),
            availableTargetDistancesMeters = listOf(5_000.0),
            series = listOf(GrowthSeries(estimateKey, listOf(point(estimateKey, 0, day(9, 27), 2_370_000.0, measurement = true)), false)),
            ladderHistory = emptyList(),
            startGoal = GrowthStartGoal(1, recordGoal(2_633_000L)),
            totals = GrowthTotals(1, 3_000.0, 0),
        )

    /** 이전 목표 기록(시안 E). 거리 고정 5km로 7월 12일부터 9월 20일까지 스테이지 3까지 간 여정이다. */
    fun past(): GrowthState {
        val main = duration()
        val journey =
            GrowthJourney(distanceJourney, JourneyKind.REDUCE, Axis.RECORD, recordGoal(2_280_000L), instant(7, 12), instant(9, 20))
        val values =
            listOf(
                Triple(day(7, 26), 2_170_000.0, JudgementStatus.PASSED),
                Triple(day(8, 9), 2_140_000.0, JudgementStatus.PASSED),
                Triple(day(8, 23), 2_155_000.0, JudgementStatus.FAILED),
                Triple(day(9, 6), 2_070_000.0, JudgementStatus.PASSED),
                Triple(day(9, 13), 2_020_000.0, JudgementStatus.PASSED),
            )
        val stages = listOf(1, 2, 2, 3, 3)
        val points =
            values.mapIndexed { index, (date, value, judgement) ->
                point(
                    recordKey,
                    index,
                    date,
                    value,
                    judgement = judgement,
                    stage = stages[index],
                    promoted = index == 1 || index == 3,
                    journeyId = distanceJourney,
                    goal = recordGoal(2_280_000L - stages[index] * 60_000L),
                )
            }
        val view =
            GrowthView(
                axis = Axis.RECORD,
                targetDistanceMeters = 5_000.0,
                availableAxes = listOf(Axis.RECORD),
                availableTargetDistancesMeters = listOf(5_000.0),
                series = listOf(GrowthSeries(recordKey, points, true)),
                ladderHistory = emptyList(),
                journeys = journeys,
            )
        return GrowthState(
            view = main,
            past = GrowthPastState(journey, Axis.RECORD, 3, instant(9, 20), view),
        )
    }
}
