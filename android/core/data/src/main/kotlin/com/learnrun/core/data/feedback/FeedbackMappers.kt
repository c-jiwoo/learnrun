package com.learnrun.core.data.feedback

import com.learnrun.core.domain.port.FeedbackEmptyReason
import com.learnrun.core.domain.port.FeedbackView

/** 서버가 더 바꾸지 않는 상태. polling은 이 상태를 받으면 멈춘다. */
internal val FINAL_STATUSES =
    setOf(
        FeedbackStatusCode.GENERATED,
        FeedbackStatusCode.FAILED,
        FeedbackStatusCode.TIMED_OUT,
        FeedbackStatusCode.REJECTED,
        FeedbackStatusCode.NO_CONSENT,
        FeedbackStatusCode.PAUSED,
        FeedbackStatusCode.HIDDEN,
    )

/** 알 수 없는 상태 값은 저장하지 않는다(NetworkJson 규칙: 도메인으로 바꿀 때만 거절). */
internal fun FeedbackViewDto.toEntity(): FeedbackEntity? {
    val code = FeedbackStatusCode.entries.firstOrNull { it.name == status } ?: return null
    return FeedbackEntity(
        runId = runId.toString(),
        status = code,
        // HIDDEN이면 문장을 지운다(US4-4).
        sentences = if (code == FeedbackStatusCode.GENERATED) sentences else emptyList(),
        displayOnResult = displayOnResult,
        requestedAt = requestedAt,
        generatedAt = generatedAt,
        revision = revision,
        updatedAt = updatedAt,
    )
}

/** Room 결과와 반응을 화면 상태로 바꾼다(010 android-interfaces FeedbackView). 행이 없으면 Waiting. */
internal fun toView(
    result: FeedbackEntity?,
    reaction: FeedbackReactionEntity?,
): FeedbackView =
    when (result?.status) {
        null, FeedbackStatusCode.PENDING, FeedbackStatusCode.REQUESTING -> {
            FeedbackView.Waiting
        }

        FeedbackStatusCode.GENERATED -> {
            FeedbackView.Ready(
                sentences = result.sentences,
                displayOnResult = result.displayOnResult,
                generatedAt = result.generatedAt ?: result.updatedAt,
                helpful = reaction?.helpfulAt != null,
                shownOnResultAt = reaction?.shownOnResultAt,
            )
        }

        FeedbackStatusCode.NO_CONSENT -> {
            FeedbackView.ConsentOff
        }

        FeedbackStatusCode.FAILED -> {
            FeedbackView.Empty(FeedbackEmptyReason.FAILED)
        }

        FeedbackStatusCode.TIMED_OUT -> {
            FeedbackView.Empty(FeedbackEmptyReason.TIMED_OUT)
        }

        FeedbackStatusCode.REJECTED -> {
            FeedbackView.Empty(FeedbackEmptyReason.REJECTED)
        }

        FeedbackStatusCode.PAUSED -> {
            FeedbackView.Empty(FeedbackEmptyReason.PAUSED)
        }

        FeedbackStatusCode.HIDDEN -> {
            FeedbackView.Empty(FeedbackEmptyReason.HIDDEN)
        }
    }
