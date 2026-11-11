package com.learnrun.feature.onboarding.settings

import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.UserProfile
import com.learnrun.core.domain.model.stage.StageState
import com.learnrun.core.domain.onboarding.GoalJourneyBasis
import com.learnrun.core.domain.onboarding.GoalReachability
import com.learnrun.core.domain.port.Patch
import com.learnrun.core.domain.port.ProfilePatch
import com.learnrun.core.domain.stage.ProfileStageTarget
import com.learnrun.core.fixtures.assessment.AssessmentFixtures
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.InMemoryProfileRepository
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import com.learnrun.core.fixtures.onboarding.FakeGoalSettingsRepository
import com.learnrun.core.fixtures.onboarding.OnboardingFixtures
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

// T188: 설정 닿는 목표 고르기의 직접 입력은 넣는 순간 검사해 저장 버튼을 끄고, 취소하면 최종 목표 칸을 사용자가 넣었던 값으로 되돌린다.
@OptIn(ExperimentalCoroutinesApi::class)
class GoalSettingsPickTest {
    private val clock = FixedClock(Instant.parse("2026-10-21T01:00:00Z"), ZoneId.of("Asia/Seoul"))
    private val profiles = InMemoryProfileRepository(OnboardingFixtures.USER_ID, clock, SeededIdGenerator(1))
    private val settings = FakeGoalSettingsRepository(profiles)
    private val measurement =
        AssessmentFixtures.measurement(
            sample = AssessmentFixtures.JOURNEY_REDUCE_10KM,
            owner = OnboardingFixtures.USER_ID,
            id = id(2),
            runId = id(3),
            measuredAt = OnboardingFixtures.STARTED_AT,
        )
    private val basis = GoalJourneyBasis(OnboardingFixtures.USER_ID, emptyList(), measurement, clock.now())

    @BeforeEach
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterEach
    fun tearDown() = Dispatchers.resetMain()

    /** 거리 고정 10km 여정 도중에 닿지 않는 목표 기록을 넣고 저장해 고르기 창을 띄운다. 넣은 분을 돌려준다. */
    private suspend fun openPick(vm: GoalSettingsViewModel): String {
        val reachable =
            GoalReachability()
                .preview(basis, ProfileStageTarget(Axis.DISTANCE, Goal(Axis.DISTANCE, distanceMeters = 10_000.0), null))
                ?.reachableGoal
                ?.targetTimeMs
        val typed = (requireNotNull(reachable) / 60_000 - 5).toString()
        vm.changeRecordMinutes(typed)
        vm.submit()
        assertNotNull(vm.state.value.goalPick)
        return typed
    }

    private suspend fun given(): GoalSettingsViewModel {
        profiles.patch(
            ProfilePatch(
                axis = Patch.Set(Axis.DISTANCE),
                goal = Patch.Set(Goal(Axis.DISTANCE, distanceMeters = 10_000.0)),
                weeklyFrequency = Patch.Set(2),
            ),
        )
        settings.stage.value = stage
        settings.lastValidMeasurement.value = measurement
        settings.basis = basis
        return GoalSettingsViewModel(settings, clock)
    }

    @Test
    fun `닿지 않는 목표는 가장 빠른 기록에서 시작하는 조절기로 1분씩 고르고 고른 값을 최종 목표 칸에 넣는다`() =
        runTest {
            // T192: 늘리기·줄이기 고르기 창은 후보·직접 입력 대신 +/− 조절기다(004 FR-010, 2026-11-10).
            val vm = given()
            openPick(vm)
            val pick = vm.state.value.goalPick!!
            val steps = requireNotNull(pick.steps)
            assertEquals(steps.hardest, pick.stepped)
            assertTrue(pick.canConfirm)
            assertTrue(steps.values.size >= 2)
            assertTrue(steps.values.zipWithNext().all { (easier, harder) -> easier.targetTimeMs!! - harder.targetTimeMs!! <= 60_000 })

            val easier = steps.values[steps.values.lastIndex - 1]
            vm.stepPick(easier)
            assertEquals(
                easier,
                vm.state.value.goalPick
                    ?.stepped,
            )

            // 조절기 값이 아니면 바꾸지 않는다.
            vm.stepPick(easier.copy(targetTimeMs = easier.targetTimeMs!! + 30_000))
            assertEquals(
                easier,
                vm.state.value.goalPick
                    ?.stepped,
            )

            vm.confirmPick()
            assertEquals((easier.targetTimeMs!! / 60_000).toString(), vm.state.value.goal.recordMinutes)
        }

