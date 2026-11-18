package com.learnrun.core.data.sync

import com.learnrun.core.data.db.RunFixtures
import com.learnrun.core.data.db.entity.OutboxKind
import com.learnrun.core.data.db.entity.SyncCursorEntity
import com.learnrun.core.data.db.mapper.toDomain
import com.learnrun.core.data.network.FoundationApi
import com.learnrun.core.data.network.NetworkJson
import com.learnrun.core.data.network.dto.BatchItemResultDto
import com.learnrun.core.data.network.dto.BatchResultDto
import com.learnrun.core.data.network.dto.ErrorBodyDto
import com.learnrun.core.data.network.dto.ErrorDto
import com.learnrun.core.data.network.dto.FoundationMutationDto
import com.learnrun.core.data.network.dto.FoundationStateDto
import com.learnrun.core.data.network.dto.JudgementDto
import com.learnrun.core.data.network.dto.ReportDto
import com.learnrun.core.data.network.dto.RunBatchDto
import com.learnrun.core.data.network.dto.RunDto
import com.learnrun.core.data.network.dto.RunMutationDto
import com.learnrun.core.data.network.dto.RunPageDto
import com.learnrun.core.data.network.dto.RunSection
import com.learnrun.core.data.network.dto.RunStartDto
import com.learnrun.core.data.network.dto.SectionRevisionsDto
import com.learnrun.core.data.network.dto.SplitDto
import com.learnrun.core.data.network.dto.TrackingDto
import com.learnrun.core.data.network.dto.toDomain
import com.learnrun.core.data.network.dto.toDto
import com.learnrun.core.data.network.dto.toStartDto
import com.learnrun.core.data.repository.RepositoryFixtures
import com.learnrun.core.data.repository.RunCompletionNotifier
import com.learnrun.core.data.repository.RunRepositoryImpl
import com.learnrun.core.data.repository.TestAccount
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.run.FatigueNotEvaluatedReason
import com.learnrun.core.domain.model.run.FatigueSignal
import com.learnrun.core.domain.model.run.FatigueSignalKind
import com.learnrun.core.domain.model.run.HeartRateSample
import com.learnrun.core.domain.model.run.HeartRateSource
import com.learnrun.core.domain.model.run.Judgement
import com.learnrun.core.domain.model.run.JudgementStatus
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.run.Split
import com.learnrun.core.domain.model.run.SyncState
import com.learnrun.core.domain.model.run.Tracking
import com.learnrun.core.domain.model.run.TrackingSupplementGroup
import com.learnrun.core.domain.model.stage.Journey
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.model.stage.JourneyStartBasis
import com.learnrun.core.domain.model.stage.StageState
import com.learnrun.core.domain.port.CompletionOrigin
import com.learnrun.core.domain.port.RunCompleted
import com.learnrun.core.domain.port.TrackingSupplement
import com.learnrun.core.fixtures.SampleRunGenerator
import com.learnrun.core.fixtures.SampleScenario
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.decodeFromJsonElement
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import retrofit2.Response
import java.lang.reflect.Proxy
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.util.UUID
import kotlin.random.Random

