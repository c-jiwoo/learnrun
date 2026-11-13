package com.learnrun.core.data.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowConnectivityManager
import org.robolectric.shadows.ShadowNetworkCapabilities

/** 날씨 보관본에 "오프라인"을 붙일지 정하는 인터넷 판정을 검증한다(019 FR-024). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AndroidNetworkAvailabilityTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val manager = context.getSystemService(ConnectivityManager::class.java)
    private val availability = AndroidNetworkAvailability(context)

    private fun capabilities(vararg capabilities: Int): NetworkCapabilities =
        ShadowNetworkCapabilities.newInstance().also { value ->
            capabilities.forEach { shadowOf(value).addCapability(it) }
        }

    @Test
    fun `인터넷 검증까지 마친 연결이면 온라인이다`() {
        val network = manager.activeNetwork!!
        shadowOf(manager).setNetworkCapabilities(
            network,
            capabilities(NetworkCapabilities.NET_CAPABILITY_INTERNET, NetworkCapabilities.NET_CAPABILITY_VALIDATED),
        )

        assertTrue(availability.isOnline())
    }

    @Test
    fun `연결은 됐지만 인터넷 검증을 못 했으면 오프라인이다`() {
        val network = manager.activeNetwork!!
        shadowOf(manager).setNetworkCapabilities(network, capabilities(NetworkCapabilities.NET_CAPABILITY_INTERNET))

        assertFalse(availability.isOnline())
    }

    @Test
    fun `기본 네트워크가 없으면 오프라인이다`() {
        shadowOf(manager).setActiveNetworkInfo(null)

        assertFalse(availability.isOnline())
    }

    @Test
    @Config(shadows = [DeniedConnectivityManager::class])
    fun `네트워크 상태를 읽을 권한이 없으면 막지 않도록 온라인으로 둔다`() {
        assertTrue(availability.isOnline())
    }

    /** ACCESS_NETWORK_STATE가 없는 기기처럼 기본 네트워크 조회에서 SecurityException을 낸다. */
    @Implements(ConnectivityManager::class)
    class DeniedConnectivityManager : ShadowConnectivityManager() {
        @Implementation
        override fun getActiveNetwork(): Network = throw SecurityException("ACCESS_NETWORK_STATE")
    }
}
