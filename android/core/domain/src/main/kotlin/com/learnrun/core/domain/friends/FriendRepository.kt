package com.learnrun.core.domain.friends

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Id
import kotlinx.coroutines.flow.Flow

/**
 * 014 친구 port(014 contracts/android-interfaces.md). 화면은 [observeHome]·[observeBlocks]로 Room 캐시만 읽는다.
 *
 * 쓰기는 모두 온라인 전용이고 outbox를 쓰지 않는다(research R10). 연결이 없으면 `DomainError.Offline`을 돌려주고 캐시는 그대로 둔다.
 * 서버 거절은 서버 code를 그대로 담아 `DomainError.Validation(code)`(400·403·404·422), `Conflict(code)`(409),
 * `Unavailable(retryAfter)`(429)로 돌려준다. code 값은 [FriendErrorCodes]다.
 */
interface FriendRepository {
    fun observeHome(): Flow<FriendsHome>

    /** `GET /me/friends` 응답으로 코드·친구·받은 요청·보낸 요청을 한 트랜잭션에서 통째로 바꾼다. */
    suspend fun refresh(): DomainResult<Unit>

    /** [code]는 사용자가 입력한 원문이다. 구현이 [FriendCodeFormat.normalize]로 정규화한다. 성공하면 [refresh]까지 마친다. */
    suspend fun sendRequest(
        code: String,
        source: RequestSource,
    ): DomainResult<SendRequestOutcome>

    suspend fun accept(requestId: Id): DomainResult<Friend>

    /** 성공하면 그 요청을 캐시에서 바로 지운다. 상대에게 알리지 않는다. */
    suspend fun reject(requestId: Id): DomainResult<Unit>

    /** 친구 삭제. 상대에게 알리지 않고, 상대는 다시 요청할 수 있다. */
    suspend fun remove(peerId: Id): DomainResult<Unit>

    /** 친구 또는 받은 요청을 보낸 사람을 차단한다. 친구 관계와 두 사람 사이의 대기 요청이 정리된다. */
    suspend fun block(peerId: Id): DomainResult<Unit>

    fun observeBlocks(): Flow<List<BlockedPeer>>

    suspend fun refreshBlocks(): DomainResult<Unit>

    /** 차단 해제. 친구 관계와 요청은 되살아나지 않는다(spec FR-005). */
    suspend fun unblock(peerId: Id): DomainResult<Unit>

    /** 이전 코드는 바로 무효가 되고 다시 쓰이지 않는다(spec FR-009). */
    suspend fun reissueCode(): DomainResult<FriendCode>
}

/** 서버 오류 code(014 research R8, contracts/openapi.yaml). 화면은 이 값으로 문구를 고른다. */
object FriendErrorCodes {
    const val FRIEND_CODE_NOT_FOUND = "FRIEND_CODE_NOT_FOUND"
    const val OWN_FRIEND_CODE = "OWN_FRIEND_CODE"
    const val ALREADY_FRIENDS = "ALREADY_FRIENDS"
    const val FRIEND_REQUEST_ALREADY_SENT = "FRIEND_REQUEST_ALREADY_SENT"
    const val PEER_BLOCKED_BY_ME = "PEER_BLOCKED_BY_ME"
    const val FRIEND_REQUEST_NOT_ALLOWED = "FRIEND_REQUEST_NOT_ALLOWED"
    const val FRIEND_LIMIT_REACHED = "FRIEND_LIMIT_REACHED"
    const val PEER_FRIEND_LIMIT_REACHED = "PEER_FRIEND_LIMIT_REACHED"
    const val FRIEND_REQUEST_NOT_FOUND = "FRIEND_REQUEST_NOT_FOUND"
    const val VALIDATION_FAILED = "VALIDATION_FAILED"
    const val NOT_FOUND = "NOT_FOUND"
}
