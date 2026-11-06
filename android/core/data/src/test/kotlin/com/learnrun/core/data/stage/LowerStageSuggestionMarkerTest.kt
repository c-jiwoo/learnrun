package com.learnrun.core.data.stage

import android.content.Context
import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import com.learnrun.core.data.db.LearnRunDatabase
import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.db.mapper.toDomain
import com.learnrun.core.data.db.mapper.toEntity
import com.learnrun.core.data.onboarding.toEntity
import com.learnrun.core.data.repository.TestAccount
import com.learnrun.core.data.stage.room.toEntity
import com.learnrun.core.data.stage.usecase.ObserveTodayRunPlan
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.stage.StageState
import com.learnrun.core.domain.stage.StageRuleEngineImpl
import com.learnrun.core.domain.stage.WeeklyPlanner
import com.learnrun.core.domain.stage.model.StageReadiness
import com.learnrun.core.domain.stage.model.WeeklyRunGuide
import com.learnrun.core.fixtures.SampleRunGenerator
import com.learnrun.core.fixtures.SampleScenario
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LowerStageSuggestionMarkerTest {
    private lateinit var account: TestAccount
    private lateinit var clock: FixedClock
    private lateinit var state: StageState
    private lateinit var guide: WeeklyRunGuide
    private lateinit var marker: LowerStageSuggestionMarkerImpl
    private val now = Instant.parse("2026-10-19T00:00:00Z")
    private val week = LocalDate.of(2026, 10, 19)
    private val zone = ZoneId.of("Asia/Seoul")
    private val success = DomainResult.Success(Unit)

    @Before
    fun setUp() =
        runTest {
            account = TestAccount.open()
            clock = FixedClock(now, zone)
            val sample = SampleRunGenerator.generate(SampleScenario.STAGE_WEEK_3X_FRESH, 55, clock, account.userId).asJourneyAccount()
            state = sample.stageState!!.copy(reachedAt = now.minus(Duration.ofDays(21)))
            guide = sample.weeklyRunGuides.single().copy(recognizedRunIds = setOf(Id(UUID(0, 555))))
            account.db.stageDao().upsertStage(state.toEntity())
            account.db.weeklyRunGuideDao().merge(guide.toEntity())
            marker = LowerStageSuggestionMarkerImpl(account.databases, clock)
        }

    @After
    fun tearDown() = account.close()

    @Test
    fun `최초 노출만 저장하며 동시 호출과 재호출은 최초 시각과 다른 상태를 보존한다`() =
        runTest {
            val beforeState = account.db.stageDao().getStage(account.userId.toString())
            val beforeOutbox = account.outbox()
            assertTrue(eligible())
            val results = List(8) { async(Dispatchers.IO) { mark() } }.awaitAll()
            assertTrue(results.all { it == success })
            assertFalse(eligible())
            clock.advance(Duration.ofHours(2))
            assertEquals(
                success,
                LowerStageSuggestionMarkerImpl(account.databases, clock).markShown(state.ladderId, state.currentStageNumber, week),
            )
            assertEquals(guide.copy(lowerStageSuggestedAt = now), storedGuide())
            assertEquals(beforeState, account.db.stageDao().getStage(account.userId.toString()))
            assertEquals(beforeOutbox, account.outbox())
        }

    @Test
    fun `이전 주와 다른 사다리와 다른 현재 단계 콜백은 안내를 만들거나 기록하지 않는다`() =
        runTest {
            assertEquals(success, marker.markShown(state.ladderId, state.currentStageNumber, week.minusWeeks(1)))
            assertEquals(success, marker.markShown(state.ladderId, state.currentStageNumber, week.plusWeeks(1)))
            assertEquals(success, marker.markShown(Id(UUID(0, 999)), state.currentStageNumber, week))
            assertEquals(success, marker.markShown(state.ladderId, state.currentStageNumber + 1, week))
            assertEquals(guide, storedGuide())
            assertNull(account.db.weeklyRunGuideDao().get(account.userId.toString(), week.minusWeeks(1)))
            assertNull(account.db.weeklyRunGuideDao().get(account.userId.toString(), week.plusWeeks(1)))
        }

    @Test
    fun `월요일 경계와 시간대 변경 뒤 이전 주 화면은 어느 주에도 기록하지 않는다`() =
        runTest {
            clock.advance(Duration.ofDays(7))
            val nextGuide = guide.copy(weekStart = week.plusWeeks(1))
            account.db.weeklyRunGuideDao().merge(nextGuide.toEntity())
            assertEquals(success, mark())
            assertEquals(guide, storedGuide())
            assertNull(
                account.db
                    .weeklyRunGuideDao()
                    .get(account.userId.toString(), nextGuide.weekStart)!!
                    .guide.lowerStageSuggestedAt,
            )
            clock.advance(Duration.ofDays(-7).minusHours(9).plusMinutes(30))
            clock.moveTo(ZoneId.of("America/Los_Angeles"))
            assertEquals(success, mark())
            assertEquals(guide, storedGuide())
        }

    @Test
    fun `다음 주는 새 안내에서 다시 자격을 평가하고 표시한 주만 기록한다`() =
        runTest {
            mark()
            clock.advance(Duration.ofDays(7))
            val next = guide.copy(weekStart = week.plusWeeks(1))
            account.db.weeklyRunGuideDao().merge(next.toEntity())
            assertTrue(WeeklyPlanner().shouldSuggestLowerStage(state, next, clock))
            assertEquals(success, marker.markShown(state.ladderId, state.currentStageNumber, next.weekStart))
            assertEquals(now, storedGuide().lowerStageSuggestedAt)
            assertEquals(
                clock.now(),
                account.db
                    .weeklyRunGuideDao()
                    .get(account.userId.toString(), next.weekStart)!!
                    .guide.lowerStageSuggestedAt,
            )
        }

    @Test
    fun `첫 단계와 승급 직후와 상태 없음은 기록하지 않는다`() =
        runTest {
            for (notEligible in listOf(
                state.copy(firstStageNumber = 31, currentStageNumber = 31),
                state.copy(currentStageNumber = state.currentStageNumber + 1, reachedAt = now),
            )) {
                account.db.stageDao().upsertStage(notEligible.toEntity())
                assertEquals(success, marker.markShown(notEligible.ladderId, notEligible.currentStageNumber, week))
                assertEquals(guide, storedGuide())
            }
            account.db.openHelper.writableDatabase
                .execSQL("DELETE FROM stage_states")
            assertEquals(success, mark())
            assertEquals(guide, storedGuide())
        }

    @Test
    fun `이번 주 안내가 없어도 오래된 콜백은 안내를 만들지 않는다`() =
        runTest {
            account.db.openHelper.writableDatabase
                .execSQL("DELETE FROM weekly_run_guide_runs")
            account.db.openHelper.writableDatabase
                .execSQL("DELETE FROM weekly_run_guides")
            assertEquals(success, mark())
            assertNull(account.db.weeklyRunGuideDao().get(account.userId.toString(), week))
        }

    @Test
    fun `다른 계정으로 전환하면 이전 화면 식별자로 새 계정 안내를 기록하지 않는다`() =
        runTest {
            val other = Id(UUID(0, 556))
            account.databases.open(other)
            val otherState = state.copy(userId = other, ladderId = Id(UUID(0, 557)))
            val otherGuide = guide.copy(userId = other)
            account.db.stageDao().upsertStage(otherState.toEntity())
            account.db.weeklyRunGuideDao().merge(otherGuide.toEntity())
            assertEquals(success, mark())
            assertEquals(
                otherGuide,
                account.db
                    .weeklyRunGuideDao()
                    .get(other.toString(), week)!!
                    .toDomain(),
            )
            account.databases.lock()
            assertEquals(DomainResult.Failure(DomainError.Unauthenticated), mark())
        }

    @Test
    fun `쓰기 실패는 저장하지 않고 기존 write 규칙으로 반환한다`() =
        runTest {
            account.failOn("weekly_run_guides", "UPDATE")
            assertEquals(DomainResult.Failure(DomainError.Unavailable()), mark())
            assertEquals(guide, storedGuide())
            account.clearFailures("weekly_run_guides", "UPDATE")
            assertEquals(success, mark())
            assertFalse(eligible())
        }

    @Test
    fun `트랜잭션 대기 중 취소는 노출 시각을 남기지 않는다`() =
        runTest {
            val entered = CompletableDeferred<Unit>()
            val holding =
                async(Dispatchers.IO) {
                    account.db.withTransaction {
                        entered.complete(Unit)
                        awaitCancellation()
                    }
                }
            entered.await()
            val waiting = async(start = CoroutineStart.UNDISPATCHED) { mark() }
            waiting.cancelAndJoin()
            holding.cancelAndJoin()
            assertTrue(waiting.isCancelled)
            assertEquals(guide, storedGuide())
        }

    @Test
    fun `트랜잭션 대기 중 월요일이나 승급을 지나면 새 상태를 읽어 이전 화면 기록을 무시한다`() =
        runTest {
            for (crossMonday in listOf(false, true)) {
                account.db.stageDao().upsertStage(state.toEntity())
                val entered = CompletableDeferred<Unit>()
                val release = CompletableDeferred<Unit>()
                val holding =
                    async(Dispatchers.IO) {
                        account.db.withTransaction {
                            entered.complete(Unit)
                            release.await()
                            if (!crossMonday) {
                                account.db.stageDao().upsertStage(
                                    state.copy(currentStageNumber = state.currentStageNumber + 1, reachedAt = now).toEntity(),
                                )
                            }
                        }
                    }
                entered.await()
                val waiting = async(start = CoroutineStart.UNDISPATCHED) { mark() }
                if (crossMonday) clock.advance(Duration.ofDays(7))
                release.complete(Unit)
                holding.await()
                assertEquals(success, waiting.await())
                assertEquals(guide, storedGuide())
                assertNull(account.db.weeklyRunGuideDao().get(account.userId.toString(), week.plusWeeks(1)))
            }
        }

    @Test
    fun `시계에서 발생한 취소도 성공으로 숨기지 않는다`() =
        runTest {
            val cancelled = CancellationException("cancel clock")
            val cancelling =
                object : Clock {
                    override fun now(): Instant = throw cancelled

                    override fun zoneId() = zone
                }
            try {
                LowerStageSuggestionMarkerImpl(account.databases, cancelling).markShown(state.ladderId, state.currentStageNumber, week)
                error("취소가 전파되어야 한다")
            } catch (actual: CancellationException) {
                assertTrue(generateSequence<Throwable>(actual) { it.cause }.any { it === cancelled })
            }
            assertEquals(guide, storedGuide())
        }

    @Test
    fun `DB를 다시 열고 새 조회기를 만들어도 노출 시각을 보존한다`() =
        runTest {
            val context = ApplicationProvider.getApplicationContext<Context>()
            val provider =
                UserDatabaseProvider(context) { ctx, name ->
                    Room.databaseBuilder(ctx, LearnRunDatabase::class.java, name).allowMainThreadQueries().build()
                }
            provider.delete(account.userId)
            try {
                val db = provider.open(account.userId)
                val sample = SampleRunGenerator.generate(SampleScenario.STAGE_WEEK_3X_FRESH, 55, clock, account.userId).asJourneyAccount()
                db.userProfileDao().upsert(sample.profile.toEntity(null, null))
                db.stageDao().upsertMeasurements(sample.measurements.map { it.toEntity() })
                db.stageDao().upsertReservations(sample.ladderReservations.map { it.toEntity() })
                db.stageLadderDao().insert(sample.stageLadders.single().toEntity())
                db.journeyDao().upsertJourneys(sample.journeys.map { it.toEntity() })
                db.stageDao().upsertStage(state.toEntity())
                db.weeklyRunGuideDao().merge(guide.toEntity())
                assertTrue(reader(provider).observe().first().lowerStageSuggestion)
                assertEquals(
                    success,
                    LowerStageSuggestionMarkerImpl(provider, clock).markShown(state.ladderId, state.currentStageNumber, week),
                )
                provider.lock()
                provider.open(account.userId)
                val after = reader(provider).observe().first()
                assertEquals(StageReadiness.READY, after.readiness)
                assertFalse(after.lowerStageSuggestion)
                assertEquals(
                    now,
                    provider
                        .require()
                        .weeklyRunGuideDao()
                        .get(account.userId.toString(), week)!!
                        .guide.lowerStageSuggestedAt,
                )
            } finally {
                provider.delete(account.userId)
            }
        }

    private fun reader(provider: UserDatabaseProvider) =
        ObserveTodayRunPlan(
            provider,
            clock,
            StageRuleEngineImpl(),
            OutboxWriter(SeededIdGenerator(55)),
            ClockTicker(ApplicationProvider.getApplicationContext(), clock) { awaitCancellation() },
        )

    private suspend fun mark() = marker.markShown(state.ladderId, state.currentStageNumber, week)

    private suspend fun storedGuide() =
        account.db
            .weeklyRunGuideDao()
            .get(account.userId.toString(), week)!!
            .toDomain()

    private suspend fun eligible() =
        WeeklyPlanner().shouldSuggestLowerStage(
            account.db
                .stageDao()
                .getStage(account.userId.toString())!!
                .toDomain(),
            storedGuide(),
            clock,
        )
}
