package com.learnrun.core.data.db

import android.content.Context
import androidx.room.Room
import com.learnrun.core.domain.model.Id
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.UUID

/**
 * 계정별 DB 파일을 열고 잠근다(data-model 16절).
 * 한 번에 한 계정 DB만 열어 두고, 로그아웃 때 [lock]하면 같은 계정으로 다시 로그인해야 그 기록·outbox가 보인다.
 * 다른 계정의 DB는 열지 않으므로 다른 계정으로 전송될 일이 없다.
 * [space]가 테스트 공간이면 운영 DB 대신 그 공간의 파일을 연다(015 시뮬레이터).
 */
class UserDatabaseProvider(
    context: Context,
    private val space: StorageSpace = StorageSpace.DEFAULT,
    private val factory: (Context, String) -> LearnRunDatabase = ::defaultDatabase,
) {
    private val appContext = context.applicationContext
    private val mutex = Mutex()
    private val opened = MutableStateFlow<OpenedDatabase?>(null)

    /** 열린 계정 DB. 잠겨 있으면 null이다. */
    val current: StateFlow<OpenedDatabase?> = opened.asStateFlow()

    fun currentOrNull(): LearnRunDatabase? = opened.value?.database

    fun currentUserId(): Id? = opened.value?.userId

    fun require(): LearnRunDatabase = checkNotNull(currentOrNull()) { "열린 계정 DB가 없다. 로그인 뒤에 쓴다." }

    /** [userId]의 DB를 연다. 다른 계정이나 다른 저장 공간의 DB가 열려 있으면 먼저 닫는다. */
    suspend fun open(userId: Id): LearnRunDatabase =
        mutex.withLock {
            val namespace = space.namespace()
            opened.value?.let { if (it.userId == userId && it.namespace == namespace) return@withLock it.database }
            // 새 DB를 만들기 전에 이전 DB를 닫는다. 만들기가 실패하면 닫힌 current가 남는 것은 004 ObserveTodayRunPlan이 기다려 처리한다.
            opened.value?.database?.close()
            val database = factory(appContext, fileName(userId, namespace))
            opened.value = OpenedDatabase(userId, database, namespace)
            database
        }

    /** [open]하고 파일까지 바로 만든다. Room은 첫 쿼리 때 파일을 열므로, 열 수 없으면(저장 공간 부족 등) 여기서 먼저 실패하게 한다. */
    suspend fun openNow(userId: Id) {
        val database = open(userId)
        withContext(Dispatchers.IO) { database.openHelper.writableDatabase }
    }

    /** 열린 DB를 닫는다. 파일은 남는다. */
    suspend fun lock() {
        mutex.withLock {
            // 잠금 상태를 먼저 알려 실시간 조회를 끊은 뒤 닫는다. 닫은 DB에 남은 조회가 쿼리를 보내지 않게 한다.
            val previous = opened.value?.database
            opened.value = null
            previous?.close()
        }
    }

    /** 계정 삭제 확정 때 DB 파일과 outbox를 지운다. */
    suspend fun delete(userId: Id) {
        mutex.withLock {
            if (opened.value?.userId == userId) {
                val previous = opened.value?.database
                opened.value = null
                previous?.close()
            }
            appContext.deleteDatabase(fileName(userId))
        }
    }

    /** 이 기기에 DB 파일이 남아 있는 계정. 지금 저장 공간(운영·시뮬레이터)의 파일만 센다. */
    fun storedAccounts(): Set<Id> {
        val prefix = fileName(PLACEHOLDER, space.namespace()).removeSuffix("$PLACEHOLDER.db")
        return appContext
            .databaseList()
            .asSequence()
            .filter { it.startsWith(prefix) && it.endsWith(".db") }
            .map { it.removePrefix(prefix).removeSuffix(".db") }
            // 운영 접두사(learnrun-)는 시뮬레이터 파일(learnrun-sim-...)도 걸리므로 UUID 길이와 형식으로 거른다.
            .filter { it.length == UUID_LENGTH }
            .mapNotNull { runCatching { Id(UUID.fromString(it)) }.getOrNull() }
            .toSet()
    }

    /** 네트워크 응답 뒤 저장할 때 계정 교체·DB 닫기와 트랜잭션이 겹치지 않게 한다. */
    internal suspend fun <T : Any> withOpened(
        opened: OpenedDatabase,
        block: suspend () -> T,
    ): T? {
        if (this.opened.value !== opened) return null
        val nestedTransaction =
            if (!opened.database.isOpen) {
                false
            } else {
                try {
                    opened.database.inTransaction()
                } catch (_: IllegalStateException) {
                    false
                }
            }
        // 002 온보딩은 이미 Room 트랜잭션 안에서 부른다. 이때 provider 잠금을 기다리면
        // provider → Room 순서로 저장하는 동기화와 잠금 순서가 뒤집힌다.
        if (nestedTransaction) return if (this.opened.value === opened) block() else null
        return mutex.withLock {
            if (this.opened.value !== opened) null else block()
        }
    }

    data class OpenedDatabase(
        val userId: Id,
        val database: LearnRunDatabase,
        val namespace: String? = null,
    )

    companion object {
        private val PLACEHOLDER = Id(UUID(0, 0))
        private const val UUID_LENGTH = 36

        fun fileName(
            userId: Id,
            namespace: String? = null,
        ): String = if (namespace == null) "learnrun-$userId.db" else "learnrun-sim-$namespace-$userId.db"

        private fun defaultDatabase(
            context: Context,
            name: String,
        ): LearnRunDatabase =
            Room
                .databaseBuilder(context, LearnRunDatabase::class.java, name)
                .addMigrations(*LearnRunMigrations.ALL)
                .build()
    }
}
