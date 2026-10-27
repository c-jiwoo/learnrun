package com.learnrun.feature.prerun.usecase

import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.common.validationFailure
import com.learnrun.core.domain.prerun.PreRunValidator
import com.learnrun.core.domain.prerun.model.PreRunDraft
import com.learnrun.core.domain.prerun.model.PreRunMode

data class SavedCheckIn(
    val draft: PreRunDraft,
    val showPainNotice: Boolean,
)

/** 체크인 확인 시각과 안내 노출 여부를 한 초안에 기록한다. 저장 자체는 DraftSession이 맡는다. */
class SaveCheckIn(
    private val clock: Clock,
) {
    operator fun invoke(draft: PreRunDraft): DomainResult<SavedCheckIn> {
        if (draft.mode != PreRunMode.STAGE) return validationFailure(ValidationCodes.NOT_ALLOWED, "checkIn")
        if (!PreRunValidator.isCheckInComplete(draft.mode, draft.pain, draft.fatigue)) {
            return validationFailure(ValidationCodes.REQUIRED, if (draft.pain == null) "pain" else "fatigue")
        }
        val showNotice = draft.pain == true && draft.painNoticeShownAt == null
        return DomainResult.Success(
            SavedCheckIn(
                draft.copy(
                    painAreas = PreRunValidator.normalizedPainAreas(draft.pain, draft.painAreas),
                    checkInCompletedAt = draft.checkInCompletedAt ?: clock.now(),
                    painNoticeShownAt = if (showNotice) clock.now() else draft.painNoticeShownAt,
                    updatedAt = clock.now(),
                ),
                showNotice,
            ),
        )
    }
}
