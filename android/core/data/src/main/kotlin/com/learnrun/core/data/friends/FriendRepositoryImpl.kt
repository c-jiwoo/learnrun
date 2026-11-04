package com.learnrun.core.data.friends

import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.friends.entity.FriendBlockEntity
import com.learnrun.core.data.friends.entity.FriendCodeEntity
import com.learnrun.core.data.friends.entity.FriendEntity
import com.learnrun.core.data.friends.entity.FriendRequestEntity
import com.learnrun.core.data.friends.entity.FriendSyncStateEntity
import com.learnrun.core.data.network.apiCall
import com.learnrun.core.data.network.toDomainError
import com.learnrun.core.data.repository.observeAccount
import com.learnrun.core.data.repository.write
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.friends.BlockedPeer
import com.learnrun.core.domain.friends.Friend
import com.learnrun.core.domain.friends.FriendCode
import com.learnrun.core.domain.friends.FriendCodeFormat
import com.learnrun.core.domain.friends.FriendErrorCodes
import com.learnrun.core.domain.friends.FriendRepository
import com.learnrun.core.domain.friends.FriendRequestDirection
import com.learnrun.core.domain.friends.FriendRequestItem
import com.learnrun.core.domain.friends.FriendsHome
import com.learnrun.core.domain.friends.RequestSource
import com.learnrun.core.domain.friends.SendRequestOutcome
import com.learnrun.core.domain.model.Id
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import retrofit2.Response
import java.io.IOException
import java.util.UUID

/**
 * 014 [FriendRepository] 구현(T034, contracts/android-interfaces.md). 화면은 Room 캐시만 읽고, 캐시는 `GET /me/friends` 응답으로 통째로
 * 바꾼다(research R10). 쓰기는 온라인 전용이라 outbox가 없고, 성공하면 [refresh]로 캐시를 서버와 맞춘다.
 *
 * 서버 거절은 계약대로 400·403·404·422를 `Validation(code)`, 409를 `Conflict(code)`, 429를 `Unavailable(retryAfter)`로 돌려준다. 공용
 * `apiCall`은 403을 `Conflict`로 바꾸므로 친구 API에서만 [remap]으로 되돌린다.
 */
