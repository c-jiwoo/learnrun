package com.learnrun.core.fixtures.records

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.common.validationFailure
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.port.FeedbackRepository
import com.learnrun.core.domain.port.FeedbackView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import java.time.Instant

/** 관찰은 읽기만 한다. put으로 지연 도착·감춤을 흉내 내고 요청·polling 호출은 따로 기록한다. */
class FakeRecordsFeedbackRepository(
    initial: Map<RunId, FeedbackView> = emptyMap(),
) : FeedbackRepository {
    private val values = MutableStateFlow(initial.toMap())
    private val requested = mutableListOf<RunId>()
    private val polled = mutableListOf<RunId>()
    private val opened = mutableMapOf<RunId, Instant>()
    val requests: List<RunId> get() = requested.toList()
    val pollingRequests: List<RunId> get() = polled.toList()
    var syncCalls: Int = 0
        private set

    fun put(
        runId: RunId,
        view: FeedbackView,
    ) {
        values.value = values.value + (runId to view)
    }

    override fun observe(runId: RunId): Flow<FeedbackView> = values.map { it[runId] ?: FeedbackView.Waiting }.distinctUntilChanged()

    override suspend fun request(runId: RunId): DomainResult<Unit> {
        requested += runId
        return DomainResult.Success(Unit)
    }

    override fun startResultPolling(
        runId: RunId,
        until: Instant,
        scope: CoroutineScope,
    ): Job {
        polled += runId
        return Job(scope.coroutineContext[Job]).apply { complete() }
    }

    override suspend fun markResultOpened(
        runId: RunId,
        at: Instant,
    ): Instant = opened.getOrPut(runId) { at }

    override suspend fun markShownOnResult(
        runId: RunId,
        at: Instant,
    ) {
        val view = values.value[runId] as? FeedbackView.Ready ?: return
        if (view.shownOnResultAt == null) put(runId, view.copy(shownOnResultAt = at))
    }

    override suspend fun markHelpful(
        runId: RunId,
        at: Instant,
    ): DomainResult<Unit> {
        val view = values.value[runId] as? FeedbackView.Ready ?: return validationFailure(ValidationCodes.REQUIRED, "feedback")
        if (view.shownOnResultAt == null) return validationFailure(ValidationCodes.REQUIRED, "shownOnResultAt")
        put(runId, view.copy(helpful = true))
        return DomainResult.Success(Unit)
    }

    override suspend fun syncChanges(): DomainResult<Unit> {
        syncCalls++
        return DomainResult.Success(Unit)
    }
}
