package com.learnrun.core.data.auth

import android.content.Context
import android.security.keystore.KeyPermanentlyInvalidatedException
import androidx.test.core.app.ApplicationProvider
import com.learnrun.core.data.db.RunFixtures
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.security.ProviderException
import java.security.UnrecoverableKeyException
import javax.crypto.AEADBadTagException

// 리뷰 2: 복구할 수 없는 복호화 실패만 저장값을 지운다.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class TokenStoreTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val prefs = context.getSharedPreferences("token-store-test", Context.MODE_PRIVATE)
    private val tokens = StoredTokens("access-1", "refresh-1", RunFixtures.USER_ID, null)

    /** 뒤집기만 하는 cipher. [failure]가 있으면 복호화 때 던진다. */
    private class FlakyCipher(
        var failure: Exception? = null,
    ) : TokenCipher {
        override fun encrypt(plain: ByteArray): ByteArray = plain.reversedArray()

        override fun decrypt(encrypted: ByteArray): ByteArray {
            failure?.let { throw it }
            return encrypted.reversedArray()
        }
    }

    @Before
    fun setUp() {
        prefs.edit().clear().commit()
        TokenStore(prefs, FlakyCipher()).save(tokens)
    }

    private fun assertCleared(failure: Exception) {
        assertNull(TokenStore(prefs, FlakyCipher(failure)).read())
        assertNull(TokenStore(prefs, FlakyCipher()).read())
    }

    @Test
    fun `키가 영구 무효화되면 저장값을 지운다`() = assertCleared(KeyPermanentlyInvalidatedException("invalidated"))

    @Test
    fun `GCM 태그가 맞지 않으면 저장값을 지운다`() = assertCleared(AEADBadTagException("tag mismatch"))

    @Test
    fun `키를 꺼낼 수 없으면 저장값을 지운다`() = assertCleared(UnrecoverableKeyException("unrecoverable"))

    @Test
    fun `키가 없으면 저장값을 지운다`() = assertCleared(TokenKeyMissingException())

    @Test
    fun `저장값이 깨졌으면 지운다`() {
        prefs.edit().putString("tokens", "not base64 !!").commit()

        assertNull(TokenStore(prefs, FlakyCipher()).read())
        assertNull(prefs.getString("tokens", null))
    }

    @Test
    fun `Keystore 일시 오류는 저장값을 남기고 다음 읽기에서 다시 푼다`() {
        val cipher = FlakyCipher(ProviderException("keystore busy"))
        val store = TokenStore(prefs, cipher)

        assertNull(store.read())
        assertNull(store.tokens.value)
        // 다른 인스턴스는 그대로 읽는다.
        assertEquals(tokens, TokenStore(prefs, FlakyCipher()).read())

        cipher.failure = null
        assertEquals(tokens, store.read())
        assertEquals(tokens, store.tokens.value)
    }

    @Test
    fun `알 수 없는 런타임 오류도 일시 오류로 보고 저장값을 남긴다`() {
        assertNull(TokenStore(prefs, FlakyCipher(IllegalStateException("vendor keystore"))).read())
        assertEquals(tokens, TokenStore(prefs, FlakyCipher()).read())
    }
}
