package com.learnrun.core.data.watch

import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.port.CompletionOrigin
import com.learnrun.core.domain.port.RunRepository
import com.learnrun.core.domain.port.StartRequest
import com.learnrun.core.domain.port.TrackingResult
import com.learnrun.core.domain.watch.WatchRecordAckResult
import com.learnrun.core.domain.watch.WatchRunRecord
import com.learnrun.core.domain.watch.WatchRunRecordAck
import com.learnrun.core.domain.watch.WatchRunRecordPart
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.logging.Logger

/**
 * 워치가 넘긴 WATCH 기록을 001에 저장한다(013 US6, T042·T043, contracts/watch-transfer.md 3·4절).
 *
 * - 005가 준 같은 `runId`로 시작·tracking을 저장하고 [CompletionOrigin.WATCH_TRANSFER]로 완료한다.
 * - 이미 끝난 기록이 있으면 새로 만들지 않고 SAVED로 답해 워치가 원본을 지우게 한다. 시작만 저장된 채 끊겼으면 완료만 더한다.
 * - 검증에 실패한 기록은 REJECTED로 답한다. 저장이 실패하면 답하지 않아 워치가 다시 보낸다.
 * - 저장 뒤 [onImported]로 009 종료 처리와 결과 알림을 잇는다. 그 처리가 실패해도 ACK는 보낸다. 다음 앱 실행의 009 마무리가 다시 본다.
 * - 큰 기록은 조각([WatchRunRecordPart])으로 오므로 모두 모은 뒤 저장한다. 수신 흐름이 끊기면 잠시 뒤 다시 구독한다.
 */
