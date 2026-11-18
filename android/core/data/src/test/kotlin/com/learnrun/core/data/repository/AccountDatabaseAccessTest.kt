package com.learnrun.core.data.repository

import android.content.Context
import android.database.sqlite.SQLiteException
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.cash.turbine.test
import com.learnrun.core.data.db.LearnRunDatabase
import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.domain.model.Id
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.UUID

/**
 * 계정 전환·잠금 때 이전 DB의 실시간 조회가 닫힌 DB에 쿼리를 보내도 구독이 깨지지 않는지 본다.
 * 순서가 어긋나면 Room이 `IllegalStateException(attempt to re-open an already-closed object)`을 던져
 * 계정 DB를 쓰는 모든 실시간 조회가 오류로 끝난다(CI #254 `WeightAccountStorageTest` 간헐 실패).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AccountDatabaseAccessTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val databases =
        UserDatabaseProvider(context) { ctx, _ ->
            Room.inMemoryDatabaseBuilder(ctx, LearnRunDatabase::class.java).allowMainThreadQueries().build()
        }
    private val first = Id(UUID.fromString("0b7c2d4e-1111-4a2b-8c3d-000000000001"))
    private val second = Id(UUID.fromString("0b7c2d4e-1111-4a2b-8c3d-000000000002"))

    @Test
    fun `닫힌 DB에서 난 조회 실패는 삼키고 다음 계정 값을 이어서 낸다`() =
        runTest {
            databases
                .observeAccount(flowOf("locked")) { db, userId ->
                    flow {
                        emit("open:$userId")
                        // Room 쿼리는 별도 실행기에서 돌아 취소가 바로 반영되지 않는다. 계정이 바뀐 뒤에도 이전 조회가
                        // 끝까지 돌다가 닫힌 DB에 닿은 상황을 NonCancellable로 재현한다.
                        withContext(NonCancellable) {
                            databases.current.first { it?.database !== db }
                            throw IllegalStateException("attempt to re-open an already-closed object")
                        }
                    }
                }.test {
                    assertEquals("locked", awaitItem())
                    databases.open(first)
                    assertEquals("open:$first", awaitItem())
                    databases.lock()
                    assertEquals("locked", awaitItem())
                    databases.open(second)
                    assertEquals("open:$second", awaitItem())
                    // 마지막 조회도 취소되지 않는 대기라, 잠가서 끝내야 구독을 정리할 수 있다.
                    databases.lock()
                    assertEquals("locked", awaitItem())
                    cancelAndIgnoreRemainingEvents()
                }
        }

    @Test
    fun `열려 있는 DB의 조회 실패는 그대로 알린다`() =
        runTest {
            databases
                .observeAccount(flowOf("locked")) { _, _ ->
                    flow<String> { throw IllegalStateException("query bug") }
                }.test {
                    assertEquals("locked", awaitItem())
                    databases.open(first)
                    assertEquals("query bug", awaitError().message)
                }
        }

    @Test
    fun `이전 DB에서 난 SQLiteException도 삼키고 다음 계정 값을 이어서 낸다`() =
        runTest {
            databases
                .observeAccount(flowOf("locked")) { db, userId ->
                    flow {
                        emit("open:$userId")
                        // 닫힌 DB에 닿은 조회는 시점에 따라 SQLException 계열로 끝난다(S15P31E104-351).
                        withContext(NonCancellable) {
                            databases.current.first { it?.database !== db }
                            throw SQLiteException("Connection pool is closed")
                        }
                    }
                }.test {
                    assertEquals("locked", awaitItem())
                    databases.open(first)
                    assertEquals("open:$first", awaitItem())
                    databases.open(second)
                    assertEquals("open:$second", awaitItem())
                    databases.lock()
                    assertEquals("locked", awaitItem())
                    cancelAndIgnoreRemainingEvents()
                }
        }

    @Test
    fun `열려 있는 DB의 SQLiteException은 그대로 알린다`() =
        runTest {
            databases
                .observeAccount(flowOf("locked")) { _, _ ->
                    flow<String> { throw SQLiteException("disk I/O error") }
                }.test {
                    assertEquals("locked", awaitItem())
                    databases.open(first)
                    val error = awaitError()
                    assertTrue(error is SQLiteException)
                    assertEquals("disk I/O error", error.message)
                }
        }

    @Test
    fun `잠그고 다른 계정을 열면 이전 DB는 닫히고 현재 값은 먼저 바뀐다`() =
        runTest {
            val firstDb = databases.open(first)
            val secondDb = databases.open(second)

            assertFalse(firstDb.isOpen)
            assertEquals(second, databases.currentUserId())

            databases.lock()
            assertEquals(null, databases.current.value)
            assertFalse(secondDb.isOpen)
            assertTrue(databases.open(first).let { it !== firstDb })
        }
}
