package com.learnrun.app.simulator.storage

import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.domain.model.Id
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.time.Instant

/**
 * 반영 모드 전 운영 계정 백업과 되돌리기(T103, FR-030·031, data-model 9절, research §13).
 *
 * 계정 DB 한 파일에 기록·계정 설정·outbox가 모두 있으므로 DB를 닫고 `learnrun-<userId>.db`와 -wal·-shm을 통째로 복사한다.
 * 백업은 `<root>/<userId>/`에 계정마다 하나이고, `backup.json`에 계정·백업 시각·만든 실행·앱 버전·Room 스키마 버전·상태를 적는다.
 * 되돌리기는 DB를 닫고 지금 파일을 옆으로 옮긴 뒤 백업을 복사해 다시 연다. 도중에 실패하면 옮겨 둔 원래 파일을 돌려놓는다.
 * [extras]는 DB 밖에서 함께 되돌려야 하는 파일이다(fake flavor 가짜 서버 상태, T110). 기기 설정(음성 안내·권한 등)은 범위 밖이다.
 */
class OperationalBackup(
    private val databaseFile: (Id) -> File,
    private val root: File,
    private val databases: UserDatabaseProvider,
    private val extras: Set<Extra>,
    // 계정 DB의 Room 스키마 버전(SQLite user_version).
    private val schemaVersion: (Id) -> Int,
    private val appVersion: String,
    // 본 앱 달리기·시뮬레이터 실행 중이면 그 이유. 백업·되돌리기를 하지 않는다.
    private val busy: () -> String?,
    private val now: () -> Instant = Instant::now,
    private val copy: (File, File) -> Unit = { from, to -> from.copyTo(to, overwrite = true) },
) {
    /** DB 밖에서 함께 백업하고 되돌리는 파일 묶음. [reload]는 되돌린 파일을 메모리 상태에 다시 읽는다. */
    interface Extra {
        val name: String

        fun files(): List<File>

        suspend fun reload()
    }

    /** RESTORED는 다시 되돌릴 수 없다. 덮어쓴 백업은 지워져 남지 않는다. */
    enum class State { AVAILABLE, RESTORED }

    data class Info(
        val userId: String,
        val createdAt: Instant,
        val simulationId: String,
        val appVersion: String,
        val roomSchemaVersion: Int,
        val state: State,
    )

    sealed interface Outcome {
        data class Done(
            val info: Info,
        ) : Outcome

        data class Rejected(
            val code: String,
            val message: String,
        ) : Outcome
    }

    private val mutex = Mutex()

    fun info(userId: Id): Info? {
        val file = File(directory(userId), META)
        if (!file.isFile) return null
        return runCatching {
            val meta = Json.parseToJsonElement(file.readText()).jsonObject
            Info(
                userId = meta.text("userId"),
                createdAt = Instant.parse(meta.text("createdAt")),
                simulationId = meta.text("simulationId"),
                appVersion = meta.text("appVersion"),
                roomSchemaVersion = meta.getValue("roomSchemaVersion").jsonPrimitive.int,
                state = State.valueOf(meta.text("state")),
            )
        }.getOrNull()
    }

    /** 반영 실행 [simulationId] 직전 백업. 되돌리지 않은 백업이 있으면 [overwrite]가 있어야 덮어쓴다. */
    suspend fun create(
        userId: Id,
        simulationId: String,
        overwrite: Boolean,
    ): Outcome =
        mutex.withLock {
            busy()?.let { return@withLock Outcome.Rejected(BUSY, it) }
            if (databases.currentUserId() != userId) return@withLock Outcome.Rejected(NOT_SIGNED_IN, "백업할 계정 DB가 열려 있지 않다")
            val existing = info(userId)
            if (existing?.state == State.AVAILABLE && !overwrite) {
                return@withLock Outcome.Rejected(OVERWRITE_REQUIRED, "${existing.createdAt}에 만든 백업이 있다. 덮어쓸지 확인한다")
            }
            val info = Info(userId.toString(), now(), simulationId, appVersion, schemaVersion(userId), State.AVAILABLE)
            val temp = File(root, "$userId.tmp")
            databases.lock()
            try {
                withContext(Dispatchers.IO) {
                    temp.deleteRecursively()
                    val db = File(temp, DB).apply { mkdirs() }
                    databaseFiles(userId).filter { it.isFile }.forEach { copy(it, File(db, it.name)) }
                    extras.forEach { extra ->
                        val dir = File(temp, "$EXTRA/${extra.name}").apply { mkdirs() }
                        extra.files().filter { it.isFile }.forEach { copy(it, File(dir, it.name)) }
                    }
                    File(temp, META).writeText(encode(info))
                    // 새 백업을 다 만든 뒤에만 이전 백업을 바꾼다.
                    directory(userId).deleteRecursively()
                    check(temp.renameTo(directory(userId))) { "백업 폴더를 바꾸지 못했다" }
                }
                Outcome.Done(info)
            } catch (e: Exception) {
                temp.deleteRecursively()
                Outcome.Rejected(BACKUP_FAILED, "백업하지 못했다: ${e.message}")
            } finally {
                databases.open(userId)
            }
        }

    /** 백업 시점으로 되돌린다. 스키마 버전이 다르거나 이미 되돌린 백업이면 하지 않는다. */
    suspend fun restore(userId: Id): Outcome =
        mutex.withLock {
            busy()?.let { return@withLock Outcome.Rejected(BUSY, it) }
            val info = info(userId) ?: return@withLock Outcome.Rejected(NO_BACKUP, "되돌릴 백업이 없다")
            if (info.state != State.AVAILABLE) return@withLock Outcome.Rejected(ALREADY_RESTORED, "이미 되돌린 백업이다")
            if (databases.currentUserId() != userId) return@withLock Outcome.Rejected(NOT_SIGNED_IN, "되돌릴 계정 DB가 열려 있지 않다")
            val schema = schemaVersion(userId)
            if (info.roomSchemaVersion != schema) {
                return@withLock Outcome.Rejected(SCHEMA_MISMATCH, "백업 스키마 ${info.roomSchemaVersion}과 지금 스키마 $schema 이 달라 되돌리지 않는다")
            }
            val backup = directory(userId)
            // (지금 파일, 백업 사본) 짝. 백업에 없는 파일은 백업 시점에 없던 파일이라 지운다.
            val targets =
                databaseFiles(userId).map { it to File(backup, "$DB/${it.name}") } +
                    extras.flatMap { extra -> extra.files().map { it to File(backup, "$EXTRA/${extra.name}/${it.name}") } }
            val aside = File(root, "$userId.aside")
            databases.lock()
            try {
                withContext(Dispatchers.IO) {
                    aside.deleteRecursively()
                    aside.mkdirs()
                    val moved = mutableListOf<Pair<File, File>>()
                    try {
                        targets.forEachIndexed { index, (target, _) ->
                            if (target.isFile) {
                                val keep = File(aside, "$index-${target.name}")
                                check(target.renameTo(keep)) { "${target.name}을 옮기지 못했다" }
                                moved += target to keep
                            }
                        }
                        targets.forEach { (target, saved) ->
                            if (saved.isFile) {
                                target.parentFile?.mkdirs()
                                copy(saved, target)
                            }
                        }
                    } catch (e: Exception) {
                        targets.forEach { (target, _) -> target.delete() }
                        moved.forEach { (target, keep) -> keep.renameTo(target) }
                        throw e
                    }
                    File(backup, META).writeText(encode(info.copy(state = State.RESTORED)))
                    aside.deleteRecursively()
                }
                extras.forEach { it.reload() }
                Outcome.Done(info.copy(state = State.RESTORED))
            } catch (e: Exception) {
                aside.deleteRecursively()
                Outcome.Rejected(RESTORE_FAILED, "되돌리지 못했다. 지금 데이터는 그대로다: ${e.message}")
            } finally {
                databases.open(userId)
            }
        }

    private fun directory(userId: Id) = File(root, userId.toString())

    private fun databaseFiles(userId: Id): List<File> {
        val db = databaseFile(userId)
        return listOf(db, File("${db.path}-wal"), File("${db.path}-shm"), File("${db.path}-journal"))
    }

    private fun encode(info: Info): String =
        JsonObject(
            mapOf(
                "userId" to JsonPrimitive(info.userId),
                "createdAt" to JsonPrimitive(info.createdAt.toString()),
                "simulationId" to JsonPrimitive(info.simulationId),
                "appVersion" to JsonPrimitive(info.appVersion),
                "roomSchemaVersion" to JsonPrimitive(info.roomSchemaVersion),
                "state" to JsonPrimitive(info.state.name),
            ),
        ).toString()

    private fun JsonObject.text(key: String): String = getValue(key).jsonPrimitive.content

    companion object {
        const val BUSY = "BUSY"
        const val NOT_SIGNED_IN = "NOT_SIGNED_IN"
        const val OVERWRITE_REQUIRED = "OVERWRITE_REQUIRED"
        const val BACKUP_FAILED = "BACKUP_FAILED"
        const val NO_BACKUP = "NO_BACKUP"
        const val ALREADY_RESTORED = "ALREADY_RESTORED"
        const val SCHEMA_MISMATCH = "SCHEMA_MISMATCH"
        const val RESTORE_FAILED = "RESTORE_FAILED"
        private const val META = "backup.json"
        private const val DB = "db"
        private const val EXTRA = "extra"
    }
}
