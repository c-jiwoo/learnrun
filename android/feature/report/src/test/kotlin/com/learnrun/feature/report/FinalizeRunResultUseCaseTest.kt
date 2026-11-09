package com.learnrun.feature.report

import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.common.validationFailure
import com.learnrun.core.domain.fatigue.FatigueFinalizer
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.PhonePosition
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.UserId
import com.learnrun.core.domain.model.run.ElevationProfile
import com.learnrun.core.domain.model.run.FatigueEvaluation
import com.learnrun.core.domain.model.run.FatigueNotEvaluatedReason
import com.learnrun.core.domain.model.run.GapSource
import com.learnrun.core.domain.model.run.GoalSnapshot
import com.learnrun.core.domain.model.run.GoalSnapshotKind
import com.learnrun.core.domain.model.run.Judgement
import com.learnrun.core.domain.model.run.JudgementStatus
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.run.SyncState
import com.learnrun.core.domain.model.run.Tracking
import com.learnrun.core.domain.model.run.TrackingSupplementGroup
import com.learnrun.core.domain.port.ReportResult
import com.learnrun.core.domain.port.RunRepository
import com.learnrun.core.domain.port.TrackingSupplement
import com.learnrun.core.domain.report.FinalReportWriter
import com.learnrun.core.domain.report.ReportDetail
import com.learnrun.core.domain.report.ReportRuleSet
import com.learnrun.core.domain.report.ReportRules
import com.learnrun.core.domain.report.StageFinalizeResult
import com.learnrun.core.domain.report.StoredGapSource
import com.learnrun.core.domain.report.coaching.ImprovementSelector
import com.learnrun.core.domain.report.elevation.ElevationRepository
import com.learnrun.core.domain.report.elevation.ElevationSample
import com.learnrun.core.domain.report.elevation.ElevationSampler
import com.learnrun.core.domain.report.gap.FinalGapResolver
import com.learnrun.core.domain.report.judge.ReportJudgementEngine
import com.learnrun.core.fixtures.fake.InMemoryRunRepository
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import com.learnrun.core.fixtures.report.FakeElevationRepository
import com.learnrun.core.fixtures.report.ReportGoldenSamples
import com.learnrun.core.fixtures.report.ReportStarts
import com.learnrun.feature.report.usecase.FinalizeOutcome
import com.learnrun.feature.report.usecase.FinalizeRunResultUseCase
import com.learnrun.feature.report.usecase.ReportLevelGuidanceUpdater
import com.learnrun.feature.report.usecase.StageJudgementRequest
import com.learnrun.feature.report.usecase.WatchReceiptStatus
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration
import java.util.UUID

// T026: 종료 처리 순서(contracts/result-values.md, gap-elevation.md).
// 013 수신 확인 → DEM 조회 → 확정 gapSplits 한 번 쓰기 → 008 마감 한 번 → evaluate → report·보조값 한 트랜잭션 → 004 판정 요청.
class FinalizeRunResultUseCaseTest {
    private val clock = ReportGoldenSamples.clock()
    private val owner = UserId(UUID.fromString("00000000-0000-4000-8000-000000009026"))
    private val runId: RunId = ReportStarts.RUN_ID
    private val calls = mutableListOf<String>()

    private val store = InMemoryRunRepository(owner, clock, SeededIdGenerator(26))
    private val runs = RecordingRunRepository(store, calls)
    private val elevation = FakeElevationRepository()
    private val writes = mutableListOf<Pair<ReportResult, ReportDetail>>()
    private var receiptComplete = true
    private var fatigueFinishes = 0
    private val judgementRequests = mutableListOf<RunId>()

    // 004 판정 요청 결과. 일시 실패 경로 테스트가 바꾼다.
    private var stageResult = StageFinalizeResult.PROCESSED

    // 기기 보조값. 종료 처리 writer가 쓰고 수준 안내 보충이 읽고 바꾼다.
    private val details = InMemoryDetails()

