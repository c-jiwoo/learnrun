package com.learnrun.core.domain.friends

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class FriendCodeFormatTest {
    @Test
    fun `공백·하이픈·소문자는 정규화하고 8자 대문자 코드를 돌려준다`() {
        assertEquals("ABCD2345", FriendCodeFormat.normalize("abcd2345"))
        assertEquals("ABCD2345", FriendCodeFormat.normalize(" ABCD-2345 "))
        assertEquals("ABCD2345", FriendCodeFormat.normalize("ab cd 23 45"))
    }

    @Test
    fun `길이가 다르거나 헷갈리는 글자가 있으면 null이다`() {
        listOf("ABCD234", "ABCD23456", "ABCD0345", "ABCDO345", "ABCD1345", "ABCDI345", "ABCDL345", "ABCD234!", "").forEach {
            assertNull(FriendCodeFormat.normalize(it), it)
        }
    }

    @Test
    fun `문자 집합은 31자다`() {
        assertEquals(31, FriendCodeFormat.ALPHABET.length)
        assertEquals(31, FriendCodeFormat.ALPHABET.toSet().size)
    }
}