class WatchRecordImporter(
    private val runs: RunRepository,
    private val accountId: (() -> com.learnrun.core.domain.model.Id?)? = null,
    private val databases: com.learnrun.core.data.db.UserDatabaseProvider? = null,
    // ownerId가 없는 구버전 기록(앱 업데이트 전에 받은 준비값)을 받아도 되는 계정. 기기에 계정이 하나뿐일 때만 그 계정이다.
    private val legacyOwner: () -> com.learnrun.core.domain.model.Id? = { databases?.storedAccounts()?.singleOrNull() },
    private val onImported: suspend (RunId) -> Unit = {},
) {
    private val mutex = Mutex()

    /** 저장 결과와, 저장 뒤 후처리를 걸어야 할 runId. */
    private data class Stored(
        val result: DomainResult<WatchRunRecordAck>,
        val postProcess: RunId? = null,
    )

    /** 저장하고 바로 후처리까지 한다. 수신 경로([install])는 ACK를 먼저 보낸 뒤 후처리를 따로 돌린다. */
    suspend fun import(record: WatchRunRecord): DomainResult<WatchRunRecordAck> {
        val stored = store(record)
        stored.postProcess?.let { afterImport(it) }
        return stored.result
    }

    // 저장과 ACK 결정만 mutex 안에서 한다. 후처리(009 종료 처리)는 오래 걸릴 수 있어 밖에서 돌린다.
    private suspend fun store(record: WatchRunRecord): Stored =
        mutex.withLock {
            if (databases == null) return@withLock storeOpened(record)
            val opened = databases.current.value ?: return@withLock Stored(DomainResult.Failure(DomainError.Unauthenticated))
            databases.withOpened(opened) { storeOpened(record) }
                ?: Stored(DomainResult.Failure(DomainError.Unauthenticated))
        }

    private suspend fun storeOpened(record: WatchRunRecord): Stored {
        if (accountId != null && !ownedByCurrent(record)) return Stored(DomainResult.Failure(DomainError.Unauthenticated))
        val valid = record.validate()
        if (valid is DomainResult.Failure) {
            logger.warning("워치 기록 거절: ${valid.error}")
            return Stored(DomainResult.Success(WatchRunRecordAck(record.runId, WatchRecordAckResult.REJECTED)))
        }
        val runId = record.runId
        val existing = runs.observe(runId).first()
        if (existing != null && existing.tracking.endedAt != null) {
            // 저장 뒤 ACK 전에 끊긴 재수신. 종료 처리가 안 됐으면(report 없음) 후처리만 다시 건다.
            val saved = DomainResult.Success(WatchRunRecordAck(runId, WatchRecordAckResult.SAVED))
            return Stored(saved, runId.takeIf { existing.report == null })
        }
        if (existing == null) {
            val started = runs.start(startRequest(record))
            if (started is DomainResult.Failure) return Stored(started)
        }
        // 001 tracking의 최장 연속 거리도 그대로 저장한다. 고정 시간 안 거리 계산은 저장 뒤 009 후처리에서 한다.
        val finished = runs.finish(runId, TrackingResult(record.tracking), CompletionOrigin.WATCH_TRANSFER)
        if (finished is DomainResult.Failure) return Stored(finished)
        return Stored(DomainResult.Success(WatchRunRecordAck(runId, WatchRecordAckResult.SAVED)), runId)
    }

    /**
     * 기록이 지금 열린 계정 것인지 본다. 아니면 ACK 없이 워치에 보관해 다른 계정에 넣지 않는다.
     * ownerId가 없는 구버전 기록은 기기에 계정이 하나뿐이고 그 계정이 열려 있을 때만 받는다. 계정이 여럿이면 누구 것인지 알 수 없다.
     */
    private fun ownedByCurrent(record: WatchRunRecord): Boolean {
        val current = accountId?.invoke() ?: return false
        val owner = record.prep.ownerId
        if (owner != null) {
            if (owner != current) logger.warning("다른 계정의 워치 기록이라 저장하지 않고 워치에 보관한다: ${record.runId}")
            return owner == current
        }
        val legacy = legacyOwner()
        if (legacy != current) logger.warning("소유자 없는 구버전 워치 기록인데 기기 계정이 하나가 아니라 워치에 보관한다: ${record.runId}")
        return legacy == current
    }

    private suspend fun afterImport(runId: RunId) {
        try {
            onImported(runId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.warning("워치 기록 후처리 실패: ${e.javaClass.simpleName}")
        }
    }

    /** 워치 메시지를 받아 저장하고 답한다. app 시작 때 한 번 부른다. */
    fun install(
        inbox: WatchMessageInbox,
        outbox: WatchMessageOutbox,
        scope: CoroutineScope,
    ) {
        val assembler = WatchRecordChunks.Assembler()
        inbox
            .messages()
            // 수신이 끊겨도 잠시 뒤 다시 구독한다. 워치는 ACK를 못 받으면 다시 보낸다.
            .retryWhen { cause, attempt ->
                logger.warning("워치 기록 수신 실패: ${cause.javaClass.simpleName}")
                delay(minOf(RESUBSCRIBE_DELAY_MS shl attempt.toInt().coerceAtMost(5), RESUBSCRIBE_MAX_MS))
                true
            }.mapNotNull { message ->
                when (message) {
                    is WatchRunRecord -> message
                    is WatchRunRecordPart -> assembler.add(message)
                    else -> null
                }
            }.onEach { record ->
                val stored =
                    try {
                        store(record)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        logger.warning("워치 기록 처리 실패: ${e.javaClass.simpleName}")
                        Stored(DomainResult.Failure(DomainError.Unavailable()))
                    }
                when (val result = stored.result) {
                    is DomainResult.Success -> guarded { outbox.send(result.value) }
                    is DomainResult.Failure -> logger.warning("워치 기록 저장 실패: ${result.error}")
                }
                // ACK를 먼저 보내 워치가 원본을 빨리 지우게 하고, 종료 처리는 따로 돌린다.
                stored.postProcess?.let { runId -> scope.launch { afterImport(runId) } }
            }.launchIn(scope)
    }

    private suspend fun <T> guarded(block: suspend () -> DomainResult<T>): DomainResult<T> =
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.warning("워치 기록 처리 실패: ${e.javaClass.simpleName}")
            DomainResult.Failure(DomainError.Unavailable())
        }

    private fun startRequest(record: WatchRunRecord): StartRequest {
        val start = record.prep.request.start
        return start.copy(
            runId = record.runId,
            mode = RunMode.WATCH,
            phonePosition = null,
            startedAt = record.startedAt,
            startSnapshot = record.prep.snapshot,
        )
    }

    private companion object {
        val logger: Logger = Logger.getLogger(WatchRecordImporter::class.java.name)
        const val RESUBSCRIBE_DELAY_MS = 1_000L
        const val RESUBSCRIBE_MAX_MS = 30_000L
    }
}
