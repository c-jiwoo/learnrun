package com.learnrun.core.data.friends.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.learnrun.core.domain.friends.FriendRequestDirection
import java.time.Instant

/*
 * 014 친구 캐시 표(014 data-model 8절). 모두 서버 응답(`GET /me/friends`, `GET /me/blocks`)의 사본이고 outbox가 없다(research R10).
 * 사용자별 DB라 userId 열을 두지 않는다. 받은 응답으로 한 트랜잭션에서 통째로 바꾼다.
 */

/** 내 친구 코드. 행은 하나뿐이다([SINGLE_ROW]). */
@Entity(tableName = "friend_code")
data class FriendCodeEntity(
    @PrimaryKey val id: Int = SINGLE_ROW,
    val code: String,
    @ColumnInfo(name = "share_url") val shareUrl: String,
    @ColumnInfo(name = "issued_at") val issuedAt: Instant,
    @ColumnInfo(name = "fetched_at") val fetchedAt: Instant,
)

@Entity(tableName = "friends")
data class FriendEntity(
    @PrimaryKey @ColumnInfo(name = "peer_id") val peerId: String,
    val nickname: String,
    val since: Instant,
)

/** 받은 요청과 보낸 요청. 보낸 요청은 상대가 거절했어도 만료 전까지 OUTGOING으로 남는다(research R8). */
@Entity(
    tableName = "friend_requests",
    indices = [Index(value = ["direction", "requested_at"])],
)
data class FriendRequestEntity(
    @PrimaryKey @ColumnInfo(name = "request_id") val requestId: String,
    val direction: FriendRequestDirection,
    @ColumnInfo(name = "peer_id") val peerId: String,
    val nickname: String,
    @ColumnInfo(name = "requested_at") val requestedAt: Instant,
    @ColumnInfo(name = "expires_at") val expiresAt: Instant,
)

@Entity(tableName = "friend_blocks")
data class FriendBlockEntity(
    @PrimaryKey @ColumnInfo(name = "peer_id") val peerId: String,
    val nickname: String,
    @ColumnInfo(name = "blocked_at") val blockedAt: Instant,
)

/** 마지막으로 친구 화면을 받은 시각과 서버 상한. 오프라인 표시에 쓴다. 행은 하나뿐이다. */
@Entity(tableName = "friend_sync_state")
data class FriendSyncStateEntity(
    @PrimaryKey val id: Int = SINGLE_ROW,
    @ColumnInfo(name = "last_synced_at") val lastSyncedAt: Instant,
    @ColumnInfo(name = "friend_limit") val friendLimit: Int,
)

const val SINGLE_ROW = 1