// T109. flavor와 상관없이 돌도록 FakeFoundationApi 대신 run endpoint만 흉내 내는 [RunServerStub]을 쓴다.
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ConflictMergeAndRestoreTest {
    private val clock = FixedClock(RunFixtures.START, RunFixtures.SEOUL)
    private val ids = SeededIdGenerator(42)
    private val runId = RepositoryFixtures.WATCH_RUN_ID
    private lateinit var account: TestAccount
    private lateinit var server: RunServerStub
    private lateinit var notifier: RunCompletionNotifier
    private lateinit var runs: RunRepositoryImpl
    private lateinit var coordinator: SyncCoordinatorImpl

    @Before
    fun setUp() {
        account = TestAccount.open()
        server = RunServerStub(account.userId.value) { clock.now() }
        notifier = RunCompletionNotifier()
        val outbox = OutboxWriter(ids)
        runs = RunRepositoryImpl(account.databases, outbox, clock, ids, notifier, account.consents(outbox, clock, ids))
        coordinator =
            SyncCoordinatorImpl(
                databases = account.databases,
                api = server,
                sessionRefresher = { false },
                scheduler = NoopScheduler,
                clock = clock,
                scope = CoroutineScope(SupervisorJob()),
                backoff = SyncBackoff(random = Random(1)),
                outbox = outbox,
                restoredRuns = RestoredRunListener(runs::notifyRestoredCompleted),
            )
    }

    @After
    fun tearDown() = account.close()

    private suspend fun stored(id: Id = runId): RunRecord = runs.observe(id).first()!!

    private fun sample(scenario: SampleScenario): List<RunRecord> =
        SampleRunGenerator.generate(scenario, seed = 42, clock = clock, owner = account.userId).runs

    private fun maintenance(): RunRecord = sample(SampleScenario.MAINTENANCE).single { it.kind == RunKind.MAINTENANCE }

    @Test
    fun `foundation 전송 응답의 journeys를 Room에 받는다`() =
        runTest {
            val (journey, stage) = journeyFixture(account.userId)
            server.foundation = FoundationStateDto(5, clock.now(), stage.toDto(), journeys = listOf(journey.toDto()))
            OutboxWriter(ids).foundation(account.db, account.userId, stage.ladderId, stage = stage, journeys = listOf(journey))

            coordinator.syncNow()

            assertTrue(account.outbox().isEmpty())
            assertEquals(
                listOf(journey.id.value),
                server.foundationMutations
                    .single()
                    .journeys
                    .map { it.id },
            )
            val db = account.db
            assertEquals(journey, db.journeyDao().getJourney(journey.id.toString())?.toDomain())
            assertEquals(stage, db.stageDao().getStage(account.userId.toString())?.toDomain())
        }

    @Test
    fun `CONFLICT 원문은 병합 전까지 그대로 두고 최신 서버 값과 합치되 확정 값은 지킨다`() =
        runTest {
            runs.start(RepositoryFixtures.maintenanceStart(runId = runId))
            runs.finish(runId, RepositoryFixtures.finished())
            coordinator.syncNow()
            val startBefore = stored().start

            // 다른 기기가 체감을 먼저 남기고 판정을 확정했다.
            server.update(runId.value) { run ->
                run
                    .copy(
                        report = REPORT.copy(perceivedExertion = 4, splitPaceCv = null, passed = null),
                        judgement = JudgementDto("PASSED", clock.now(), promotionApplied = false, stageRunRecognized = true),
                    ).bump(RunSection.REPORT)
                    .bump(RunSection.JUDGEMENT)
            }
            runs.supplementReport(runId, RepositoryFixtures.report())
            val original = account.outbox().single()

            // 변경분을 아직 못 받았으면 409 원문을 그대로 남기고 병합을 기다린다.
            server.hideChanges = true
            coordinator.syncNow()
            val conflicted = account.outbox().single()
            assertEquals(SyncState.CONFLICT, conflicted.state)
            assertEquals(original.mutationId, conflicted.mutationId)
            assertEquals(original.payload, conflicted.payload)
            assertEquals(SyncState.CONFLICT, stored().syncState)

            server.hideChanges = false
            coordinator.syncNow()

            val merged = stored()
            // 서버가 먼저 확정한 값은 서버 값, 서버에 없던 미확정 보충은 로컬 원문 값이다.
            assertEquals(4, merged.report?.perceivedExertion)
            assertEquals(0.01, merged.report?.splitPaceCv)
            assertEquals(true, merged.report?.passed)
            assertEquals(JudgementStatus.PASSED, merged.judgement.status)
            assertEquals(startBefore, merged.start)
            // 병합한 값은 새 mutationId로 다시 보내 서버와 맞춘다.
            assertTrue(account.outbox().isEmpty())
            assertEquals(SyncState.SYNCED, merged.syncState)
            val resent = server.mutations.last { it.section == RunSection.REPORT }
            assertNotEquals(original.mutationId, resent.mutationId.toString())
            assertEquals(merged.report!!.toDto(), server.run(runId.value).report)
            assertEquals(JudgementStatus.PASSED.name, server.run(runId.value).judgement?.status)
        }

    @Test
    fun `종료된 tracking은 서버 값을 기준으로 로컬에서만 보충한 묶음을 살린다`() =
        runTest {
            val other = maintenance()
            server.put(other.toServerDto())
            coordinator.syncNow()
            // 다른 기기가 GAP 묶음을 먼저 보충했다.
            val serverGap = listOf(Split(0, 1000.0, 400_000, 400.0))
            server.update(other.id.value) { run ->
                run
                    .copy(
                        tracking =
                            run.tracking!!.copy(
                                gapSplits =
                                    serverGap.map {
                                        SplitDto(it.index, it.distanceMeters, it.movingMs, it.paceSecPerKm)
                                    },
                            ),
                    ).bump(RunSection.TRACKING)
            }
            // 이 기기는 아직 안 보낸 FATIGUE 묶음을 갖고 있다.
            val evaluation = sample(SampleScenario.FATIGUE).mapNotNull { it.tracking.fatigueEvaluation }.first()
            runs.supplementTracking(other.id, TrackingSupplement.Fatigue(other.tracking.fatigueSignals, evaluation))

            coordinator.syncNow()

            val merged = stored(other.id)
            assertEquals(serverGap, merged.tracking.gapSplits)
            assertEquals(evaluation, merged.tracking.fatigueEvaluation)
            // 종료 시각·완료 여부 같은 확정 값과 시작 조건은 서버 값 그대로다.
            assertEquals(other.tracking.endedAt, merged.tracking.endedAt)
            assertEquals(other.tracking.completed, merged.tracking.completed)
            assertEquals(other.tracking.goalCompletedAt, merged.tracking.goalCompletedAt)
            assertEquals(other.start, merged.start)
            assertEquals(other.judgement, merged.judgement)
            assertTrue(account.outbox().isEmpty())
            assertEquals(merged.tracking.toDto(), server.run(other.id.value).tracking)
        }

    @Test
    fun `서버가 이미 FATIGUE 값을 가졌으면 그 값을 확정으로 두고 로컬 보충을 다시 보내지 않는다`() =
        runTest {
            val other = maintenance()
            server.put(other.toServerDto())
            coordinator.syncNow()
            val serverEvaluation = sample(SampleScenario.FATIGUE).mapNotNull { it.tracking.fatigueEvaluation }.first()
            // 다른 기기가 FATIGUE 묶음을 먼저 보충했다.
            server.update(other.id.value) { run ->
                val supplemented = other.tracking.copy(fatigueEvaluation = serverEvaluation).toDto()
                run.copy(tracking = supplemented).bump(RunSection.TRACKING)
            }
            // 이 기기도 오프라인에서 다른 값으로 보충했다.
            val localEvaluation = serverEvaluation.copy(evaluatedAt = serverEvaluation.evaluatedAt.plusSeconds(60))
            runs.supplementTracking(other.id, TrackingSupplement.Fatigue(other.tracking.fatigueSignals, localEvaluation))
            val sentBefore = server.mutations.size

            coordinator.syncNow()

            val trackingSent = server.mutations.drop(sentBefore).filter { it.section == RunSection.TRACKING }
            assertEquals(1, trackingSent.size)
            assertEquals(serverEvaluation, stored(other.id).tracking.fatigueEvaluation)
            assertEquals(server.run(other.id.value).tracking, stored(other.id).tracking.toDto())
            assertTrue(account.outbox().isEmpty())
            assertEquals(SyncState.SYNCED, stored(other.id).syncState)
        }

    @Test
    fun `두 기기가 따로 보충한 심박은 합쳐서 서버에 다시 보낸다`() =
        runTest {
            val other = maintenance()
            server.put(other.toServerDto())
            coordinator.syncNow()
            val at = other.startedAt
            val theirs = HeartRateSample(0, at.plusSeconds(60), 141, trusted = true, HeartRateSource.HEALTH_CONNECT)
            val mine = HeartRateSample(0, at.plusSeconds(120), 142, trusted = true, HeartRateSource.WATCH_RETRY)
            // 다른 기기가 먼저 심박을 보충했다.
            server.update(other.id.value) { run ->
                run.copy(tracking = other.tracking.copy(heartRateSamples = listOf(theirs)).toDto()).bump(RunSection.TRACKING)
            }
            // 이 기기는 오프라인에서 다른 시각을 보충했다.
            runs.supplementTracking(other.id, TrackingSupplement.HeartRate(listOf(mine)))

            coordinator.syncNow()

            val merged = stored(other.id).tracking.heartRateSamples.orEmpty()
            assertEquals(listOf(theirs.at, mine.at), merged.map { it.at })
            assertEquals(listOf(0, 1), merged.map { it.seq })
            assertEquals(server.run(other.id.value).tracking, stored(other.id).tracking.toDto())
        }

    @Test
    fun `411 서버 revision이 그대로여도 이전에 거절된 tracking을 다시 읽고 병합해 전송한다`() =
        runTest {
            val other = maintenance()
            server.put(other.toServerDto())
            coordinator.syncNow()
            val sample = HeartRateSample(0, other.startedAt.plusSeconds(60), 142, true, HeartRateSource.WATCH_RETRY)
            runs.supplementTracking(other.id, TrackingSupplement.HeartRate(listOf(sample)))
            val row = account.outbox().single()
            account.db.outboxDao().update(
                row.copy(state = SyncState.CONFLICT, attempts = 1, lastError = "CONFLICT:INVALID_TRANSITION"),
            )
            // cursor는 이미 이 run을 지났다. 서버 배포만으로는 run 변경분이 새로 생기지 않는다.
            coordinator.syncNow()

            assertTrue(account.outbox().isEmpty())
            assertEquals(SyncState.SYNCED, stored(other.id).syncState)
            assertEquals(listOf(sample), stored(other.id).tracking.heartRateSamples)
            assertEquals(stored(other.id).tracking.toDto(), server.run(other.id.value).tracking)
            assertNotEquals(
                row.mutationId,
                server.mutations
                    .last()
                    .mutationId
                    .toString(),
            )
        }

    @Test
    fun `411 피로 재계산은 같은 최초 평가와 심박 집합일 때만 병합에서 보존한다`() {
        val other = maintenance()
        val evaluation = sample(SampleScenario.FATIGUE).mapNotNull { it.tracking.fatigueEvaluation }.first()
        val live = HeartRateSample(0, other.startedAt.plusSeconds(60), 140, true, HeartRateSource.WATCH_LIVE)
        val retry = HeartRateSample(1, other.startedAt.plusSeconds(120), 145, true, HeartRateSource.WATCH_RETRY)
        val serverRecord = other.copy(tracking = other.tracking.copy(heartRateSamples = listOf(live), fatigueEvaluation = evaluation))
        val recalculated = evaluation.copy(decouplingPct = 8.0, driftDetected = true)
        val local =
            serverRecord.copy(
                tracking = serverRecord.tracking.copy(heartRateSamples = listOf(live, retry), fatigueEvaluation = recalculated),
                supplementedGroups = setOf(TrackingSupplementGroup.HEART_RATE),
            )
        val merged = ConflictMerger.merge(local, serverRecord, setOf(RunSection.TRACKING))
        assertEquals(recalculated, merged.record.tracking.fatigueEvaluation)
        assertEquals(listOf(live, retry), merged.record.tracking.heartRateSamples)
        assertTrue(RunSection.TRACKING in merged.resend)

        val differentEvaluation =
            local.copy(
                tracking =
                    local.tracking.copy(
                        fatigueEvaluation = recalculated.copy(evaluatedAt = recalculated.evaluatedAt.plusSeconds(1)),
                    ),
            )
        assertEquals(
            evaluation,
            ConflictMerger
                .merge(
                    differentEvaluation,
                    serverRecord,
                    setOf(RunSection.TRACKING),
                ).record.tracking.fatigueEvaluation,
        )

        val newerServer =
            serverRecord.copy(
                tracking =
                    serverRecord.tracking.copy(
                        heartRateSamples =
                            listOf(
                                live,
                                HeartRateSample(1, other.startedAt.plusSeconds(180), 148, true, HeartRateSource.WATCH_RETRY),
                            ),
                    ),
            )
        assertEquals(
            evaluation,
            ConflictMerger
                .merge(
                    local,
                    newerServer,
                    setOf(RunSection.TRACKING),
                ).record.tracking.fatigueEvaluation,
        )
    }

    @Test
    fun `411 재거절된 새 mutation과 puller 재생성에도 전체 재조회는 한 시간 뒤에만 반복한다`() =
        runTest {
            val other = maintenance()
            server.put(other.toServerDto())
            coordinator.syncNow()
            val fullReadsBefore = server.requestedCursors.count { it == null }
            val sample = HeartRateSample(0, other.startedAt.plusSeconds(60), 142, true, HeartRateSource.WATCH_RETRY)
            runs.supplementTracking(other.id, TrackingSupplement.HeartRate(listOf(sample)))
            val originalId = account.outbox().single().mutationId
            server.rejectTracking = true

            coordinator.syncNow()

            val rejected = account.outbox().single()
            assertNotEquals(originalId, rejected.mutationId)
            assertEquals("CONFLICT:INVALID_TRANSITION", rejected.lastError)
            assertEquals(fullReadsBefore + 1, server.requestedCursors.count { it == null })
            coordinator.syncNow()
            val recreated = ChangePuller(OutboxWriter(ids), clock, RestoredRunListener {})
            recreated.pull(account.db, account.userId) { cursor ->
                RunPageResult.Loaded(requireNotNull(server.listRuns(cursor, 100).body()))
            }
            clock.advance(Duration.ofMinutes(59))
            coordinator.syncNow()
            assertEquals(fullReadsBefore + 1, server.requestedCursors.count { it == null })
            assertEquals(rejected.mutationId, account.outbox().single().mutationId)

            clock.advance(Duration.ofMinutes(1))
            server.rejectTracking = false
            coordinator.syncNow()
            assertEquals(fullReadsBefore + 2, server.requestedCursors.count { it == null })
            assertTrue(account.outbox().isEmpty())
            assertEquals(SyncState.SYNCED, stored(other.id).syncState)
        }

    @Test
    fun `411 미판정 평가의 심박 요약은 병합하되 로컬 DRIFT 신호는 얹지 않는다`() {
        val other = maintenance()
        val evaluation =
            sample(SampleScenario.FATIGUE)
                .mapNotNull { it.tracking.fatigueEvaluation }
                .first()
                .copy(evaluated = false, notEvaluatedReason = FatigueNotEvaluatedReason.TOO_SHORT)
        val heartRate = HeartRateSample(0, other.startedAt.plusSeconds(60), 142, true, HeartRateSource.WATCH_RETRY)
        val serverRecord =
            other.copy(
                tracking =
                    other.tracking.copy(
                        heartRateSamples = listOf(heartRate),
                        fatigueEvaluation = evaluation,
                        fatigueSignals = emptyList(),
                    ),
            )
        val drift =
            FatigueSignal(
                Id(UUID.randomUUID()),
                FatigueSignalKind.DRIFT,
                other.startedAt.plusSeconds(60),
                other.tracking.endedAt,
                emptyList(),
                emptyMap(),
                false,
                false,
                evaluation.ruleVersion,
            )
        val recalculated = evaluation.copy(decouplingPct = 8.0, driftDetected = true)
        val local =
            serverRecord.copy(
                tracking = serverRecord.tracking.copy(fatigueEvaluation = recalculated, fatigueSignals = listOf(drift)),
                supplementedGroups = setOf(TrackingSupplementGroup.HEART_RATE),
            )
        val merged = ConflictMerger.merge(local, serverRecord, setOf(RunSection.TRACKING)).record
        assertEquals(recalculated, merged.tracking.fatigueEvaluation)
        assertEquals(serverRecord.tracking.fatigueSignals, merged.tracking.fatigueSignals)
    }

    @Test
    fun `반영하지 못한 run이 있으면 그 페이지 cursor를 올리지 않아 다음 pull에서 다시 받는다`() =
        runTest {
            val good = maintenance()
            val broken = sample(SampleScenario.HIGH_HEART_RATE).first()
            // 이 앱이 모르는 kind라 읽을 수 없는 서버 값이다.
            server.put(broken.toServerDto().let { it.copy(start = it.start.copy(kind = "SPRINT")) })
            server.put(good.toServerDto())

            coordinator.syncNow()

            assertEquals(good.id, stored(good.id).id)
            assertEquals(null, runs.observe(broken.id).first())
            assertEquals(null, runsCursor())

            // 앱을 업데이트해 읽을 수 있게 된 상황. 서버에서는 다시 바뀌지 않았다.
            server.replace(broken.id.value) { broken.toServerDto() }
            coordinator.syncNow()

            assertEquals(broken.id, stored(broken.id).id)
            assertNotNull(runsCursor())
        }

    private suspend fun runsCursor(): String? =
        account.db
            .syncCursorDao()
            .get(account.userId.toString(), SyncCursorEntity.STREAM_RUNS)
            ?.cursor

    @Test
    fun `서버 응답과 Room 값이 필드 단위로 같다`() =
        runTest {
            val samples =
                listOf(SampleScenario.MAINTENANCE, SampleScenario.HIGH_HEART_RATE, SampleScenario.FATIGUE, SampleScenario.CHALLENGE_PASS)
                    .flatMap { sample(it) }
            samples.forEach { server.put(it.toServerDto()) }

            coordinator.syncNow()

            samples.forEach { sample ->
                val dto = server.run(sample.id.value)
                val room = stored(sample.id)
                assertEquals(dto.toDomain().getOrNull(), room)
                assertEquals(dto.start, room.toStartDto())
                assertEquals(dto.tracking, room.tracking.toDto())
                assertEquals(dto.report, room.report?.toDto())
                assertEquals(dto.judgement, room.judgement.toDto())
                val sync =
                    account.db
                        .runDao()
                        .getRun(sample.id.toString())!!
                        .sync
                assertEquals(dto.revision, sync.revision)
                assertEquals(dto.sectionRevisions.tracking, sync.trackingRevision)
                assertEquals(dto.sectionRevisions.judgement, sync.judgementRevision)
            }
            assertTrue(account.outbox().none { it.kind == OutboxKind.RUN })
            assertNotNull(
                account.db
                    .syncCursorDao()
                    .get(account.userId.toString(), SyncCursorEntity.STREAM_RUNS)
                    ?.cursor,
            )
        }

    @Test
    fun `TIMEZONE_CHANGED·WEEK_BOUNDARY·LADDER_REPLACED는 다시 열어도 다시 계산하지 않는다`() =
        runTest {
            val samples =
                listOf(SampleScenario.TIMEZONE_CHANGED, SampleScenario.WEEK_BOUNDARY, SampleScenario.LADDER_REPLACED)
                    .flatMap { sample(it) }
            samples.forEach { server.put(it.toServerDto()) }
            coordinator.syncNow()
            val first = samples.associate { it.id to stored(it.id) }

            // 기기 시간대가 바뀌고 같은 run을 다시 받아도(다른 영역 변경) 시작 조건·소속 주·확정 판정은 그대로다.
            clock.moveTo(ZoneId.of("America/Los_Angeles"))
            samples.forEach { sample -> server.update(sample.id.value) { it.bump(RunSection.TRACKING) } }
            coordinator.syncNow()

            samples.forEach { sample ->
                val again = stored(sample.id)
                assertEquals(sample.start.localDate, again.start.localDate)
                assertEquals(sample.start.belongingWeek, again.start.belongingWeek)
                assertEquals(sample.start.zoneId, again.start.zoneId)
                assertEquals(sample.start, again.start)
                assertEquals(sample.judgement, again.judgement)
                assertEquals(first.getValue(sample.id), again)
            }
        }

    @Test
    fun `다른 기기에서 완료된 run을 처음 받으면 SYNC_RESTORE를 한 번만 낸다`() =
        runTest {
            val events = mutableListOf<RunCompleted>()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { runs.completedEvents.collect { events += it } }
            val finished = maintenance()
            val inProgress =
                finished.copy(
                    tracking = Tracking.empty().copy(weather = finished.tracking.weather),
                    report = null,
                    judgement = Judgement.initial(),
                )
            server.put(inProgress.toServerDto(withTracking = false))

            coordinator.syncNow()
            assertTrue(events.isEmpty())
            assertEquals(null, account.db.runCompletionOriginDao().get(finished.id.toString()))

            server.update(finished.id.value) {
                finished
                    .toServerDto()
                    .copy(sectionRevisions = it.sectionRevisions)
                    .bump(RunSection.TRACKING)
                    .bump(RunSection.REPORT)
            }
            coordinator.syncNow()
            assertEquals(listOf(RunCompleted(finished.id, CompletionOrigin.SYNC_RESTORE)), events)
            assertEquals(
                CompletionOrigin.SYNC_RESTORE,
                account.db
                    .runCompletionOriginDao()
                    .get(finished.id.toString())
                    ?.origin,
            )

            // 같은 run이 다시 바뀌어 내려와도, 이 기기에서 끝낸 run이 되돌아와도 다시 내지 않는다.
            server.update(finished.id.value) { it.bump(RunSection.JUDGEMENT) }
            runs.start(RepositoryFixtures.maintenanceStart(runId = runId))
            runs.finish(runId, RepositoryFixtures.finished())
            coordinator.syncNow()
            coordinator.syncNow()
            assertEquals(
                listOf(RunCompleted(finished.id, CompletionOrigin.SYNC_RESTORE), RunCompleted(runId, CompletionOrigin.LOCAL_FINISH)),
                events,
            )
            assertEquals(
                CompletionOrigin.LOCAL_FINISH,
                account.db
                    .runCompletionOriginDao()
                    .get(runId.toString())
                    ?.origin,
            )
        }

    @Test
    fun `full pull stores restore origin without event subscriber and echo preserves watch origin`() =
        runTest {
            val restored = maintenance()
            server.put(restored.toServerDto())
            coordinator.syncNow()
            assertEquals(
                CompletionOrigin.SYNC_RESTORE,
                account.db
                    .runCompletionOriginDao()
                    .get(restored.id.toString())
                    ?.origin,
            )
            val original = account.db.runCompletionOriginDao().get(restored.id.toString())
            server.update(restored.id.value) { it.bump(RunSection.JUDGEMENT) }
            coordinator.syncNow()
            assertEquals(original, account.db.runCompletionOriginDao().get(restored.id.toString()))

            runs.start(RepositoryFixtures.maintenanceStart(runId = runId))
            assertEquals(DomainResult.Success(Unit), runs.finish(runId, RepositoryFixtures.finished(), CompletionOrigin.WATCH_TRANSFER))
            coordinator.syncNow()
            coordinator.syncNow()
            assertEquals(
                CompletionOrigin.WATCH_TRANSFER,
                account.db
                    .runCompletionOriginDao()
                    .get(runId.toString())
                    ?.origin,
            )
        }

    @Test
    fun `restore origin insert failure rolls back run and cursor and retry preserves server fields`() =
        runTest {
            val restored = maintenance()
            server.put(restored.toServerDto())
            account.failOn("run_completion_origins")
            coordinator.syncNow()
            assertEquals(null, runs.observe(restored.id).first())
            assertEquals(null, runsCursor())
            assertEquals(null, account.db.runCompletionOriginDao().get(restored.id.toString()))
            account.clearFailures("run_completion_origins")
            coordinator.syncNow()
            assertEquals(server.run(restored.id.value).toDomain().getOrNull(), stored(restored.id))
            assertEquals(
                CompletionOrigin.SYNC_RESTORE,
                account.db
                    .runCompletionOriginDao()
                    .get(restored.id.toString())
                    ?.origin,
            )
            assertNotNull(runsCursor())
        }

    @Test
    fun `cursor가 만료되면 처음부터 다시 받되 안 보낸 로컬 기록은 지우지 않는다`() =
        runTest {
            val other = maintenance()
            server.put(other.toServerDto())
            coordinator.syncNow()
            runs.start(RepositoryFixtures.maintenanceStart(runId = runId))
            runs.appendTracking(runId, RepositoryFixtures.progressPatch())
            server.expireCursors = true

            coordinator.syncNow()

            assertEquals(other.id, stored(other.id).id)
            assertEquals(listOf("tracking"), account.outbox().map { it.section })
            assertEquals(SyncState.PENDING, stored().syncState)
        }

    private companion object {
        @Suppress("DEPRECATION")
        val REPORT =
            ReportDto(
                perceivedExertion = 3,
                inRangeTimeRatio = 0.8,
                splitPaceVariationSecPerKm = null,
                passed = true,
                calories = null,
                targetDistanceMeasurement = null,
                recommendation = null,
                ruleVersion = "009-1",
                splitPaceCv = 0.01,
            )
    }
}

