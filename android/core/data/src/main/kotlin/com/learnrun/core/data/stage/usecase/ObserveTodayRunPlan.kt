package com.learnrun.core.data.stage.usecase

import androidx.room.withTransaction
import com.learnrun.core.data.db.LearnRunDatabase
import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.db.isClosedDatabaseError
import com.learnrun.core.data.db.mapper.toDomain
import com.learnrun.core.data.db.mapper.toId
import com.learnrun.core.data.repository.observeAccount
import com.learnrun.core.data.stage.ClockTicker
import com.learnrun.core.data.stage.StagePreparation
import com.learnrun.core.data.stage.remote.StageOutbox
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.common.isSuccess
import com.learnrun.core.domain.model.Experience
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.UserProfile
import com.learnrun.core.domain.model.stage.LadderReservationStatus
import com.learnrun.core.domain.model.stage.ReservationBoundary
import com.learnrun.core.domain.port.StageRuleEngine
import com.learnrun.core.domain.stage.SelectionPolicy
import com.learnrun.core.domain.stage.StageRuleConfig
import com.learnrun.core.domain.stage.TodayRunPlanReadException
import com.learnrun.core.domain.stage.TodayRunPlanReader
import com.learnrun.core.domain.stage.WeeklyPlanner
import com.learnrun.core.domain.stage.model.ChallengeAvailability
import com.learnrun.core.domain.stage.model.JourneySummary
import com.learnrun.core.domain.stage.model.RunSelection
import com.learnrun.core.domain.stage.model.RunSlotKind
import com.learnrun.core.domain.stage.model.StageLadder
import com.learnrun.core.domain.stage.model.StageReadiness
import com.learnrun.core.domain.stage.model.StageSelection
import com.learnrun.core.domain.stage.model.TodayRunPlan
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
import java.time.Duration
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton

