package com.learnrun.core.domain.friends

import java.time.Instant

/**
 * 첫 친구가 생겼을 때 "달리기를 끝내면 친구에게 알릴까요?"를 물을지 정한다(research R9, spec FR-020). 한 번 답하면(또는 이미 공개가 켜져 있어
 * 시각만 채우면) `friendSharePromptedAt`이 남아 다른 기기에서도 다시 묻지 않는다.
 */
object FriendSharePromptPolicy {
    enum class Decision {
        // 질문을 띄운다.
        ASK,

        // 이미 공개가 켜져 있어 묻지 않고 `friendSharePromptedAt`만 채운다.
        MARK_ONLY,

        // 아무것도 하지 않는다.
        NONE,
    }

    fun decide(
        promptedAt: Instant?,
        friendCount: Int,
        notificationPublic: Boolean,
    ): Decision =
        when {
            promptedAt != null || friendCount < 1 -> Decision.NONE
            notificationPublic -> Decision.MARK_ONLY
            else -> Decision.ASK
        }
}