private fun RunRecord.toServerDto(withTracking: Boolean = true): RunDto =
    RunDto(
        id = id.value,
        userId = userId.value,
        contractVersion = NetworkJson.CONTRACT_VERSION,
        start = toStartDto(),
        tracking = if (withTracking) tracking.toDto() else null,
        report = report?.toDto(),
        judgement = judgement.toDto(),
        sectionRevisions = SectionRevisionsDto(1, if (withTracking) 1 else 0, if (report != null) 1 else 0, 1),
        revision = 4,
        updatedAt = startedAt,
    )

private fun RunDto.bump(section: RunSection): RunDto {
    val r = sectionRevisions
    val revisions =
        when (section) {
            RunSection.START -> r.copy(start = r.start + 1)
            RunSection.TRACKING -> r.copy(tracking = r.tracking + 1)
            RunSection.REPORT -> r.copy(report = r.report + 1)
            RunSection.JUDGEMENT -> r.copy(judgement = r.judgement + 1)
        }
    return copy(sectionRevisions = revisions, revision = revision + 1)
}

private fun RunDto.sectionRevision(section: RunSection): Long =
    when (section) {
        RunSection.START -> sectionRevisions.start
        RunSection.TRACKING -> sectionRevisions.tracking
        RunSection.REPORT -> sectionRevisions.report
        RunSection.JUDGEMENT -> sectionRevisions.judgement
    }

