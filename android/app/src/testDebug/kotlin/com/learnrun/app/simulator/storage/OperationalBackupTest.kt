package com.learnrun.app.simulator.storage

import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.domain.model.Id
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException
import java.time.Instant
import java.util.UUID

// T099: 반영 모드 전 운영 계정 DB를 통째로 백업하고, 되돌리면 백업 시점과 같은 DB로 다시 연다(data-model 9절, research §13).
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class OperationalBackupTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val user = Id(UUID.fromString("bbbbbbbb-2222-4bbb-8bbb-000000000002"))
    private val provider = UserDatabaseProvider(context)
    private val root get() = File(context.filesDir, "simulator/backups")
    private var busy: String? = null
    private var schema = 17
    private var failCopyAfter = Int.MAX_VALUE
    private val extraFile get() = File(context.filesDir, "fake-server/foundation.json")
    private var reloads = 0

    private val extra =
        object : OperationalBackup.Extra {
            override val name = "fake-server"

            override fun files() = listOf(extraFile)

            override suspend fun reload() {
                reloads++
            }
        }

    private fun backup(extras: Set<OperationalBackup.Extra> = emptySet()) =
        OperationalBackup(
            databaseFile = { context.getDatabasePath(UserDatabaseProvider.fileName(it)) },
            root = root,
            databases = provider,
            extras = extras,
            schemaVersion = { schema },
            appVersion = "0.1.0",
            busy = { busy },
            now = { Instant.parse("2026-10-29T08:00:00Z") },
            copy = { from, to ->
                if (failCopyAfter-- <= 0) throw IOException("디스크가 가득 찼다")
                from.copyTo(to, overwrite = true)
            },
        )

    @After
    fun tearDown() =
        runTest {
            provider.lock()
            context.deleteDatabase(UserDatabaseProvider.fileName(user))
            root.deleteRecursively()
            extraFile.delete()
        }

    private suspend fun mark(table: String) {
        provider.openNow(user)
        provider
            .require()
            .openHelper.writableDatabase
            .execSQL("CREATE TABLE $table (id INTEGER PRIMARY KEY)")
    }

    private fun has(table: String): Boolean =
        provider
            .require()
            .openHelper.readableDatabase
            .query("SELECT name FROM sqlite_master WHERE type = 'table' AND name = '$table'")
            .use { it.count > 0 }

    @Test
    fun `백업은 계정 DB 파일과 backup_json을 만들고 DB를 다시 연다`() =
        runTest {
            mark("before_reflect")

            val result = backup().create(user, simulationId = "sim-1", overwrite = false)

            assertTrue("$result", result is OperationalBackup.Outcome.Done)
            val dir = File(root, user.toString())
            assertTrue(File(dir, "db/${UserDatabaseProvider.fileName(user)}").isFile)
            val meta = Json.parseToJsonElement(File(dir, "backup.json").readText()).jsonObject
            assertEquals(user.toString(), meta["userId"]!!.jsonPrimitive.content)
            assertEquals("sim-1", meta["simulationId"]!!.jsonPrimitive.content)
            assertEquals("17", meta["roomSchemaVersion"]!!.jsonPrimitive.content)
            assertEquals("0.1.0", meta["appVersion"]!!.jsonPrimitive.content)
            assertEquals("AVAILABLE", meta["state"]!!.jsonPrimitive.content)
            assertEquals(user, provider.currentUserId())
            assertTrue(has("before_reflect"))
        }

    @Test
    fun `되돌리면 백업 뒤 바뀐 내용이 사라지고 새 DB로 다시 연다`() =
        runTest {
            mark("before_reflect")
            val backup = backup()
            backup.create(user, "sim-1", overwrite = false)
            mark("reflected_run")
            val before = provider.current.value

            val result = backup.restore(user)

            assertTrue("$result", result is OperationalBackup.Outcome.Done)
            assertNotSame(before, provider.current.value)
            assertEquals(user, provider.currentUserId())
            assertTrue(has("before_reflect"))
            assertFalse(has("reflected_run"))
            assertEquals(OperationalBackup.State.RESTORED, backup.info(user)?.state)
            // 되돌린 백업은 다시 되돌릴 수 없다.
            assertTrue(backup.restore(user) is OperationalBackup.Outcome.Rejected)
        }

    @Test
    fun `Room 스키마 버전이 다르면 되돌리지 않는다`() =
        runTest {
            mark("before_reflect")
            val backup = backup()
            backup.create(user, "sim-1", overwrite = false)
            mark("reflected_run")
            schema = 18

            val result = backup.restore(user)

            assertEquals(OperationalBackup.SCHEMA_MISMATCH, (result as OperationalBackup.Outcome.Rejected).code)
            assertTrue(has("reflected_run"))
        }

    @Test
    fun `계정마다 백업은 하나이고 되돌리지 않은 백업은 확인해야 덮어쓴다`() =
        runTest {
            mark("before_reflect")
            val backup = backup()
            backup.create(user, "sim-1", overwrite = false)

            val second = backup.create(user, "sim-2", overwrite = false)
            assertEquals(OperationalBackup.OVERWRITE_REQUIRED, (second as OperationalBackup.Outcome.Rejected).code)
            assertEquals("sim-1", backup.info(user)?.simulationId)

            assertTrue(backup.create(user, "sim-2", overwrite = true) is OperationalBackup.Outcome.Done)
            assertEquals("sim-2", backup.info(user)?.simulationId)
            assertEquals(1, root.listFiles()!!.count { it.isDirectory })
        }

    @Test
    fun `시뮬레이터 실행이나 본 앱 달리기 중에는 백업도 되돌리기도 하지 않는다`() =
        runTest {
            mark("before_reflect")
            val backup = backup()
            backup.create(user, "sim-1", overwrite = false)
            busy = "본 앱 달리기가 진행 중이다"

            assertEquals(
                OperationalBackup.BUSY,
                (backup.create(user, "sim-2", overwrite = true) as OperationalBackup.Outcome.Rejected).code,
            )
            assertEquals(OperationalBackup.BUSY, (backup.restore(user) as OperationalBackup.Outcome.Rejected).code)
        }

    @Test
    fun `되돌리는 도중 복사에 실패하면 원래 파일을 그대로 두고 다시 연다`() =
        runTest {
            mark("before_reflect")
            val backup = backup()
            backup.create(user, "sim-1", overwrite = false)
            mark("reflected_run")
            failCopyAfter = 0

            val result = backup.restore(user)

            assertEquals(OperationalBackup.RESTORE_FAILED, (result as OperationalBackup.Outcome.Rejected).code)
            assertEquals(user, provider.currentUserId())
            assertTrue(has("reflected_run"))
            assertEquals(OperationalBackup.State.AVAILABLE, backup.info(user)?.state)
        }

    @Test
    fun `추가 백업 대상 파일도 함께 백업하고 되돌린 뒤 다시 읽게 한다`() =
        runTest {
            mark("before_reflect")
            extraFile.parentFile!!.mkdirs()
            extraFile.writeText("before")
            val backup = backup(setOf(extra))
            backup.create(user, "sim-1", overwrite = false)
            extraFile.writeText("reflected")

            assertTrue(backup.restore(user) is OperationalBackup.Outcome.Done)

            assertEquals("before", extraFile.readText())
            assertEquals(1, reloads)
        }
}
