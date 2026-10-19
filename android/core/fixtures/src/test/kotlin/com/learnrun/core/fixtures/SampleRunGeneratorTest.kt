package com.learnrun.core.fixtures

import com.learnrun.core.domain.coach.CoachChannel
import com.learnrun.core.domain.coach.CoachRulesParser
import com.learnrun.core.domain.coach.DefaultCoachPhraseRuleChecker
import com.learnrun.core.domain.coach.RuleSeverity
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.RunCalendar
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.consent.ConsentKind
import com.learnrun.core.domain.model.consent.ConsentState
import com.learnrun.core.domain.model.consent.ConsentStatus
import com.learnrun.core.domain.model.run.IntervalExcludedReason
import com.learnrun.core.domain.model.run.JudgementStatus
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.run.SyncState
import com.learnrun.core.domain.model.run.TrackSegmentKind
import com.learnrun.core.domain.model.run.TrackingEndReason
import com.learnrun.core.domain.model.run.WeightSource
import com.learnrun.core.domain.model.stage.LadderReplacementReason
import com.learnrun.core.domain.model.stage.MeasurementType
import com.learnrun.core.domain.port.CompletionOrigin
import com.learnrun.core.domain.port.RunCompleted
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.InMemoryRepositories
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import java.io.File
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

@OptIn(ExperimentalCoroutinesApi::class)
class SampleRunGeneratorTest {
    private val seoul = ZoneId.of("Asia/Seoul")

    // 2026-10-21(수) 12:00 KST
    private val clock = FixedClock(Instant.parse("2026-10-21T03:00:00Z"), seoul)
    private val owner = Id(UUID.fromString("6f1c2a3b-4d5e-4f60-8a7b-9c0d1e2f3a4b"))

    private fun generate(
        scenario: SampleScenario,
        seed: Long = 42,
        clock: FixedClock = this.clock,
    ) = SampleRunGenerator.generate(scenario, seed, clock, owner)

    private fun SampleBundle.single(kind: RunKind): RunRecord = runs.single { it.kind == kind }

    private fun <T : Any> notNull(value: T?): T {
        assertNotNull(value)
        return value!!
    }

    @Nested
    inner class Determinism {
        @ParameterizedTest
        @EnumSource(SampleScenario::class)
        fun `같은 seed·clock·owner면 같은 bundle이다`(scenario: SampleScenario) {
            assertEquals(generate(scenario), generate(scenario))
        }

        @Test
        fun `seed가 다르면 id와 수치가 달라진다`() {
            val a = generate(SampleScenario.MAINTENANCE, seed = 42)
            val b = generate(SampleScenario.MAINTENANCE, seed = 43)
            assertTrue(a.generatedIds().intersect(b.generatedIds().toSet()).isEmpty())
            assertNotEquals(
                a.single(RunKind.MAINTENANCE).tracking.distanceMeters,
                b.single(RunKind.MAINTENANCE).tracking.distanceMeters,
            )
        }

        @Test
        fun `시나리오끼리 id가 겹치지 않는다`() {
            val seen = mutableMapOf<Id, SampleScenario>()
            SampleScenario.entries.forEach { scenario ->
                generate(scenario).generatedIds().forEach { id ->
                    val previous = seen.put(id, scenario)
                    assertNull(previous, "$id 가 $previous 와 $scenario 에 같이 있다")
                }
            }
        }

        @ParameterizedTest
        @EnumSource(SampleScenario::class)
        fun `모든 시각은 clock 현재 시각보다 앞이다`(scenario: SampleScenario) {
            val bundle = generate(scenario)
            bundle.runs.forEach { run ->
                assertFalse(run.startedAt.isAfter(clock.now()), "${run.id} startedAt")
                run.endedAt?.let { assertFalse(it.isAfter(clock.now()), "${run.id} endedAt") }
            }
            bundle.consents.forEach { assertFalse(it.agreedAt.isAfter(clock.now())) }
        }
    }

