package com.learnrun.core.data.friends

import android.content.SharedPreferences
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.friends.FriendCodeFormat
import com.learnrun.core.domain.friends.PendingFriendCode
import com.learnrun.core.domain.friends.PendingFriendCodeStore
import com.learnrun.core.domain.friends.PendingSource
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import java.time.Instant

/**
 * 링크로 받은 친구 코드 보관(T035, research R5). 로그인 전에도 남아 있어야 해서 계정 DB가 아니라 앱 전체 SharedPreferences에 둔다(다른 작은
 * 보관 값인 `ReconsentMarks`와 같은 방식, DataStore 의존성을 새로 넣지 않는다). [PendingFriendCodeStore.MAX_AGE]가 지난 값은 없는 것으로
 * 보인다. 한 프로세스에 하나만 만든다(Hilt singleton).
 */
class SharedPrefsPendingFriendCodeStore(
    private val prefs: SharedPreferences,
    private val clock: Clock,
) : PendingFriendCodeStore {
    private val state = MutableStateFlow(read())

    override suspend fun put(
        code: String,
        source: PendingSource,
    ) {
        val normalized = FriendCodeFormat.normalize(code) ?: return
        val value = PendingFriendCode(normalized, clock.now(), source)
        prefs
            .edit()
            .putString(KEY_CODE, value.code)
            .putLong(KEY_RECEIVED_AT, value.receivedAt.toEpochMilli())
            .putString(KEY_SOURCE, value.source.name)
            .apply()
        state.value = value
    }

    override fun observe(): Flow<PendingFriendCode?> = state.map { it?.takeIf(::fresh) }

    override suspend fun consume(): PendingFriendCode? {
        val value = state.value
        prefs
            .edit()
            .remove(KEY_CODE)
            .remove(KEY_RECEIVED_AT)
            .remove(KEY_SOURCE)
            .apply()
        state.value = null
        return value?.takeIf(::fresh)
    }

    private fun fresh(value: PendingFriendCode): Boolean = !clock.now().isAfter(value.receivedAt.plus(PendingFriendCodeStore.MAX_AGE))

    private fun read(): PendingFriendCode? {
        val code = prefs.getString(KEY_CODE, null) ?: return null
        val source = prefs.getString(KEY_SOURCE, null)?.let { name -> PendingSource.entries.firstOrNull { it.name == name } } ?: return null
        return PendingFriendCode(code, Instant.ofEpochMilli(prefs.getLong(KEY_RECEIVED_AT, 0)), source)
    }

    companion object {
        const val PREFS_NAME = "friends_pending_code"
        private const val KEY_CODE = "code"
        private const val KEY_RECEIVED_AT = "received_at"
        private const val KEY_SOURCE = "source"
    }
}

/**
 * 친구 링크에서 코드를 꺼낸다(research R5). `https://{공유 도메인}/f/{code}`와 `learnrun://friend?code={code}`만 받는다. 형식이 틀린 코드는
 * 버린다.
 */
object FriendLinks {
    const val SCHEME = "learnrun"
    const val SCHEME_HOST = "friend"
    const val PATH_PREFIX = "/f/"

    fun parse(link: String): Pair<String, PendingSource>? {
        val uri = runCatching { java.net.URI(link) }.getOrNull() ?: return null
        return when {
            uri.scheme.equals(SCHEME, ignoreCase = true) && uri.host.equals(SCHEME_HOST, ignoreCase = true) -> {
                val code = query(uri.rawQuery, "code") ?: return null
                FriendCodeFormat.normalize(code)?.let { it to PendingSource.SCHEME }
            }

            (uri.scheme.equals("https", ignoreCase = true) || uri.scheme.equals("http", ignoreCase = true)) &&
                uri.path?.startsWith(PATH_PREFIX) == true -> {
                val code = uri.path.removePrefix(PATH_PREFIX).trimEnd('/')
                FriendCodeFormat.normalize(code)?.let { it to PendingSource.APP_LINK }
            }

            else -> {
                null
            }
        }
    }

    private fun query(
        raw: String?,
        name: String,
    ): String? =
        raw
            ?.split('&')
            ?.map { it.split('=', limit = 2) }
            ?.firstOrNull { it.first() == name }
            ?.getOrNull(1)
            ?.let { java.net.URLDecoder.decode(it, "UTF-8") }
}
