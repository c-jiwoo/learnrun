package com.learnrun.core.domain.input

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class InputFiltersTest {
    // 한 글자씩 쳐 나가며 칸에 남는 값을 돌려준다. 필터가 null이면 이전 값을 그대로 둔다.
    private fun type(
        filter: TextInputFilter,
        keys: String,
        start: String = "",
    ): String = keys.fold(start) { old, key -> filter(old, old + key) ?: old }

    @Test
    fun `닉네임은 한글·영문·숫자만 받고 특수문자와 공백은 들어가지 않는다`() {
        assertEquals("러너kim7", type(InputFilters.nickname, "러너 kim_7!"))
        assertEquals("", type(InputFilters.nickname, "@#$ 😀"))
    }

    @Test
    fun `닉네임 조합 중 호환 자모는 통과시킨다`() {
        val f = InputFilters.nickname
        assertEquals("ㄱ", f("", "ㄱ"))
        assertEquals("가", f("ㄱ", "가"))
        assertEquals("간ㅏ", f("간", "간ㅏ"))
        assertTrue(InputFilters.isCompatibilityJamo('ㅎ'))
        assertTrue(InputFilters.isCompatibilityJamo('ㅣ'))
        assertFalse(InputFilters.isCompatibilityJamo('가'))
    }

    @Test
    fun `닉네임 13번째 글자는 들어가지 않는다`() {
        val twelve = "가나다라마바사아자차카타"
        assertEquals(twelve, type(InputFilters.nickname, twelve + "파"))
        assertNull(InputFilters.nickname(twelve, twelve + "ㅍ"))
        // 12자째 음절을 조합하는 중에는 글자 수가 그대로라 통과한다.
        assertEquals("가나다라마바사아자차카탁", InputFilters.nickname(twelve, "가나다라마바사아자차카탁"))
    }

    @Test
    fun `닉네임 붙여넣기는 허용 글자만 남겨 12자에서 자른다`() {
        assertEquals("abcdefghijkl", InputFilters.nickname("", "a-b-c-d-e-f-g-h-i-j-k-l-m-n"))
        assertEquals("런abcdefghijk", InputFilters.nickname("런", "런abcdefghijklmn"))
        // 전체 선택 뒤 긴 글을 붙여 넣어도 잘라서 넣는다.
        assertEquals("가나다라마바사아자차카타", InputFilters.nickname("가나다라마바사아자차카타", "가나다라마바사아자차카타파하"))
    }

    @Test
    fun `닉네임은 분해된 한글을 완성형으로 합친다`() {
        // 가(U+1100 U+1161)
        assertEquals("가", InputFilters.nickname("", "가"))
    }

    @Test
    fun `정수 범위는 최대를 넘는 글자를 막는다`() {
        val minutes = InputFilters.intRange(120)
        assertEquals("120", type(minutes, "120"))
        assertEquals("12", type(minutes, "125"))
        assertEquals("99", type(minutes, "999"))
        assertEquals("30", type(minutes, "3a0"))
        assertNull(minutes("12", "1234"))
        assertEquals("", minutes("1", ""))
    }

    @Test
    fun `소수 범위는 점 하나와 소수 자리 수, 최대를 지킨다`() {
        val km = InputFilters.decimalRange(max = 42.195, fractionDigits = 3)
        assertEquals("42.195", type(km, "42.1956"))
        assertEquals("42.", type(km, "42."))
        assertEquals("42.19", type(km, "42.199"))
        assertEquals("4", type(km, "43"))
        assertEquals("5.5", type(km, "5..5"))
        assertNull(km("", "."))
        assertNull(km("", "100"))
        assertEquals("", km("1", ""))
    }

    @Test
    fun `소수 자리를 0으로 주면 점을 받지 않는다`() {
        val f = InputFilters.decimalRange(max = 200.0, fractionDigits = 0)
        assertEquals("200", type(f, "200.5"))
    }

    @Test
    fun `자릿수 필터는 숫자만 정해진 자리까지 받는다`() {
        val f = InputFilters.digits(2)
        assertEquals("59", type(f, "5-9-1"))
    }

    @Test
    fun `대문자 코드는 소문자를 대문자로 바꾸고 8자에서 자른다`() {
        assertEquals("AB12CD34", InputFilters.friendCode("", "ab-12 cd34ef"))
        assertEquals("ABC", type(InputFilters.friendCode, "a!b c"))
    }

    @Test
    fun `시는 1부터 12까지 두 자리만 받는다`() {
        val h = InputFilters.hour12
        assertEquals("12", type(h, "12"))
        assertEquals("1", type(h, "13"))
        assertEquals("09", type(h, "09"))
        assertEquals("0", type(h, "00"))
        assertEquals("7", type(h, "7"))
        // 두 자리가 찬 칸에 한 글자를 더 치면 새 글자로 바꾼다. 커서가 가운데여도 끼운 글자를 쓴다.
        assertEquals("5", h("12", "125"))
        assertEquals("5", h("12", "152"))
        assertEquals("1", h("07", "071"))
        assertEquals("07", h("07", "07a"))
        // 붙여넣기로 여러 글자가 늘면 버린다.
        assertNull(h("1", "123"))
    }

    @Test
    fun `분은 00부터 59까지 두 자리만 받는다`() {
        val m = InputFilters.minute
        assertEquals("6", type(m, "61"))
        assertEquals("59", type(m, "59"))
        assertEquals("00", type(m, "00"))
        assertEquals("5", type(m, "5a"))
        assertEquals("7", m("00", "007"))
        assertEquals("0", m("59", "590"))
        assertNull(m("5", "590"))
    }
}
