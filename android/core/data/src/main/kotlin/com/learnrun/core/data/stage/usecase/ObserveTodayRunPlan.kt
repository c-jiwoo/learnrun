package com.learnrun.core.data.stage.usecase

import androidx.room.withTransaction
import com.learnrun.core.data.db.LearnRunDatabase
import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.db.mapper.toDomain
import com.learnrun.core.data.db.mapper.toEntity
import com.learnrun.core.data.db.mapper.toId
import com.learnrun.core.data.repository.observeAccount
import com.learnrun.core.data.stage.ClockTicker
import com.learnrun.core.data.stage.room.StageRuleCursorEntity
import com.learnrun.core.data.stage.room.toEntity
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.common.isSuccess
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Experience
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.UserProfile
import com.learnrun.core.domain.port.StageRuleEngine
import com.learnrun.core.domain.stage.SelectionPolicy
import com.learnrun.core.domain.stage.TodayRunPlanReader
import com.learnrun.core.domain.stage.WeekCalendar
import com.learnrun.core.domain.stage.WeeklyPlanner
import com.learnrun.core.domain.stage.model.ChallengeAvailability
import com.learnrun.core.domain.stage.model.IntervalStyle
import com.learnrun.core.domain.stage.model.RunSelection
import com.learnrun.core.domain.stage.model.RunSlotKind
import com.learnrun.core.domain.stage.model.StageReadiness
import com.learnrun.core.domain.stage.model.StageRuleCursor
import com.learnrun.core.domain.stage.model.StageSelection
import com.learnrun.core.domain.stage.model.TodayRunPlan
import com.learnrun.core.domain.stage.model.WeeklyPreparationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import javax.inject.Singleton

