package com.learnrun.core.domain.model

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.text.Normalizer

class UserNicknameTest {
    @Test
    fun `한글·영문·숫자 2~12자는 통과한다`() {
        assertNull(User.nicknameViolation("러너"))
        assertNull(User.nicknameViolation("Runner01"))
        assertNull(User.nicknameViolation("가나다라마바사아자차카타"))
        // 양끝 공백은 지우고, 분해형 한글은 NFC로 맞춘 뒤 본다.
        assertNull(User.nicknameViolation("  러너 "))
        assertNull(User.nicknameViolation(Normalizer.normalize("한글", Normalizer.Form.NFD)))
    }

    @Test
    fun `길이가 맞지 않으면 LENGTH`() {
        assertEquals(NicknameViolation.LENGTH, User.nicknameViolation("가"))
        assertEquals(NicknameViolation.LENGTH, User.nicknameViolation(" 가 "))
        assertEquals(NicknameViolation.LENGTH, User.nicknameViolation("가나다라마바사아자차카타파"))
    }

    @Test
    fun `공백·특수문자·이모지·홑자모가 있으면 CHARSET`() {
        assertEquals(NicknameViolation.CHARSET, User.nicknameViolation("러너 킴"))
        assertEquals(NicknameViolation.CHARSET, User.nicknameViolation("러너!"))
        assertEquals(NicknameViolation.CHARSET, User.nicknameViolation("러너😀"))
        assertEquals(NicknameViolation.CHARSET, User.nicknameViolation("러ㄴ"))
        assertEquals(NicknameViolation.CHARSET, User.nicknameViolation("ㅋㅋ"))
    }
}
