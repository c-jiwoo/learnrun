package com.learnrun.core.domain.port

import com.learnrun.core.domain.common.DomainError
import kotlinx.coroutines.flow.Flow
import java.time.Instant

/**
 * 동기화 port. 동의 → profile·기반 상태 → run 순서로 보낸다.
 * 1.1.0: endedAt == null인 run의 tracking mutation은 보류하고 start mutation만 보낸다.
 */
interface SyncCoordinator {
    fun requestSync(reason: SyncReason)

    fun observeStatus(): Flow<SyncStatus>
}

enum class SyncReason {
    APP_FOREGROUND,
    RUN_FINISHED,
    CONNECTIVITY_RESTORED,
    LOCAL_CHANGE,
    LOGIN,
    MANUAL,
}

enum class SyncPhase {
    IDLE,
    SYNCING,

    // 보낼 것이 있고 네트워크·WorkManager 실행을 기다린다(Doze 등으로 늦어질 수 있다).
    WAITING,
    RETRY_SCHEDULED,

    // 409 병합·422 수정·재로그인처럼 사용자나 다른 처리가 필요하다.
    ACTION_REQUIRED,

    // 서버가 403 ACCOUNT_BLOCKED(차단·삭제 대기)로 거절했다. 다시 로그인하기 전까지 보내지 않는다.
    ACCOUNT_BLOCKED,
}

/** 동기화 대기·지연 표시용 상태. */
data class SyncStatus(
    val phase: SyncPhase,
    val pendingCount: Int,
    val lastSucceededAt: Instant?,
    val lastError: DomainError?,
)
