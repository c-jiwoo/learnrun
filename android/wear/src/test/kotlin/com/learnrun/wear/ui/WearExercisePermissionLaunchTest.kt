package com.learnrun.wear.ui

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** S15P31E104-599: 워치 앱을 그냥 열면 권한 안내 화면을 먼저 보이고, 휴대폰이 권한 딥링크로 열었을 때만 바로 묻는다(QA 5차 F56). */
class WearExercisePermissionLaunchTest {
    @Test
    fun `그냥 처음 열면 시스템 권한 창을 바로 띄우지 않는다`() {
        assertFalse(requestExerciseOnLaunch(firstCreate = true, granted = false, permissionDeepLink = false))
    }

    @Test
    fun `휴대폰이 권한 딥링크로 처음 열면 바로 묻는다`() {
        assertTrue(requestExerciseOnLaunch(firstCreate = true, granted = false, permissionDeepLink = true))
    }

    @Test
    fun `이미 허용했거나 화면을 다시 만들 때는 묻지 않는다`() {
        assertFalse(requestExerciseOnLaunch(firstCreate = true, granted = true, permissionDeepLink = true))
        assertFalse(requestExerciseOnLaunch(firstCreate = false, granted = false, permissionDeepLink = true))
    }
}
