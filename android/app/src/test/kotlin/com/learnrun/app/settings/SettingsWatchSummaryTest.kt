package com.learnrun.app.settings

import com.learnrun.core.domain.watch.WatchStatus
import com.learnrun.core.fixtures.watch.FakeWatchStatusProvider
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsWatchSummaryTest {
    @Test
    fun `설정 요약은 연결 이력 대신 현재 연결과 끊김 재연결 권한 상태를 따른다`() =
        runTest(UnconfinedTestDispatcher()) {
            val watch = FakeWatchStatusProvider(WatchStatus.CONNECTED)
            val seen = mutableListOf<SettingsSummary>()
            flowOf(SettingsSummary(nickname = "러너")).withWatchConnection(watch).onEach(seen::add).launchIn(backgroundScope)
            assertEquals(true, seen.last().watchConnected)
            for (status in listOf(WatchStatus.DISCONNECTED, WatchStatus.CONNECTED, WatchStatus.NO_PERMISSION, WatchStatus.NOT_PAIRED)) {
                watch.emit(status)
                assertEquals(status == WatchStatus.CONNECTED, seen.last().watchConnected)
                assertEquals("러너", seen.last().nickname)
            }
        }
}