    // Room이 GAP 묶음과 함께 저장한 고도 출처. report가 없어도 남는다.
    private var storedGapSource: GapSource? = null
    private val fatigueEvaluation =
        FatigueEvaluation(
            ruleVersion = "fatigue-1.0.0",
            evaluated = false,
            notEvaluatedReason = FatigueNotEvaluatedReason.NO_PACE_DATA,
            sensitive = false,
            sensitiveReasons = emptySet(),
            cadenceAvailable = false,
            gapAvailable = true,
            hrLimitBpm = null,
            hrLimitSource = null,
            decouplingPct = null,
            driftDetected = null,
            overloadTotalMs = null,
            liveEvaluated = true,
            evaluatedAt = ReportGoldenSamples.CLOCK_INSTANT,
        )

    private val rules = ReportRuleSet.Default

    private val recordingElevation =
        object : ElevationRepository {
            override suspend fun lookup(samples: List<ElevationSample>): DomainResult<ElevationProfile> {
                calls += "elevation"
                return elevation.lookup(samples)
            }
        }

    private fun useCase(
        fatigue: FatigueFinalizer =
            object : FatigueFinalizer {
                override suspend fun finish(runId: RunId): DomainResult<FatigueEvaluation> {
                    calls += "fatigue"
                    fatigueFinishes++
                    return DomainResult.Success(fatigueEvaluation)
                }
            },
        engine: ReportJudgementEngine = ReportJudgementEngine(clock, ReportRules.from(rules)),
        levelGuides: com.learnrun.core.domain.report.ResultLevelGuideSource = com.learnrun.core.domain.report.ResultLevelGuideSource.None,
        finalizeStage: Boolean = false,
        levelGuidance: com.learnrun.feature.report.usecase.LevelGuidanceUpdater? = null,
    ) = FinalizeRunResultUseCase(
        runs = runs,
        watchReceipt =
            WatchReceiptStatus {
                calls += "receipt"
                receiptComplete
            },
        elevation = recordingElevation,
        fatigueFinalizer = fatigue,
        engine = engine,
        writer =
            FinalReportWriter { id, report, detail ->
                calls += "report"
                writes += report to detail
                details.save(detail)
                store.supplementReport(id, report)
            },
        stageJudgement =
            StageJudgementRequest { id ->
                calls += "judgement"
                judgementRequests += id
                if (finalizeStage) {
                    val latest = stored()
                    store.restore(latest.copy(judgement = Judgement(JudgementStatus.NOT_APPLICABLE, clock.now(), false, true)))
                }
                stageResult
            },
        storedGap = StoredGapSource { DomainResult.Success(storedGapSource) },
        rules = rules,
        levelGuidance =
            levelGuidance ?: ReportLevelGuidanceUpdater(
                RecordingReportUpdateWriter(),
                details,
                ReportRules.from(rules),
                levelGuides,
            ),
    )

    // 수준 안내 보충의 report 쓰기를 기록한다.
    private val guidanceWrites = mutableListOf<com.learnrun.core.domain.model.run.Report>()

    private inner class RecordingReportUpdateWriter : com.learnrun.core.domain.report.ReportUpdateWriter {
        private val delegate =
            com.learnrun.core.fixtures.fake
                .RunRepositoryReportUpdateWriter(store)

        override suspend fun update(
            runId: RunId,
            change: suspend (RunRecord) -> com.learnrun.core.domain.model.run.Report?,
        ): DomainResult<Unit> =
            delegate.update(runId) { record ->
                change(record)?.also {
                    calls += "guidance"
                    guidanceWrites += it
                }
            }
    }

    private class InMemoryDetails : com.learnrun.core.domain.report.ReportDetailRepository {
        val rows = kotlinx.coroutines.flow.MutableStateFlow<Map<RunId, ReportDetail>>(emptyMap())

        override fun observe(runId: RunId) = rows.map { it[runId] }

        override suspend fun get(runId: RunId): DomainResult<ReportDetail?> = DomainResult.Success(rows.value[runId])

        override suspend fun save(detail: ReportDetail): DomainResult<Unit> {
            rows.value = rows.value + (detail.runId to detail)
            return DomainResult.Success(Unit)
        }

