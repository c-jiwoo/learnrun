package com.learnrun.feature.prerun.usecase

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.IdGenerator
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.common.errorOrNull
import com.learnrun.core.domain.common.validationFailure
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.RunStartSnapshot
import com.learnrun.core.domain.port.ProfileRepository
import com.learnrun.core.domain.port.StageRepository
import com.learnrun.core.domain.prerun.PreRunDraftRepository
import com.learnrun.core.domain.tracking.RunStartRequest
import com.learnrun.core.domain.watch.WatchPrepSender
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** 휴대폰은 run을 시작하지 않는다. 같은 준비값의 재전송에는 같은 runId와 004 snapshot을 쓴다. */
class SendToWatch(
    private val stages: StageRepository,
    private val sender: WatchPrepSender,
    private val drafts: PreRunDraftRepository,
    private val profiles: ProfileRepository,
    private val ids: IdGenerator,
) {
    private data class Attempt(
        val draftId: Id,
        val input: RunStartRequest,
        val request: RunStartRequest,
        var snapshot: RunStartSnapshot? = null,
    )

    private val mutex = Mutex()
    private val sentDrafts = mutableSetOf<Id>()
    private var attempt: Attempt? = null

    suspend operator fun invoke(
        draftId: Id,
        input: RunStartRequest,
    ): DomainResult<PreRunStartSuccess> =
        mutex.withLock {
            if (draftId in sentDrafts) return@withLock validationFailure(ValidationCodes.DUPLICATE, "draftId")
            if (input.start.mode != RunMode.WATCH || input.start.kind in setOf(RunKind.INTERVAL, RunKind.ASSESSMENT)) {
                return@withLock validationFailure(ValidationCodes.NOT_ALLOWED, "mode")
            }
            val draft =
                when (val stored = drafts.get()) {
                    is DomainResult.Failure -> return@withLock stored
                    is DomainResult.Success -> stored.value ?: return@withLock validationFailure(ValidationCodes.REQUIRED, "draftId")
                }
            if (draft.draftId != draftId) return@withLock validationFailure(ValidationCodes.MISMATCH, "draftId")
            val current =
                attempt?.takeIf { it.draftId == draftId && it.input == input }
                    ?: Attempt(draftId, input, input.copy(start = input.start.copy(runId = ids.newId()))).also { attempt = it }
            val snapshot =
                current.snapshot ?: when (val prepared = stages.prepareStart(current.request.start)) {
                    is DomainResult.Failure -> return@withLock prepared
                    is DomainResult.Success -> prepared.value.also { current.snapshot = it }
                }
            if (snapshot.runId != current.request.start.runId) return@withLock validationFailure(ValidationCodes.MISMATCH, "runId")
            when (val sent = sender.send(current.request, snapshot)) {
                is DomainResult.Failure -> {
                    sent
                }

                is DomainResult.Success -> {
                    sentDrafts += draftId
                    withContext(NonCancellable) {
                        val profileError = profiles.saveRunModeDefault(current.request)
                        DomainResult.Success(PreRunStartSuccess(snapshot.runId, drafts.complete().errorOrNull(), profileError))
                    }
                }
            }
        }
}
