package com.learnrun.app.simulator.storage

import android.database.sqlite.SQLiteDatabase
import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.domain.model.Id
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.UUID

// T015: 시뮬레이터 실행은 운영 계정 DB와 다른 테스트 공간에서 돌고, 끝나면 운영 공간으로 돌아온다.
// 공간별 outbox 분리와 전송 차단 자체는 core:data StorageSpaceTest가 본다.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class SimulatorStorageTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val user = Id(UUID.fromString("aaaaaaaa-1111-4aaa-8aaa-000000000001"))
    private lateinit var provider: UserDatabaseProvider
    private val storage by lazy { SimulatorStorage(context) { provider } }

    private fun newProvider() = UserDatabaseProvider(context, storage).also { provider = it }

    private fun simulatedFile() = context.getDatabasePath(UserDatabaseProvider.fileName(user, NAMESPACE))

    @After
    fun tearDown() =
        runTest {
            provider.lock()
            context.deleteDatabase(UserDatabaseProvider.fileName(user))
            context.deleteDatabase(UserDatabaseProvider.fileName(user, NAMESPACE))
        }

    @Test
    fun `테스트 공간에 들어가면 전송을 막고 별도 파일을 열며 나오면 운영 DB로 돌아온다`() =
        runTest {
            newProvider().open(user)

            storage.enter(NAMESPACE, fresh = true)
            assertTrue(storage.transmissionBlocked())
            assertEquals(NAMESPACE, storage.currentNamespace)
            assertEquals(NAMESPACE, provider.current.value?.namespace)
            assertEquals(user, provider.currentUserId())
            assertTrue(simulatedFile().exists())

            storage.leave()
            assertFalse(storage.transmissionBlocked())
            assertNull(provider.current.value?.namespace)
            assertEquals(user, provider.currentUserId())
            // 결과 보관을 위해 테스트 DB 파일은 남긴다.
            assertTrue(simulatedFile().exists())
        }

    @Test
    fun `새 실행은 이전 테스트 DB를 비우고 복구는 기존 테스트 DB를 연다`() =
        runTest {
            newProvider().open(user)
            storage.enter(NAMESPACE, fresh = true)
            storage.leave()
            markSimulatedFile()

            storage.enter(NAMESPACE, fresh = false)
            storage.leave()
            assertTrue(hasMarker())

            storage.enter(NAMESPACE, fresh = true)
            storage.leave()
            assertFalse(hasMarker())
        }

    @Test
    fun `로그인한 계정이 없거나 namespace가 파일 이름으로 안전하지 않으면 들어가지 않는다`() =
        runTest {
            newProvider()
            assertTrue(runCatching { storage.enter(NAMESPACE, fresh = true) }.exceptionOrNull() is IllegalStateException)
            assertFalse(storage.transmissionBlocked())

            provider.open(user)
            assertTrue(runCatching { storage.enter("../prod", fresh = true) }.exceptionOrNull() is IllegalArgumentException)
            assertFalse(storage.transmissionBlocked())
            assertNull(provider.current.value?.namespace)
        }

    // 테스트 DB가 닫힌 동안 표식 테이블을 남겨 같은 파일을 다시 열었는지 확인한다.
    private fun markSimulatedFile() =
        SQLiteDatabase.openDatabase(simulatedFile().path, null, SQLiteDatabase.OPEN_READWRITE).use {
            it.execSQL("CREATE TABLE simulator_marker (id INTEGER PRIMARY KEY)")
        }

    private fun hasMarker(): Boolean =
        SQLiteDatabase.openDatabase(simulatedFile().path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
            db.rawQuery("SELECT name FROM sqlite_master WHERE type = 'table' AND name = 'simulator_marker'", null).use { it.count > 0 }
        }

    private companion object {
        const val NAMESPACE = "sim-run-1"
    }
}
