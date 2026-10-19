package com.learnrun.core.fixtures.fake

import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.common.errorOrNull
import com.learnrun.core.domain.model.GoalChangeStatus
import com.learnrun.core.domain.model.GoalChangeValue
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.consent.ConsentKind
import com.learnrun.core.domain.model.run.JudgementStatus
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.run.TrackingSupplementGroup
import com.learnrun.core.domain.port.CompletionOrigin
import com.learnrun.core.domain.port.GoalChangeInput
import com.learnrun.core.domain.port.Patch
import com.learnrun.core.domain.port.ProfilePatch
import com.learnrun.core.domain.port.RunCompleted
import com.learnrun.core.domain.port.StageDecision
import com.learnrun.core.domain.port.StartRequest
import com.learnrun.core.domain.port.TrackingResult
import com.learnrun.core.domain.port.TrackingSupplement
import com.learnrun.core.fixtures.SampleRunGenerator
import com.learnrun.core.fixtures.SampleScenario
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

@OptIn(ExperimentalCoroutinesApi::class)
class InMemoryRepositoriesTest {
    private val clock = FixedClock(Instant.parse("2026-10-21T03:00:00Z"), ZoneId.of("Asia/Seoul"))
    private val owner = Id(UUID.fromString("6f1c2a3b-4d5e-4f60-8a7b-9c0d1e2f3a4b"))
    private val repos =
        InMemoryRepositories(owner, clock, SeededIdGenerator(1), ConsentKind.entries.associateWith { "2026-10-01" })

    // FATIGUE 표본의 run을 시작 요청으로 다시 쓴다.
    private val sample: RunRecord =
        SampleRunGenerator
            .generate(SampleScenario.FATIGUE, 1, clock, owner)
            .runs
            .single { it.tracking.fatigueEvaluation != null }

    private fun startRequest(run: RunRecord) =
        StartRequest(
            runId = run.id,
            kind = run.kind,
            goalSnapshot = run.goalSnapshot,
            mode = run.mode,
            phonePosition = run.phonePosition,
            checkIn = null,
            autoPause = true,
            startedAt = run.startedAt,
            startSnapshot = run.start,
        )

    private fun DomainResult<*>.code(): String? =
        when (val error = errorOrNull()) {
            is DomainError.Validation -> error.code
            is DomainError.Conflict -> error.code
            else -> null
        }

    @Test
    fun `같은 runId 시작은 다시 저장하지 않는다`() =
        runTest {
            repos.run.start(startRequest(sample))
            assertEquals(InMemoryRunRepository.START_ALREADY_SAVED, repos.run.start(startRequest(sample)).code())
        }

    @Test
    fun `finish 뒤 완료 이벤트를 한 번 내고 진행 중이 아니면 다시 받지 않는다`() =
        runTest {
            val events = mutableListOf<RunCompleted>()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { repos.run.completedEvents.collect { events += it } }
            repos.run.start(startRequest(sample))

            repos.run.finish(sample.id, TrackingResult(sample.tracking), CompletionOrigin.WATCH_TRANSFER)
            val second = repos.run.finish(sample.id, TrackingResult(sample.tracking))

            assertEquals(listOf(RunCompleted(sample.id, CompletionOrigin.WATCH_TRANSFER)), events)
            assertEquals(ValidationCodes.NOT_ALLOWED, second.code())
        }

    @Test
    fun `supplementTracking은 종료된 run에 묶음별로 한 번만 받는다`() =
        runTest {
            repos.run.start(startRequest(sample))
            val fatigue = TrackingSupplement.Fatigue(sample.tracking.fatigueSignals, sample.tracking.fatigueEvaluation!!)
            assertEquals(ValidationCodes.NOT_ALLOWED, repos.run.supplementTracking(sample.id, fatigue).code())

            repos.run.finish(sample.id, TrackingResult(sample.tracking.copy(fatigueSignals = emptyList(), fatigueEvaluation = null)))
            assertTrue(repos.run.supplementTracking(sample.id, fatigue) is DomainResult.Success)
            val again = repos.run.supplementTracking(sample.id, fatigue.copy(fatigueSignals = emptyList()))

            assertEquals(ValidationCodes.SUPPLEMENT_ALREADY_APPLIED, again.code())
            val stored = repos.run.observe(sample.id).first()!!
            assertEquals(setOf(TrackingSupplementGroup.FATIGUE), stored.supplementedGroups)
            assertEquals(sample.tracking.fatigueSignals, stored.tracking.fatigueSignals)
        }

    @Test
    fun `판정은 runId 기준 한 번만 저장한다`() =
        runTest {
            repos.run.start(startRequest(sample))
            repos.run.finish(sample.id, TrackingResult(sample.tracking))

            repos.stage.finalizeJudgement(sample.id, StageDecision(sample.judgement, null))
            val failed = sample.judgement.copy(status = JudgementStatus.FAILED)
            repos.stage.finalizeJudgement(sample.id, StageDecision(failed, null))

            assertEquals(
                sample.judgement,
                repos.run
                    .observe(sample.id)
                    .first()!!
                    .judgement,
            )
        }

    @Test
    fun `같은 항목을 다시 예약하면 이전 예약을 취소한다`() =
        runTest {
            repos.profile.patch(ProfilePatch(weeklyFrequency = Patch.Set(3)))
            repos.profile.reserveChange(GoalChangeInput(GoalChangeValue.WeeklyFrequency(4)))
            repos.profile.reserveChange(GoalChangeInput(GoalChangeValue.WeeklyFrequency(5)))

            val statuses =
                repos.profile.goalChangeReservations.value
                    .map { it.status }
            assertEquals(listOf(GoalChangeStatus.CANCELLED, GoalChangeStatus.PENDING), statuses)
        }

    @Test
    fun `offline 철회는 기기 시각만 남기고 바로 철회로 본다`() =
        runTest {
            val record = (repos.consent.record(ConsentKind.AI_FEEDBACK, "2026-10-01") as DomainResult.Success).value
            repos.consent.online = false

            val withdrawn = (repos.consent.withdraw(record.id) as DomainResult.Success).value

            assertNull(withdrawn.withdrawnAt)
            assertNotNull(withdrawn.withdrawalObservedAt)
            assertNull(repos.consent.snapshotAtStart().aiConsentId)
        }
}
