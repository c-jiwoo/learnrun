package com.learnrun.feature.records

import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.learnrun.core.designsystem.chart.ChartSemantics
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.run.JudgementStatus
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.stage.AssessmentConfiguration
import com.learnrun.core.domain.records.GrowthMetric
import com.learnrun.core.domain.records.GrowthPoint
import com.learnrun.core.domain.records.GrowthSeries
import com.learnrun.core.domain.records.GrowthValueState
import com.learnrun.core.domain.records.GrowthView
import com.learnrun.core.domain.records.SeriesKey
import com.learnrun.feature.records.growth.GrowthScreen
import com.learnrun.feature.records.growth.GrowthState
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class GrowthScreenTest {
    @get:Rule val compose = createComposeRule()

    private fun series(
        metric: GrowthMetric,
        configuration: AssessmentConfiguration? = null,
    ): GrowthSeries {
        val key = SeriesKey(if (metric == GrowthMetric.RECORD_ESTIMATE) Axis.RECORD else Axis.DURATION, metric, null, configuration)
        return GrowthSeries(
            key,
            (1L..2L).map { index ->
                GrowthPoint(
                    key,
                    Id(UUID(0, index)),
                    null,
                    Instant.parse("2026-10-20T00:00:00Z").plusSeconds(index),
                    600_000.0,
                    GrowthValueState.VALUE,
                    JudgementStatus.NOT_APPLICABLE,
                    index == 1L,
                    index == 2L,
                    null,
                    null,
                    null,
                    null,
                    false,
                    if (metric == GrowthMetric.RECORD_ESTIMATE) 3_000.0 else null,
                    localDate = LocalDate.of(2026, 10, 20),
                    zoneId = ZoneId.of("Asia/Seoul"),
                    runKind = RunKind.ASSESSMENT,
                )
            },
            true,
        )
    }

    @Test
    fun durationConfigurationsAndChallengeRemainIndependent() {
        val series =
            listOf(
                series(GrowthMetric.ASSESSMENT_SUSTAINED, AssessmentConfiguration.WALK_RUN),
                series(GrowthMetric.ASSESSMENT_SUSTAINED, AssessmentConfiguration.COMFORTABLE),
                series(GrowthMetric.CHALLENGE_MOVING),
            )
        compose.setContent {
            LearnRunTheme {
                GrowthScreen(
                    GrowthState(GrowthView(Axis.DURATION, null, listOf(Axis.DURATION), emptyList(), series, emptyList())),
                    {},
                    {},
                    {},
                )
            }
        }
        series.forEach { line ->
            compose
                .onNodeWithTag("growth_chart_${line.key.metric}_${line.key.configuration}")
                .performScrollTo()
                .assert(SemanticsMatcher.expectValue(ChartSemantics.PointCount, 2))
                .assert(SemanticsMatcher.expectValue(ChartSemantics.SegmentCount, 1))
        }
        compose.onAllNodesWithText("도전 이동 시간", substring = false).assertCountEquals(2)
    }

    @Test
    fun estimatesHaveNoSegmentsEvenWithMultiplePoints() {
        val series = series(GrowthMetric.RECORD_ESTIMATE)
        compose.setContent {
            LearnRunTheme {
                GrowthScreen(
                    GrowthState(GrowthView(Axis.RECORD, 5_000.0, listOf(Axis.RECORD), listOf(5_000.0), listOf(series), emptyList())),
                    {},
                    {},
                    {},
                )
            }
        }
        compose
            .onNodeWithTag("growth_chart_RECORD_ESTIMATE_null")
            .performScrollTo()
            .assert(SemanticsMatcher.expectValue(ChartSemantics.PointCount, 2))
            .assert(SemanticsMatcher.expectValue(ChartSemantics.SegmentCount, 0))
        compose.onNodeWithText("실측 완주 기록이 없어요").performScrollTo().assertIsDisplayed()
    }
}
