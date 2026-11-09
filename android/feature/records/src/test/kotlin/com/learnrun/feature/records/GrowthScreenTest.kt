package com.learnrun.feature.records

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.learnrun.core.designsystem.chart.ChartSemantics
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.run.JudgementStatus
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.model.stage.LadderReplacementReason
import com.learnrun.core.domain.records.GrowthMetric
import com.learnrun.core.domain.records.GrowthPoint
import com.learnrun.core.domain.records.GrowthSeries
import com.learnrun.core.domain.records.GrowthSeriesBuilder
import com.learnrun.core.domain.records.GrowthValueState
import com.learnrun.core.domain.records.GrowthView
import com.learnrun.core.domain.records.SeriesKey
import com.learnrun.core.domain.records.StageNumbers
import com.learnrun.core.fixtures.records.RecordsScenario
import com.learnrun.core.fixtures.records.RecordsScenarios
import com.learnrun.feature.records.growth.GrowthScreen
import com.learnrun.feature.records.growth.GrowthState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.TimeZone
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class GrowthScreenTest {
    @get:Rule val compose = createComposeRule()

    private fun show(view: GrowthView) {
        compose.setContent { LearnRunTheme { GrowthScreen(GrowthState(view), {}, {}, {}) } }
    }

    private fun visible(text: String) {
        compose.onNodeWithText(text).performScrollTo().assertIsDisplayed()
    }

    private fun chart(
        metric: GrowthMetric,
        configuration: String = "null",
        points: Int,
        segments: Int,
    ) {
        compose
            .onNodeWithTag("growth_chart_${metric}_$configuration")
            .performScrollTo()
            .assert(SemanticsMatcher.expectValue(ChartSemantics.PointCount, points))
            .assert(SemanticsMatcher.expectValue(ChartSemantics.SegmentCount, segments))
    }

    @Test
    fun `saved Seoul start date survives device timezone change in chart and point details`() {
        val bundle = RecordsScenarios.generate(RecordsScenario.SINGLE_POINT).foundation
        val run = bundle.runs.single()
        val view = GrowthSeriesBuilder().build(bundle.runs, bundle.measurements, bundle.stageState, emptyList())
        val previousZone = TimeZone.getDefault()
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("America/Los_Angeles"))
            show(view)
            val chart = compose.onNodeWithTag("growth_chart_ASSESSMENT_SUSTAINED_COMFORTABLE").performScrollTo()
            val description = chart.fetchSemanticsNode().config[SemanticsProperties.ContentDescription].joinToString()
            assertTrue(description, description.contains(run.start.localDate.toString()))
            compose.onNodeWithTag("growth_point_${run.id}_ASSESSMENT_SUSTAINED").performScrollTo().performClick()
            visible("시작 ${run.start.localDate} 07:00 Asia/Seoul")
            compose.onNodeWithText("UTC", substring = true).assertDoesNotExist()
            compose.onNodeWithText(run.startedAt.toString(), substring = true).assertDoesNotExist()
        } finally {
            TimeZone.setDefault(previousZone)
        }
    }

    @Test
    fun `legacy UI point without saved date metadata explicitly reports missing date`() {
        val bundle = RecordsScenarios.generate(RecordsScenario.SINGLE_POINT).foundation
        val run = bundle.runs.single()
        val key = SeriesKey(Axis.DURATION, GrowthMetric.ASSESSMENT_SUSTAINED, null, bundle.measurements.single().configuration)
        val point = growthPoint(run, key, 600_000.0).copy(localDate = null, zoneId = null)
        show(growthView(Axis.DURATION, listOf(GrowthSeries(key, listOf(point), true))))
        compose.onNodeWithTag("growth_point_${run.id}_ASSESSMENT_SUSTAINED").performScrollTo().performClick()
        visible("시작 날짜 정보 없음")
        compose.onNodeWithText(run.startedAt.toString(), substring = true).assertDoesNotExist()
    }

    @Test
    fun `DURATION_SPLIT CONFIG_SPLIT keep configuration charts and challenge moving separate`() {
        val source = RecordsScenarios.generate(RecordsScenario.CONFIG_SPLIT).foundation
        val series =
            source.measurements.map { measurement ->
                val run = source.runs.single { it.id == measurement.runId }
                val key = SeriesKey(Axis.DURATION, GrowthMetric.ASSESSMENT_SUSTAINED, null, measurement.configuration)
                GrowthSeries(
                    key,
                    listOf(
                        growthPoint(run, key, measurement.sustainedMs.toDouble()).copy(
                            measurementId = measurement.id,
                            isFirstValid = true,
                            isLatestValid = true,
                        ),
                    ),
                    true,
                )
            }
        val challenge =
            RecordsScenarios
                .generate(RecordsScenario.DURATION_SPLIT)
                .foundation.runs
                .single { it.kind == RunKind.CHALLENGE }
        val moving = SeriesKey(Axis.DURATION, GrowthMetric.CHALLENGE_MOVING, null, null)
        show(
            growthView(
                Axis.DURATION,
                series + GrowthSeries(moving, listOf(growthPoint(challenge, moving, challenge.tracking.movingMs.toDouble())), true),
            ).copy(ladderHistory = source.ladderReplacements),
        )
        chart(GrowthMetric.ASSESSMENT_SUSTAINED, "WALK_RUN", 1, 0)
        chart(GrowthMetric.ASSESSMENT_SUSTAINED, "COMFORTABLE", 1, 0)
        chart(GrowthMetric.CHALLENGE_MOVING, points = 1, segments = 0)
        compose.onNodeWithText("도전 기록이 없어요").assertDoesNotExist()
        val history = source.ladderReplacements.single()
        // 1.6.0 전 이력은 저장된 시작 번호를 여정 종류 없이 그대로 보인다.
        visible("시작 스테이지 ${history.newStartStageNumber}")
        compose.onNodeWithText("· 적용 주 ${history.appliedWeek}", substring = true).performScrollTo().assertIsDisplayed()
        compose.onAllNodesWithText("두 배", substring = true).assertCountEquals(0)
        compose.onAllNodesWithText("쉬지 않고 달린 시간", substring = true).assertCountEquals(0)
        compose.onAllNodesWithText("실력 측정", substring = true).assertCountEquals(0)
    }

    @Test
    fun `GROWTH_PROMOTION uses run kind not judgement state for promotion line`() {
        val challenge =
            RecordsScenarios
                .generate(RecordsScenario.DURATION_SPLIT)
                .foundation.runs
                .single { it.kind == RunKind.CHALLENGE }
        val moving = SeriesKey(Axis.DURATION, GrowthMetric.CHALLENGE_MOVING, null, null)
        val base = growthPoint(challenge, moving, challenge.tracking.movingMs.toDouble())
        val cases =
            listOf(
                base.copy(runKind = RunKind.CHALLENGE, judgementState = JudgementStatus.NOT_APPLICABLE, promotionApplied = false) to
                    "승급 대상 아님",
                base.copy(runKind = RunKind.MAINTENANCE, judgementState = JudgementStatus.FAILED, promotionApplied = false) to
                    "실패 · 승급 대상 아님",
                base.copy(runKind = RunKind.CHALLENGE, judgementState = JudgementStatus.PASSED, promotionApplied = true) to
                    "통과 · 승급함",
            )
        val view = mutableStateOf(growthView(Axis.DURATION))
        compose.setContent { LearnRunTheme { GrowthScreen(GrowthState(view.value), {}, {}, {}) } }
        cases.forEach { (point, expected) ->
            compose.runOnIdle { view.value = growthView(Axis.DURATION, listOf(GrowthSeries(moving, listOf(point), true))) }
            compose.onNodeWithTag("growth_point_${point.sourceRunId}_${point.metric}").performScrollTo().performClick()
            visible(expected)
            compose.onNodeWithText("승급 안 함", substring = true).assertDoesNotExist()
            compose.onNodeWithTag("growth_point_${point.sourceRunId}_${point.metric}").performScrollTo().performClick()
        }
    }

    @Test
    fun `RECORD_SPLIT estimates never connect and failed incomplete run keeps saved details`() {
        val source = RecordsScenarios.generate(RecordsScenario.RECORD_SPLIT).foundation
        val actualKey = SeriesKey(Axis.RECORD, GrowthMetric.RECORD_ACTUAL, 5_000.0, null)
        val estimateKey = actualKey.copy(metric = GrowthMetric.RECORD_ESTIMATE)
        val actual = source.runs.single { it.tracking.distanceMeters == 5_000.0 }
        val incomplete = source.runs.single { it.tracking.distanceMeters == 4_000.0 }
        val estimates =
            listOf(source, RecordsScenarios.generate(RecordsScenario.RECORD_SPLIT, seed = RecordsScenarios.SEED + 1).foundation)
                .map { bundle ->
                    val measurement = bundle.measurements.single()
                    growthPoint(
                        bundle.runs.single { it.id == measurement.runId },
                        estimateKey,
                        measurement.estimatedTargetTimeMs!!.toDouble(),
                    ).copy(measurementId = measurement.id, estimateSourceDistanceMeters = measurement.distanceMeters)
                }
        show(
            growthView(
                Axis.RECORD,
                listOf(
                    GrowthSeries(
                        actualKey,
                        listOf(
                            growthPoint(
                                actual,
                                actualKey,
                                actual.report!!
                                    .targetDistanceMeasurement!!
                                    .movingMs
                                    .toDouble(),
                            ),
                            growthPoint(incomplete, actualKey, null).copy(valueState = GrowthValueState.INCOMPLETE),
                        ),
                        true,
                    ),
                    // 렌더러도 예상 계열을 점으로만 그려야 한다.
                    GrowthSeries(estimateKey, estimates, true),
                ),
            ),
        )
        chart(GrowthMetric.RECORD_ACTUAL, points = 1, segments = 0)
        chart(GrowthMetric.RECORD_ESTIMATE, points = 2, segments = 0)
        visible("실측 완주 기록은 시간이 짧을수록 좋아요")
        compose.onAllNodesWithText("예상 · 측정 거리 3.00 km").assertCountEquals(2)
        compose.onNodeWithTag("growth_point_${incomplete.id}_${GrowthMetric.RECORD_ACTUAL}").performScrollTo().performClick()
        visible("저장된 값 · 미완주")
        visible("당시 목표 ${goalText(incomplete.goalSnapshot.goal)}")
        visible("도전 목표 ${goalText(incomplete.start.challengeGoal)}")
        visible("당시 현재 스테이지 ${incomplete.start.currentStageNumber} · 선택 스테이지 ${incomplete.start.selectedStageNumber}")
        visible("도전 대상 스테이지 ${incomplete.start.challengeStageNumber}")
        visible("실패 · 승급 안 함")
    }

    @Test
    fun `selected live point updates details and removal clears selection before reintroduction`() {
        val bundle = RecordsScenarios.generate(RecordsScenario.RECORD_CALCULATING).foundation
        val pending = bundle.runs.single { it.kind == RunKind.CHALLENGE }
        val key = SeriesKey(Axis.RECORD, GrowthMetric.RECORD_ACTUAL, 5_000.0, null)
        val point = growthPoint(pending, key, null).copy(valueState = GrowthValueState.CALCULATING)
        val completed =
            RecordsScenarios
                .generate(RecordsScenario.RECORD_SPLIT, seed = RecordsScenarios.SEED + 1)
                .foundation.runs
                .first { it.kind == RunKind.CHALLENGE }
        val measured = completed.report!!.targetDistanceMeasurement!!
        val remaining = growthPoint(completed, key, measured.movingMs.toDouble())
        val series = GrowthSeries(key, listOf(point, remaining), true)
        val view = mutableStateOf(growthView(Axis.RECORD, listOf(series)))
        compose.setContent { LearnRunTheme { GrowthScreen(GrowthState(view.value), {}, {}, {}) } }
        val tag = "growth_point_${pending.id}_${GrowthMetric.RECORD_ACTUAL}"
        compose.onNodeWithTag(tag).performScrollTo().performClick()
        visible("저장된 값 · 계산 중")
        val supplemented =
            series.copy(
                points = listOf(point.copy(value = measured.movingMs.toDouble(), valueState = GrowthValueState.VALUE), remaining),
            )
        compose.runOnIdle { view.value = view.value.copy(series = listOf(supplemented)) }
        visible("저장된 값 · ${durationText(measured.movingMs)}")
        compose.onNodeWithText("저장된 값 · 계산 중").assertDoesNotExist()
        compose.runOnIdle { view.value = view.value.copy(series = listOf(series.copy(points = listOf(remaining)))) }
        compose.onNodeWithText("저장된 값", substring = true).assertDoesNotExist()
        compose.runOnIdle { view.value = view.value.copy(series = listOf(supplemented)) }
        compose.onNodeWithTag(tag).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("저장된 값", substring = true).assertDoesNotExist()
        compose.onNodeWithTag(tag).performClick()
        visible("저장된 값 · ${durationText(measured.movingMs)}")
    }

    @Test
    fun `RECORD_CALCULATING pending value and pending judgement stay distinct and break line`() {
        val bundle = RecordsScenarios.generate(RecordsScenario.RECORD_CALCULATING).foundation
        val pending = bundle.runs.single { it.kind == RunKind.CHALLENGE }
        val key = SeriesKey(Axis.RECORD, GrowthMetric.RECORD_ACTUAL, 5_000.0, null)
        show(
            growthView(
                Axis.RECORD,
                listOf(
                    GrowthSeries(
                        key,
                        listOf(
                            growthPoint(pending, key, null).copy(valueState = GrowthValueState.CALCULATING),
                        ),
                        true,
                    ),
                ),
            ),
        )
        chart(GrowthMetric.RECORD_ACTUAL, points = 0, segments = 0)
        compose.onNodeWithTag("growth_point_${pending.id}_${GrowthMetric.RECORD_ACTUAL}").performScrollTo().performClick()
        visible("저장된 값 · 계산 중")
        visible("판정 중")
        visible("실측 완주 기록이 없어요")
    }

    @Test
    fun `MISSING_INFO leaves chart gap instead of replacing missing value with moving time`() {
        val missing = RecordsScenarios.generate(RecordsScenario.MISSING_INFO)
        val row = missing.legacyMeasurements.single { it.sustainedMs == null }
        val key = SeriesKey(Axis.DURATION, GrowthMetric.ASSESSMENT_SUSTAINED, null, row.configuration)
        val first = RecordsScenarios.generate(RecordsScenario.SINGLE_POINT).foundation
        val latest = RecordsScenarios.generate(RecordsScenario.KEEP_LADDER, seed = RecordsScenarios.SEED + 1).foundation
        val latestMeasurement = latest.measurements.maxBy { it.measuredAt }
        val points =
            listOf(
                growthPoint(
                    first.runs.single(),
                    key,
                    first.measurements
                        .single()
                        .sustainedMs
                        .toDouble(),
                ),
                growthPoint(missing.foundation.runs.single { it.id == row.runId }, key, null)
                    .copy(valueState = GrowthValueState.MISSING_MEASUREMENT_INFO),
                growthPoint(latest.runs.single { it.id == latestMeasurement.runId }, key, latestMeasurement.sustainedMs.toDouble()),
            )
        show(growthView(Axis.DURATION, listOf(GrowthSeries(key, points, true))))
        chart(GrowthMetric.ASSESSMENT_SUSTAINED, "COMFORTABLE", points = 2, segments = 0)
        visible("측정 정보가 부족한 기록은 비교 선에서 제외했어요")
    }

    @Test
    fun `DISTANCE_LINE keeps existing normal distance growth connected`() {
        val bundle = RecordsScenarios.generate(RecordsScenario.DISTANCE_LINE).foundation
        val key = SeriesKey(Axis.DISTANCE, GrowthMetric.DISTANCE, null, null)
        show(
            growthView(
                Axis.DISTANCE,
                listOf(
                    GrowthSeries(
                        key,
                        bundle.runs.map { growthPoint(it, key, it.tracking.distanceMeters) },
                        true,
                    ),
                ),
            ),
        )
        chart(GrowthMetric.DISTANCE, points = 4, segments = 3)
    }

    @Test
    fun `MISSING_INFO original legacy measurement rows have no plotted fallback values`() {
        val fixture = RecordsScenarios.generate(RecordsScenario.MISSING_INFO)
        val series =
            fixture.legacyMeasurements.map { row ->
                val key = SeriesKey(Axis.DURATION, GrowthMetric.ASSESSMENT_SUSTAINED, null, row.configuration)
                val point =
                    growthPoint(fixture.foundation.runs.single { it.id == row.runId }, key, null)
                        .copy(valueState = GrowthValueState.MISSING_MEASUREMENT_INFO, measurementId = row.id)
                GrowthSeries(key, listOf(point), true)
            }
        show(growthView(Axis.DURATION, series))
        chart(GrowthMetric.ASSESSMENT_SUSTAINED, points = 0, segments = 0)
        chart(GrowthMetric.ASSESSMENT_SUSTAINED, "COMFORTABLE", points = 0, segments = 0)
        compose.onAllNodesWithText("측정 정보가 부족한 기록은 비교 선에서 제외했어요").assertCountEquals(2)
    }

    @Test
    fun `LATE_OLD_LADDER keeps saved passed result without promoting new ladder`() {
        val bundle = RecordsScenarios.generate(RecordsScenario.LATE_OLD_LADDER).foundation
        val oldRun = bundle.runs.single { it.kind == RunKind.CHALLENGE }
        val key = SeriesKey(oldRun.start.axis, GrowthMetric.CHALLENGE_MOVING, null, null)
        show(
            growthView(key.axis, listOf(GrowthSeries(key, listOf(growthPoint(oldRun, key, oldRun.tracking.movingMs.toDouble())), true)))
                .copy(ladderHistory = bundle.ladderReplacements),
        )
        compose.onNodeWithTag("growth_point_${oldRun.id}_${GrowthMetric.CHALLENGE_MOVING}").performScrollTo().performClick()
        visible("통과 · 승급 안 함")
        visible("당시 목표 ${goalText(oldRun.goalSnapshot.goal)}")
        // 이 시나리오의 이력은 여정 전환이라 새 여정 종류와 스테이지 1로 보이고 번호를 이어 붙이지 않는다.
        val history = bundle.ladderReplacements.single()
        val newKind = checkNotNull(history.newJourneyKind)
        val kindText = mapOf(JourneyKind.EXTEND to "늘리기", JourneyKind.REDUCE to "줄이기", JourneyKind.HOLD to "버티기").getValue(newKind)
        compose.onNodeWithText("→ $kindText 여정 스테이지 1", substring = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("· 적용 주 ${history.appliedWeek}", substring = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("시작 스테이지", substring = true).assertDoesNotExist()
    }

    @Test
    fun `SINGLE_POINT shows first latest markers and no challenge or remeasurement action`() {
        val bundle = RecordsScenarios.generate(RecordsScenario.SINGLE_POINT).foundation
        val measurement = bundle.measurements.single()
        val key = SeriesKey(Axis.DURATION, GrowthMetric.ASSESSMENT_SUSTAINED, null, measurement.configuration)
        show(
            growthView(
                Axis.DURATION,
                listOf(
                    GrowthSeries(
                        key,
                        listOf(
                            growthPoint(
                                bundle.runs.single(),
                                key,
                                measurement.sustainedMs.toDouble(),
                            ).copy(isFirstValid = true, isLatestValid = true),
                        ),
                        true,
                    ),
                ),
            ),
        )
        chart(GrowthMetric.ASSESSMENT_SUSTAINED, "COMFORTABLE", 1, 0)
        visible("비교할 기록이 더 쌓이면 추이를 볼 수 있어요")
        visible("도전 기록이 없어요")
        compose.onNodeWithText("첫 측정 · 최근 측정", substring = true).assertExists()
    }

    // ---- 스테이지 규칙 개편 반영(001 1.6.0, 2026-11-06) ----

    @Test
    fun `axis choices use fixed duration and fixed distance names and mark the current journey axis`() {
        show(growthView(Axis.RECORD))
        compose.onNodeWithText("거리 고정").performScrollTo().assertIsSelected()
        compose.onNodeWithText("시간 고정").performScrollTo().assertIsNotSelected()
        visible("이전 축 · 달리는 거리")
        compose.onNodeWithText("이어 달리는 시간").assertDoesNotExist()
        compose.onNodeWithText("기록 줄이기").assertDoesNotExist()
    }

    @Test
    fun `journey transition history shows both journeys with reason and applied week without continued numbers`() {
        val base =
            RecordsScenarios
                .generate(RecordsScenario.CONFIG_SPLIT)
                .foundation.ladderReplacements
                .single()
        val previous = Id(UUID.fromString("0a000000-0000-4000-8000-000000000001"))
        val next = Id(UUID.fromString("0a000000-0000-4000-8000-000000000002"))
        val transition =
            base.copy(
                reason = LadderReplacementReason.NEXT_JOURNEY,
                previousJourneyId = previous,
                newJourneyId = next,
                newJourneyKind = JourneyKind.REDUCE,
                previousLastStageNumber = 30,
                newStartStageNumber = 1,
            )
        show(growthView(Axis.RECORD).copy(ladderHistory = listOf(transition), journeyKinds = mapOf(previous to JourneyKind.EXTEND)))
        visible("여정 전환 이력")
        visible("늘리기 여정 스테이지 30 → 줄이기 여정 스테이지 1")
        visible("다음 여정 · 적용 주 ${transition.appliedWeek}")
        compose.onNodeWithText("스테이지 31", substring = true).assertDoesNotExist()
        compose.onNodeWithText("시작 스테이지", substring = true).assertDoesNotExist()
    }

    @Test
    fun `point details show stage numbers with the journey kind`() {
        val challenge =
            RecordsScenarios
                .generate(RecordsScenario.DURATION_SPLIT)
                .foundation.runs
                .single { it.kind == RunKind.CHALLENGE }
        val key = SeriesKey(Axis.DURATION, GrowthMetric.CHALLENGE_MOVING, null, null)
        val point =
            growthPoint(challenge, key, challenge.tracking.movingMs.toDouble()).copy(
                stageNumbers = StageNumbers(3, 3, 4),
                journeyId = Id(UUID.fromString("0a000000-0000-4000-8000-000000000001")),
                journeyKind = JourneyKind.EXTEND,
            )
        show(growthView(Axis.DURATION, listOf(GrowthSeries(key, listOf(point), true))))
        compose.onNodeWithTag("growth_point_${challenge.id}_${GrowthMetric.CHALLENGE_MOVING}").performScrollTo().performClick()
        visible("당시 현재 늘리기 여정 스테이지 3 · 선택 늘리기 여정 스테이지 3")
        visible("도전 대상 늘리기 여정 스테이지 4")
    }

    @Test
    fun `fixed time distance series carries its fixed duration name and keeps pending points off the line`() {
        val challenge =
            RecordsScenarios
                .generate(RecordsScenario.DURATION_SPLIT)
                .foundation.runs
                .single { it.kind == RunKind.CHALLENGE }
        val key = SeriesKey(Axis.DURATION, GrowthMetric.FIXED_TIME_DISTANCE, null, null, FIXED_30)
        val base = growthPoint(challenge, key, null)
        val points =
            listOf(4_200.0, 4_400.0, null, null, 4_500.0).mapIndexed { index, value ->
                base.copy(
                    sourceRunId = Id(UUID.fromString("0b000000-0000-4000-8000-00000000000$index")),
                    at = challenge.startedAt.plusSeconds(86_400L * index),
                    value = value,
                    valueState =
                        when (index) {
                            2 -> GrowthValueState.CALCULATING
                            3 -> GrowthValueState.INCOMPLETE
                            else -> GrowthValueState.VALUE
                        },
                    journeyKind = JourneyKind.EXTEND,
                )
            }
        var picked: Long? = null
        val view =
            growthView(Axis.DURATION, listOf(GrowthSeries(key, points, true)))
                .copy(fixedDurationMs = FIXED_30, availableFixedDurationsMs = listOf(FIXED_20, FIXED_30))
        compose.setContent {
            LearnRunTheme { GrowthScreen(GrowthState(view), {}, {}, {}, onSelectFixedDuration = { picked = it }) }
        }
        visible("고정 시간 안 거리")
        visible("30분 안 거리")
        chart(GrowthMetric.FIXED_TIME_DISTANCE, points = 3, segments = 1)
        compose.onNodeWithText("· 계산 중", substring = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("· 고정 시간 미달", substring = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("미완주", substring = true).assertDoesNotExist()
        compose.onNodeWithText("· 4.50 km", substring = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("30분").performScrollTo().assertIsSelected()
        compose
            .onNodeWithText("20분")
            .performScrollTo()
            .assertIsNotSelected()
            .performClick()
        compose.runOnIdle { assertEquals(FIXED_20, picked) }
    }

    @Test
    fun `previous running distance axis stays selectable apart from the fixed axes`() {
        var picked: Axis? = null
        val view = mutableStateOf(growthView(Axis.DURATION))
        compose.setContent { LearnRunTheme { GrowthScreen(GrowthState(view.value), {}, { picked = it }, {}) } }
        compose
            .onNodeWithText("이전 축 · 달리는 거리")
            .performScrollTo()
            .assertIsNotSelected()
            .performClick()
        compose.runOnIdle { assertEquals(Axis.DISTANCE, picked) }
        val bundle = RecordsScenarios.generate(RecordsScenario.DISTANCE_LINE).foundation
        val key = SeriesKey(Axis.DISTANCE, GrowthMetric.DISTANCE, null, null)
        compose.runOnIdle {
            view.value =
                growthView(
                    Axis.DISTANCE,
                    listOf(GrowthSeries(key, bundle.runs.map { growthPoint(it, key, it.tracking.distanceMeters) }, true)),
                )
        }
        compose.onNodeWithText("이전 축 · 달리는 거리").performScrollTo().assertIsSelected()
        visible("새 스테이지 규칙 전에 달리는 거리로 남긴 기록이에요")
        chart(GrowthMetric.DISTANCE, points = 4, segments = 3)
        compose.onNodeWithText("고정 시간 안 거리").assertDoesNotExist()
    }

    @Test
    fun `history before journeys keeps its stored start number without a journey kind`() {
        val legacy =
            RecordsScenarios
                .generate(RecordsScenario.CONFIG_SPLIT)
                .foundation.ladderReplacements
                .single()
        assertTrue(legacy.newJourneyKind == null)
        show(growthView(Axis.DURATION).copy(ladderHistory = listOf(legacy)))
        visible("시작 스테이지 ${legacy.newStartStageNumber}")
        compose.onNodeWithText("여정 스테이지", substring = true).assertDoesNotExist()
        compose.onNodeWithText("→", substring = true).assertDoesNotExist()
    }

    private companion object {
        const val FIXED_20 = 1_200_000L
        const val FIXED_30 = 1_800_000L
    }
}

internal fun growthPoint(
    run: RunRecord,
    key: SeriesKey,
    value: Double?,
) = GrowthPoint(
    key,
    run.id,
    null,
    run.startedAt,
    value,
    GrowthValueState.VALUE,
    run.judgement.status,
    false,
    false,
    run.start.ladderId,
    StageNumbers(run.start.currentStageNumber, run.start.selectedStageNumber, run.start.challengeStageNumber),
    run.goalSnapshot.goal,
    run.start.challengeGoal,
    run.judgement.promotionApplied,
    null,
    localDate = run.start.localDate,
    zoneId = run.start.zoneId,
    runKind = run.kind,
)

internal fun growthView(
    axis: Axis,
    series: List<GrowthSeries> = emptyList(),
) = GrowthView(
    axis,
    if (axis == Axis.RECORD) 5_000.0 else null,
    listOf(Axis.DURATION, Axis.DISTANCE, Axis.RECORD),
    listOf(3_000.0, 5_000.0),
    series,
    emptyList(),
)