    @Nested
    inner class Validation {
        private val rules = CoachRulesParser.parse(File("../../../shared/coach/coach-rules.json").readText())
        private val checker = DefaultCoachPhraseRuleChecker()

        @ParameterizedTest
        @EnumSource(SampleScenario::class)
        fun `모든 bundle이 data-model 1·1·0 검증을 통과한다`(scenario: SampleScenario) {
            val result = generate(scenario).validate()
            assertTrue(result is DomainResult.Success, "$scenario: $result")
        }

        @Test
        fun `규칙을 어긴 bundle은 검증에서 걸린다`() {
            val bundle = generate(SampleScenario.MAINTENANCE)
            val run = bundle.single(RunKind.MAINTENANCE)
            val brokenModel = bundle.copy(runs = bundle.runs.map { if (it == run) it.copy(phonePosition = null) else it })
            val brokenReference =
                bundle.copy(
                    runs =
                        bundle.runs.map {
                            if (it ==
                                run
                            ) {
                                it.copy(start = it.start.copy(aiConsentId = owner))
                            } else {
                                it
                            }
                        },
                )
            assertTrue(brokenModel.validate() is DomainResult.Failure)
            assertTrue(brokenReference.validate() is DomainResult.Failure)
        }

        @ParameterizedTest
        @EnumSource(SampleScenario::class)
        fun `다른 시간대 기기에서 만들어도 검증을 통과한다`(scenario: SampleScenario) {
            val la = FixedClock(Instant.parse("2026-03-08T18:00:00Z"), ZoneId.of("America/Los_Angeles"))
            val result = generate(scenario, clock = la).validate()
            assertTrue(result is DomainResult.Success, "$scenario: $result")
        }

        @ParameterizedTest
        @EnumSource(SampleScenario::class)
        fun `음성 기록은 코치 규칙 오류가 없다`(scenario: SampleScenario) {
            generate(scenario).runs.flatMap { it.tracking.voiceLogs }.forEach { log ->
                val errors = checker.check(log.text, CoachChannel.VOICE, rules).filter { it.severity == RuleSeverity.ERROR }
                assertTrue(errors.isEmpty(), "${log.text}: $errors")
            }
        }
    }

    @Nested
    inner class Assessment {
        @Test
        fun `FIRST_VALID는 첫 stage를 만들고 RECORD 축 예상 기록을 남긴다`() {
            val bundle = generate(SampleScenario.FIRST_VALID)
            val run = bundle.single(RunKind.ASSESSMENT)
            val measurement = bundle.measurements.single()
            assertNull(run.goalSnapshot.goal)
            assertNull(run.tracking.completed)
            assertEquals(Axis.RECORD, measurement.axis)
            assertTrue(measurement.valid)
            assertNotNull(measurement.estimatedTargetTimeMs)
            assertEquals(measurement.perceivedExertion, run.report?.perceivedExertion)
            assertEquals(measurement.id, bundle.stageState?.assessmentId)
            assertEquals(JudgementStatus.NOT_APPLICABLE, run.judgement.status)
        }

        @Test
        fun `INVALID_ASSESSMENT는 stage가 없고 체감이 null이다`() {
            val bundle = generate(SampleScenario.INVALID_ASSESSMENT)
            val measurement = bundle.measurements.single()
            assertFalse(measurement.valid)
            assertNull(measurement.perceivedExertion)
            assertNotNull(measurement.invalidReason)
            assertNull(measurement.estimatedTargetTimeMs)
            assertNull(bundle.stageState)
            assertTrue(bundle.ladderReservations.isEmpty())
            assertNull(bundle.single(RunKind.ASSESSMENT).report?.perceivedExertion)
        }
    }

    @Nested
    inner class StageRuns {
        @Test
        fun `MAINTENANCE는 1·1·0 tracking·report 값을 채운다`() {
            val run = generate(SampleScenario.MAINTENANCE).single(RunKind.MAINTENANCE)
            assertEquals(true, run.tracking.completed)
            assertNotNull(run.tracking.goalCompletedAt)
            assertTrue(run.tracking.segments.isNotEmpty())
            assertNotNull(run.report?.splitPaceCv)
            assertNotNull(run.report?.improvement)
            assertEquals(JudgementStatus.PASSED, run.judgement.status)
            assertEquals(true, run.judgement.stageRunRecognized)
        }

        @Test
        fun `CHALLENGE_PASS는 승급을 한 번 반영한다`() {
            val bundle = generate(SampleScenario.CHALLENGE_PASS)
            val run = bundle.single(RunKind.CHALLENGE)
            assertTrue(run.judgement.promotionApplied)
            assertEquals(run.start.challengeStageNumber, bundle.stageState?.currentStageNumber)
            assertEquals(1, bundle.runs.count { it.judgement.promotionApplied })
        }

        @Test
        fun `CHALLENGE_FAIL은 승급하지 않는다`() {
            val bundle = generate(SampleScenario.CHALLENGE_FAIL)
            val run = bundle.single(RunKind.CHALLENGE)
            assertEquals(JudgementStatus.FAILED, run.judgement.status)
            assertFalse(run.judgement.promotionApplied)
            assertEquals(false, run.tracking.completed)
            assertEquals(run.start.currentStageNumber, bundle.stageState?.currentStageNumber)
        }
    }