/** 계정 Room의 한 시점에서 목표 변경·주간 평가를 저장하고, 같은 상태로 계획과 교체 미리보기를 만든다. */
@Singleton
class ObserveTodayRunPlan
    @Inject
    constructor(
        private val databases: UserDatabaseProvider,
        private val clock: Clock,
        private val engine: StageRuleEngine,
        private val outbox: OutboxWriter,
        private val ticker: ClockTicker,
        private val stageOutbox: StageOutbox? = null,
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
                                "journeys",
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
                            // 닫힌 DB 쿼리는 시점에 따라 IllegalStateException이나 SQLException으로 끝난다.
                            // in-memory Room은 close 뒤 남은 쿼리가 DB를 다시 열 수 있으니 isOpen 대신 close 호출 여부를 본다.
                            // 열린 현재 DB의 오류는 화면 경계가 재시도하고, 취소는 그대로 전파한다.
                            if (cause is CancellationException || !cause.isClosedDatabaseError() || !db.isClosedOrClosing) {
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
            if (db.stageLadderDao().get(state.ladderId.toString()) == null) {
                return locked(StageReadiness.NEEDS_LADDER_SELECTION)
            }
            // Failure를 예외로 바꿔 withTransaction을 롤백한다. 읽기만으로 재측정 예약을 적용하지 않는다.
            val result = StagePreparation(db, outbox, engine, evaluationClock, stageOutbox).prepare(userId, applyReassessment = false)
            val preparation =
                when (result) {
                    is DomainResult.Success -> result.value
                    is DomainResult.Failure -> throw TodayRunPlanReadException(result.error)
                }
            val prepared = preparation.state
            val ladder = preparation.ladder
            val effectiveProfile = preparation.profile
            val maintenance =
                checkNotNull(
                    selectionPolicy.resolve(prepared, ladder, RunSelection(RunSlotKind.MAINTENANCE), effectiveProfile).getOrNull(),
                )
            val challengeTarget =
                selectionPolicy.resolve(prepared, ladder, RunSelection(RunSlotKind.CHALLENGE), effectiveProfile).getOrNull()
            val lowerStageTargets =
                (prepared.firstStageNumber until prepared.currentStageNumber).associateWith { number ->
                    checkNotNull(
                        selectionPolicy
                            .resolve(
                                prepared,
                                ladder,
                                RunSelection(RunSlotKind.MAINTENANCE, StageSelection.Lower(number)),
                                effectiveProfile,
                            ).getOrNull(),
                    )
                }
            // 현재 + 1부터 사다리 최고 단계까지 모든 도전 대상의 목표를 같은 사다리에서 미리 해석한다(FR-019·FR-020).
            val challengeTargets =
                if (challengeTarget == null) {
                    emptyMap()
                } else {
                    (prepared.currentStageNumber + 1..ladder.maxStageNumber).associateWith { number ->
                        checkNotNull(
                            selectionPolicy
                                .resolve(prepared, ladder, RunSelection.challenge(number), effectiveProfile)
                                .getOrNull(),
                        )
                    }
                }
            val guide = checkNotNull(db.weeklyRunGuideDao().get(owner, prepared.belongingWeek)?.toDomain())
            // DAO의 rowid 순서는 003 ReselectionViewModel과 같은 최신 제안 기준이다.
            val latestReplacement =
                db.stageDao().listReservations(owner).lastOrNull { it.boundary == ReservationBoundary.NEXT_STAGE_RUN }
            // 여정 마지막 단계면 다음 목표 대기다. 긴 휴식 여부는 이때만 계산한다(FR-039, FR-040).
            val challenge =
                challengeTarget?.let {
                    ChallengeAvailability.Available(checkNotNull(it.challengeStageNumber), it.goal, it.paceRange)
                } ?: ChallengeAvailability.AwaitingNextGoal(longBreak = isLongBreak(db.lastCompletedRunEnd(owner), now))
            val scheduledKind = planner.nextDefaultKind(guide.weeklyFrequency, guide.completedRuns)
            // 다음 목표 대기 중 도전 차례는 기록 유지로 내린다. 저장한 slotKinds는 바꾸지 않는다(FR-044).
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
                journey = db.journeySummary(ladder),
                weekStart = guide.weekStart,
                weeklyFrequency = guide.weeklyFrequency,
                completedRuns = guide.completedRuns,
                nextSlotIndex = planner.nextSlotIndex(guide.completedRuns),
                defaultKind = defaultKind,
                defaultSelection = RunSelection(defaultKind),
                selectableStages = prepared.firstStageNumber..prepared.currentStageNumber,
                challenge = challenge,
                pendingReplacement = preparation.decision.pendingReplacement,
                reselectionRequired =
                    latestReplacement?.let {
                        it.status == LadderReservationStatus.CANCELLED && it.selectedAt != null
                    } ?: false,
                maintenance = maintenance,
                lowerStageTargets = lowerStageTargets,
                challengeTargets = challengeTargets,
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

// 체중 줄이기도 목표 없는 이어 달리는 시간 사다리로 진행하므로 축만 있으면 된다(ProfileStageTarget).
private fun UserProfile.hasStageInputs(year: Int): Boolean =
    experience != null && axis != null &&
        weeklyFrequency?.let { it in UserProfile.WEEKLY_FREQUENCY } == true &&
        validate(year).isSuccess

/**
 * 저장된 001 `Journey`와 같은 여정 사다리로 홈 여정 요약을 만든다(FR-004). 여정 번호·여정 목표·중간 목표 여부는 사다리에만 있다.
 * stage-1.x 사다리이거나 여정 행이 아직 없거나 다른 사다리를 가리키면 null이다.
 */
private suspend fun LearnRunDatabase.journeySummary(ladder: StageLadder): JourneySummary? {
    val journeyId = ladder.journeyId ?: return null
    val journey = journeyDao().getJourney(journeyId.toString())?.toDomain() ?: return null
    if (journey.ladderId != ladder.id || journey.userId != ladder.userId) return null
    return JourneySummary(
        journeyId = journey.id,
        journeyIndex = ladder.journeyIndex ?: return null,
        kind = journey.kind,
        fixedGoal = journey.fixedGoal,
        journeyGoal = ladder.journeyGoal ?: return null,
        intermediateGoal = ladder.intermediateGoal ?: return null,
        stageCount = journey.stageCount,
    )
}

private fun LearnRunDatabase.hasValidMeasurement(userId: String): Boolean =
    query("SELECT 1 FROM measurement_results WHERE user_id = ? AND valid = 1 LIMIT 1", arrayOf(userId)).use { it.moveToFirst() }

/** FR-040 긴 휴식. 마지막 러닝 종료로부터 [StageRuleConfig.longBreakDays]일을 넘기면 true이고 정각은 아니다. 완료한 러닝이 없으면 false다. */
internal fun isLongBreak(
    lastRunEnd: Instant?,
    now: Instant,
): Boolean = lastRunEnd != null && Duration.between(lastRunEnd, now) > Duration.ofDays(StageRuleConfig.DEFAULT.longBreakDays)

/**
 * FR-040 "마지막 러닝"(research §10). 기록 도전·기록 유지·인터벌은 `Tracking.completed = true`, 측정·재측정은
 * 유효 측정(measurement_results.valid)인 기록 중 가장 늦은 `tracking.endedAt`이다. 중단한 러닝·완료 값이 없는 기록·무효 측정은 뺀다.
 */
internal fun LearnRunDatabase.lastCompletedRunEnd(userId: String): Instant? =
    query(
        "SELECT MAX(r.ended_at) FROM runs r WHERE r.user_id = ? AND r.ended_at IS NOT NULL AND (" +
            "(r.kind != 'ASSESSMENT' AND r.completed = 1) OR " +
            "(r.kind = 'ASSESSMENT' AND EXISTS (" +
            "SELECT 1 FROM measurement_results m WHERE m.run_id = r.id AND m.user_id = r.user_id AND m.valid = 1)))",
        arrayOf(userId),
    ).use { rows -> if (rows.moveToFirst() && !rows.isNull(0)) Instant.ofEpochMilli(rows.getLong(0)) else null }

/**
 * "판정 중"은 목표 거리 실측 기록을 나중에 보충할 수 있는 줄이기 여정 도전(stage-1.x RECORD 포함)에만 붙인다.
 * 늘리기·버티기 도전은 report 전 잠깐 PENDING이어도 표시하지 않는다(spec Edge Cases, FR-037, research §4).
 */
private fun LearnRunDatabase.pendingRecordChallenges(userId: String): List<Id> =
    query(
        "SELECT id FROM runs WHERE user_id = ? AND kind = 'CHALLENGE' " +
            "AND (journey_kind = 'REDUCE' OR (journey_kind IS NULL AND start_axis = 'RECORD')) " +
            "AND ended_at IS NOT NULL AND judgement_status = 'PENDING' ORDER BY started_at, id",
        arrayOf(userId),
    ).use { rows -> buildList { while (rows.moveToNext()) add(rows.getString(0).toId()) } }
