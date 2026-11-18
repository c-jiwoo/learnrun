package com.learnrun.feature.assessment

import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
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
import com.learnrun.core.domain.assessment.model.InvalidReason
import com.learnrun.core.domain.assessment.model.MeasurementComputation
import com.learnrun.core.domain.assessment.model.ReassessmentOutcome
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
import com.learnrun.feature.assessment.level.ReassessmentLevelTestTags
import com.learnrun.feature.assessment.locked.StageLockedContent
import com.learnrun.feature.assessment.locked.StageLockedTestTags
import com.learnrun.feature.assessment.recommend.LadderRecommendTestTags
import com.learnrun.feature.assessment.result.AssessmentResultTestTags
import com.learnrun.feature.assessment.result.InvalidResultTestTags
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.util.UUID

/**
 * T043·T127: 측정 결과 → 체감 강도 → 첫 여정·새 여정 제안 또는 수준 안내로 이어지는 graph와, 측정 뒤 첫 여정을 시작하기 전
 * 잠금 화면의 "이어서 첫 여정 시작하기"(FR-016·FR-019).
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

    // T127: 재측정이 1단계 이상이면 수준 안내로, 1단계보다 낮으면 새 여정 제안으로 간다.
    @Test
    fun reassessmentAtLevelGoesToLevelScreen() {
        repository.outcome = DomainResult.Success(AssessmentOutcome(runId, MeasurementType.REASSESSMENT, computation(), null))
        repository.saveValidResult = DomainResult.Success(null)
        repository.reassessmentOutcomes.value = mapOf(runId to ReassessmentOutcome.Level(7))
        var finished = 0
        setGraph(onFinished = { finished++ })

        composeRule.onNodeWithText("적당해요", substring = true).performScrollTo().performClick()
        composeRule.onNodeWithTag(AssessmentResultTestTags.NEXT).performScrollTo().performClick()
        composeRule.onNodeWithText("지금은 스테이지 7 수준이에요").assertIsDisplayed()
        composeRule.onNodeWithTag(ReassessmentLevelTestTags.CONFIRM).performClick()
        composeRule.waitForIdle()

        assertEquals(1, finished)
    }

    @Test
    fun reassessmentBelowFirstStageGoesToProposalAndCanKeepCurrent() {
        val reservation = reservation()
        repository.outcome = DomainResult.Success(AssessmentOutcome(runId, MeasurementType.REASSESSMENT, computation(), null))
        repository.saveValidResult = DomainResult.Success(reservation)
        repository.proposals.value =
            mapOf(
                reservation.id to
                    LadderProposal(
                        reservation,
                        measurement().copy(type = MeasurementType.REASSESSMENT),
                        recommendation = null,
                        currentStage = null,
                    ),
            )
        var finished = 0
        setGraph(onFinished = { finished++ })

        composeRule.onNodeWithText("적당해요", substring = true).performScrollTo().performClick()
        composeRule.onNodeWithTag(AssessmentResultTestTags.NEXT).performScrollTo().performClick()
        composeRule.onNodeWithTag(LadderRecommendTestTags.KEEP).performScrollTo().performClick()
        composeRule.waitForIdle()

        assertEquals(listOf(reservation.id), repository.dismissed)
        assertEquals(emptyList<Pair<Id, Goal?>>(), repository.started)
        assertEquals(1, finished)
    }

    @Test
    fun reassessmentWhileAwaitingNextGoalHandsMeasurementToNextGoal() {
        val measurementId = id(9)
        repository.outcome = DomainResult.Success(AssessmentOutcome(runId, MeasurementType.REASSESSMENT, computation(), null))
        repository.saveValidResult = DomainResult.Success(null)
        repository.reassessmentOutcomes.value = mapOf(runId to ReassessmentOutcome.AwaitingNextGoal(measurementId))
        val handed = mutableListOf<Id>()
        composeRule.setContent {
            val nav = rememberNavController()
            LearnRunTheme(darkTheme = false) {
                NavHost(navController = nav, startDestination = START) {
                    composable(START) { LaunchedEffect(Unit) { nav.navigate(AssessmentRoutes.result(runId)) } }
                    assessmentGraph(
                        repository = repository,
                        navigation =
                            AssessmentNavigation(
                                toProposal = {},
                                toMeasurementStart = {},
                                onFinished = {},
                                toNextGoal = { handed += it },
                            ),
                    )
                }
            }
        }

        composeRule.onNodeWithText("적당해요", substring = true).performScrollTo().performClick()
        composeRule.onNodeWithTag(AssessmentResultTestTags.NEXT).performScrollTo().performClick()
        composeRule.waitForIdle()

        assertEquals(listOf(measurementId), handed)
    }

    // 019 FR-011: 첫 측정 결과는 닫기 키와 시스템 뒤로가기 모두 onClose(앱은 홈)로 간다. 첫 실행 흐름에서는 뒤에 화면이 없다.
    @Test
    fun resultCloseKeyAndSystemBackGoToOnClose() {
        repository.outcome = DomainResult.Success(AssessmentOutcome(runId, MeasurementType.FIRST, computation(), null))
        var closed = 0
        setGraph(onFinished = {}, onClose = { closed++ })

        composeRule.onNodeWithTag(AssessmentResultTestTags.CLOSE).assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals(1, closed)

        composeRule.runOnUiThread { backDispatcher.onBackPressed() }
        composeRule.waitForIdle()
        assertEquals(2, closed)
    }

    @Test
    fun invalidResultSystemBackGoesToOnClose() {
        repository.outcome =
            DomainResult.Success(
                AssessmentOutcome(
                    runId,
                    MeasurementType.FIRST,
                    computation().copy(valid = false, invalidReason = InvalidReason.SHORT_MOVING_TIME),
                    null,
                ),
            )
        var closed = 0
        setGraph(onFinished = {}, onClose = { closed++ })

        composeRule.onNodeWithTag(InvalidResultTestTags.CLOSE).assertIsDisplayed()
        composeRule.runOnUiThread { backDispatcher.onBackPressed() }
        composeRule.waitForIdle()
        assertEquals(1, closed)
    }

    @Test
    fun levelCloseKeyAndSystemBackGoToOnClose() {
        repository.outcome = DomainResult.Success(AssessmentOutcome(runId, MeasurementType.REASSESSMENT, computation(), null))
        repository.saveValidResult = DomainResult.Success(null)
        repository.reassessmentOutcomes.value = mapOf(runId to ReassessmentOutcome.Level(7))
        var closed = 0
        setGraph(onFinished = {}, onClose = { closed++ })

        composeRule.onNodeWithText("적당해요", substring = true).performScrollTo().performClick()
        composeRule.onNodeWithTag(AssessmentResultTestTags.NEXT).performScrollTo().performClick()
        composeRule.onNodeWithTag(ReassessmentLevelTestTags.CLOSE).assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals(1, closed)

        composeRule.runOnUiThread { backDispatcher.onBackPressed() }
        composeRule.waitForIdle()
        assertEquals(2, closed)
    }

    @Test
    fun levelRouteIsRegistered() {
        assertEquals("assessment/level/$runId", AssessmentRoutes.level(runId))
        assertEquals("assessment/level/{runId}", AssessmentRoutes.LEVEL)
    }

    private lateinit var backDispatcher: OnBackPressedDispatcher

    private fun setGraph(
        onFinished: () -> Unit,
        onClose: (() -> Unit)? = null,
    ) {
        composeRule.setContent {
            backDispatcher = requireNotNull(LocalOnBackPressedDispatcherOwner.current).onBackPressedDispatcher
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
                                onFinished = onFinished,
                                toLevel = { nav.navigate(AssessmentRoutes.level(it)) },
                                onClose = onClose,
                            ),
                    )
                }
            }
        }
    }

    @Test
    fun lockedContentContinuesPendingSelection() {
        var continued = 0
        composeRule.setContent {
            LearnRunTheme(darkTheme = false) { StageLockedContent(onStart = {}, onContinueSelection = { continued++ }) }
        }

        composeRule.onNodeWithText("이어서 첫 여정 시작하기").assertIsDisplayed().performClick()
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
