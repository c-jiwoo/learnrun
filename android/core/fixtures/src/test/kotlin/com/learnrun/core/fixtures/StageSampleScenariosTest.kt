package com.learnrun.core.fixtures

import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.common.errorOrNull
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.stage.LadderCalculator
import com.learnrun.core.domain.stage.WeekCalendar
import com.learnrun.core.domain.stage.model.RunSlotKind
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.InMemoryRepositories
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

class StageSampleScenariosTest {
    private val clock = FixedClock(Instant.parse("2026-10-19T00:00:00Z"), ZoneId.of("Asia/Seoul"))
    private val owner = Id(UUID.fromString("6f1c2a3b-4d5e-4f60-8a7b-9c0d1e2f3a4b"))

    private fun fresh(
        seed: Long = 42,
        userId: Id = owner,
    ): SampleBundle = SampleRunGenerator.generate(SampleScenario.STAGE_WEEK_3X_FRESH, seed, clock, userId)

    @Test
    fun `새 주 샘플은 실제 사다리의 5단계와 이번 주 0회 안내를 담는다`() {
        val bundle = fresh()
        assertTrue(bundle.validate() is DomainResult.Success)
        val state = requireNotNull(bundle.stageState)
        val ladder = bundle.stageLadders.single()
        val guide = bundle.weeklyRunGuides.single()
        val step = requireNotNull(LadderCalculator().stepAt(ladder, 5))

        assertEquals(5, state.currentStageNumber)
        assertEquals(ladder.id, state.ladderId)
        assertEquals(ladder.id, bundle.ladderReservations.single().appliedLadderId)
        assertEquals(step.maintenanceGoal, state.maintenanceGoal)
        assertEquals(step.challengeGoal, state.challengeGoal)
        assertEquals(step.paceRange, state.targetPace)
        assertEquals(3, bundle.profile.weeklyFrequency)
        assertEquals(WeekCalendar.weekOf(clock.now(), clock.zoneId()), guide.weekStart)
        assertEquals(guide.weekStart, state.belongingWeek)
        assertEquals(3, guide.weeklyFrequency)
        assertEquals(0, guide.completedRuns)
        assertEquals(0, state.weeklyCompletedRuns)
        assertEquals(listOf(RunSlotKind.MAINTENANCE, RunSlotKind.MAINTENANCE, RunSlotKind.CHALLENGE), guide.slotKinds)
        assertTrue(bundle.runs.all { it.kind == RunKind.ASSESSMENT })
        assertTrue(bundle.runs.none { it.judgement.stageRunRecognized == true })
        assertEquals(bundle.generatedIds().size, bundle.generatedIds().toSet().size)
        assertEquals(1, bundle.generatedIds().count { it == ladder.id })
    }

    @Test
    fun `새 시나리오도 seed와 소유자에 따라 결정적으로 생성된다`() {
        val bundle = fresh()
        assertEquals(bundle, fresh())
        assertTrue(bundle.generatedIds().intersect(fresh(seed = 43).generatedIds().toSet()).isEmpty())
        val otherOwner = Id(UUID.fromString("7f1c2a3b-4d5e-4f60-8a7b-9c0d1e2f3a4b"))
        val other = fresh(userId = otherOwner)
        assertNotEquals(bundle.stageLadders.single().id, other.stageLadders.single().id)
        assertEquals(otherOwner, other.stageLadders.single().userId)
        assertEquals(otherOwner, other.weeklyRunGuides.single().userId)
        assertTrue(other.validate() is DomainResult.Success)
    }

    @Test
    fun `추가한 사다리와 안내도 모델 소유자 참조와 중복 검증을 받는다`() {
        val bundle = fresh()
        val ladder = bundle.stageLadders.single()
        val guide = bundle.weeklyRunGuides.single()
        val invalid =
            listOf(
                bundle.copy(stageLadders = listOf(ladder.copy(userId = Id(UUID.randomUUID())))),
                bundle.copy(weeklyRunGuides = listOf(guide.copy(userId = Id(UUID.randomUUID())))),
                bundle.copy(stageLadders = listOf(ladder.copy(maxStageNumber = 0))),
                bundle.copy(stageLadders = listOf(ladder.copy(ladderReservationId = owner))),
                bundle.copy(weeklyRunGuides = listOf(guide.copy(weeklyFrequency = 1))),
                bundle.copy(weeklyRunGuides = listOf(guide.copy(recognizedRunIds = setOf(bundle.runs.single().id)))),
                bundle.copy(weeklyRunGuides = listOf(guide, guide)),
            )
        invalid.forEach { assertTrue(it.validate() is DomainResult.Failure, "$it") }
        val duplicate = bundle.copy(stageLadders = listOf(ladder, ladder)).validate().errorOrNull()
        assertEquals(DomainError.Validation(ValidationCodes.DUPLICATE, "generatedIds"), duplicate)
    }

    @Test
    fun `seedInto는 실제 사다리와 0대3 안내를 InMemory 저장소에 넣는다`() =
        runTest {
            val bundle = fresh()
            val repos = InMemoryRepositories(owner, clock, SeededIdGenerator(7), bundle.consentVersions)
            val result = bundle.seedInto(repos.asSampleRepositories()).getOrNull()!!
            assertTrue(result.skipped.isEmpty())
            assertEquals(bundle.stageState, repos.stage.observe().first())
            assertEquals(bundle.stageLadders, repos.stage.stageLadders.value)
            assertEquals(bundle.weeklyRunGuides, repos.stage.weeklyRunGuides.value)
        }

    @Test
    fun `기반 writer가 없으면 사다리와 안내를 건너뛴 항목으로 남긴다`() =
        runTest {
            val bundle = fresh()
            val repos = InMemoryRepositories(owner, clock, SeededIdGenerator(7), bundle.consentVersions)
            val result = bundle.seedInto(repos.asSampleRepositories().copy(foundation = null)).getOrNull()!!
            assertTrue("stageLadders" in result.skipped)
            assertTrue("weeklyRunGuides" in result.skipped)
            assertTrue(
                repos.stage.stageLadders.value
                    .isEmpty(),
            )
            assertTrue(
                repos.stage.weeklyRunGuides.value
                    .isEmpty(),
            )
        }
}
