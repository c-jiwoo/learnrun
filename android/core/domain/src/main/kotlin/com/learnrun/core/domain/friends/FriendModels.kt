package com.learnrun.core.domain.friends

import com.learnrun.core.domain.model.Id
import java.time.Instant

/**
 * 친구 화면 한 번에 필요한 값(014 contracts/android-interfaces.md `FriendRepository.observeHome`). Room 캐시에서 만든다.
 * 한 번도 서버에서 받지 못했으면 [code]가 null이고 목록은 비어 있다.
 */
data class FriendsHome(
    val code: FriendCode?,
    val friends: List<Friend>,
    val incoming: List<FriendRequestItem>,
    val outgoing: List<FriendRequestItem>,
    val friendLimit: Int,
    val lastSyncedAt: Instant?,
) {
    companion object {
        /** 친구 수 상한 초안 값(spec FR-006). 서버 응답의 `friendLimit`이 오면 그 값을 쓴다. */
        const val DEFAULT_FRIEND_LIMIT = 50

        val EMPTY = FriendsHome(null, emptyList(), emptyList(), emptyList(), DEFAULT_FRIEND_LIMIT, null)
    }
}

/** 내 친구 코드와 공유 링크(openapi FriendCode). */
data class FriendCode(
    val code: String,
    val shareUrl: String,
    val issuedAt: Instant,
)

/** 맺어진 친구. [nickname]은 상대의 현재 닉네임이다. 기록·스테이지는 담지 않는다(spec FR-016·FR-023). */
data class Friend(
    val peerId: Id,
    val nickname: String,
    val since: Instant,
)

enum class FriendRequestDirection {
    INCOMING,
    OUTGOING,
}

/**
 * 받은 요청 또는 보낸 요청. 보낸 요청은 상대가 거절했어도 [expiresAt]까지 그대로 보인다(research R8). 앱은 거절 여부를 알 수 없다.
 */
data class FriendRequestItem(
    val requestId: Id,
    val direction: FriendRequestDirection,
    val peerId: Id,
    val nickname: String,
    val requestedAt: Instant,
    val expiresAt: Instant,
)

/** 차단한 상대(openapi BlockList). 차단한 사람만 본다. */
data class BlockedPeer(
    val peerId: Id,
    val nickname: String,
    val blockedAt: Instant,
)

/** 요청을 어디서 보냈는지. SC-001 측정용으로 서버에 함께 보낸다. */
enum class RequestSource {
    MANUAL,
    LINK,
}

/** 요청 보내기 결과. 상대가 이미 나에게 요청을 보냈으면 수락으로 처리돼 바로 친구가 된다(spec Edge Cases 맞요청). */
sealed interface SendRequestOutcome {
    data class Requested(
        val request: FriendRequestItem,
    ) : SendRequestOutcome

    data class BecameFriends(
        val friend: Friend,
    ) : SendRequestOutcome
}

/** 친구 코드 형식(research R4). 8자, 숫자 2~9와 0 O 1 I L을 뺀 대문자. */
object FriendCodeFormat {
    const val LENGTH = 8
    const val ALPHABET = "23456789ABCDEFGHJKMNPQRSTUVWXYZ"
    private val SEPARATORS = Regex("[\\s-]")

    /** 공백·하이픈을 지우고 대문자로 바꾼다. 8자가 아니거나 문자 집합 밖이면 null(서버로 보내지 않는다). */
    fun normalize(input: String): String? {
        val code = input.replace(SEPARATORS, "").uppercase()
        return code.takeIf { it.length == LENGTH && it.all { char -> char in ALPHABET } }
    }
}
