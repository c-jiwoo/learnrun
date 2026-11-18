package com.learnrun.feature.feedback

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.port.FeedbackRepository
import com.learnrun.core.domain.port.FeedbackView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import java.time.Instant

/** 화면 상태를 직접 바꾸고, 진입·노출 기록과 polling 시작을 남기는 테스트용 저장소. */
internal class FakeFeedbackRepository(
    initial: FeedbackView,
    private val openedAt: Instant? = null,
    private val opensOnResult: Boolean = true,
) : FeedbackRepository {
    val views = MutableStateFlow(initial)
    val opened = mutableListOf<Instant>()
    val shown = mutableListOf<Instant>()
    val pollingUntil = mutableListOf<Instant>()
    val pollingJobs = mutableListOf<Job>()

    override fun observe(runId: RunId): Flow<FeedbackView> = views

    override suspend fun opensOnResultScreen(runId: RunId): Boolean = opensOnResult

    override suspend fun request(runId: RunId): DomainResult<Unit> = DomainResult.Success(Unit)

    override fun startResultPolling(
        runId: RunId,
        until: Instant,
        scope: CoroutineScope,
    ): Job {
        pollingUntil += until
        return Job().also { pollingJobs += it }
    }

    override suspend fun markResultOpened(
        runId: RunId,
        at: Instant,
    ): Instant {
        opened += at
        return openedAt ?: opened.first()
    }

    override suspend fun markShownOnResult(
        runId: RunId,
        at: Instant,
    ) {
        shown += at
    }

    override suspend fun markHelpful(
        runId: RunId,
        at: Instant,
    ): DomainResult<Unit> = DomainResult.Success(Unit)

    override suspend fun syncChanges(): DomainResult<Unit> = DomainResult.Success(Unit)
}
