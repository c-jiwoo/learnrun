package com.learnrun.core.data.db

import androidx.room.migration.Migration
import com.learnrun.core.data.prerun.room.PRE_RUN_MIGRATION_2_3
import com.learnrun.core.data.records.RecordsMigrations
import com.learnrun.core.data.stage.room.StageMigrations

/**
 * 앱 builder가 붙이는 수동 migration 목록. 나머지 version 사이는 [LearnRunDatabase]의 AutoMigration이 맡는다.
 * 수동 migration을 더하면 여기에만 넣는다. `UserDatabaseProvider`와 migration 테스트가 이 목록을 같이 쓴다.
 */
object LearnRunMigrations {
    val ALL: Array<Migration> =
        arrayOf(
            PRE_RUN_MIGRATION_2_3,
            StageMigrations.MIGRATION_4_5,
            StageMigrations.MIGRATION_8_9,
            RecordsMigrations.MIGRATION_10_11,
            RecordsMigrations.MIGRATION_11_12,
            RecordsMigrations.MIGRATION_12_13,
            StageMigrations.MIGRATION_18_19,
        )
}
