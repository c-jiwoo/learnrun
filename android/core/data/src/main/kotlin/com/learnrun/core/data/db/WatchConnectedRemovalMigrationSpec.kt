package com.learnrun.core.data.db

import androidx.room.DeleteColumn
import androidx.room.migration.AutoMigrationSpec

/**
 * 31→32: 001 프로필의 워치 연결 이력(watchConnected) 제거(S15P31E104-622). 연결·해제 상태는 기기의 WatchLinkStore에만 남는다.
 * 보내지 않은 프로필 patch에 watchConnected 키가 남아 있어도 서버(V58)가 받아서 버리므로 본문은 고치지 않는다.
 */
@DeleteColumn.Entries(
    DeleteColumn(tableName = "user_profiles", columnName = "watch_connected"),
)
class WatchConnectedRemovalMigrationSpec : AutoMigrationSpec
