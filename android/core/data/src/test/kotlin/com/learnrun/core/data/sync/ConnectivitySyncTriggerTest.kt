package com.learnrun.core.data.sync

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.test.core.app.ApplicationProvider
import com.learnrun.core.domain.port.SyncCoordinator
import com.learnrun.core.domain.port.SyncReason
import com.learnrun.core.domain.port.SyncStatus
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowNetwork
import org.robolectric.shadows.ShadowNetworkCapabilities

// SC-006: 연결이 실제로 돌아왔을 때만 연결 복구 전송을 요청한다.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ConnectivitySyncTriggerTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val sync = RecordingSync()
    private val trigger = ConnectivitySyncTrigger(context, sync)

    @Test
    fun `인터넷이 검증된 네트워크가 생기면 한 번만 연결 복구 전송을 요청한다`() {
        val network = ShadowNetwork.newInstance(1)

        trigger.callback.onCapabilitiesChanged(network, capabilities(validated = false))
        assertTrue(sync.reasons.isEmpty())

        trigger.callback.onCapabilitiesChanged(network, capabilities(validated = true))
        // 신호 세기 등으로 capability가 다시 와도 같은 연결이면 또 보내지 않는다.
        trigger.callback.onCapabilitiesChanged(network, capabilities(validated = true))

        assertEquals(listOf(SyncReason.CONNECTIVITY_RESTORED), sync.reasons)
    }

    @Test
    fun `연결이 끊겼다가 다시 검증되면 다시 요청한다`() {
        val network = ShadowNetwork.newInstance(1)
        trigger.callback.onCapabilitiesChanged(network, capabilities(validated = true))

        trigger.callback.onLost(network)
        trigger.callback.onCapabilitiesChanged(network, capabilities(validated = true))
        // 다른 네트워크로 바뀌어도 새 연결이다.
        trigger.callback.onCapabilitiesChanged(ShadowNetwork.newInstance(2), capabilities(validated = true))

        assertEquals(List(3) { SyncReason.CONNECTIVITY_RESTORED }, sync.reasons)
    }

    @Test
    fun `install하면 기본 네트워크 callback을 등록한다`() {
        trigger.install()

        val manager = context.getSystemService(ConnectivityManager::class.java)
        assertTrue(shadowOf(manager).networkCallbacks.contains(trigger.callback))
    }

    private fun capabilities(validated: Boolean): NetworkCapabilities =
        ShadowNetworkCapabilities.newInstance().also {
            shadowOf(it).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            if (validated) shadowOf(it).addCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        }

    private class RecordingSync : SyncCoordinator {
        val reasons = mutableListOf<SyncReason>()

        override fun requestSync(reason: SyncReason) {
            reasons += reason
        }

        override fun observeStatus(): Flow<SyncStatus> = emptyFlow()
    }
}