class FriendRepositoryImpl(
    private val databases: UserDatabaseProvider,
    private val api: FriendsApi,
    private val clock: Clock,
) : FriendRepository {
    override fun observeHome(): Flow<FriendsHome> =
        databases.observeAccount(flowOf(FriendsHome.EMPTY)) { db, _ ->
            val dao = db.friendDao()
            combine(dao.observeCode(), dao.observeFriends(), dao.observeRequests(), dao.observeSyncState()) {
                code,
                friends,
                requests,
                sync,
                ->
                FriendsHome(
                    code = code?.let { FriendCode(it.code, it.shareUrl, it.issuedAt) },
                    friends = friends.map { Friend(Id(UUID.fromString(it.peerId)), it.nickname, it.since) },
                    incoming = requests.filter { it.direction == FriendRequestDirection.INCOMING }.map { it.toDomain() },
                    outgoing = requests.filter { it.direction == FriendRequestDirection.OUTGOING }.map { it.toDomain() },
                    friendLimit = sync?.friendLimit ?: FriendsHome.DEFAULT_FRIEND_LIMIT,
                    lastSyncedAt = sync?.lastSyncedAt,
                )
            }
        }

    override suspend fun refresh(): DomainResult<Unit> {
        // 친구 표에는 계정 열이 없다. 응답을 기다리는 사이 계정이 바뀌면 새 계정 DB에 쓰지 않는다(S15P31E104-415).
        val owner = databases.currentUserId() ?: return DomainResult.Failure(DomainError.Unauthenticated)
        val home =
            when (val result = remap(apiCall { api.getFriendsHome() })) {
                is DomainResult.Success -> result.value
                is DomainResult.Failure -> return result
            }
        val now = clock.now()
        return databases.write { db, userId ->
            if (userId != owner) return@write DomainResult.Failure(DomainError.Unauthenticated)
            db.friendDao().replaceHome(
                code =
                    FriendCodeEntity(
                        code = home.code.code,
                        shareUrl = home.code.shareUrl,
                        issuedAt = home.code.issuedAt,
                        fetchedAt = now,
                    ),
                friends = home.friends.map { FriendEntity(it.peerId.toString(), it.nickname, it.since) },
                requests =
                    home.incoming.map { it.toEntity(FriendRequestDirection.INCOMING) } +
                        home.outgoing.map { it.toEntity(FriendRequestDirection.OUTGOING) },
                syncState = FriendSyncStateEntity(lastSyncedAt = now, friendLimit = home.friendLimit),
            )
            DomainResult.Success(Unit)
        }
    }

    override suspend fun sendRequest(
        code: String,
        source: RequestSource,
    ): DomainResult<SendRequestOutcome> {
        val normalized =
            FriendCodeFormat.normalize(code)
                ?: return DomainResult.Failure(DomainError.Validation(FriendErrorCodes.VALIDATION_FAILED))
        val result =
            when (val sent = remap(apiCall { api.sendFriendRequest(FriendRequestCreateDto(normalized, source.name)) })) {
                is DomainResult.Success -> sent.value
                is DomainResult.Failure -> return sent
            }
        val outcome =
            when {
                result.result == BECAME_FRIENDS && result.friend != null -> {
                    SendRequestOutcome.BecameFriends(result.friend.toDomain())
                }

                result.request != null -> {
                    SendRequestOutcome.Requested(result.request.toDomain(FriendRequestDirection.OUTGOING))
                }

                else -> {
                    return DomainResult.Failure(DomainError.Validation("UNKNOWN_RESULT"))
                }
            }
        refresh()
        return DomainResult.Success(outcome)
    }

    override suspend fun accept(requestId: Id): DomainResult<Friend> {
        val friend =
            when (val result = remap(apiCall { api.acceptFriendRequest(requestId.uuid()) })) {
                is DomainResult.Success -> result.value.toDomain()
                is DomainResult.Failure -> return result
            }
        refresh()
        return DomainResult.Success(friend)
    }

    override suspend fun reject(requestId: Id): DomainResult<Unit> {
        val result = noContent { api.rejectFriendRequest(requestId.uuid()) }
        if (result is DomainResult.Success) {
            databases.write { db, _ -> DomainResult.Success(db.friendDao().deleteRequest(requestId.toString())) }
        }
        return result
    }

    override suspend fun remove(peerId: Id): DomainResult<Unit> {
        val result = noContent { api.removeFriend(peerId.uuid()) }
        if (result is DomainResult.Success) {
            databases.write { db, _ -> DomainResult.Success(db.friendDao().deleteFriend(peerId.toString())) }
            refresh()
        }
        return result
    }

    override suspend fun block(peerId: Id): DomainResult<Unit> {
        val result = noContent { api.blockPeer(BlockCreateDto(peerId.uuid())) }
        if (result is DomainResult.Success) {
            refresh()
            refreshBlocks()
        }
        return result
    }

    override fun observeBlocks(): Flow<List<BlockedPeer>> =
        databases.observeAccount(flowOf(emptyList())) { db, _ ->
            db.friendDao().observeBlocks().map { blocks ->
                blocks.map { BlockedPeer(Id(UUID.fromString(it.peerId)), it.nickname, it.blockedAt) }
            }
        }

    override suspend fun refreshBlocks(): DomainResult<Unit> {
        val owner = databases.currentUserId() ?: return DomainResult.Failure(DomainError.Unauthenticated)
        val list =
            when (val result = remap(apiCall { api.listBlocks() })) {
                is DomainResult.Success -> result.value
                is DomainResult.Failure -> return result
            }
        return databases.write { db, userId ->
            if (userId != owner) return@write DomainResult.Failure(DomainError.Unauthenticated)
            db.friendDao().replaceBlocks(list.blocks.map { FriendBlockEntity(it.peerId.toString(), it.nickname, it.blockedAt) })
            DomainResult.Success(Unit)
        }
    }

    override suspend fun unblock(peerId: Id): DomainResult<Unit> {
        val result = noContent { api.unblockPeer(peerId.uuid()) }
        if (result is DomainResult.Success) {
            databases.write { db, _ -> DomainResult.Success(db.friendDao().deleteBlock(peerId.toString())) }
        }
        return result
    }

    override suspend fun reissueCode(): DomainResult<FriendCode> {
        val code =
            when (val result = remap(apiCall { api.reissueFriendCode() })) {
                is DomainResult.Success -> result.value
                is DomainResult.Failure -> return result
            }
        databases.write { db, _ ->
            db.friendDao().replaceCode(
                FriendCodeEntity(code = code.code, shareUrl = code.shareUrl, issuedAt = code.issuedAt, fetchedAt = clock.now()),
            )
            DomainResult.Success(Unit)
        }
        return DomainResult.Success(FriendCode(code.code, code.shareUrl, code.issuedAt))
    }

    // 204 응답은 본문이 없어 공용 apiCall 대신 상태 코드만 본다.
    private suspend fun noContent(block: suspend () -> Response<Unit>): DomainResult<Unit> {
        val response =
            try {
                block()
            } catch (_: IOException) {
                return DomainResult.Failure(DomainError.Offline)
            }
        if (response.isSuccessful) return DomainResult.Success(Unit)
        return remap(DomainResult.Failure(response.toDomainError()))
    }

    private fun Id.uuid(): UUID = UUID.fromString(toString())

    private fun FriendRequestEntity.toDomain() =
        FriendRequestItem(Id(UUID.fromString(requestId)), direction, Id(UUID.fromString(peerId)), nickname, requestedAt, expiresAt)

    private fun FriendRequestItemDto.toEntity(direction: FriendRequestDirection) =
        FriendRequestEntity(requestId.toString(), direction, peerId.toString(), nickname, requestedAt, expiresAt)

    private fun FriendRequestItemDto.toDomain(direction: FriendRequestDirection) =
        FriendRequestItem(Id(requestId), direction, Id(peerId), nickname, requestedAt, expiresAt)

    private fun FriendDto.toDomain() = Friend(Id(peerId), nickname, since)

    private companion object {
        const val BECAME_FRIENDS = "BECAME_FRIENDS"

        /** 403 `FRIEND_REQUEST_NOT_ALLOWED`는 계약상 `Validation`이다(014 android-interfaces.md 오류 표). */
        fun <T> remap(result: DomainResult<T>): DomainResult<T> {
            val error = (result as? DomainResult.Failure)?.error as? DomainError.Conflict ?: return result
            return if (error.code == FriendErrorCodes.FRIEND_REQUEST_NOT_ALLOWED) {
                DomainResult.Failure(DomainError.Validation(error.code))
            } else {
                result
            }
        }
    }
}
