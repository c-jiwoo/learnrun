package com.learnrun.app.simulator.storage

import android.content.Context
import com.learnrun.core.data.db.StorageSpace
import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.domain.model.Id
import dagger.Binds
import dagger.Lazy
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 015 시뮬레이터 실행별 테스트 저장 공간(research 8절).
 * 들어가 있는 동안 계정 DB(기록·계정 설정·outbox)는 namespace가 붙은 별도 파일을 쓰고, 동기화·네트워크 전송은 모두 막는다.
 * 운영 계정 DB는 닫기만 하고 지우거나 고치지 않는다. 기기 설정(음성 안내 등)은 건드리지 않는다.
 * [UserDatabaseProvider]가 이 공간을 주입받으므로 순환을 [Lazy]로 끊는다.
 */
@Singleton
class SimulatorStorage
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val databases: Lazy<UserDatabaseProvider>,
    ) : StorageSpace {
        private val mutex = Mutex()

        @Volatile
        private var active: Active? = null

        override fun namespace(): String? = active?.namespace

        override fun transmissionBlocked(): Boolean = active != null

        /** 지금 들어가 있는 테스트 공간 namespace. 운영 공간이면 null이다. */
        val currentNamespace: String? get() = active?.namespace

        /**
         * 로그인한 계정으로 [namespace] 테스트 공간을 연다.
         * [fresh]면 같은 namespace의 이전 파일을 지우고 빈 DB로 시작하고, 복구면 기존 테스트 DB를 그대로 연다.
         */
        suspend fun enter(
            namespace: String,
            fresh: Boolean,
        ) {
            mutex.withLock {
                require(NAMESPACE.matches(namespace)) { "namespace는 영문·숫자·-·_로 64자 이하다: $namespace" }
                check(active == null) { "이미 테스트 공간(${active?.namespace})에 들어가 있다" }
                val provider = databases.get()
                val userId = checkNotNull(provider.currentUserId()) { "로그인한 계정이 있어야 테스트 공간을 연다" }
                // 전송부터 막은 뒤 운영 DB를 닫아 그 사이에 운영 outbox가 나가지 않게 한다.
                active = Active(namespace, userId)
                try {
                    provider.lock()
                    if (fresh) context.deleteDatabase(UserDatabaseProvider.fileName(userId, namespace))
                    provider.openNow(userId)
                } catch (e: Exception) {
                    // 테스트 공간을 못 열면 운영 공간으로 되돌린다. 되돌리기 실패로 원래 오류를 가리지 않는다.
                    active = null
                    runCatching {
                        provider.lock()
                        provider.open(userId)
                    }
                    throw e
                }
            }
        }

        /** 테스트 공간을 닫고 같은 계정의 운영 DB를 다시 연다. 테스트 DB 파일은 결과 보관을 위해 남긴다. */
        suspend fun leave() {
            mutex.withLock {
                val current = active ?: return
                val provider = databases.get()
                provider.lock()
                active = null
                provider.open(current.userId)
            }
        }

        private class Active(
            val namespace: String,
            val userId: Id,
        )

        private companion object {
            val NAMESPACE = Regex("[A-Za-z0-9_-]{1,64}")
        }
    }

@Module
@InstallIn(SingletonComponent::class)
abstract class SimulatorStorageModule {
    @Binds
    abstract fun storageSpace(storage: SimulatorStorage): StorageSpace
}
