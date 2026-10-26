package com.learnrun.core.data.friends

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import com.learnrun.core.data.friends.entity.FriendBlockEntity
import com.learnrun.core.data.friends.entity.FriendCodeEntity
import com.learnrun.core.data.friends.entity.FriendEntity
import com.learnrun.core.data.friends.entity.FriendRequestEntity
import com.learnrun.core.data.friends.entity.FriendSyncStateEntity
import kotlinx.coroutines.flow.Flow

/** 014 친구 캐시(data-model 8절). 화면은 observe만 쓰고, 쓰기는 서버 응답을 받은 repository만 한다. */
@Dao
interface FriendDao {
    @Query("SELECT * FROM friend_code LIMIT 1")
    fun observeCode(): Flow<FriendCodeEntity?>

    @Query("SELECT * FROM friends ORDER BY nickname COLLATE NOCASE, peer_id")
    fun observeFriends(): Flow<List<FriendEntity>>

    /** 받은 요청은 오래된 순, 보낸 요청은 최신 순(openapi FriendsHome). */
    @Query(
        "SELECT * FROM friend_requests ORDER BY direction, " +
            "CASE direction WHEN 'INCOMING' THEN requested_at ELSE -requested_at END, request_id",
    )
    fun observeRequests(): Flow<List<FriendRequestEntity>>

    @Query("SELECT * FROM friend_sync_state LIMIT 1")
    fun observeSyncState(): Flow<FriendSyncStateEntity?>

    @Query("SELECT * FROM friend_blocks ORDER BY blocked_at DESC, peer_id")
    fun observeBlocks(): Flow<List<FriendBlockEntity>>

    /** `GET /me/friends` 응답으로 코드·친구·요청·동기화 상태를 한 트랜잭션에서 통째로 바꾼다. */
    @Transaction
    suspend fun replaceHome(
        code: FriendCodeEntity,
        friends: List<FriendEntity>,
        requests: List<FriendRequestEntity>,
        syncState: FriendSyncStateEntity,
    ) {
        clearCode()
        insertCode(code)
        clearFriends()
        insertFriends(friends)
        clearRequests()
        insertRequests(requests)
        clearSyncState()
        insertSyncState(syncState)
    }

    @Transaction
    suspend fun replaceBlocks(blocks: List<FriendBlockEntity>) {
        clearBlocks()
        insertBlocks(blocks)
    }

    /** 코드 재발급 응답은 코드만 바꾼다. */
    @Transaction
    suspend fun replaceCode(code: FriendCodeEntity) {
        clearCode()
        insertCode(code)
    }

    @Query("DELETE FROM friend_requests WHERE request_id = :requestId")
    suspend fun deleteRequest(requestId: String)

    @Query("DELETE FROM friends WHERE peer_id = :peerId")
    suspend fun deleteFriend(peerId: String)

    @Query("DELETE FROM friend_blocks WHERE peer_id = :peerId")
    suspend fun deleteBlock(peerId: String)

    @Insert
    suspend fun insertCode(code: FriendCodeEntity)

    @Insert
    suspend fun insertFriends(friends: List<FriendEntity>)

    @Insert
    suspend fun insertRequests(requests: List<FriendRequestEntity>)

    @Insert
    suspend fun insertSyncState(state: FriendSyncStateEntity)

    @Insert
    suspend fun insertBlocks(blocks: List<FriendBlockEntity>)

    @Query("DELETE FROM friend_code")
    suspend fun clearCode()

    @Query("DELETE FROM friends")
    suspend fun clearFriends()

    @Query("DELETE FROM friend_requests")
    suspend fun clearRequests()

    @Query("DELETE FROM friend_sync_state")
    suspend fun clearSyncState()

    @Query("DELETE FROM friend_blocks")
    suspend fun clearBlocks()
}
