package com.learnrun.feature.prerun.usecase

import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.common.errorOrNull
import com.learnrun.core.domain.common.validationFailure
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.port.ProfileRepository
import com.learnrun.core.domain.prerun.PreRunDraftRepository
import com.learnrun.core.domain.tracking.RunSessionController
import com.learnrun.core.domain.tracking.RunStartRequest
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** 시작 성공과 후속 로컬 정리 실패를 구분한다. 정리 실패 때문에 시작 버튼을 재실행하면 안 된다. */
data class PreRunStartSuccess(
    val runId: RunId,
    val draftCleanupError: DomainError? = null,
    val profileSaveError: DomainError? = null,
)

/** 준비 화면당 하나를 유지해 같은 draft의 중복 시작을 막는다. run 저장과 서비스 실행은 006이 맡는다. */
class StartRun(
    private val controller: RunSessionController,
    private val drafts: PreRunDraftRepository,
    private val profiles: ProfileRepository? = null,
) {
    private val mutex = Mutex()
    private val startedDrafts = mutableSetOf<Id>()

    /** 소비 측 오류는 그대로 돌려준다. 호출 측은 오류에 따라 최신 계획 표시·달리기 화면 이동을 결정한다. */
    suspend operator fun invoke(
        draftId: Id,
        request: RunStartRequest,
    ): DomainResult<PreRunStartSuccess> =
        mutex.withLock {
            if (draftId in startedDrafts) return@withLock validationFailure(ValidationCodes.DUPLICATE, "draftId")
            val draft =
                when (val stored = drafts.get()) {
                    is DomainResult.Failure -> return@withLock stored
                    is DomainResult.Success -> stored.value ?: return@withLock validationFailure(ValidationCodes.REQUIRED, "draftId")
                }
            if (draft.draftId != draftId) return@withLock validationFailure(ValidationCodes.MISMATCH, "draftId")
            when (val result = controller.start(request)) {
                is DomainResult.Failure -> {
                    result
                }

                is DomainResult.Success -> {
                    // 정리 전에 소비 사실을 남겨 삭제 오류가 중복 실행으로 이어지지 않게 한다.
                    startedDrafts += draftId
                    // 성공 직후 화면 전환으로 ViewModel이 해제돼도 로컬 후처리는 끝낸다.
                    withContext(NonCancellable) {
                        val profileError = profiles?.saveRunModeDefault(request)
                        DomainResult.Success(PreRunStartSuccess(result.value, drafts.complete().errorOrNull(), profileError))
                    }
                }
            }
        }
}
