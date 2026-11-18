package com.learnrun.wear.ui

import com.learnrun.wear.R
import com.learnrun.wear.connection.WearStartFailure
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/** S15P31E104-592: 시작 실패 원인 중 사용자가 고칠 수 있는 권한만 안내 줄이 있고, 내부 단계 원인은 보이지 않는다(QA F60). */
class WearStartFailureTextTest {
    @Test
    fun `권한 부족만 원인 안내가 있고 내부 단계 실패는 원인을 보이지 않는다`() {
        assertEquals(R.string.run_start_failed_permission, startFailureMessage(WearStartFailure.PERMISSION))
        WearStartFailure.entries.filter { it != WearStartFailure.PERMISSION }.forEach {
            assertNull(startFailureMessage(it), it.name)
        }
    }
}
