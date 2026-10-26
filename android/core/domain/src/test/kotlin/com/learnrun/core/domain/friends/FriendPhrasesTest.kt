package com.learnrun.core.domain.friends

import com.learnrun.core.domain.coach.CoachPhraseSources
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class FriendPhrasesTest {
    @Test
    fun `알림 원형에 닉네임과 분을 채운다`() {
        assertEquals("민지님이 오늘 32분 달리기를 끝냈어요", FriendPhrases.notificationText(FriendPhrases.RUN_FINISHED_TODAY, "민지", 32))
        assertEquals("민지님이 5분 달리기를 끝냈어요", FriendPhrases.notificationText(FriendPhrases.RUN_FINISHED, "민지", 5))
        assertEquals("서준님이 친구 요청을 보냈어요", FriendPhrases.notificationText(FriendPhrases.REQUEST_RECEIVED, "서준", null))
        assertEquals("서준님과 친구가 됐어요", FriendPhrases.notificationText(FriendPhrases.REQUEST_ACCEPTED, "서준", null))
    }

    @Test
    fun `모르는 key나 분이 빠진 달리기 문구는 null이다`() {
        assertNull(FriendPhrases.notificationText("friend.unknown", "민지", 3))
        assertNull(FriendPhrases.notificationText(FriendPhrases.RUN_FINISHED_TODAY, "민지", null))
    }

    @Test
    fun `알림 문구에는 거리·페이스·평가 표현이 없다`() {
        FriendPhrases.NOTIFICATION.values.forEach { text ->
            listOf("km", "페이스", "통과", "멋져", "대단", "잘했").forEach { word -> assertFalse(word in text, "$text 에 $word") }
        }
    }

    @Test
    fun `코치 문구 검사 대상에 등록돼 있다`() {
        val registry = CoachPhraseSources.registry()
        (FriendPhrases.NOTIFICATION + FriendPhrases.SCREEN).forEach { (key, text) ->
            assertEquals(text, registry.find(key)?.text)
        }
    }
}
