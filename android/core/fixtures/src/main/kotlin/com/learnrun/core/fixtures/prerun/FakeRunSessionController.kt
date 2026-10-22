package com.learnrun.core.fixtures.prerun

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.IdGenerator
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.common.validationFailure
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.tracking.FinishReason
import com.learnrun.core.domain.tracking.RecoveryDecision
import com.learnrun.core.domain.tracking.RecoveryPrompt
import com.learnrun.core.domain.tracking.RunSessionController
import com.learnrun.core.domain.tracking.RunStartRequest
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 005 시작 버튼 테스트용 [RunSessionController]. 받은 시작 요청을 [startRequests]에 순서대로 남긴다.
 * [enqueueStartResult]로 정한 결과를 하나씩 돌려주고, 정한 결과가 없으면 run id를 만들어 성공한다.
 * 실제 006처럼 진행 중 run이 있으면 Validation(NOT_ALLOWED, "runSession")이다. 엔진·위치·foreground service는 흉내 내지 않는다.
 */
class FakeRunSessionController(
    private val ids: IdGenerator,
) : RunSessionController {
    private val recorded = mutableListOf<RunStartRequest>()
    private val results = ArrayDeque<DomainResult<RunId>>()
    private val recovery = MutableStateFlow<RecoveryPrompt?>(null)

    var activeRunId: RunId? = null
        private set

    val startRequests: List<RunStartRequest> get() = recorded.toList()

    fun enqueueStartResult(result: DomainResult<RunId>) {
        results.addLast(result)
    }

    fun showRecovery(prompt: RecoveryPrompt?) {
        recovery.value = prompt
    }

    override suspend fun start(request: RunStartRequest): DomainResult<RunId> {
        recorded += request
        if (activeRunId != null) return validationFailure(ValidationCodes.NOT_ALLOWED, "runSession")
        val result = results.removeFirstOrNull() ?: DomainResult.Success(request.start.runId ?: ids.newId())
        if (result is DomainResult.Success) activeRunId = result.value
        return result
    }

    override suspend fun pause(): DomainResult<Unit> = whileActive()

    override suspend fun resume(): DomainResult<Unit> = whileActive()

    override suspend fun finish(reason: FinishReason): DomainResult<Unit> =
        whileActive().also { if (it is DomainResult.Success) activeRunId = null }

    override suspend fun setMetronome(enabled: Boolean): DomainResult<Unit> = whileActive()

    override suspend fun recover(decision: RecoveryDecision): DomainResult<Unit> {
        recovery.value = null
        return DomainResult.Success(Unit)
    }

    override fun observeRecovery(): Flow<RecoveryPrompt?> = recovery.asStateFlow()

    private fun whileActive(): DomainResult<Unit> =
        if (activeRunId != null) DomainResult.Success(Unit) else validationFailure(ValidationCodes.NOT_ALLOWED, "runSession")
}