        override suspend fun closeRecommendation(
            runId: RunId,
            closedAt: java.time.Instant,
        ): DomainResult<Unit> {
            val row = rows.value[runId] ?: return DomainResult.Failure(DomainError.Validation(ValidationCodes.REQUIRED, "runId"))
            rows.value = rows.value + (runId to row.copy(recommendationClosedAt = row.recommendationClosedAt ?: closedAt))
            return DomainResult.Success(Unit)
        }
    }

    private suspend fun saveRun(
        mode: RunMode = RunMode.PHONE,
        tracking: Tracking = ReportGoldenSamples.noDemTrack(),
        extend: Boolean = false,
    ): RunRecord {
        val record =
            RunRecord(
                id = runId,
                userId = owner,
                kind = RunKind.MAINTENANCE,
                goalSnapshot =
                    GoalSnapshot(
                        kind = GoalSnapshotKind.STAGE,
                        goal =
                            if (extend) {
                                Goal(
                                    Axis.DURATION,
                                    durationMs = 1_800_000,
                                    distanceMeters = 4600.0,
                                )
                            } else {
                                Goal(Axis.DISTANCE, distanceMeters = 3_000.0)
                            },
                        ladderId = ReportStarts.LADDER_ID,
                        stageNumber = ReportStarts.STAGE,
                        assessmentConfiguration = null,
                        safetyLimitMs = null,
                    ),
                mode = mode,
                startedAt = ReportGoldenSamples.RUN_START,
                start =
                    if (extend) {
                        ReportStarts.start(RunKind.MAINTENANCE, Axis.DURATION).copy(
                            journeyId = ReportStarts.LADDER_ID,
                            stageRuleVersion = "stage-2.0.0",
                            journeyKind = com.learnrun.core.domain.model.stage.JourneyKind.EXTEND,
                        )
                    } else {
                        ReportStarts.start(RunKind.MAINTENANCE)
                    },
                phonePosition = if (mode == RunMode.PHONE) PhonePosition.ARMBAND else null,
                checkIn = null,
                tracking = tracking,
                report = null,
                judgement = Judgement.initial(),
                syncState = SyncState.PENDING,
            )
        assertEquals(DomainResult.Success(Unit), store.restore(record))
        return record
    }

    private fun sampleOf(run: RunRecord) =
        ElevationSampler.sample(
            route = run.tracking.routePoints,
            pauses = run.tracking.pauses,
            segments = run.tracking.segments,
            spacingMeters = rules.demSampleSpacingMeters.toDouble(),
            maxPoints = rules.demMaxPoints,
        )

    private suspend fun stored(): RunRecord = store.observe(runId).first()!!

    @Test
    fun `화면을 열지 않아도 판정 뒤 수준 안내와 근거를 저장한다`() =
        runTest {
            val route =
                com.learnrun.core.fixtures.report.ReportTracks.route(
                    ReportGoldenSamples.RUN_START,
                    listOf(
                        com.learnrun.core.fixtures.report.ReportTracks
                            .Leg(1200, 390.0),
                    ),
                    null,
                )
            saveRun(
                tracking =
                    com.learnrun.core.fixtures.report.ReportTracks
                        .tracking(route)
                        .copy(completed = true),
            )
            val source =
                com.learnrun.core.domain.report.ResultLevelGuideSource { _, paceMet ->
                    calls += "level"
                    assertTrue(paceMet)
                    DomainResult.Success(
                        com.learnrun.core.domain.stage.ResultLevelGuide(
                            com.learnrun.core.domain.stage.ResultLevelKind.CAN_CLEAR_HIGHER,
                            7,
                            com.learnrun.core.domain.stage
                                .ResultLevelBasis(distanceMeters = 4700.0),
                        ),
                    )
                }
            useCase(levelGuides = source, finalizeStage = true)(runId)
            assertTrue(calls.indexOf("judgement") < calls.indexOf("level"))
            assertEquals(
                7,
                stored()
                    .report!!
                    .recommendation!!
                    .levelGuidance!!
                    .stageNumber,
            )
            assertEquals(
                4700.0,
                details.rows.value[runId]!!
                    .levelBasis!!
                    .value,
            )
            // 보충은 종료 처리 저장을 다시 쓰지 않고, 최신 report 위에 한 번만 쓴다.
            assertEquals(1, writes.size)
            assertEquals(1, guidanceWrites.size)
            assertEquals(FinalizeOutcome.AlreadyFinalized, useCase(levelGuides = source)(runId))
            assertEquals(1, calls.count { it == "level" })
        }