/** run endpoint 두 개만 흉내 낸다. 변경마다 changeSeq를 올리고 GET /me/runs는 cursor 뒤 변경분을 changeSeq 순서로 준다. */
private class RunServerStub(
    private val userId: UUID,
    private val now: () -> Instant,
) : FoundationApi by unsupported() {
    private val runs = linkedMapOf<UUID, RunDto>()
    private val seqs = mutableMapOf<UUID, Long>()
    private var changeSeq = 0L
    val mutations = mutableListOf<RunMutationDto>()
    val requestedCursors = mutableListOf<String?>()
    var rejectTracking = false

    // foundation:sync 응답으로 돌려줄 서버 상태와 받은 mutation.
    var foundation: FoundationStateDto? = null
    val foundationMutations = mutableListOf<FoundationMutationDto>()

    // true면 변경분 조회가 빈 페이지를 준다(아직 못 받은 상황).
    var hideChanges = false
    var expireCursors = false

    fun run(id: UUID): RunDto = runs.getValue(id)

    fun put(run: RunDto) = save(run)

    // changeSeq를 올리지 않고 값만 바꾼다. 클라이언트가 읽는 방식만 달라진 상황을 흉내 낸다.
    fun replace(
        id: UUID,
        change: (RunDto) -> RunDto,
    ) {
        runs[id] = change(runs.getValue(id))
    }

    fun update(
        id: UUID,
        change: (RunDto) -> RunDto,
    ) = save(change(runs.getValue(id)).copy(updatedAt = now()))

    private fun save(run: RunDto) {
        runs[run.id] = run
        seqs[run.id] = ++changeSeq
    }

    override suspend fun syncRuns(body: RunBatchDto): Response<BatchResultDto> =
        Response.success(BatchResultDto(body.items.map { apply(it) }))

    override suspend fun syncFoundation(body: FoundationMutationDto): Response<FoundationStateDto> {
        foundationMutations += body
        return Response.success(requireNotNull(foundation))
    }

    override suspend fun listRuns(
        cursor: String?,
        limit: Int?,
    ): Response<RunPageDto> {
        requestedCursors += cursor
        if (expireCursors && cursor != null) {
            expireCursors = false
            val error = NetworkJson.json.encodeToString(ErrorDto.serializer(), error("CURSOR_EXPIRED"))
            return Response.error(410, error.toResponseBody("application/json".toMediaType()))
        }
        val from = cursor?.toLong() ?: 0
        if (hideChanges) return Response.success(RunPageDto(emptyList(), from.toString(), hasMore = false))
        val changed = seqs.entries.filter { it.value > from }.sortedBy { it.value }
        val page = changed.take(limit ?: 100)
        val next = page.lastOrNull()?.value ?: from
        return Response.success(RunPageDto(page.map { runs.getValue(it.key) }, next.toString(), hasMore = page.size < changed.size))
    }

    private fun apply(item: RunMutationDto): BatchItemResultDto {
        mutations += item
        val json = NetworkJson.json
        val existing = runs[item.runId]
        if (item.section == RunSection.START) {
            if (existing != null) return result(item, existing, "CONFLICT", error("START_ALREADY_EXISTS"))
            val created =
                RunDto(
                    item.runId,
                    userId,
                    NetworkJson.CONTRACT_VERSION,
                    json.decodeFromJsonElement<RunStartDto>(item.payload),
                    null,
                    null,
                    null,
                    SectionRevisionsDto(1, 0, 0, 0),
                    1,
                    now(),
                )
            save(created)
            return result(item, created, "APPLIED", null)
        }
        existing ?: return result(item, null, "REJECTED", error("RUN_NOT_FOUND"))
        if (item.baseRevision != existing.sectionRevision(item.section)) {
            return result(item, existing, "CONFLICT", error("REVISION_CONFLICT"))
        }
        if (rejectTracking && item.section == RunSection.TRACKING) {
            return result(item, existing, "CONFLICT", error("INVALID_TRANSITION"))
        }
        val updated =
            when (item.section) {
                RunSection.TRACKING -> existing.copy(tracking = json.decodeFromJsonElement<TrackingDto>(item.payload))
                RunSection.REPORT -> existing.copy(report = json.decodeFromJsonElement<ReportDto>(item.payload))
                RunSection.JUDGEMENT -> existing.copy(judgement = json.decodeFromJsonElement<JudgementDto>(item.payload))
                RunSection.START -> existing
            }.bump(item.section).copy(updatedAt = now())
        save(updated)
        return result(item, updated, "APPLIED", null)
    }

    private fun result(
        item: RunMutationDto,
        run: RunDto?,
        status: String,
        error: ErrorDto?,
    ) = BatchItemResultDto(item.mutationId, item.runId, status, run?.revision, run?.sectionRevision(item.section), run?.updatedAt, error)

    private fun error(code: String) = ErrorDto(ErrorBodyDto(code, code, "stub", kotlinx.serialization.json.JsonObject(emptyMap())))
}

