package com.learnrun.core.domain.port

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.RunId
import kotlinx.coroutines.flow.Flow
import java.time.Instant

/** 010 AI 피드백 port. 앱은 runId만 서버에 넘긴다. 010이 메서드를 더한다. */
interface FeedbackRepository {
    fun observe(runId: RunId): Flow<FeedbackView>

    suspend fun request(runId: RunId): DomainResult<Unit>
}

/** 010 android-interfaces의 FeedbackView. */
sealed interface FeedbackView {
    data object Waiting : FeedbackView

    data class Ready(
        val sentences: List<String>,
        val displayOnResult: Boolean,
        val generatedAt: Instant,
        val helpful: Boolean,
    ) : FeedbackView

    data object ConsentOff : FeedbackView

    data class Empty(
        val reason: FeedbackEmptyReason,
    ) : FeedbackView
}

enum class FeedbackEmptyReason {
    FAILED,
    TIMED_OUT,
    REJECTED,
    PAUSED,
    HIDDEN,
    NOT_APPLICABLE,
}