    @Nested
    inner class IntervalFatigue {
        @Test
        fun `INTERVAL은 요약·조정 내역·멈춤 제외 구간을 채운다`() {
            val run = generate(SampleScenario.INTERVAL).single(RunKind.INTERVAL)
            val summary = notNull(run.tracking.intervalSummary)
            assertTrue(summary.adjustments.isNotEmpty())
            assertEquals(summary.adjustments.size, summary.adjustmentCount)
            val signalIds = run.tracking.fatigueSignals.map { it.id }
            summary.adjustments.forEach { assertTrue(it.signalId in signalIds) }
            assertTrue(run.tracking.segments.any { it.kind == TrackSegmentKind.STOPPED_EXCLUDED })
            assertTrue(
                run.tracking.intervals
                    .orEmpty()
                    .any { it.excludedReason == IntervalExcludedReason.STOPPED_EXCLUDED },
            )
            assertNotNull(run.tracking.fatigueEvaluation)
            assertNull(run.report?.inRangeTimeRatio)
        }

        @Test
        fun `FATIGUE는 피로 신호와 판정 요약을 남긴다`() {
            val run = generate(SampleScenario.FATIGUE).single(RunKind.MAINTENANCE)
            assertTrue(run.tracking.fatigueSignals.isNotEmpty())
            assertEquals(true, run.tracking.fatigueEvaluation?.evaluated)
        }

        @Test
        fun `HIGH_HEART_RATE는 안전 문구만 쓴다`() {
            val run = generate(SampleScenario.HIGH_HEART_RATE).single(RunKind.MAINTENANCE)
            assertNotNull(run.tracking.heartRateSamples)
            val signalIds = run.tracking.fatigueSignals.map { it.id }
            val logs = run.tracking.voiceLogs
            assertTrue(logs.isNotEmpty())
            logs.forEach {
                assertEquals("멈추고 쉬어요", it.text)
                assertTrue(it.triggerSignalId in signalIds)
            }
            assertNotNull(run.tracking.fatigueEvaluation?.hrLimitBpm)
        }
    }

    @Nested
    inner class Device {
        @Test
        fun `WATCH_ONLY는 휴대폰 위치 없이 심박과 신호 끊김을 남긴다`() {
            val run = generate(SampleScenario.WATCH_ONLY).single(RunKind.MAINTENANCE)
            assertEquals(RunMode.WATCH, run.mode)
            assertNull(run.phonePosition)
            assertNotNull(run.tracking.heartRateSamples)
            assertTrue(run.tracking.segments.any { it.kind == TrackSegmentKind.SIGNAL_LOST })
        }

        @Test
        fun `NO_CADENCE는 케이던스를 비우고 판정에 쓰지 않는다`() {
            val run = generate(SampleScenario.NO_CADENCE).single(RunKind.MAINTENANCE)
            assertTrue(run.tracking.cadenceSamples.isEmpty())
            assertNull(run.tracking.stepCount)
            assertEquals(false, run.tracking.cadenceValid)
        }

        @Test
        fun `PERMISSION_REVOKED는 종료 사유와 앱 공백 구간을 남긴다`() {
            val run = generate(SampleScenario.PERMISSION_REVOKED).single(RunKind.MAINTENANCE)
            assertEquals(TrackingEndReason.PERMISSION_REVOKED, run.tracking.trackingEndReason)
            assertTrue(run.tracking.segments.any { it.kind == TrackSegmentKind.APP_GAP })
            assertEquals(false, run.tracking.completed)
        }
    }

