package com.learnrun.core.data.friends

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.learnrun.core.domain.friends.PendingSource
import com.learnrun.core.fixtures.fake.FixedClock
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

/** T025: 친구 링크 파싱과 받은 코드 보관. 형식이 틀린 코드는 버리고, 7일이 지나면 없는 것으로 보며, 꺼내면 지운다(research R5). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PendingFriendCodeStoreTest {
    private val clock = FixedClock(Instant.parse("2026-10-27T00:00:00Z"), ZoneId.of("Asia/Seoul"))
    private val prefs =
        ApplicationProvider
            .getApplicationContext<Context>()
            .getSharedPreferences("pending-friend-code-test", Context.MODE_PRIVATE)

    @Before
    fun clear() {
        prefs.edit().clear().commit()
    }

    @Test
    fun `App Link와 custom scheme에서 코드를 꺼내고 형식이 틀리면 버린다`() {
        assertEquals("ABCD2345" to PendingSource.APP_LINK, FriendLinks.parse("https://k15e104.p.ssafy.io/f/ABCD2345"))
        assertEquals("ABCD2345" to PendingSource.APP_LINK, FriendLinks.parse("https://k15e104.p.ssafy.io/f/abcd2345/"))
        assertEquals("ABCD2345" to PendingSource.SCHEME, FriendLinks.parse("learnrun://friend?code=abcd-2345"))
        assertEquals("ABCD2345" to PendingSource.SCHEME, FriendLinks.parse("learnrun://friend?x=1&code=ABCD2345"))
        assertNull(FriendLinks.parse("https://k15e104.p.ssafy.io/f/ABCD1234"))
        assertNull(FriendLinks.parse("https://k15e104.p.ssafy.io/other/ABCD2345"))
        assertNull(FriendLinks.parse("learnrun://friend"))
        assertNull(FriendLinks.parse("learnrun://run?code=ABCD2345"))
        assertNull(FriendLinks.parse("not a uri"))
    }

    @Test
    fun `넣은 코드는 정규화해 보관하고 꺼내면 지운다`() =
        runTest {
            val store = SharedPrefsPendingFriendCodeStore(prefs, clock)

            store.put(" abcd-2345 ", PendingSource.SCHEME)

            assertEquals("ABCD2345", store.observe().first()?.code)
            assertEquals("프로세스를 다시 띄워도 남는다", "ABCD2345", SharedPrefsPendingFriendCodeStore(prefs, clock).observe().first()?.code)
            assertEquals(PendingSource.SCHEME, store.consume()?.source)
            assertNull("한 번만 꺼낸다", store.consume())
            assertNull(store.observe().first())
        }

    @Test
    fun `형식이 틀린 코드는 넣지 않는다`() =
        runTest {
            val store = SharedPrefsPendingFriendCodeStore(prefs, clock)

            store.put("ABCD1234", PendingSource.APP_LINK)

            assertNull(store.observe().first())
        }

    @Test
    fun `7일이 지나면 없는 것으로 본다`() =
        runTest {
            val store = SharedPrefsPendingFriendCodeStore(prefs, clock)
            store.put("ABCD2345", PendingSource.APP_LINK)

            clock.advance(Duration.ofDays(7))
            assertEquals("ABCD2345", store.observe().first()?.code)
            clock.advance(Duration.ofSeconds(1))
            assertNull(store.observe().first())
            assertNull(store.consume())
        }
}
