package com.learnrun.core.domain.friends

import com.learnrun.core.domain.friends.FriendSharePromptPolicy.Decision
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.time.Instant

// T054: 첫 친구 질문 판정(research R9).
class FriendSharePromptPolicyTest {
    private val asked = Instant.parse("2026-10-27T09:00:00Z")

    @Test
    fun `물은 적 없고 친구가 생겼고 공개가 꺼져 있으면 묻는다`() {
        assertEquals(Decision.ASK, FriendSharePromptPolicy.decide(promptedAt = null, friendCount = 1, notificationPublic = false))
    }

    @Test
    fun `이미 공개가 켜져 있으면 묻지 않고 시각만 채운다`() {
        assertEquals(Decision.MARK_ONLY, FriendSharePromptPolicy.decide(promptedAt = null, friendCount = 1, notificationPublic = true))
    }

    @Test
    fun `물은 적이 있거나 친구가 없으면 아무것도 하지 않는다`() {
        assertEquals(Decision.NONE, FriendSharePromptPolicy.decide(promptedAt = asked, friendCount = 3, notificationPublic = false))
        assertEquals(Decision.NONE, FriendSharePromptPolicy.decide(promptedAt = null, friendCount = 0, notificationPublic = false))
        assertEquals(Decision.NONE, FriendSharePromptPolicy.decide(promptedAt = asked, friendCount = 0, notificationPublic = true))
    }
}
