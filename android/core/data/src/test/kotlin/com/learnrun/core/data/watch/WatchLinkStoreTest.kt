package com.learnrun.core.data.watch

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant

// S15P31E104-597: 직접 끊은 기록은 계정마다 기기에 남아, 앱을 다시 켜거나 다른 계정을 거쳐 돌아와도 자동 연결하지 않는다.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WatchLinkStoreTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val prefs = context.getSharedPreferences("watch-link-test", Context.MODE_PRIVATE)

    @Before fun clear() {
        prefs.edit().clear().commit()
    }

    @Test
    fun `직접 끊은 기록과 연결 의도는 앱을 다시 띄워도 남는다`() {
        WatchLinkStore(prefs).apply {
            adopt(ACCOUNT_A)
            markConnected(NODE, Instant.parse("2026-11-14T00:00:00Z"))
            unlinkByUser()
        }

        val reloaded = WatchLinkStore(prefs).current
        assertFalse(reloaded.linked)
        assertTrue(reloaded.userUnlinked)
        assertEquals(ACCOUNT_A, reloaded.owner)
        assertEquals(Instant.parse("2026-11-14T00:00:00Z"), reloaded.lastConnectedAt[NODE])

        // 다시 띄운 뒤에도 자동 연결은 직접 끊은 계정을 건드리지 않는다.
        WatchLinkStore(prefs).autoLink()
        assertFalse(WatchLinkStore(prefs).current.linked)
    }

    @Test
    fun `끊은 기록은 계정마다라 다른 계정은 자동 연결하고 돌아온 계정은 그대로 끊긴 채다`() {
        val store = WatchLinkStore(prefs)
        store.adopt(ACCOUNT_A)
        store.unlinkByUser()

        store.adopt(ACCOUNT_B)
        assertTrue(store.current.linked)
        assertFalse(store.current.userUnlinked)

        store.adopt(ACCOUNT_A)
        assertFalse(store.current.linked)
        assertTrue(store.current.userUnlinked)

        // 다시 띄워도 두 계정의 기록이 그대로다.
        val reloaded = WatchLinkStore(prefs)
        reloaded.adopt(ACCOUNT_B)
        assertTrue(reloaded.current.linked)
        reloaded.adopt(ACCOUNT_A)
        assertFalse(reloaded.current.linked)
    }

    @Test
    fun `연결을 누르면 그 계정의 끊은 기록만 지운다`() {
        val store = WatchLinkStore(prefs)
        store.adopt(ACCOUNT_B)
        store.unlinkByUser()
        store.adopt(ACCOUNT_A)
        store.unlinkByUser()

        store.linkByUser(ACCOUNT_A)

        val reloaded = WatchLinkStore(prefs).current
        assertTrue(reloaded.linked)
        assertFalse(reloaded.userUnlinked)
        assertEquals(setOf(ACCOUNT_B), reloaded.unlinkedOwners)
    }

    private companion object {
        const val ACCOUNT_A = "0a6b1d4e-2f8c-4e71-8c55-3b9d0000000a"
        const val ACCOUNT_B = "0a6b1d4e-2f8c-4e71-8c55-3b9d0000000b"
        const val NODE = "node-1"
    }
}