    @Test
    fun `수준 안내 보충이 실패해도 저장된 결과는 성공으로 끝낸다`() =
        runTest {
            saveRun()

            val outcome =
                useCase(
                    finalizeStage = true,
                    levelGuidance = { DomainResult.Failure(DomainError.Unavailable()) },
                )(runId)

            assertInstanceOf(FinalizeOutcome.Finalized::class.java, outcome)
            assertNotNull(stored().report)
        }

    @Test
    fun `004 판정이 일시 실패로 끝나면 수준 안내를 건너뛰고 결과는 저장한다`() =
        runTest {
            saveRun()
            stageResult = StageFinalizeResult.RETRY_NEEDED
            var requested = false

            val outcome =
                useCase(
                    levelGuides =
                        com.learnrun.core.domain.report.ResultLevelGuideSource { _, _ ->
                            requested = true
                            DomainResult.Success(null)
                        },
                    finalizeStage = true,
                )(runId)

            assertInstanceOf(FinalizeOutcome.Finalized::class.java, outcome)
            assertEquals(false, requested)
            assertTrue(guidanceWrites.isEmpty())
            assertNull(details.rows.value[runId]!!.levelBasis)
        }

    @Test
    fun `판정이 PENDING이면 수준 안내를 계산하지 않는다`() =
        runTest {
            saveRun()
            var requested = false
            useCase(
                levelGuides =
                    com.learnrun.core.domain.report.ResultLevelGuideSource { _, _ ->
                        requested = true
                        DomainResult.Success(null)
                    },
            )(runId)
            assertEquals(false, requested)
            assertNull(stored().report!!.recommendation!!.levelGuidance)
        }

    @Test
    fun `워치 수신 뒤 고정 시간 안 거리를 한 번 저장하고 재열람은 저장값만 읽는다`() =
        runTest {
            val route =
                com.learnrun.core.fixtures.report.ReportTracks.route(
                    ReportGoldenSamples.RUN_START,
                    listOf(
                        com.learnrun.core.fixtures.report.ReportTracks
                            .Leg(1920, 1_800_000.0 / 4700),
                    ),
                    null,
                )
            saveRun(
                RunMode.WATCH,
                com.learnrun.core.fixtures.report.ReportTracks
                    .tracking(route)
                    .copy(completed = true),
                extend = true,
            )
            receiptComplete = false
            assertEquals(FinalizeOutcome.AwaitingWatchData, useCase()(runId))
            assertNull(stored().report)
            assertTrue(writes.isEmpty())
            receiptComplete = true
            assertInstanceOf(FinalizeOutcome.Finalized::class.java, useCase()(runId))
            val measured = stored().report!!.fixedTimeDistanceMeasurement!!
            assertEquals(4700.0, measured.distanceMeters, 0.01)
            assertEquals(1, writes.size)
            assertEquals(FinalizeOutcome.AlreadyFinalized, useCase()(runId))
            assertEquals(1, writes.size)
            assertEquals(measured, stored().report!!.fixedTimeDistanceMeasurement)
        }

    @Test
    fun `DEM이 있으면 정해진 순서로 한 번씩 부르고 확정 gapSplits를 DEM으로 쓴다`() =
        runTest {
            val run = saveRun()
            elevation.behavior = FakeElevationRepository.Behavior.Slope(baseMeters = 30.0, grade = 0.02)

            val outcome = useCase()(runId)

            assertInstanceOf(FinalizeOutcome.Finalized::class.java, outcome)
            // 휴대폰 기록은 013 수신 확인을 건너뛴다.
            assertEquals(listOf("elevation", "gap", "fatigue", "report", "judgement"), calls)
            // DEM 고도로 다시 만든 gapSplits만 한 번 쓴다.
            val gapWrites = runs.supplements.filterIsInstance<TrackingSupplement.Gap>()
            assertEquals(1, gapWrites.size)
            assertEquals(GapSource.DEM, gapWrites.single().gapSource)
            val samples = elevation.requests.single()
            val dem = (FakeElevationRepository(elevation.behavior).lookup(samples) as DomainResult.Success).value
            assertEquals(FinalGapResolver.resolve(run, dem).gapSplits, gapWrites.single().gapSplits)
            assertEquals(gapWrites.single().gapSplits, stored().tracking.gapSplits)
            assertEquals(1, fatigueFinishes)
            assertEquals(listOf(runId), judgementRequests)
        }

