package com.learnrun.core.data.repository

import com.learnrun.core.data.db.RunFixtures
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.run.CadenceSample
import com.learnrun.core.domain.model.run.CadenceSource
import com.learnrun.core.domain.model.run.FatigueEvaluation
import com.learnrun.core.domain.model.run.FatigueSignal
import com.learnrun.core.domain.model.run.FatigueSignalKind
import com.learnrun.core.domain.model.run.GapSource
import com.learnrun.core.domain.model.run.HeartRateSample
import com.learnrun.core.domain.model.run.HeartRateSource
import com.learnrun.core.domain.model.run.Interval
import com.learnrun.core.domain.model.run.IntervalKind
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.run.Split
import com.learnrun.core.domain.model.run.TrackingSupplementGroup
import com.learnrun.core.domain.port.TrackingPatch
import com.learnrun.core.domain.port.TrackingSupplement
import com.learnrun.core.domain.watch.CadenceReading
import com.learnrun.core.domain.watch.WatchCadenceMerge
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.UUID

// T045
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RunTrackingSupplementTest {
    private val clock = FixedClock(RunFixtures.START, RunFixtures.SEOUL)
    private val ids = SeededIdGenerator(45)
    private lateinit var account: TestAccount
    private lateinit var repository: RunRepositoryImpl
    private val runId = RepositoryFixtures.WATCH_RUN_ID

    private val gap =
        TrackingSupplement.Gap(
            gapSplits = listOf(Split(0, 1000.0, 370_000, 370.0), Split(1, 1000.0, 380_000, 380.0), Split(2, 1000.0, 381_000, 381.0)),
            gapSource = GapSource.DEM,
        )

    private val fatigue =
        TrackingSupplement.Fatigue(
            fatigueSignals =
                listOf(
                    FatigueSignal(
                        id = Id(UUID.fromString("eeeeeeee-eeee-4eee-8eee-000000000001")),
                        kind = FatigueSignalKind.DRIFT,
                        startedAt = RunFixtures.START.plusSeconds(600),
                        endedAt = RunFixtures.START.plusSeconds(900),
                        causes = listOf("PACE_DROP"),
                        evidence = mapOf("dropPct" to 6.5),
                        sensitive = false,
                        spoken = false,
                        ruleVersion = "008-1",
                    ),
                ),
            fatigueEvaluation =
                FatigueEvaluation(
                    ruleVersion = "008-1",
                    evaluated = true,
                    notEvaluatedReason = null,
                    sensitive = false,
                    sensitiveReasons = emptySet(),
                    cadenceAvailable = false,
                    gapAvailable = true,
                    hrLimitBpm = null,
                    hrLimitSource = null,
                    decouplingPct = null,
                    driftDetected = true,
                    overloadTotalMs = null,
                    liveEvaluated = false,
                    evaluatedAt = RunFixtures.START.plusSeconds(1300),
                ),
        )

    @Before
    fun setUp() {
        account = TestAccount.open()
        val outbox = OutboxWriter(ids)
        repository = RunRepositoryImpl(account.databases, outbox, clock, ids, RunCompletionNotifier(), account.consents(outbox, clock, ids))
    }

    @After
    fun tearDown() = account.close()

    private suspend fun startRun() {
        repository.start(RepositoryFixtures.maintenanceStart(runId = runId))
    }

    private suspend fun finishedRun(withReport: Boolean = true) {
        startRun()
        repository.finish(runId, RepositoryFixtures.finished())
        if (withReport) repository.supplementReport(runId, RepositoryFixtures.report())
    }

    private suspend fun stored(): RunRecord = repository.observe(runId).first()!!

    @Test
    fun `심박 요약 갱신은 다른 tracking과 판정 값은 유지하고 outbox에 반영한다`() =
        runTest {
            finishedRun()
            repository.supplementTracking(runId, fatigue)
            val before = stored()
            val current = before.tracking.fatigueEvaluation!!
            // 비심박 값을 바꿔 넘겨도 저장소는 심박 항목만 고른다.
            val patch =
                current.copy(
                    decouplingPct = 12.0,
                    overloadTotalMs = 120_000,
                    liveEvaluated = !current.liveEvaluated,
                    evaluatedAt = current.evaluatedAt.plusSeconds(10),
                )
            assertEquals(
                DomainResult.Success(Unit),
                repository.updateFatigueHeartRate(runId, before.tracking.heartRateSamples.orEmpty(), patch),
            )
            val after = stored()
            assertEquals(
                before.tracking.copy(fatigueEvaluation = current.copy(decouplingPct = 12.0, overloadTotalMs = 120_000)),
                after.tracking,
            )
            assertEquals(before.report, after.report)
            assertEquals(before.judgement, after.judgement)
            assertTrue(account.outbox().any { it.section == "tracking" && it.payload.contains("\"decouplingPct\":12.0") })
            val wrongSamples = listOf(HeartRateSample(0, RunFixtures.START, 140, true, HeartRateSource.WATCH_RETRY))
            val outboxSize = account.outbox().size
            assertEquals(
                DomainResult.Failure(DomainError.Conflict("HR_SAMPLES_CHANGED")),
                repository.updateFatigueHeartRate(runId, wrongSamples, patch),
            )
            assertEquals(after.tracking, stored().tracking)
            assertEquals(outboxSize, account.outbox().size)
        }

    @Test
    fun driftReplacementAndRemovalAreAtomicWithSummaryAndPreserveLiveSignals() =
        runTest {
            finishedRun()
            val drift = fatigue.fatigueSignals.single()
            val live =
                drift.copy(
                    id = Id(UUID.fromString("eeeeeeee-eeee-4eee-8eee-000000000002")),
                    kind = FatigueSignalKind.OVERLOAD,
                    spoken = true,
                )
            repository.supplementTracking(runId, fatigue.copy(fatigueSignals = listOf(live, drift)))
            val before = stored()
            val replacement = drift.copy(evidence = mapOf("decouplingPct" to 12.0))
            assertEquals(
                DomainResult.Success(Unit),
                repository.updateFatigueHeartRate(
                    runId,
                    before.tracking.heartRateSamples.orEmpty(),
                    fatigue.fatigueEvaluation,
                    listOf(replacement),
                ),
            )
            assertEquals(listOf(live, replacement), stored().tracking.fatigueSignals)
            assertEquals(
                DomainResult.Success(Unit),
                repository.updateFatigueHeartRate(
                    runId,
                    before.tracking.heartRateSamples.orEmpty(),
                    fatigue.fatigueEvaluation.copy(driftDetected = false),
                    emptyList(),
                ),
            )
            assertEquals(listOf(live), stored().tracking.fatigueSignals)
            assertEquals(false, stored().tracking.fatigueEvaluation!!.driftDetected)
        }

    @Test
    fun `진행 중 신호 저장은 최신 진행 수치를 유지하고 같은 id를 갱신하며 outbox를 만든다`() =
        runTest {
            startRun()
            repository.appendTracking(
                runId,
                TrackingPatch(610_000, 605_000, 605_000, true, 1_600.0, 378.0, 1_700),
            )
            val before = stored().tracking
            val signal = fatigue.fatigueSignals.single().copy(endedAt = null)
            assertEquals(DomainResult.Success(Unit), repository.appendFatigueSignals(runId, listOf(signal)))
            val spoken = signal.copy(spoken = true)
            assertEquals(DomainResult.Success(Unit), repository.appendFatigueSignals(runId, listOf(spoken)))

            val after = stored().tracking
            assertEquals(listOf(spoken), after.fatigueSignals)
            assertEquals(before, after.copy(fatigueSignals = before.fatigueSignals))
            assertTrue(account.outbox().any { it.section == "tracking" && it.payload.contains("\"spoken\":true") })
        }

    @Test
    fun `종료된 기록은 진행 중 신호 저장을 거절한다`() =
        runTest {
            finishedRun()
            val before = stored().tracking
            val result = repository.appendFatigueSignals(runId, fatigue.fatigueSignals)

            assertTrue(result is DomainResult.Failure)
            assertEquals(DomainError.Validation(ValidationCodes.NOT_ALLOWED, "tracking.endedAt"), (result as DomainResult.Failure).error)
            assertEquals(before, stored().tracking)
        }

    @Test
    fun `종료 뒤 Gap 보충은 gapSplits와 report gapSource를 한 번 저장하고 outbox를 같이 만든다`() =
        runTest {
            finishedRun()

            assertEquals(DomainResult.Success(Unit), repository.supplementTracking(runId, gap))

            val run = stored()
            assertEquals(gap.gapSplits, run.tracking.gapSplits)
            assertEquals(GapSource.DEM, run.report!!.gapSource)
            assertEquals(setOf(TrackingSupplementGroup.GAP), run.supplementedGroups)
            // gapSplits는 tracking 영역, gapSource는 report 영역으로 보낸다.
            val rows = account.outbox()
            assertTrue(rows.any { it.section == "tracking" && it.payload.contains("\"gapSplits\":[{") })
            assertTrue(rows.any { it.section == "report" && it.payload.contains("\"gapSource\":\"DEM\"") })
        }

    @Test
    fun `report가 오기 전 Gap 보충의 gapSource는 이후 report 보충에서도 유지된다`() =
        runTest {
            finishedRun(withReport = false)

            repository.supplementTracking(runId, gap)
            repository.supplementReport(runId, RepositoryFixtures.report())

            assertEquals(GapSource.DEM, stored().report!!.gapSource)
        }

    @Test
    fun `종료 뒤 Fatigue 보충은 fatigueSignals와 fatigueEvaluation만 바꾼다`() =
        runTest {
            finishedRun()
            val before = stored()

            assertEquals(DomainResult.Success(Unit), repository.supplementTracking(runId, fatigue))

            val after = stored()
            assertEquals(fatigue.fatigueSignals, after.tracking.fatigueSignals)
            assertEquals(fatigue.fatigueEvaluation, after.tracking.fatigueEvaluation)
            // 묶음 밖 tracking 필드는 바뀌지 않는다.
            assertEquals(
                before.tracking,
                after.tracking.copy(fatigueSignals = before.tracking.fatigueSignals, fatigueEvaluation = before.tracking.fatigueEvaluation),
            )
            assertEquals(before.report, after.report)
            assertEquals(setOf(TrackingSupplementGroup.FATIGUE), after.supplementedGroups)
        }

    @Test
    fun `같은 묶음 두 번째 보충은 거절하고 저장값을 유지한다`() =
        runTest {
            finishedRun()
            repository.supplementTracking(runId, gap)
            val outboxSize = account.outbox().size

            val again = repository.supplementTracking(runId, gap.copy(gapSplits = emptyList(), gapSource = GapSource.DEVICE))

            assertEquals(
                DomainResult.Failure(DomainError.Validation(ValidationCodes.SUPPLEMENT_ALREADY_APPLIED, "supplementedGroups")),
                again,
            )
            assertEquals(gap.gapSplits, stored().tracking.gapSplits)
            assertEquals(GapSource.DEM, stored().report!!.gapSource)
            assertEquals(outboxSize, account.outbox().size)
            // 다른 묶음은 아직 받을 수 있다.
            assertEquals(DomainResult.Success(Unit), repository.supplementTracking(runId, fatigue))
        }

    private fun heartRate(
        seq: Int,
        seconds: Long,
        source: HeartRateSource,
    ) = HeartRateSample(seq, RunFixtures.START.plusSeconds(seconds), 140 + seq, trusted = true, source)

    @Test
    fun `심박 보충은 기존 표본을 두고 더하는 변경을 여러 번 받고 마지막 값을 outbox로 보낸다`() =
        runTest {
            finishedRun()
            val before = stored()
            val first = listOf(heartRate(0, 60, HeartRateSource.HEALTH_CONNECT))
            val second = first + heartRate(1, 120, HeartRateSource.HEALTH_CONNECT)
            assertEquals(DomainResult.Success(Unit), repository.supplementTracking(runId, TrackingSupplement.HeartRate(first)))
            assertEquals(DomainResult.Success(Unit), repository.supplementTracking(runId, TrackingSupplement.HeartRate(second)))

            val after = stored()
            assertEquals(second, after.tracking.heartRateSamples)
            assertEquals(setOf(TrackingSupplementGroup.HEART_RATE), after.supplementedGroups)
            assertEquals(before.tracking, after.tracking.copy(heartRateSamples = before.tracking.heartRateSamples))
            // 아직 보내지 않은 tracking 변경은 한 행으로 합쳐 마지막 값을 보낸다.
            assertTrue(account.outbox().any { it.section == "tracking" && it.payload.contains("\"bpm\":141") })
        }

    @Test
    fun `저장된 심박을 바꾸거나 지우는 보충은 거절한다`() =
        runTest {
            finishedRun()
            val kept = listOf(heartRate(0, 60, HeartRateSource.WATCH_RETRY))
            repository.supplementTracking(runId, TrackingSupplement.HeartRate(kept))

            val replaced =
                repository.supplementTracking(
                    runId,
                    TrackingSupplement.HeartRate(listOf(heartRate(0, 90, HeartRateSource.HEALTH_CONNECT))),
                )

            assertEquals(DomainResult.Failure(DomainError.Validation(ValidationCodes.NOT_ALLOWED, "heartRateSamples")), replaced)
            assertEquals(kept, stored().tracking.heartRateSamples)
        }

    @Test
    fun `케이던스 보충은 기존 표본을 두고 더하는 변경을 여러 번 받고 바꾸거나 지우는 변경은 거절한다`() =
        runTest {
            finishedRun()
            val existing = stored().tracking.cadenceSamples
            // 저장된 표본과 5초 넘게 떨어진 시각이어야 새 표본으로 들어간다.
            val retriedAt = (existing.maxOfOrNull { it.at } ?: RunFixtures.START).plusSeconds(60)
            val retried = CadenceSample(0, retriedAt, 171.0, CadenceSource.WATCH)
            val first = WatchCadenceMerge.addWatchRetry(existing, listOf(CadenceReading(retried.at, retried.spm)))
            assertEquals(existing.size + 1, first.size)
            assertEquals(DomainResult.Success(Unit), repository.supplementTracking(runId, TrackingSupplement.Cadence(first)))
            assertEquals(DomainResult.Success(Unit), repository.supplementTracking(runId, TrackingSupplement.Cadence(first)))

            val after = stored()
            assertEquals(first, after.tracking.cadenceSamples)
            assertEquals(setOf(TrackingSupplementGroup.CADENCE), after.supplementedGroups)

            val dropped = repository.supplementTracking(runId, TrackingSupplement.Cadence(existing))
            assertEquals(DomainResult.Failure(DomainError.Validation(ValidationCodes.NOT_ALLOWED, "cadenceSamples")), dropped)
            assertEquals(first, stored().tracking.cadenceSamples)
        }

    private val fastInterval =
        Interval(
            index = 1,
            kind = IntervalKind.FAST,
            plannedMs = 60_000,
            targetPace = null,
            targetHeartRateMin = 150,
            targetHeartRateMax = 170,
            adjusted = false,
            originalTargetPace = null,
            startedAt = RunFixtures.START.plusSeconds(60),
            endedAt = RunFixtures.START.plusSeconds(120),
            movingMs = 60_000,
            averagePaceSecPerKm = 330.0,
            inRangeTimeRatio = 0.8,
            inHeartRateRangeRatio = null,
            excluded = false,
            excludedReason = null,
        )

    private suspend fun finishedIntervalRun() {
        startRun()
        val finished = RepositoryFixtures.finished()
        repository.finish(runId, finished.copy(tracking = finished.tracking.copy(intervals = listOf(fastInterval))))
    }

    @Test
    fun `심박 보충은 구간 심박 범위 비율만 바뀐 intervals를 같이 저장한다`() =
        runTest {
            finishedIntervalRun()
            val samples = listOf(heartRate(0, 60, HeartRateSource.WATCH_RETRY))
            repository.supplementTracking(runId, TrackingSupplement.HeartRate(samples))

            val recalculated = listOf(fastInterval.copy(inHeartRateRangeRatio = 0.75))
            assertEquals(
                DomainResult.Success(Unit),
                repository.supplementTracking(runId, TrackingSupplement.HeartRate(samples, intervals = recalculated)),
            )

            assertEquals(recalculated, stored().tracking.intervals)
            assertEquals(samples, stored().tracking.heartRateSamples)
            assertTrue(account.outbox().any { it.section == "tracking" && it.payload.contains("\"inHeartRateRangeRatio\":0.75") })
        }

    @Test
    fun `심박 보충의 intervals가 심박 범위 비율 밖의 값을 바꾸면 거절한다`() =
        runTest {
            finishedIntervalRun()
            val samples = listOf(heartRate(0, 60, HeartRateSource.WATCH_RETRY))

            val changed =
                repository.supplementTracking(
                    runId,
                    TrackingSupplement.HeartRate(samples, intervals = listOf(fastInterval.copy(inRangeTimeRatio = 0.9))),
                )
            val dropped = repository.supplementTracking(runId, TrackingSupplement.HeartRate(samples, intervals = emptyList()))

            assertEquals(DomainResult.Failure(DomainError.Validation(ValidationCodes.NOT_ALLOWED, "intervals")), changed)
            assertEquals(DomainResult.Failure(DomainError.Validation(ValidationCodes.NOT_ALLOWED, "intervals")), dropped)
            assertEquals(listOf(fastInterval), stored().tracking.intervals)
        }

    @Test
    fun `진행 중 run의 보충은 거절한다`() =
        runTest {
            startRun()

            val result = repository.supplementTracking(runId, gap)

            assertEquals(DomainResult.Failure(DomainError.Validation(ValidationCodes.NOT_ALLOWED, "tracking.endedAt")), result)
            assertTrue(stored().tracking.gapSplits.isEmpty())
        }

    @Test
    fun `보충 outbox 추가가 실패하면 보충값과 묶음 적용 여부도 남지 않는다`() =
        runTest {
            finishedRun()
            // 아직 안 보낸 같은 영역 행은 새 snapshot으로 바꿔 쓰므로 UPDATE도 막는다.
            account.failOn("outbox")
            account.failOn("outbox", event = "UPDATE")

            val result = repository.supplementTracking(runId, gap)

            assertTrue(result is DomainResult.Failure)
            val run = stored()
            assertTrue(run.tracking.gapSplits.isEmpty())
            assertTrue(run.supplementedGroups.isEmpty())
            account.clearFailures("outbox")
            account.clearFailures("outbox", event = "UPDATE")
            assertEquals(DomainResult.Success(Unit), repository.supplementTracking(runId, gap))
            assertTrue(
                repository
                    .observe(runId)
                    .first()!!
                    .tracking.gapSplits
                    .isNotEmpty(),
            )
            assertTrue(stored().supplementedGroups.contains(TrackingSupplementGroup.GAP))
        }
}
