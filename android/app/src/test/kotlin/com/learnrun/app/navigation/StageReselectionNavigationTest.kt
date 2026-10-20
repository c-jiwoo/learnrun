package com.learnrun.app.navigation

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.navigation.compose.rememberNavController
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.assessment.AssessmentOutcome
import com.learnrun.core.domain.assessment.AssessmentRepository
import com.learnrun.core.domain.assessment.LadderProposal
import com.learnrun.core.domain.assessment.PendingAssessment
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.stage.LadderChoice
import com.learnrun.core.domain.model.stage.LadderReservation
import com.learnrun.core.domain.model.stage.LadderReservationStatus
import com.learnrun.core.domain.model.stage.MeasurementResult
import com.learnrun.core.domain.model.stage.ReservationBoundary
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.InMemoryRunRepository
import com.learnrun.core.fixtures.fake.InMemoryStageRepository
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import com.learnrun.feature.assessment.AssessmentRoutes
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

// 003 T059: 재측정 교체 예약이 목표 변경으로 취소되면 스테이지 홈에 재선택 안내가 보이고 "다시 고르기"는 새 제안 화면으로 간다(FR-020, US3 AS8).
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class StageReselectionNavigationTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val owner = id(1)
    private val clock = FixedClock(Instant.parse("2026-10-20T03:00:00Z"), ZoneId.of("Asia/Seoul"))
    private val stages = InMemoryStageRepository(owner, clock, InMemoryRunRepository(owner, clock, SeededIdGenerator(1)))
    private val renewed = reservation(9, LadderReservationStatus.AWAITING_SELECTION, selectedAt = null)
    private val assessment = ReproposeOnly(renewed)
    private var currentRoute: () -> String? = { null }
    private var reservationArgument: () -> String? = { null }

    private fun setShell() {
        composeRule.setContent {
            val navController = rememberNavController()
            currentRoute = { navController.currentDestination?.route }
            reservationArgument = { navController.currentBackStackEntry?.arguments?.getString(AssessmentRoutes.RESERVATION_ID) }
            LearnRunTheme(darkTheme = false) {
                LearnRunNavHost(hasValidMeasurement = true, navController = navController, assessment = assessment, stages = stages)
            }
        }
    }

    @Test
    fun `취소된 교체 예약이 있으면 재선택 안내를 보이고 다시 고르기는 새 제안 화면으로 간다`() {
        stages.put(null, listOf(reservation(2, LadderReservationStatus.CANCELLED, selectedAt = clock.now())), emptyList())
        setShell()

        composeRule.onNodeWithTag(NavigationTestTags.STAGE_RESELECT).assertIsDisplayed()
        composeRule.onNodeWithText("다시 고르기").performClick()
        composeRule.waitForIdle()

        assertEquals(listOf(id(102)), assessment.reproposed)
        assertEquals(AssessmentRoutes.RECOMMEND, currentRoute())
        assertEquals(renewed.id.toString(), reservationArgument())
    }

    @Test
    fun `교체 예약이 살아 있으면 재선택 안내가 없다`() {
        stages.put(null, listOf(reservation(2, LadderReservationStatus.RESERVED, selectedAt = clock.now())), emptyList())
        setShell()

        composeRule.onNodeWithTag(NavigationTestTags.STAGE_HOME).assertIsDisplayed()
        composeRule.onNodeWithTag(NavigationTestTags.STAGE_RESELECT).assertDoesNotExist()
    }

    private fun reservation(
        n: Int,
        status: LadderReservationStatus,
        selectedAt: Instant?,
    ) = LadderReservation(
        id = id(100 + n),
        userId = owner,
        measurementId = id(200),
        axis = Axis.DURATION,
        goal = null,
        recommendedFirstGoal = Goal(Axis.DURATION, durationMs = 960_000),
        reason = "20분을 쉬지 않고 달렸으니 16분부터 시작해요",
        recommendedPace = PaceRange(405.0, 435.0),
        choice = selectedAt?.let { LadderChoice.DEFAULT },
        selectedFirstGoal = selectedAt?.let { Goal(Axis.DURATION, durationMs = 960_000) },
        selectedAt = selectedAt,
        boundary = ReservationBoundary.NEXT_STAGE_RUN,
        status = status,
        appliedLadderId = null,
        startStageNumber = null,
        appliedAt = null,
        appliedWeek = null,
    )

    private fun id(n: Int) = Id(UUID.fromString("34343434-3434-4434-8434-%012d".format(n)))

    // 다시 제안만 하는 대역. 나머지는 이 화면에서 쓰지 않는다.
    private class ReproposeOnly(
        private val renewed: LadderReservation,
    ) : AssessmentRepository {
        val reproposed = mutableListOf<Id>()

        override fun observePending(): Flow<PendingAssessment?> = flowOf(null)

        override suspend fun evaluate(runId: RunId): DomainResult<AssessmentOutcome> = DomainResult.Failure(DomainError.Unavailable())

        override suspend fun saveInvalid(runId: RunId): DomainResult<MeasurementResult> = DomainResult.Failure(DomainError.Unavailable())

        override suspend fun saveValid(
            runId: RunId,
            perceivedExertion: Int,
        ): DomainResult<LadderReservation> = DomainResult.Failure(DomainError.Unavailable())

        override fun observeProposal(reservationId: Id): Flow<LadderProposal?> = flowOf(null)

        override suspend fun choose(
            reservationId: Id,
            choice: LadderChoice,
        ): DomainResult<Unit> = DomainResult.Failure(DomainError.Unavailable())

        override suspend fun repropose(cancelledReservationId: Id): DomainResult<LadderReservation> {
            reproposed += cancelledReservationId
            return DomainResult.Success(renewed)
        }

        override fun observeHistory(): Flow<List<MeasurementResult>> = flowOf(emptyList())
    }
}