private fun unsupported(): FoundationApi =
    Proxy.newProxyInstance(FoundationApi::class.java.classLoader, arrayOf(FoundationApi::class.java)) { _, method, _ ->
        throw UnsupportedOperationException(method.name)
    } as FoundationApi

private object NoopScheduler : SyncScheduler {
    override fun enqueue(
        userId: Id,
        delay: java.time.Duration,
    ) = Unit

    override fun cancel(userId: Id) = Unit
}

/** 1.6.0 여정과 그 여정을 가리키는 첫 스테이지(T221). */
internal fun journeyFixture(userId: Id): Pair<Journey, StageState> {
    val ladderId = Id(UUID.fromString("eeeeeeee-eeee-4eee-8eee-000000000221"))
    val fixed = Goal(Axis.DURATION, durationMs = 1_800_000)
    val journey =
        Journey(
            id = Id(UUID.fromString("eeeeeeee-eeee-4eee-8eee-000000000222")),
            userId = userId,
            kind = JourneyKind.EXTEND,
            axis = Axis.DURATION,
            fixedGoal = fixed,
            finalGoal = fixed.copy(distanceMeters = 5000.0),
            ladderId = ladderId,
            stageCount = 12,
            startBasis = JourneyStartBasis.MEASUREMENT,
            startBasisId = Id(UUID.fromString("eeeeeeee-eeee-4eee-8eee-000000000223")),
            startedAt = RunFixtures.START,
            endedAt = null,
            endReason = null,
        )
    val stage =
        StageState(
            userId = userId,
            currentStageNumber = 1,
            reachedAt = RunFixtures.START,
            axis = Axis.DURATION,
            maintenanceGoal = fixed.copy(distanceMeters = 3000.0),
            challengeGoal = fixed.copy(distanceMeters = 3200.0),
            targetPace = PaceRange(390.0, 430.0),
            ladderId = ladderId,
            firstStageNumber = 1,
            firstStageGoal = fixed.copy(distanceMeters = 3000.0),
            assessmentId = journey.startBasisId!!,
            weeklyCompletedRuns = 0,
            belongingWeek = java.time.LocalDate.of(2026, 10, 19),
            journeyId = journey.id,
            journeyKind = journey.kind,
        )
    return journey to stage
}
