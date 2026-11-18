package com.learnrun.core.data.stage

import androidx.room.withTransaction
import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.db.UserDatabaseProvider.OpenedDatabase
import com.learnrun.core.data.db.mapper.toDomain
import com.learnrun.core.data.db.mapper.toId
import com.learnrun.core.data.stage.room.StageRuleCursorEntity
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.isSuccess
import com.learnrun.core.domain.model.UserProfile
import com.learnrun.core.domain.model.run.JudgementStatus
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.stage.LadderReservation
import com.learnrun.core.domain.model.stage.StageState
import com.learnrun.core.domain.port.StageDecision
import com.learnrun.core.domain.port.StageRepository
import com.learnrun.core.domain.port.StageRuleEngine
import com.learnrun.core.domain.report.StageFinalizeResult
import com.learnrun.core.domain.stage.JudgementRule
import com.learnrun.core.domain.stage.LadderCalculator
import com.learnrun.core.domain.stage.WeekCalendar
import com.learnrun.core.domain.stage.model.JudgementContext
import com.learnrun.core.domain.stage.model.StageLadder
import com.learnrun.core.domain.stage.model.WeeklyRunGuide
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch

/** Room 복원·report 저장을 감시한다. 최종 저장과 최신 값 재계산은 T043 저장소가 맡는다. */
class JudgementApplier(
    private val databases: UserDatabaseProvider,
    private val engine: StageRuleEngine,
    private val repository: StageRepository,
    private val clock: Clock,
    private val scope: CoroutineScope,
    private val retryDelay: suspend (Long) -> Unit = { delay(it) },
) {
    private var installed: Job? = null

    /** 앱에서 여러 번 불러도 관찰자는 하나다. 계정이 열릴 때 초기 방출로 기존 기록도 처리한다. */
    @Synchronized
    fun install(): Job {
        installed?.takeIf { it.isActive }?.let { return it }
        return scope
            .launch {
                databases.current.collectLatest { opened ->
                    if (opened == null) return@collectLatest
                    // 값이 같은 내부 쓰기 알림은 새 작업이 아니다. 계정마다 입력 지문을 따로 둔다.
                    // 입력에는 경로 점까지 든 기록 본문이 있어, 판정을 못 하고 남은 기록이 쌓이면 입력째 들고 있을 때 메모리를 다 쓴다.
                    val inputs = mutableMapOf<String, Int>()
                    opened.database.invalidationTracker
                        .createFlow(
                            "runs",
                            "stage_states",
                            "stage_ladders",
                            "user_profiles",
                            "weekly_run_guides",
                            "weekly_run_guide_runs",
                            "stage_rule_cursor",
                            "ladder_reservations",
                        ).conflate()
                        .onEach {
                            var retries = scanSafely(opened, inputs)
                            repeat(MAX_RETRIES) { attempt ->
                                if (retries.isEmpty()) return@repeat
                                retryDelay(RETRY_DELAY_MS * (1L shl attempt))
                                if (databases.current.value !== opened) return@onEach
                                // 저장 실패한 ID만 다시 읽는다. 뒤 페이지의 다른 기록은 이미 처리했다.
                                retries =
                                    if (RESCAN in retries) {
                                        scanSafely(opened, inputs)
                                    } else {
                                        retries.filterTo(mutableSetOf()) { id -> process(opened, id, inputs, retry = true) }
                                    }
                            }
                            // 한도를 다 써도 Room 관찰은 유지한다. 같은 입력은 재시작하지 않는다.
                        }.catch { cause ->
                            currentCoroutineContext().ensureActive()
                            if (cause is CancellationException ||
                                (databases.current.value === opened && !opened.database.isClosedOrClosing)
                            ) {
                                throw cause
                            }
                            // close 직후 current 게시 전의 이전 DB 알림은 다음 계정 관찰로 넘긴다.
                        }.collect {}
                }
            }.also { installed = it }
    }

    /**
     * 009 종료 처리에서 승급을 반영한 뒤 수준 안내를 계산할 때 쓴다. 최종 판정은 저장소가 한 번만 적용한다.
     * 일시 실패(Unavailable 등)면 스캔과 같은 간격으로 한 번만 다시 하고, 그래도 안 되면 [StageFinalizeResult.RETRY_NEEDED]를 돌려준다.
     * 결과 화면이 오래 기다리지 않게 그 뒤 재시도는 Room 감시 스캔에 맡긴다.
     */
    suspend fun finalizeRun(runId: com.learnrun.core.domain.model.RunId): StageFinalizeResult {
        val opened = databases.current.value ?: return StageFinalizeResult.NO_DATABASE
        val id = runId.toString()
        var retry = process(opened, id)
        if (retry && databases.current.value === opened) {
            retryDelay(RETRY_DELAY_MS)
            retry = process(opened, id)
        }
        return when {
            databases.current.value !== opened -> StageFinalizeResult.NO_DATABASE
            retry -> StageFinalizeResult.RETRY_NEEDED
            else -> StageFinalizeResult.PROCESSED
        }
    }

    /** 한 페이지까지만 처리하는 내부 진입점. UI 호출 없이 테스트에서 스캔을 끝낼 수 있다. */
    internal suspend fun scanOnce(
        afterId: String? = null,
        limit: Int = PAGE_SIZE,
    ): ScanResult {
        require(limit in 1..PAGE_SIZE)
        val opened = databases.current.value ?: return ScanResult(null, false)
        return scanPage(opened, afterId, limit)
    }

    private suspend fun scanSafely(
        opened: OpenedDatabase,
        inputs: MutableMap<String, Int>,
    ): Set<String> =
        try {
            scanAccount(opened, inputs)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            currentCoroutineContext().ensureActive()
            setOf(RESCAN)
        }

    private suspend fun scanAccount(
        opened: OpenedDatabase,
        inputs: MutableMap<String, Int>,
    ): Set<String> {
        var afterId: String? = null
        val retries = mutableSetOf<String>()
        val pending = mutableSetOf<String>()
        do {
            currentCoroutineContext().ensureActive()
            if (databases.current.value !== opened) break
            val ids = opened.database.runDao().pendingJudgementIds(opened.userId.toString(), afterId, PAGE_SIZE)
            for (id in ids) {
                pending.add(id)
                if (process(opened, id, inputs)) retries.add(id)
            }
            afterId = ids.lastOrNull().takeIf { ids.size == PAGE_SIZE }
        } while (afterId != null && databases.current.value === opened)
        inputs.keys.retainAll(pending)
        return retries
    }

    private suspend fun scanPage(
        opened: OpenedDatabase,
        afterId: String?,
        limit: Int,
    ): ScanResult {
        currentCoroutineContext().ensureActive()
        if (databases.current.value !== opened) return ScanResult(null, false)
        val db = opened.database
        val ids = db.runDao().pendingJudgementIds(opened.userId.toString(), afterId, limit)
        var retry = false
        for (id in ids) {
            currentCoroutineContext().ensureActive()
            if (databases.current.value !== opened) break
            retry = process(opened, id) || retry
        }
        return ScanResult(ids.lastOrNull().takeIf { ids.size == limit }, retry)
    }

    private suspend fun process(
        opened: OpenedDatabase,
        id: String,
        inputs: MutableMap<String, Int>? = null,
        retry: Boolean = false,
    ): Boolean {
        currentCoroutineContext().ensureActive()
        if (databases.current.value !== opened) return false
        return try {
            val input = readInput(opened, id)
            // 지문이 우연히 같으면 다음 입력 변경 때까지 다시 보지 않는다. 판정은 같은 입력이면 결과도 같다.
            val fingerprint = input.hashCode()
            if (!retry && inputs?.get(id) == fingerprint) return false
            inputs?.set(id, fingerprint)
            val proposal = propose(input) ?: return false
            currentCoroutineContext().ensureActive()
            if (databases.current.value !== opened) return false
            // 읽기 트랜잭션 밖에서 호출한다. 저장소는 새 트랜잭션 안에서 다시 계산한다.
            when (val result = repository.finalizeJudgement(id.toId(), proposal)) {
                is DomainResult.Success -> {
                    false
                }

                is DomainResult.Failure -> {
                    when (result.error) {
                        is DomainError.Unavailable, DomainError.Offline -> true
                        else -> false
                    }
                }
            }
            // 현재 Room write 매핑은 SQLite 예외도 원인 없는 Unavailable로 바꾼다.
            // propose에서 거른 의존 데이터 문제 이외의 Unavailable은 제한적으로 재시도한다.
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: IllegalArgumentException) {
            false
        } catch (_: Exception) {
            currentCoroutineContext().ensureActive()
            true
        }
    }

    private suspend fun readInput(
        opened: OpenedDatabase,
        id: String,
    ): JudgementInput =
        opened.database.withTransaction {
            val db = opened.database
            val run = db.runDao().getAggregate(id)?.toDomain()
            if (run == null || run.userId != opened.userId || run.kind == RunKind.ASSESSMENT) return@withTransaction JudgementInput(run)
            val owner = opened.userId.toString()
            val state = db.stageDao().getStage(owner)?.toDomain()
            val guide = db.weeklyRunGuideDao().get(owner, run.start.belongingWeek)?.toDomain()
            val week = WeekCalendar.weekOf(clock.now(), clock.zoneId())
            JudgementInput(
                run = run,
                state = state,
                ladder = state?.let { db.stageLadderDao().get(it.ladderId.toString())?.toDomain() },
                guide = guide,
                frequency =
                    db
                        .userProfileDao()
                        .get(owner)
                        ?.toDomain()
                        ?.weeklyFrequency,
                reservations = db.stageDao().listReservations(owner).map { it.toDomain() },
                cursor = db.stageRuleCursorDao().get(owner),
                currentGuide = if (run.start.belongingWeek == week) guide else db.weeklyRunGuideDao().get(owner, week)?.toDomain(),
            )
        }

    private fun propose(input: JudgementInput): StageDecision? {
        val run = input.run ?: return null
        if (run.endedAt == null || run.judgement.status != JudgementStatus.PENDING ||
            (run.kind == RunKind.CHALLENGE && run.report == null)
        ) {
            return null
        }
        val now = clock.now()
        if (run.kind == RunKind.ASSESSMENT) return JudgementRule().apply(null, run, JudgementContext(null, null, now))
        val state = input.state ?: return null
        val ladder = input.ladder ?: return null
        val guide = input.guide
        // 불완전하거나 잘못 복원된 의존 데이터는 시간 경과로 고쳐지지 않는다.
        if (!state.validate().isSuccess || !ladder.validate().isSuccess ||
            state.userId != run.userId || ladder.userId != run.userId || state.axis != ladder.axis ||
            state.firstStageNumber != ladder.firstStageNumber || state.firstStageGoal != ladder.firstStageGoal ||
            (guide == null && run.start.belongingWeek != WeekCalendar.weekOf(now, clock.zoneId())) ||
            (guide != null && (!guide.validate().isSuccess || guide.userId != run.userId)) ||
            (input.currentGuide != null && !input.currentGuide.validate().isSuccess) ||
            (input.currentGuide?.weeklyFrequency ?: input.frequency)?.let { it in UserProfile.WEEKLY_FREQUENCY } != true
        ) {
            return null
        }
        val step = LadderCalculator().stepAt(ladder, state.currentStageNumber) ?: return null
        if (state.maintenanceGoal != step.maintenanceGoal || state.challengeGoal != step.challengeGoal ||
            state.targetPace != step.paceRange
        ) {
            return null
        }
        return engine
            .applyJudgement(state, run, JudgementContext(ladder, guide, now))
            .takeIf { it.judgement.status != JudgementStatus.PENDING }
    }

    private data class JudgementInput(
        val run: RunRecord?,
        val state: StageState? = null,
        val ladder: StageLadder? = null,
        val guide: WeeklyRunGuide? = null,
        val frequency: Int? = null,
        val reservations: List<LadderReservation> = emptyList(),
        val cursor: StageRuleCursorEntity? = null,
        val currentGuide: WeeklyRunGuide? = null,
    )

    internal data class ScanResult(
        val nextAfterId: String?,
        val retryRequired: Boolean,
    )

    internal companion object {
        const val RETRY_DELAY_MS = 2_000L
        const val MAX_RETRIES = 3
        private const val RESCAN = ""
        private const val PAGE_SIZE = 64
    }
}
