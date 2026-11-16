package com.learnrun.app.navigation

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// S15P31E104-568: 하단 바에서 지금 탭을 다시 누르면 첫 화면일 때만 맨 위로 신호를 보낸다.
class TabReselectTest {
    @Test fun `same tab on its root route scrolls to top`() {
        assertTrue(isRootReselect(index = 1, selectedIndex = 1, currentRoute = "records", rootRoute = "records"))
    }

    @Test fun `same tab on a sub screen goes back to root without the signal`() {
        assertFalse(isRootReselect(index = 1, selectedIndex = 1, currentRoute = "records/album/2026-11", rootRoute = "records"))
    }

    @Test fun `another tab never sends the signal`() {
        assertFalse(isRootReselect(index = 2, selectedIndex = 1, currentRoute = "records", rootRoute = "settings"))
        assertFalse(isRootReselect(index = 1, selectedIndex = 1, currentRoute = null, rootRoute = "records"))
    }
}