    @Test
    fun `report 영역은 1_1_0 필드를 채우고 deprecated 변동 폭은 비운다`() =
        runTest {
            saveRun()
            elevation.behavior = FakeElevationRepository.Behavior.Fixed(50.0)

            val outcome = useCase()(runId) as FinalizeOutcome.Finalized

            val (written, detail) = writes.single()
            val report = written.report
            @Suppress("DEPRECATION")
            assertNull(report.splitPaceVariationSecPerKm)
            assertNotNull(report.splitPaceCv)
            assertNotNull(report.improvement)
            assertEquals(GapSource.DEM, report.gapSource)
            assertEquals(FakeElevationRepository.DATASET, report.elevationProfile!!.dataset)
            assertEquals(outcome.result.inRangeTimeRatio, report.inRangeTimeRatio)
            // 보조값도 같은 쓰기 한 번에 넘긴다.
            assertEquals(runId, detail.runId)
            assertEquals(outcome.result.judgedMs, detail.judgedMs)
            assertEquals(report, stored().report)
        }

    @Test
    fun `008 마감 결과를 고칠 점 선택에 넘긴다`() =
        runTest {
            saveRun()
            val seen = mutableListOf<FatigueEvaluation?>()
            val engine =
                ReportJudgementEngine(
                    clock,
                    ReportRules.from(rules),
                    improvementSelector = { input ->
                        seen += input.fatigue
                        ImprovementSelector.Default.select(input)
                    },
                )

            useCase(engine = engine)(runId)

            assertEquals(listOf<FatigueEvaluation?>(fatigueEvaluation), seen)
        }

    @Test
    fun `DEM 조회가 실패하면 006 기기 고도 gapSplits를 그대로 DEVICE로 쓴다`() =
        runTest {
            val run = saveRun()
            elevation.behavior = FakeElevationRepository.Behavior.Unavailable

            useCase()(runId)

            val gap = runs.supplements.filterIsInstance<TrackingSupplement.Gap>().single()
            assertEquals(GapSource.DEVICE, gap.gapSource)
            assertEquals(run.tracking.gapSplits, gap.gapSplits)
            assertEquals(GapSource.DEVICE, stored().report!!.gapSource)
            assertNull(stored().report!!.elevationProfile)
        }

    @Test
    fun `DEM 조회가 제한 시간을 넘기면 기다리지 않고 DEVICE로 쓴다`() =
        runTest {
            saveRun()
            elevation.behavior =
                FakeElevationRepository.Behavior.Delayed(
                    Duration.ofMillis(rules.demTimeoutMs + 500),
                    FakeElevationRepository.Behavior.Fixed(50.0),
                )

            useCase()(runId)

            assertEquals(
                GapSource.DEVICE,
                runs.supplements
                    .filterIsInstance<TrackingSupplement.Gap>()
                    .single()
                    .gapSource,
            )
        }

    @Test
    fun `DEM도 기기 고도도 없으면 NONE과 빈 gapSplits를 쓴다`() =
        runTest {
            saveRun(tracking = ReportGoldenSamples.noDemTrack(deviceAltitude = false))
            elevation.behavior = FakeElevationRepository.Behavior.Unavailable

            useCase()(runId)

            val gap = runs.supplements.filterIsInstance<TrackingSupplement.Gap>().single()
            assertEquals(GapSource.NONE, gap.gapSource)
            assertTrue(gap.gapSplits.isEmpty())
        }

