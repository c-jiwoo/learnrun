package com.learnrun.core.data.db

import androidx.room.Room
import androidx.room.migration.Migration
import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * T133: Room migration 테스트 틀. 지금은 계약 1.1.0을 담은 schema 1뿐이다(data-model 머리말).
 * schemas/의 export JSON으로 옛 version DB를 만들고, 앱이 쓰는 builder로 다시 열어 Room schema 검증을 통과하는지 본다.
 *
 * version을 올릴 때:
 * 1. `LearnRunDatabase.version`을 올리고 빌드해서 schemas/에 새 JSON을 만든다(이전 JSON은 지우지 않는다).
 * 2. 수동 migration이면 [MIGRATIONS]에 넣고, `UserDatabaseProvider`의 builder에도 같은 목록을 붙인다.
 * 3. 아래 `migrate_1_to_2` 예시처럼 version별 테스트를 더한다: 이전 version으로 행을 넣고
 *    `runMigrationsAndValidate`로 올린 뒤 값이 그대로인지(outbox·미동기화 run 유실 0) 확인한다.
 */
@RunWith(AndroidJUnit4::class)
class LearnRunDatabaseMigrationTest {
    @get:Rule
    val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), LearnRunDatabase::class.java)

    @Test
    fun schema1OpensWithAppBuilder() {
        helper.createDatabase(DB_NAME, 1).use { db ->
            db.execSQL(
                "INSERT INTO users (id, provider, nickname, created_at, status, account_hint) " +
                    "VALUES ('u-1', 'GOOGLE', '러너', 1793588400000, 'ACTIVE', '0123456789abcdef')",
            )
        }

        // export된 schema 1과 현재 entity가 다르면 Room이 identity hash 검사에서 실패한다.
        helper.runMigrationsAndValidate(DB_NAME, 1, true, *MIGRATIONS).close()

        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val database =
            Room
                .databaseBuilder(context, LearnRunDatabase::class.java, DB_NAME)
                .addMigrations(*MIGRATIONS)
                .build()
        try {
            database.openHelper.readableDatabase.query("SELECT nickname, account_hint FROM users WHERE id = 'u-1'").use { cursor ->
                assertEquals(1, cursor.count)
                cursor.moveToFirst()
                assertEquals("러너", cursor.getString(0))
                assertEquals("0123456789abcdef", cursor.getString(1))
            }
        } finally {
            database.close()
        }
    }

    // version 2를 만들면 주석을 풀고 채운다.
    // @Test
    // fun migrate1To2() {
    //     helper.createDatabase(DB_NAME, 1).use { db ->
    //         // schema 1 기준으로 users·runs·outbox 행을 넣는다.
    //     }
    //     helper.runMigrationsAndValidate(DB_NAME, 2, true, MIGRATION_1_2).use { db ->
    //         // 넣은 행과 새 열 기본값을 확인한다.
    //     }
    // }

    private companion object {
        const val DB_NAME = "migration-test.db"

        // 수동 migration 목록. 앱 builder와 같은 목록을 써야 한다.
        val MIGRATIONS: Array<Migration> = emptyArray()
    }
}