    @Test
    fun `고른 뒤 여정 종료 확인을 취소하면 최종 목표 칸을 넣었던 값으로 되돌린다`() =
        runTest {
            val vm = given()
            val typed = openPick(vm)
            vm.confirmPick()
            assertTrue(vm.state.value.confirmJourneyEnd)
            assertNotEquals(typed, vm.state.value.goal.recordMinutes)

            vm.dismissJourneyEnd()
            assertFalse(vm.state.value.confirmJourneyEnd)
            assertEquals(typed, vm.state.value.goal.recordMinutes)
        }

    @Test
    fun `여정 종료에 동의해 저장하면 홈으로 보내는 신호를 한 번만 낸다`() =
        runTest {
            val vm = given()
            openPick(vm)
            vm.confirmPick()
            assertFalse(vm.state.value.journeyReplaced)

            vm.confirmJourneyEnd()
            assertTrue(vm.state.value.journeyReplaced)

            vm.consumeJourneyReplaced()
            assertFalse(vm.state.value.journeyReplaced)
        }

    @Test
    fun `여정 도중 최종 목표를 비우고 바꾸면 기본 여정 목표를 최종 목표로 채워 확인을 받고 취소하면 비운다`() =
        runTest {
            val vm = given()
            val expected =
                GoalReachability()
                    .preview(basis, ProfileStageTarget(Axis.DISTANCE, Goal(Axis.DISTANCE, distanceMeters = 5_000.0), null))
                    ?.defaultIntermediate
                    ?.targetTimeMs
            vm.changeDistance("5")
            assertEquals("", vm.state.value.goal.recordMinutes)

            vm.submit()
            assertNull(vm.state.value.goalPick)
            assertTrue(vm.state.value.confirmJourneyEnd)
            assertEquals((requireNotNull(expected) / 60_000).toString(), vm.state.value.goal.recordMinutes)

            vm.dismissJourneyEnd()
            assertEquals("", vm.state.value.goal.recordMinutes)
        }

    @Test
    fun `1단계보다 쉬운 목표 기록을 넣으면 기본 여정 목표로 채워 확인을 받고 취소하면 넣었던 값으로 되돌린다`() =
        runTest {
            // 리뷰 반영: 자동 채우기 분기(1단계보다 쉬운 최종 목표, T191). 고르기 창 없이 여정 종료 확인으로 이어 간다.
            val vm = given()
            val preview =
                requireNotNull(
                    GoalReachability().preview(
                        basis,
                        ProfileStageTarget(Axis.DISTANCE, Goal(Axis.DISTANCE, distanceMeters = 10_000.0), null),
                    ),
                )
            val first = requireNotNull(preview.firstStageGoal.targetTimeMs)
            val expected = requireNotNull(preview.defaultIntermediate?.targetTimeMs)
            val typed = (first / 60_000 + 5).toString()
            vm.changeRecordMinutes(typed)

            vm.submit()
            assertNull(vm.state.value.goalPick)
            assertTrue(vm.state.value.confirmJourneyEnd)
            assertEquals((expected / 60_000).toString(), vm.state.value.goal.recordMinutes)

            vm.dismissJourneyEnd()
            assertFalse(vm.state.value.confirmJourneyEnd)
            assertEquals(typed, vm.state.value.goal.recordMinutes)
        }

    @Test
    fun `고르기 창을 취소해도 최종 목표 칸은 넣었던 값이다`() =
        runTest {
            val vm = given()
            val typed = openPick(vm)
            vm.dismissPick()
            assertNull(vm.state.value.goalPick)
            assertEquals(typed, vm.state.value.goal.recordMinutes)
        }

    private val stage =
        StageState(
            userId = OnboardingFixtures.USER_ID,
            currentStageNumber = 3,
            reachedAt = clock.now().minus(Duration.ofDays(3)),
            axis = Axis.DISTANCE,
            maintenanceGoal = Goal(Axis.DISTANCE, distanceMeters = 10_000.0, targetTimeMs = Duration.ofMinutes(70).toMillis()),
            challengeGoal = Goal(Axis.DISTANCE, distanceMeters = 10_000.0, targetTimeMs = Duration.ofMinutes(68).toMillis()),
            targetPace = PaceRange(360.0, 480.0),
            ladderId = id(1),
            firstStageNumber = 1,
            firstStageGoal = Goal(Axis.DISTANCE, distanceMeters = 10_000.0, targetTimeMs = Duration.ofMinutes(75).toMillis()),
            assessmentId = id(2),
            weeklyCompletedRuns = 1,
            belongingWeek = LocalDate.of(2026, 10, 19),
            journeyId = id(9),
        )

    private fun id(n: Int) = Id(UUID.fromString("00000000-0000-4000-8000-%012d".format(n)))
}