    @Test
    fun `워치만 기록의 수신이 끝나지 않았으면 report를 쓰지 않고 004는 PENDING이다`() =
        runTest {
            saveRun(mode = RunMode.WATCH)
            receiptComplete = false

            val outcome = useCase()(runId)

            assertEquals(FinalizeOutcome.AwaitingWatchData, outcome)
            assertEquals(listOf("receipt", "judgement"), calls)
            assertTrue(elevation.requests.isEmpty())
            assertTrue(writes.isEmpty())
            assertEquals(0, fatigueFinishes)
            assertNull(stored().report)
            assertEquals(JudgementStatus.PENDING, stored().judgement.status)
        }

    @Test
    fun `워치만 기록도 수신이 끝났으면 같은 순서로 처리한다`() =
        runTest {
            saveRun(mode = RunMode.WATCH)

            val outcome = useCase()(runId)

            assertInstanceOf(FinalizeOutcome.Finalized::class.java, outcome)
            assertEquals(listOf("receipt", "elevation", "gap", "fatigue", "report", "judgement"), calls)
        }

    @Test
    fun `휴대폰 기록은 013 수신 확인을 묻지 않는다`() =
        runTest {
            saveRun()
            receiptComplete = false

            val outcome = useCase()(runId)

            assertInstanceOf(FinalizeOutcome.Finalized::class.java, outcome)
            assertTrue("receipt" !in calls)
        }

    @Test
    fun `재열람에서는 실행하지 않고 DEM도 다시 조회하지 않는다`() =
        runTest {
            saveRun()
            useCase()(runId)
            val firstReport = stored().report
            calls.clear()
            val requestsBefore = elevation.requests.size

            assertEquals(FinalizeOutcome.AlreadyFinalized, useCase()(runId))
            assertEquals(FinalizeOutcome.AlreadyFinalized, useCase()(runId))

            assertTrue(calls.isEmpty())
            assertEquals(requestsBefore, elevation.requests.size)
            assertEquals(1, fatigueFinishes)
            assertEquals(1, runs.supplements.filterIsInstance<TrackingSupplement.Gap>().size)
            assertEquals(firstReport, stored().report)
        }

    @Test
    fun `GAP 묶음이 이미 DEVICE로 들어간 기록은 DEM을 다시 조회하지 않고 저장된 값으로 판정한다`() =
        runTest {
            val run = saveRun()
            // 앞선 종료 처리가 DEM 실패로 GAP(DEVICE)을 쓴 뒤 report 저장 전에 멈췄다.
            store.supplementTracking(runId, TrackingSupplement.Gap(run.tracking.gapSplits, GapSource.DEVICE))
            storedGapSource = GapSource.DEVICE
            // 이번에는 DEM이 된다. 그래도 다시 조회하지 않는다.
            elevation.behavior = FakeElevationRepository.Behavior.Slope(baseMeters = 30.0, grade = 0.02)

            val outcome = useCase()(runId) as FinalizeOutcome.Finalized

            assertTrue(elevation.requests.isEmpty())
            assertTrue(runs.supplements.isEmpty())
            val report = stored().report!!
            assertEquals(GapSource.DEVICE, report.gapSource)
            assertNull(report.elevationProfile)
            assertEquals(run.tracking.gapSplits, stored().tracking.gapSplits)
            // 판정은 처음 DEM 실패 때와 같은 FinalGap으로 계산한다.
            val expected =
                ReportJudgementEngine(clock, ReportRules.from(rules))
                    .evaluate(stored(), fatigueEvaluation, null, FinalGapResolver.resolve(run, null), ReportRules.from(rules))
            assertEquals(expected.inRangeTimeRatio, outcome.result.inRangeTimeRatio)
            assertEquals(expected.gapSource, outcome.result.gapSource)
        }

