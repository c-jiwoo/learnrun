package com.learnrun.core.domain.friends

import kotlinx.coroutines.flow.Flow
import java.time.Duration
import java.time.Instant

/**
 * 링크로 받은 친구 코드를 로그인·온보딩이 끝날 때까지 보관한다(014 research R5, contracts/android-interfaces.md).
 * [MAX_AGE]가 지난 값은 없는 것으로 본다.
 */
interface PendingFriendCodeStore {
    /** 형식이 틀린 코드는 버린다([FriendCodeFormat.normalize]). 이미 값이 있으면 새 값으로 바꾼다. */
    suspend fun put(
        code: String,
        source: PendingSource,
    )

    fun observe(): Flow<PendingFriendCode?>

    /** 요청 화면을 열 때 꺼내고 지운다. 없거나 만료됐으면 null. */
    suspend fun consume(): PendingFriendCode?

    companion object {
        /** 받은 코드를 보관하는 기간(초안 값). */
        val MAX_AGE: Duration = Duration.ofDays(7)
    }
}

data class PendingFriendCode(
    val code: String,
    val receivedAt: Instant,
    val source: PendingSource,
)

enum class PendingSource {
    APP_LINK,
    SCHEME,
    INSTALL_REFERRER,
}