    @Nested
    inner class CalendarWeightTarget {
        @Test
        fun `NO_WEIGHT는 기본 체중과 출처를 함께 남긴다`() {
            val bundle = generate(SampleScenario.NO_WEIGHT)
            assertNull(bundle.profile.currentWeightKg)
            val run = bundle.single(RunKind.MAINTENANCE)
            assertEquals(WeightSource.DEFAULT, run.start.weightSource)
            assertEquals(65.0, run.start.weightKg)
            assertEquals(WeightSource.DEFAULT, run.report?.calories?.weightSource)
        }

        @Test
        fun `TARGET_DISTANCE_REACHED는 실측 기록을 남긴다`() {
            val run = generate(SampleScenario.TARGET_DISTANCE_REACHED).single(RunKind.MAINTENANCE)
            val measurement = notNull(run.report?.targetDistanceMeasurement)
            assertEquals(run.tracking.goalCompletedAt, measurement.reachedAt)
            assertTrue(measurement.movingMs < run.tracking.movingMs)
        }

        @Test
        fun `TARGET_DISTANCE_INCOMPLETE는 실측이 없고 측정 예상 기록만 있다`() {
            val bundle = generate(SampleScenario.TARGET_DISTANCE_INCOMPLETE)
            val run = bundle.single(RunKind.MAINTENANCE)
            assertNull(run.report?.targetDistanceMeasurement)
            assertEquals(false, run.tracking.completed)
            assertNotNull(bundle.measurements.single().estimatedTargetTimeMs)
        }

        @Test
        fun `WEEK_BOUNDARY는 일요일 밤 시작 run을 지난주에 둔다`() {
            val bundle = generate(SampleScenario.WEEK_BOUNDARY)
            val sundayRun = bundle.runs.single { it.start.localDate.dayOfWeek == DayOfWeek.SUNDAY }
            val endDate = RunCalendar.localDateOf(sundayRun.endedAt!!, sundayRun.start.zoneId)
            assertEquals(DayOfWeek.MONDAY, endDate.dayOfWeek)
            assertNotEquals(RunCalendar.belongingWeekOf(endDate), sundayRun.start.belongingWeek)
            assertEquals(RunCalendar.belongingWeekOf(endDate), bundle.stageState?.belongingWeek)
            assertTrue(bundle.goalChangeReservations.isNotEmpty())
        }

        @Test
        fun `TIMEZONE_CHANGED는 시작 당시 시간대 날짜를 유지한다`() {
            val run = generate(SampleScenario.TIMEZONE_CHANGED).single(RunKind.MAINTENANCE)
            assertNotEquals(seoul, run.start.zoneId)
            assertNotEquals(RunCalendar.localDateOf(run.startedAt, seoul), run.start.localDate)
        }

        @Test
        fun `LADDER_REPLACED는 이전 run의 사다리를 바꾸지 않는다`() {
            val bundle = generate(SampleScenario.LADDER_REPLACED)
            val history = bundle.ladderReplacements.single()
            assertEquals(LadderReplacementReason.REASSESSMENT, history.reason)
            assertEquals(history.newLadderId, bundle.stageState?.ladderId)
            val reassessment = bundle.measurements.single { it.type == MeasurementType.REASSESSMENT }
            assertEquals(reassessment.runId, history.referenceRunId)
            val stageRuns = bundle.runs.filter { it.kind.isStageRun }.sortedBy { it.startedAt }
            assertEquals(history.previousLadderId, stageRuns.first().start.ladderId)
            assertEquals(history.newLadderId, stageRuns.last().start.ladderId)
        }
    }

    @Nested
    inner class SyncConsent {
        @Test
        fun `OFFLINE_PENDING은 미반영 run과 진행 중 run을 담는다`() {
            val bundle = generate(SampleScenario.OFFLINE_PENDING)
            assertTrue(bundle.runs.none { it.syncState == SyncState.SYNCED })
            assertTrue(bundle.runs.any { it.inProgress })
            assertTrue(bundle.runs.any { !it.inProgress })
        }

        @Test
        fun `DUPLICATE_MUTATION은 같은 mutationId로 같은 body와 다른 body를 준다`() {
            val bundle = generate(SampleScenario.DUPLICATE_MUTATION)
            val replays = bundle.mutationReplays
            assertEquals(1, replays.map { it.mutationId }.toSet().size)
            assertEquals(bundle.runs.single { it.kind.isStageRun }, replays.single { it.sameBody }.run)
            assertNotEquals(bundle.runs.single { it.kind.isStageRun }, replays.single { !it.sameBody }.run)
        }

        @Test
        fun `SAME_TIME_DIFFERENT_IDS는 시작 시각만 같다`() {
            val runs = generate(SampleScenario.SAME_TIME_DIFFERENT_IDS).runs.filter { it.kind.isStageRun }
            assertEquals(2, runs.size)
            assertEquals(runs[0].startedAt, runs[1].startedAt)
            assertNotEquals(runs[0].id, runs[1].id)
        }

        private fun effective(bundle: SampleBundle) = ConsentState.from(bundle.consents, bundle.consentVersions)

        @Test
        fun `CONSENT_WITHDRAWN은 철회 뒤 run에 AI 동의 참조가 없다`() {
            val bundle = generate(SampleScenario.CONSENT_WITHDRAWN)
            val ai = bundle.consents.single { it.kind == ConsentKind.AI_FEEDBACK }
            val withdrawnAt = notNull(ai.withdrawnAt)
            assertEquals(ConsentStatus.WITHDRAWN, effective(bundle).of(ConsentKind.AI_FEEDBACK).status)
            val stageRuns = bundle.runs.filter { it.kind.isStageRun }
            assertTrue(stageRuns.any { it.startedAt.isBefore(withdrawnAt) && it.start.aiConsentId == ai.id })
            assertTrue(stageRuns.any { it.startedAt.isAfter(withdrawnAt) && it.start.aiConsentId == null })
        }

        @Test
        fun `CONSENT_VERSION_CHANGED는 재동의 필요 상태다`() {
            val bundle = generate(SampleScenario.CONSENT_VERSION_CHANGED)
            assertEquals(ConsentStatus.RECONSENT_REQUIRED, effective(bundle).of(ConsentKind.AI_FEEDBACK).status)
            assertTrue(bundle.runs.any { it.kind.isStageRun && it.start.aiConsentId == null })
        }

        @Test
        fun `RECONSENTED는 새 id로 다시 동의하고 이전 run 참조는 그대로다`() {
            val bundle = generate(SampleScenario.RECONSENTED)
            val aiRecords = bundle.consents.filter { it.kind == ConsentKind.AI_FEEDBACK }.sortedBy { it.agreedAt }
            assertEquals(2, aiRecords.size)
            val state = effective(bundle).of(ConsentKind.AI_FEEDBACK)
            assertEquals(ConsentStatus.GRANTED, state.status)
            assertEquals(aiRecords.last().id, state.consentId)
            val stageRuns = bundle.runs.filter { it.kind.isStageRun }.sortedBy { it.startedAt }
            assertEquals(aiRecords.first().id, stageRuns.first().start.aiConsentId)
            assertEquals(aiRecords.last().id, stageRuns.last().start.aiConsentId)
        }
    }

