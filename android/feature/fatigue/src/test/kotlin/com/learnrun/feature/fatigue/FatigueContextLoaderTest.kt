package com.learnrun.feature.fatigue

import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.errorOrNull
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.fatigue.CheckInSummary
import com.learnrun.core.domain.fatigue.FatigueEvaluationRepository
import com.learnrun.core.domain.model.Experience
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.SensitiveReason
import com.learnrun.core.domain.port.Patch
import com.learnrun.core.domain.port.ProfilePatch
import com.learnrun.core.fixtures.fake.InMemoryProfileRepository
import com.learnrun.core.fixtures.fake.InMemoryRunRepository
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import com.learnrun.core.fixtures.fatigue.FatigueScenario
import com.learnrun.core.fixtures.fatigue.FatigueScenarios
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.UUID

class FatigueContextLoaderTest {
    private val clock = FatigueScenarios.clock()
    private val runs = InMemoryRunRepository(FatigueScenarios.OWNER, clock, SeededIdGenerator(FatigueScenarios.SEED))
    private val profiles = InMemoryProfileRepository(FatigueScenarios.OWNER, clock, SeededIdGenerator(FatigueScenarios.SEED))
    private val loader = FatigueContextLoader(runs, profiles)

    private fun id(n: Int) = Id(UUID.fromString("00000000-0000-4000-8000-%012d".format(n)))

    private suspend fun prepare(scenario: FatigueScenario) {
        assertTrue(runs.restore(scenario.run) is DomainResult.Success)
        profiles.patch(
            ProfilePatch(experience = Patch.Set(scenario.profile.experience), birthYear = Patch.Set(scenario.profile.birthYear)),
        )
    }

    @Test
    fun `이번 체크인·직전 체감 강도·직전 스테이지 통과·경험·생년을 읽어 고정한다`() =
        runTest {
            val scenario =
                FatigueScenarios.build("SENSITIVE") {
                    phase(minutes = 20.0, paceSecPerKm = 360.0, cadenceSpm = 170.0)
                    checkInPain = true
                    checkInFatigue = 4
                    experience = Experience.NEW
                    birthYear = 1986
                }
            prepare(scenario)
            // 하루 전 유지 달리기는 미통과, 2시간 전 인터벌은 체감 5. 직전 기록은 인터벌이고 직전 스테이지 달리기는 유지 달리기다.
            val stage = FatigueScenarios.earlierRun(scenario.run, id(1), hoursBefore = 24, perceivedExertion = 2, passed = false)
            val interval =
                FatigueScenarios.earlierRun(
                    scenario.run,
                    id(2),
                    hoursBefore = 2,
                    kind = RunKind.INTERVAL,
                    perceivedExertion = 5,
                    passed = true,
                )
            assertTrue(runs.restore(stage) is DomainResult.Success)
            assertTrue(runs.restore(interval) is DomainResult.Success)

            val context = loader.load(scenario.run.id).getOrNull()!!

            assertEquals(scenario.run.id, context.runId)
            assertEquals(RunKind.MAINTENANCE, context.runKind)
            assertEquals(scenario.run.startedAt, context.startedAt)
            assertEquals(Experience.NEW, context.experience)
            assertEquals(1986, context.birthYear)
            assertEquals(CheckInSummary(pain = true, fatigue = 4), context.checkIn)
            assertEquals(5, context.previousPerceivedExertion)
            assertEquals(false, context.previousStagePassed)
            assertEquals(SensitiveReason.entries.toSet(), context.sensitiveReasons)
        }

    @Test
    fun `직전 기록 값이 비어 있으면 민감 조건에서 뺀다`() =
        runTest {
            val scenario =
                FatigueScenarios.build("CALM") {
                    phase(minutes = 20.0, paceSecPerKm = 360.0, cadenceSpm = 170.0)
                    checkInPain = false
                    checkInFatigue = 2
                }
            prepare(scenario)
            val earlier = FatigueScenarios.earlierRun(scenario.run, id(3), hoursBefore = 24, perceivedExertion = null, passed = null)
            assertTrue(runs.restore(earlier) is DomainResult.Success)

            val context = loader.load(scenario.run.id).getOrNull()!!

            assertNull(context.previousPerceivedExertion)
            assertNull(context.previousStagePassed)
            assertTrue(context.sensitiveReasons.isEmpty())
        }

    @Test
    fun `이번 기록보다 뒤에 시작한 기록은 직전 기록으로 보지 않는다`() =
        runTest {
            val scenario = FatigueScenarios.build("FIRST") { phase(minutes = 20.0, paceSecPerKm = 360.0) }
            prepare(scenario)
            // 이번 기록보다 1시간 뒤.
            val later = FatigueScenarios.earlierRun(scenario.run, id(4), hoursBefore = -1, perceivedExertion = 5, passed = false)
            assertTrue(runs.restore(later) is DomainResult.Success)

            val context = loader.load(scenario.run.id).getOrNull()!!

            assertNull(context.previousPerceivedExertion)
            assertNull(context.previousStagePassed)
        }

    @Test
    fun `run이 없으면 RUN_NOT_FOUND다`() =
        runTest {
            val error = loader.load(id(9)).errorOrNull()

            assertEquals(DomainError.Conflict(FatigueEvaluationRepository.RUN_NOT_FOUND), error)
        }
}
