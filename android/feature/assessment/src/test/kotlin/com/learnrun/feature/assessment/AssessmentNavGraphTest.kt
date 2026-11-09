package com.learnrun.feature.assessment

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.assessment.AssessmentOutcome
import com.learnrun.core.domain.assessment.LadderProposal
import com.learnrun.core.domain.assessment.PendingAssessment
import com.learnrun.core.domain.assessment.model.MeasurementComputation
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.stage.AssessmentConfiguration
import com.learnrun.core.domain.model.stage.LadderReservation
import com.learnrun.core.domain.model.stage.LadderReservationStatus
import com.learnrun.core.domain.model.stage.MeasurementEndReason
import com.learnrun.core.domain.model.stage.MeasurementResult
import com.learnrun.core.domain.model.stage.MeasurementType
import com.learnrun.core.domain.model.stage.ReservationBoundary
import com.learnrun.feature.assessment.locked.StageLockedContent
import com.learnrun.feature.assessment.locked.StageLockedTestTags
import com.learnrun.feature.assessment.recommend.LadderRecommendTestTags
import com.learnrun.feature.assessment.result.AssessmentResultTestTags
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.util.UUID

/**
 * T043: 측정 결과 → 체감 강도 → 제안 → 선택으로 이어지는 graph와, 측정 뒤 고르기 전 잠금 화면의 "이어서 시작 강도 고르기"(FR-016).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AssessmentNavGraphTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val runId = id(1)
    private val repository = FakeAssessmentRepository()

    @Test
    fun resultThenRecommendThenFinish() {
        val reservation = reservation()
        repository.outcome = DomainResult.Success(AssessmentOutcome(runId, MeasurementType.FIRST, computation(), null))
        repository.saveValidResult = DomainResult.Success(reservation)
        repository.proposals.value =
            mapOf(reservation.id to LadderProposal(reservation, measurement(), recommendation = null, currentStage = null))
        var finished = 0
        composeRule.setContent {
            val nav = rememberNavController()
            LearnRunTheme(darkTheme = false) {
                NavHost(navController = nav, startDestination = START) {
                    composable(START) { LaunchedEffect(Unit) { nav.navigate(AssessmentRoutes.result(runId)) } }
                    assessmentGraph(
                        repository = repository,
                        navigation =
                            AssessmentNavigation(
                                toProposal = { nav.navigate(AssessmentRoutes.recommend(it)) },
                                toMeasurementStart = {},
                                onFinished = { finished++ },
                            ),
                    )
                }
            }
        }

        composeRule.onNodeWithText("적당해요", substring = true).performScrollTo().performClick()
        composeRule.onNodeWithTag(AssessmentResultTestTags.NEXT).performScrollTo().performClick()
        composeRule.onNodeWithTag(LadderRecommendTestTags.START).performScrollTo().performClick()
        composeRule.waitForIdle()

        assertEquals(listOf(runId to 3), repository.savedValid)
        assertEquals(listOf(reservation.id to null), repository.started)
        assertEquals(1, finished)
    }

    @Test
    fun lockedContentContinuesPendingSelection() {
        var continued = 0
        composeRule.setContent {
            LearnRunTheme(darkTheme = false) { StageLockedContent(onStart = {}, onContinueSelection = { continued++ }) }
        }

        composeRule.onNodeWithText("이어서 시작 강도 고르기").assertIsDisplayed().performClick()
        composeRule.onNodeWithTag(StageLockedTestTags.START).assertIsDisplayed()
        assertEquals(1, continued)
    }

    @Test
    fun pendingRouteGoesToResultBeforeExertionAndToRecommendAfter() {
        val reservation = reservation()

        assertEquals("assessment/result/$runId", AssessmentRoutes.pending(PendingAssessment.AwaitingResult(runId)))
        assertEquals("assessment/recommend/${reservation.id}", AssessmentRoutes.pending(PendingAssessment.AwaitingSelection(reservation)))
    }

    private fun computation() =
        MeasurementComputation(
            sustainedMs = 1_200_000,
            distanceMeters = 2_857.1,
            comfortablePaceSecPerKm = 420.0,
            endReason = MeasurementEndReason.USER,
            valid = true,
            invalidReason = null,
            estimatedTargetTimeMs = null,
        )

    private fun measurement() =
        MeasurementResult(
            id = id(2),
            userId = id(3),
            runId = runId,
            type = MeasurementType.FIRST,
            configuration = AssessmentConfiguration.COMFORTABLE,
            sustainedMs = 1_200_000,
            distanceMeters = 2_857.1,
            comfortablePaceSecPerKm = 420.0,
            endReason = MeasurementEndReason.USER,
            perceivedExertion = 3,
            valid = true,
            invalidReason = null,
            measuredAt = Instant.parse("2026-10-13T00:00:00Z"),
            axis = Axis.DURATION,
            goal = null,
            estimatedTargetTimeMs = null,
        )

    private fun reservation() =
        LadderReservation(
            id = id(4),
            userId = id(3),
            measurementId = id(2),
            axis = Axis.DURATION,
            goal = null,
            recommendedFirstGoal = Goal(Axis.DURATION, durationMs = 960_000),
            reason = "20분을 쉬지 않고 달렸으니 16분부터 시작해요",
            recommendedPace = PaceRange(405.0, 435.0),
            choice = null,
            selectedFirstGoal = null,
            selectedAt = null,
            boundary = ReservationBoundary.INITIAL_SELECTION,
            status = LadderReservationStatus.AWAITING_SELECTION,
            appliedLadderId = null,
            startStageNumber = null,
            appliedAt = null,
            appliedWeek = null,
        )

    private fun id(n: Int) = Id(UUID.fromString("eeeeeeee-eeee-4eee-8eee-%012d".format(n)))

    private companion object {
        const val START = "start"
    }
}