    @Nested
    inner class SeedInto {
        private fun repositories(bundle: SampleBundle) =
            InMemoryRepositories(
                owner = owner,
                clock = clock,
                idGenerator = SeededIdGenerator(7),
                consentVersions = bundle.consentVersions,
            )

        @ParameterizedTest
        @EnumSource(SampleScenario::class)
        fun `InMemory repository에 넣으면 bundle과 같은 값이 나온다`(scenario: SampleScenario) =
            runTest {
                val bundle = generate(scenario)
                val repos = repositories(bundle)
                val events = mutableListOf<RunCompleted>()
                backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { repos.run.completedEvents.collect { events += it } }

                val result = bundle.seedInto(repos.asSampleRepositories())

                assertTrue(result is DomainResult.Success, "$scenario: $result")
                assertTrue(result.getOrNull()!!.skipped.isEmpty())
                bundle.runs.forEach { expected ->
                    val stored = notNull(repos.run.observe(expected.id).first())
                    assertEquals(expected.copy(syncState = SyncState.PENDING), stored.copy(syncState = SyncState.PENDING))
                }
                assertEquals(bundle.stageState, repos.stage.observe().first())
                assertEquals(bundle.ladderReservations, repos.stage.observeReservations().first())
                assertEquals(bundle.consents, repos.consent.records())
                assertEquals(bundle.profile, repos.profile.observe().first())

                val finished = bundle.runs.filterNot { it.inProgress }
                assertEquals(finished.map { it.id }.toSet(), events.map { it.runId }.toSet())
                assertEquals(finished.size, events.size)
                events.forEach { event ->
                    val run = finished.single { it.id == event.runId }
                    val origin = if (run.mode == RunMode.WATCH) CompletionOrigin.WATCH_TRANSFER else CompletionOrigin.LOCAL_FINISH
                    assertEquals(origin, event.origin)
                }
            }

        @Test
        fun `기반 상태 writer가 없으면 port로 넣고 동의 id를 바꿔 run 참조를 맞춘다`() =
            runTest {
                val bundle = generate(SampleScenario.CONSENT_WITHDRAWN)
                val repos = repositories(bundle)

                val result = bundle.seedInto(repos.asSampleRepositories().copy(foundation = null)).getOrNull()!!

                assertTrue(result.skipped.isNotEmpty())
                val records = repos.consent.records()
                assertEquals(bundle.consents.size, records.size)
                bundle.runs.forEach { expected ->
                    val stored = repos.run.observe(expected.id).first()!!
                    val expectedAi = expected.start.aiConsentId?.let { result.consentIds.getValue(it) }
                    assertEquals(expectedAi, stored.start.aiConsentId)
                    expectedAi?.let { id -> assertTrue(records.any { it.id == id }) }
                    assertTrue(stored.validate() is DomainResult.Success)
                }
            }
    }
}
