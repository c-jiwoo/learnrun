package com.learnrun.core.designsystem.component

import com.learnrun.core.designsystem.R
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class SyncStatusBannerTest {
    @Test
    fun `보낼 것이 없고 확인할 것도 없으면 배너를 숨긴다`() {
        assertNull(syncBannerMessage(SyncBannerState.IDLE, pendingCount = 0))
        assertNull(syncBannerMessage(SyncBannerState.WAITING, pendingCount = 0))
    }

    @Test
    fun `대기 중이면 남은 건수를 보여 준다`() {
        assertEquals(SyncBannerMessage(R.string.sync_banner_waiting, 3, warning = false), syncBannerMessage(SyncBannerState.WAITING, 3))
        assertEquals(SyncBannerMessage(R.string.sync_banner_syncing, 2, warning = false), syncBannerMessage(SyncBannerState.SYNCING, 2))
    }

    @Test
    fun `Doze 등으로 늦어지면 지연 안내를 경고로 보여 준다`() {
        assertEquals(SyncBannerMessage(R.string.sync_banner_delayed, 4, warning = true), syncBannerMessage(SyncBannerState.DELAYED, 4))
    }

    @Test
    fun `확인이 필요하면 건수와 상관없이 보여 준다`() {
        assertEquals(
            SyncBannerMessage(R.string.sync_banner_action_required, 0, warning = true),
            syncBannerMessage(SyncBannerState.ACTION_REQUIRED, 0),
        )
    }
}