/** 계정 Room의 한 시점에서 계획을 읽고, 바뀐 주간 평가 결과만 같은 트랜잭션으로 저장한다. */
@Singleton
class ObserveTodayRunPlan
    @Inject
    constructor(
        private val databases: UserDatabaseProvider,
        private val clock: Clock,
        private val engine: StageRuleEngine,
        private val outbox: OutboxWriter,
        private val ticker: ClockTicker,
    ) : TodayRunPlanReader {
        private val selectionPolicy = SelectionPolicy()
        private val planner = WeeklyPlanner()
        private val evaluation = Mutex()
        private var lastPlan: TodayRunPlan? = null

        operator fun invoke(): Flow<TodayRunPlan> = observe()

        override fun observe(): Flow<TodayRunPlan> =
            databases
                .observeAccount(
                    locked = flow { emit(evaluation.withLock { versioned(locked(StageReadiness.NEEDS_ONBOARDING)) }) },
                ) { db, userId ->
                    // DB 변경과 tick은 재조회 신호다. 실제 값은 아래 한 트랜잭션에서 함께 읽는다.
                    val invalidations =
                        db.invalidationTracker
                            .createFlow(
                                "user_profiles",
                                "stage_states",
                                "stage_ladders",
                                "weekly_run_guides",
                                "weekly_run_guide_runs",
                                "stage_rule_cursor",
                                "ladder_reservations",
                                "goal_change_reservations",
                                "onboarding_progress",
                                "measurement_results",
                                "runs",
                            )
                    combine(invalidations, ticker.observeNow()) { _, _ -> Unit }
                        .mapNotNull {
                            evaluation.withLock {
                                val plan = db.withTransaction { readAndPrepare(db, userId) }
                                // 계정 전환 중 끝난 이전 DB 조회 결과를 노출하지 않는다.
                                if (databases.current.value?.database === db) versioned(plan) else null
                            }
                        }.catch { cause ->
                            currentCoroutineContext().ensureActive()
                            // provider는 DB를 닫은 뒤 current를 바꾼다. 게시 전 닫힌 DB 오류도 이전 관찰에서만 버린다.
                            // 열린 현재 DB의 오류는 화면 경계가 재시도하고, 취소는 그대로 전파한다.
                            if (cause is CancellationException || cause !is IllegalStateException ||
                                db.isOpen
                            ) {
                                throw cause
                            }
                            // close와 새 계정 게시 사이만 기다린다. 새 DB 생성 실패로 current가 남으면
                            // 원래 오류를 화면의 재시도 경계로 돌려보낸다.
                            if (withTimeoutOrNull(CLOSED_DATABASE_WAIT_MS) {
                                    databases.current.first { it?.database !== db }
                                    true
                                } != true
                            ) {
                                throw cause
                            }
                        }
                }.buffer(0)
                .distinctUntilChanged()

        private suspend fun readAndPrepare(
            db: LearnRunDatabase,
            userId: Id,
        ): TodayRunPlan {
            // 한 평가 안에서는 시각·시간대를 고정한다.
            val now = clock.now()
            val zone = clock.zoneId()
            val evaluationClock =
                object : Clock {
                    override fun now() = now

                    override fun zoneId() = zone
                }
            val owner = userId.toString()
            val profile = db.userProfileDao().get(owner)?.toDomain()
            if (profile == null || !profile.hasStageInputs(now.atZone(zone).year)) {
                return locked(StageReadiness.NEEDS_ONBOARDING)
            }
            val state = db.stageDao().getStage(owner)?.toDomain()
            if (state == null) {
                if (db.onboardingProgressDao().get(owner)?.completedAt == null) {
                    return locked(StageReadiness.NEEDS_ONBOARDING)
                }
                return locked(
                    if (db.hasValidMeasurement(owner)) StageReadiness.NEEDS_LADDER_SELECTION else StageReadiness.NEEDS_FIRST_ASSESSMENT,
                )
            }
            // 정상 복원된 상태는 과거 onboarding_progress·측정 상세 행이 없어도 유지한다.
            val ladder = db.stageLadderDao().get(state.ladderId.toString())?.toDomain()
            val maintenance =
                selectionPolicy.resolve(state, ladder, RunSelection(RunSlotKind.MAINTENANCE), profile).getOrNull()
                    ?: return locked(StageReadiness.NEEDS_LADDER_SELECTION)
            val challengeTarget = selectionPolicy.resolve(state, ladder, RunSelection(RunSlotKind.CHALLENGE), profile).getOrNull()
            val week = WeekCalendar.weekOf(now, zone)
            val savedGuide = db.weeklyRunGuideDao().get(owner, week)?.toDomain()
            val savedCursor = db.stageRuleCursorDao().get(owner)
            val reservations = db.stageDao().listReservations(owner).map { it.toDomain() }
            val decision =
                engine.prepare(
                    state,
                    reservations,
                    evaluationClock,
                    WeeklyPreparationContext(
                        weeklyFrequency = checkNotNull(profile.weeklyFrequency),
                        guide = savedGuide,
                        cursor = savedCursor?.let { StageRuleCursor(userId, it.lastEvaluatedAt, it.lastEvaluatedWeek, it.zoneId) },
                    ),
                )
            // T029에서는 T027의 주 전환만 저장한다. 예약 적용·취소·교체는 Phase 8에서 맡는다.
            val prepared = checkNotNull(decision.stageState)
            val lowerStageTargets =
                (prepared.firstStageNumber until prepared.currentStageNumber).associateWith { number ->
                    checkNotNull(
                        selectionPolicy
                            .resolve(
                                prepared,
                                ladder,
                                RunSelection(RunSlotKind.MAINTENANCE, StageSelection.Lower(number)),
                                profile,
                            ).getOrNull(),
                    )
                }
            decision.weeklyGuide?.takeIf { it != savedGuide }?.let { db.weeklyRunGuideDao().merge(it.toEntity()) }
            decision.cursor?.let {
                val entity = StageRuleCursorEntity(owner, it.lastEvaluatedAt, it.lastEvaluatedWeek, it.zoneId)
                if (entity != savedCursor) db.stageRuleCursorDao().upsert(entity)
            }
            if (prepared != state) {
                db.stageDao().upsertStage(prepared.toEntity())
                outbox.foundation(db, userId, prepared.ladderId, stage = prepared)
            }
            val guide = checkNotNull(savedGuide ?: decision.weeklyGuide)
            val challenge =
                challengeTarget?.let {
                    ChallengeAvailability.Available(checkNotNull(it.challengeStageNumber), it.goal, it.paceRange)
                } ?: ChallengeAvailability.MaxStageReached
            val scheduledKind = planner.nextDefaultKind(guide.weeklyFrequency, guide.completedRuns)
            val defaultKind =
                if (scheduledKind == RunSlotKind.CHALLENGE &&
                    challengeTarget == null
                ) {
                    RunSlotKind.MAINTENANCE
                } else {
                    scheduledKind
                }
            return TodayRunPlan(
                version = 0,
                readiness = StageReadiness.READY,
                axis = prepared.axis,
                currentStageNumber = prepared.currentStageNumber,
                ladderId = prepared.ladderId,
                weekStart = guide.weekStart,
                weeklyFrequency = guide.weeklyFrequency,
                completedRuns = guide.completedRuns,
                nextSlotIndex = planner.nextSlotIndex(guide.completedRuns),
                defaultKind = defaultKind,
                defaultSelection = RunSelection(defaultKind),
                selectableStages = prepared.firstStageNumber..prepared.currentStageNumber,
                challenge = challenge,
                intervalStyle = if (profile.experience == Experience.NEW) IntervalStyle.WALK_RUN else IntervalStyle.STANDARD,
                maintenance = maintenance,
                lowerStageTargets = lowerStageTargets,
                judgementPendingRunIds = db.pendingRecordChallenges(owner),
                lowerStageSuggestion = planner.shouldSuggestLowerStage(prepared, guide, evaluationClock),
            )
        }

        // 버전은 여러 화면의 재구독에도 유지한다. 시각·cursor·서버 메타데이터만 바뀌면 올리지 않는다.
        private fun versioned(content: TodayRunPlan): TodayRunPlan {
            val previous = lastPlan
            if (previous != null && previous.copy(version = 0) == content) return previous
            return content.copy(version = (previous?.version ?: 0) + 1).also { lastPlan = it }
        }

        private fun locked(readiness: StageReadiness) = TodayRunPlan(version = 0, readiness = readiness)

        internal companion object {
            const val CLOSED_DATABASE_WAIT_MS = 2_000L
        }
    }

private fun UserProfile.hasStageInputs(year: Int): Boolean =
    experience != null && axis != null && axis != Axis.WEIGHT &&
        weeklyFrequency?.let { it in UserProfile.WEEKLY_FREQUENCY } == true &&
        validate(year).isSuccess

private fun LearnRunDatabase.hasValidMeasurement(userId: String): Boolean =
    query("SELECT 1 FROM measurement_results WHERE user_id = ? AND valid = 1 LIMIT 1", arrayOf(userId)).use { it.moveToFirst() }

private fun LearnRunDatabase.pendingRecordChallenges(userId: String): List<Id> =
    query(
        "SELECT id FROM runs WHERE user_id = ? AND kind = 'CHALLENGE' AND start_axis = 'RECORD' " +
            "AND ended_at IS NOT NULL AND judgement_status = 'PENDING' ORDER BY started_at, id",
        arrayOf(userId),
    ).use { rows -> buildList { while (rows.moveToNext()) add(rows.getString(0).toId()) } }
