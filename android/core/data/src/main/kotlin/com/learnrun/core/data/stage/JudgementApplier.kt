package com.learnrun.core.data.stage

import androidx.room.withTransaction
import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.db.UserDatabaseProvider.OpenedDatabase
import com.learnrun.core.data.db.mapper.toDomain
import com.learnrun.core.data.db.mapper.toId
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.run.JudgementStatus
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.port.StageDecision
import com.learnrun.core.domain.port.StageRepository
import com.learnrun.core.domain.port.StageRuleEngine
import com.learnrun.core.domain.stage.JudgementRule
import com.learnrun.core.domain.stage.WeekCalendar
import com.learnrun.core.domain.stage.model.JudgementContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.launch

/** Room 복원·report 저장을 감시한다. 최종 저장과 최신 값 재계산은 T043 저장소가 맡는다. */
class JudgementApplier(
    private val databases: UserDatabaseProvider,
    private val engine: StageRuleEngine,
    private val repository: StageRepository,
    private val clock: Clock,
    private val scope: CoroutineScope,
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
                    opened.database.invalidationTracker
                        .createFlow(
                            "runs",
                            "run_intervals",
                            "run_interval_summaries",
                            "stage_states",
                            "stage_ladders",
                            "user_profiles",
                            "weekly_run_guides",
                            "weekly_run_guide_runs",
                            "stage_rule_cursor",
                            "ladder_reservations",
                        ).conflate()
                        .onEach {
                            do {
                                val retry = scanAccount(opened)
                                // 쓰기 실패가 만든 재방출도 이 지연을 건너뛰지 않는다.
                                if (retry) delay(RETRY_DELAY_MS)
                            } while (retry && databases.current.value === opened)
                        }.retryWhen { cause, _ ->
                            currentCoroutineContext().ensureActive()
                            if (cause is CancellationException) throw cause
                            if (databases.current.value !== opened) return@retryWhen false
                            delay(RETRY_DELAY_MS)
                            true
                        }.collect {}
                }
            }.also { installed = it }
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

    private suspend fun scanAccount(opened: OpenedDatabase): Boolean {
        var afterId: String? = null
        var retry = false
        do {
            val page = scanPage(opened, afterId, PAGE_SIZE)
            retry = retry || page.retryRequired
            afterId = page.nextAfterId
        } while (afterId != null && databases.current.value === opened)
        return retry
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
            try {
                val proposal = propose(opened, id) ?: continue
                currentCoroutineContext().ensureActive()
                if (databases.current.value !== opened) break
                // 읽기 트랜잭션 밖에서 호출한다. 저장소는 새 트랜잭션 안에서 다시 계산한다.
                if (repository.finalizeJudgement(id.toId(), proposal) is DomainResult.Failure) retry = true
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                currentCoroutineContext().ensureActive()
                retry = true
            }
        }
        return ScanResult(ids.lastOrNull().takeIf { ids.size == limit }, retry)
    }

    private suspend fun propose(
        opened: OpenedDatabase,
        id: String,
    ): StageDecision? =
        opened.database.withTransaction {
            val db = opened.database
            val run = db.runDao().getAggregate(id)?.toDomain() ?: return@withTransaction null
            if (run.userId != opened.userId || run.endedAt == null || run.judgement.status != JudgementStatus.PENDING ||
                (run.kind == RunKind.CHALLENGE && run.report == null)
            ) {
                return@withTransaction null
            }
            val now = clock.now()
            val decision =
                if (run.kind == RunKind.ASSESSMENT) {
                    // 첫 측정은 StageState가 아직 없어도 확정할 수 있다.
                    JudgementRule().apply(null, run, JudgementContext(null, null, now))
                } else {
                    val owner = opened.userId.toString()
                    val state = db.stageDao().getStage(owner)?.toDomain() ?: return@withTransaction null
                    val ladder = db.stageLadderDao().get(state.ladderId.toString())?.toDomain() ?: return@withTransaction null
                    val guide = db.weeklyRunGuideDao().get(owner, run.start.belongingWeek)?.toDomain()
                    if (guide == null && run.start.belongingWeek != WeekCalendar.weekOf(now, clock.zoneId())) return@withTransaction null
                    engine.applyJudgement(state, run, JudgementContext(ladder, guide, now))
                }
            decision.takeIf { it.judgement.status != JudgementStatus.PENDING }
        }

    internal data class ScanResult(
        val nextAfterId: String?,
        val retryRequired: Boolean,
    )

    internal companion object {
        const val RETRY_DELAY_MS = 2_000L
        private const val PAGE_SIZE = 64
    }
}
