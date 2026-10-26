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
    private val onImported: suspend (RunId) -> Unit = {},
) {
    private val mutex = Mutex()

    suspend fun import(record: WatchRunRecord): DomainResult<WatchRunRecordAck> =
        mutex.withLock {
            val valid = record.validate()
            if (valid is DomainResult.Failure) {
                logger.warning("워치 기록 거절: ${valid.error}")
                return@withLock DomainResult.Success(WatchRunRecordAck(record.runId, WatchRecordAckResult.REJECTED))
            }
            val runId = record.runId
            val existing = runs.observe(runId).first()
            if (existing != null && existing.tracking.endedAt != null) {
                // 저장 뒤 ACK 전에 끊긴 재수신. 종료 처리가 안 됐으면(report 없음) 후처리만 다시 건다.
                if (existing.report == null) afterImport(runId)
                return@withLock DomainResult.Success(WatchRunRecordAck(runId, WatchRecordAckResult.SAVED))
            }
            if (existing == null) {
                val started = runs.start(startRequest(record))
                if (started is DomainResult.Failure) return@withLock started
            }
            val finished = runs.finish(runId, TrackingResult(record.tracking), CompletionOrigin.WATCH_TRANSFER)
            if (finished is DomainResult.Failure) return@withLock finished
            afterImport(runId)
            DomainResult.Success(WatchRunRecordAck(runId, WatchRecordAckResult.SAVED))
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
                when (val result = guarded { import(record) }) {
                    is DomainResult.Success -> guarded { outbox.send(result.value) }
                    is DomainResult.Failure -> logger.warning("워치 기록 저장 실패: ${result.error}")
                }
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
