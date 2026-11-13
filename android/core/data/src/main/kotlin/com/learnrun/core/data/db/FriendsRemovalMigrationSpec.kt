package com.learnrun.core.data.db

import androidx.room.DeleteColumn
import androidx.room.DeleteTable
import androidx.room.migration.AutoMigrationSpec

/**
 * 27→28: 친구 기능(014) 제거(2026-11-13, S15P31E104-550). 친구 캐시 표와 user_profiles의 친구 알림 열을 지운다.
 * 보내지 않은 outbox의 프로필 patch에 친구 키가 남아 있어도 서버가 받아서 무시하므로 본문은 고치지 않는다.
 */
@DeleteTable.Entries(
    DeleteTable(tableName = "friend_code"),
    DeleteTable(tableName = "friends"),
    DeleteTable(tableName = "friend_requests"),
    DeleteTable(tableName = "friend_blocks"),
    DeleteTable(tableName = "friend_sync_state"),
)
@DeleteColumn.Entries(
    DeleteColumn(tableName = "user_profiles", columnName = "friend_notification_public"),
    DeleteColumn(tableName = "user_profiles", columnName = "friend_notification_receive"),
    DeleteColumn(tableName = "user_profiles", columnName = "friend_share_prompted_at"),
)
class FriendsRemovalMigrationSpec : AutoMigrationSpec
