package com.learnrun.core.data.auth

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import android.util.Base64
import com.learnrun.core.domain.model.Id
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.UnrecoverableKeyException
import java.util.UUID
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** 로그인 세션 토큰. toString에 토큰 값을 남기지 않는다. */
data class StoredTokens(
    val accessToken: String,
    val refreshToken: String,
    val userId: Id,
    // 1.1.0 TokenPair.accountHint. 1.0.0 응답이면 null.
    val accountHint: String?,
) {
    override fun toString(): String = "StoredTokens(accessToken=***, refreshToken=***, userId=$userId, accountHint=$accountHint)"
}

/**
 * 토큰 암호화부. 운영은 [KeystoreTokenCipher], Robolectric 테스트는 가짜 구현을 쓴다.
 * 다시 풀 수 없는 경우는 [KeyPermanentlyInvalidatedException]·[UnrecoverableKeyException]·[AEADBadTagException]·
 * [TokenKeyMissingException]으로 던진다. 그 밖의 예외는 일시 오류로 본다.
 */
interface TokenCipher {
    fun encrypt(plain: ByteArray): ByteArray

    fun decrypt(encrypted: ByteArray): ByteArray
}

/**
 * 토큰 보관소(plan Storage). 토큰은 [TokenCipher]로 암호화한 값만 SharedPreferences에 두고 DB·로그에 남기지 않는다.
 * 복호화가 영영 안 되면(재설치·키 무효화·값 손상) 저장값을 지우고 로그아웃 상태로 본다.
 * Keystore 일시 오류(부팅 직후·busy)는 저장값을 남기고 null을 돌려준 뒤, 다음 [read]에서 다시 푼다.
 * 토큰이 바뀐 직후 요청을 다시 보내므로 apply가 아니라 commit으로 바로 기록한다.
 */
@SuppressLint("ApplySharedPref")
class TokenStore(
    private val prefs: SharedPreferences,
    private val cipher: TokenCipher,
) {
    private val lock = Any()
    private val state = MutableStateFlow(load())

    /** 현재 토큰. 세션 관찰(AuthRepository.observeSession)에 쓴다. */
    val tokens: StateFlow<StoredTokens?> = state.asStateFlow()

    fun read(): StoredTokens? = synchronized(lock) { state.value ?: load()?.also { state.value = it } }

    fun save(tokens: StoredTokens) {
        synchronized(lock) {
            val plain = json.encodeToString(Stored.serializer(), Stored.of(tokens)).toByteArray(Charsets.UTF_8)
            prefs.edit().putString(KEY, Base64.encodeToString(cipher.encrypt(plain), Base64.NO_WRAP)).commit()
            state.value = tokens
        }
    }

    /** 갱신 도중 계정이 바뀌면 늦은 응답을 버린다. */
    fun replaceIfCurrent(
        expected: StoredTokens,
        replacement: StoredTokens?,
    ): Boolean =
        synchronized(lock) {
            if (state.value !== expected) return@synchronized false
            if (replacement == null) clear() else save(replacement)
            true
        }

    fun clear() {
        synchronized(lock) {
            prefs.edit().remove(KEY).commit()
            state.value = null
        }
    }

    // 예외 메시지에 토큰이 섞일 수 있어 어느 쪽이든 남기지 않는다.
    private fun load(): StoredTokens? {
        val encoded = prefs.getString(KEY, null) ?: return null
        return try {
            val plain = cipher.decrypt(Base64.decode(encoded, Base64.NO_WRAP))
            json.decodeFromString(Stored.serializer(), plain.toString(Charsets.UTF_8)).toTokens()
        } catch (e: Exception) {
            if (e.isUnrecoverable()) prefs.edit().remove(KEY).commit()
            null
        }
    }

    // Base64·JSON·UUID가 깨진 값(IllegalArgumentException)도 다시 읽어도 같으므로 지운다.
    private fun Exception.isUnrecoverable(): Boolean =
        this is IllegalArgumentException ||
            this is IndexOutOfBoundsException ||
            generateSequence<Throwable>(this) { it.cause }.any {
                it is KeyPermanentlyInvalidatedException ||
                    it is UnrecoverableKeyException ||
                    it is AEADBadTagException ||
                    it is TokenKeyMissingException
            }

    @Serializable
    private data class Stored(
        val accessToken: String,
        val refreshToken: String,
        val userId: String,
        val accountHint: String?,
    ) {
        fun toTokens() = StoredTokens(accessToken, refreshToken, Id(UUID.fromString(userId)), accountHint)

        companion object {
            fun of(tokens: StoredTokens) = Stored(tokens.accessToken, tokens.refreshToken, tokens.userId.toString(), tokens.accountHint)
        }
    }

    companion object {
        private const val PREFS_NAME = "learnrun.auth"
        private const val KEY = "tokens"
        private val json = Json { ignoreUnknownKeys = true }

        fun create(context: Context): TokenStore =
            TokenStore(context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE), KeystoreTokenCipher())
    }
}

/** Android Keystore의 AES-GCM 키로 암호화한다. 결과는 IV(12바이트) + 암호문이다. */
class KeystoreTokenCipher(
    private val alias: String = "learnrun.tokens",
) : TokenCipher {
    override fun encrypt(plain: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.ENCRYPT_MODE, key()) }
        return cipher.iv + cipher.doFinal(plain)
    }

    override fun decrypt(encrypted: ByteArray): ByteArray {
        val iv = encrypted.copyOfRange(0, IV_SIZE)
        // 키가 없으면 새로 만들어도 못 푼다.
        val key = existingKey() ?: throw TokenKeyMissingException()
        val cipher = Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv)) }
        return cipher.doFinal(encrypted, IV_SIZE, encrypted.size - IV_SIZE)
    }

    private fun existingKey(): SecretKey? {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        return keyStore.getKey(alias, null) as? SecretKey
    }

    private fun key(): SecretKey {
        existingKey()?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec
                .Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generator.generateKey()
    }

    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_SIZE = 12
        const val TAG_BITS = 128
    }
}

/** 암호화 키가 Keystore에 없다(재설치·데이터 삭제). 저장된 토큰은 다시 풀 수 없다. */
class TokenKeyMissingException : GeneralSecurityException("token key missing")