    @Test
    fun `GAP 묶음이 이미 DEM으로 들어간 기록은 DEM이 실패해도 저장된 DEM gapSplits와 출처로 판정한다`() =
        runTest {
            val run = saveRun()
            val dem =
                FinalGapResolver.resolve(
                    run,
                    (
                        FakeElevationRepository(
                            FakeElevationRepository.Behavior.Fixed(50.0),
                        ).lookup(sampleOf(run)) as DomainResult.Success
                    ).value,
                )
            assertEquals(GapSource.DEM, dem.gapSource)
            store.supplementTracking(runId, TrackingSupplement.Gap(dem.gapSplits, GapSource.DEM))
            storedGapSource = GapSource.DEM
            elevation.behavior = FakeElevationRepository.Behavior.Unavailable

            val outcome = useCase()(runId) as FinalizeOutcome.Finalized

            assertTrue(elevation.requests.isEmpty())
            assertTrue(runs.supplements.isEmpty())
            assertEquals(GapSource.DEM, outcome.result.gapSource)
            assertEquals(GapSource.DEM, stored().report!!.gapSource)
            assertEquals(dem.gapSplits, stored().tracking.gapSplits)
        }

    @Test
    fun `008 마감이 실패하면 저장된 피로 평가로 이어서 판정한다`() =
        runTest {
            saveRun(tracking = ReportGoldenSamples.noDemTrack().copy(fatigueEvaluation = fatigueEvaluation))

            val seen = mutableListOf<FatigueEvaluation?>()
            val engine =
                ReportJudgementEngine(
                    clock,
                    ReportRules.from(rules),
                    improvementSelector = { input ->
                        seen += input.fatigue
                        ImprovementSelector.Default.select(input)
                    },
                )

            val outcome =
                useCase(fatigue = fatigueOf(DomainResult.Failure(DomainError.Unavailable())), engine = engine)(runId)

            assertInstanceOf(FinalizeOutcome.Finalized::class.java, outcome)
            assertNotNull(stored().report)
            assertEquals(listOf<FatigueEvaluation?>(fatigueEvaluation), seen)
        }

    @Test
    fun `report 저장이 실패하면 004 판정을 요청하지 않는다`() =
        runTest {
            saveRun()
            val failing =
                FinalizeRunResultUseCase(
                    runs = runs,
                    watchReceipt = { true },
                    elevation = elevation,
                    fatigueFinalizer = fatigueOf(DomainResult.Success(fatigueEvaluation)),
                    engine = ReportJudgementEngine(clock, ReportRules.from(rules)),
                    writer = { _, _, _ -> DomainResult.Failure(DomainError.Unavailable()) },
                    stageJudgement = {
                        judgementRequests += it
                        com.learnrun.core.domain.report.StageFinalizeResult.PROCESSED
                    },
                    storedGap = { DomainResult.Success(null) },
                    rules = rules,
                )

            val outcome = failing(runId)

            assertEquals(FinalizeOutcome.Failed(DomainError.Unavailable()), outcome)
            assertTrue(judgementRequests.isEmpty())
        }

    @Test
    fun `run이 없거나 진행 중이면 처리하지 않는다`() =
        runTest {
            assertEquals(
                FinalizeOutcome.Failed(DomainError.Validation(ValidationCodes.REQUIRED, "runId")),
                useCase()(runId),
            )

            saveRun(tracking = Tracking.empty())
            assertEquals(
                FinalizeOutcome.Failed(DomainError.Validation(ValidationCodes.NOT_ALLOWED, "tracking.endedAt")),
                useCase()(runId),
            )
            assertTrue(calls.isEmpty())
        }
}

/** 보충 쓰기 순서와 횟수를 남기는 [RunRepository]. */
private class RecordingRunRepository(
    private val inner: InMemoryRunRepository,
    private val calls: MutableList<String>,
) : RunRepository by inner {
    val supplements = mutableListOf<TrackingSupplement>()

    override suspend fun supplementTracking(
        id: RunId,
        supplement: TrackingSupplement,
    ): DomainResult<Unit> {
        calls += supplement.group.name.lowercase()
        supplements += supplement
        return inner.supplementTracking(id, supplement)
    }

    override suspend fun supplementReport(
        id: RunId,
        result: ReportResult,
    ): DomainResult<Unit> = validationFailure(ValidationCodes.NOT_ALLOWED, "report는 FinalReportWriter로만 쓴다")
}

private fun fatigueOf(result: DomainResult<FatigueEvaluation>): FatigueFinalizer =
    object : FatigueFinalizer {
        override suspend fun finish(runId: RunId): DomainResult<FatigueEvaluation> = result
    }
