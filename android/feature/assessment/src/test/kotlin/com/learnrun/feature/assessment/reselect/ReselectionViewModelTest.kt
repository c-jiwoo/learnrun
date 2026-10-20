package com.learnrun.feature.assessment.reselect

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.stage.LadderChoice
import com.learnrun.core.domain.model.stage.LadderReservation
import com.learnrun.core.domain.model.stage.LadderReservationStatus
import com.learnrun.core.domain.model.stage.ReservationBoundary
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.InMemoryRunRepository
import com.learnrun.core.fixtures.fake.InMemoryStageRepository
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import com.learnrun.feature.assessment.FakeAssessmentRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

// T057: "다시 고르기"는 가장 최근에 취소된 재측정 교체 예약으로 새 제안을 만들고 제안 화면으로 보낸다(FR-020, US3 AS8).
@OptIn(ExperimentalCoroutinesApi::class)
class ReselectionViewModelTest {
    private val owner = id(1)
    private val clock = FixedClock(Instant.parse("2026-10-20T03:00:00Z"), ZoneId.of("Asia/Seoul"))
    private val stages = InMemoryStageRepository(owner, clock, InMemoryRunRepository(owner, clock, SeededIdGenerator(1)))
    private val repository = FakeAssessmentRepository()

    @BeforeEach
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterEach
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `가장 최근에 취소된 교체 예약으로 다시 제안하고 제안 화면으로 보낸다`() {
        val older = cancelled(2, selectedAt = clock.now().minusSeconds(7_200))
        val latest = cancelled(3, selectedAt = clock.now().minusSeconds(3_600))
        val untouched = cancelled(4, selectedAt = null)
        stages.put(null, listOf(older, latest, untouched), emptyList())
        val renewed =
            latest.copy(
                id = id(9),
                status = LadderReservationStatus.AWAITING_SELECTION,
                choice = null,
                selectedFirstGoal = null,
                selectedAt = null,
            )
        repository.reproposeResult = DomainResult.Success(renewed)
        val vm = ReselectionViewModel(repository, stages)

        vm.onReselect()

        assertEquals(listOf(latest.id), repository.reproposed)
        assertEquals(renewed.id, vm.proposal.value)
    }

    @Test
    fun `취소된 교체 예약이 없으면 실패로 보여 준다`() {
        val vm = ReselectionViewModel(repository, stages)

        vm.onReselect()

        assertTrue(vm.failed.value)
        assertNull(vm.proposal.value)
        assertEquals(emptyList<Id>(), repository.reproposed)
    }

    @Test
    fun `가장 최근 재측정 예약이 고른 뒤 취소됐을 때만 재선택 안내를 보여 준다`() {
        val cancelled = cancelled(2, selectedAt = clock.now())
        val renewed =
            cancelled.copy(
                id = id(9),
                status = LadderReservationStatus.AWAITING_SELECTION,
                choice = null,
                selectedFirstGoal = null,
                selectedAt = null,
            )
        val outdatedProposal = cancelled(3, selectedAt = null)

        assertTrue(ReselectionViewModel.reselectionRequired(listOf(cancelled)))
        assertEquals(false, ReselectionViewModel.reselectionRequired(listOf(cancelled, renewed)))
        assertEquals(false, ReselectionViewModel.reselectionRequired(listOf(outdatedProposal)))
        assertEquals(false, ReselectionViewModel.reselectionRequired(emptyList()))
    }

    private fun cancelled(
        n: Int,
        selectedAt: Instant?,
    ) = LadderReservation(
        id = id(100 + n),
        userId = owner,
        measurementId = id(200 + n),
        axis = Axis.DURATION,
        goal = null,
        recommendedFirstGoal = Goal(Axis.DURATION, durationMs = 960_000),
        reason = "20분을 쉬지 않고 달렸으니 16분부터 시작해요",
        recommendedPace = PaceRange(405.0, 435.0),
        choice = selectedAt?.let { LadderChoice.DEFAULT },
        selectedFirstGoal = selectedAt?.let { Goal(Axis.DURATION, durationMs = 960_000) },
        selectedAt = selectedAt,
        boundary = ReservationBoundary.NEXT_STAGE_RUN,
        status = LadderReservationStatus.CANCELLED,
        appliedLadderId = null,
        startStageNumber = null,
        appliedAt = null,
        appliedWeek = null,
    )

    private fun id(n: Int) = Id(UUID.fromString("12121212-1212-4212-8212-%012d".format(n)))
}
