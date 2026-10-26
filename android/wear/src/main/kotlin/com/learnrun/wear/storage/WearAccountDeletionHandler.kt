package com.learnrun.wear.storage

import com.learnrun.core.data.watch.WatchPrepStore
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.watch.AccountDeletionAck
import com.learnrun.core.domain.watch.DeleteAccountData
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.logging.Logger

/**
 * phone의 계정 삭제 요청을 받아 워치 보관값을 지운다(013 T047, FR-033, contracts/watch-transfer.md 6절).
 *
 * - 준비 정보([WatchPrepStore]), 실시간 재전송 버퍼([BufferedWatchSampleStore]), 그리고 [clearRecords]가 지우는 미전송 기록을 모두 지운 상태로 만든 뒤
 *   같은 ID로 ACK한다. 같은 요청이 여러 번 와도 매번 같은 결과다(멱등).
 * - protocol version이 맞지 않는 요청은 지우지 않고 답하지 않는다.
 * - 측정 중([isMeasuring])이면 지우지 않고 답하지 않는다. 지워도 측정이 버퍼·기록을 다시 쓰기 때문이다. phone이 다시 보내면 측정이 끝난 뒤 지운다.
 * - 버퍼·미전송 기록([clearRecords])·준비 정보 중 하나라도 파일이 남으면 답하지 않아 phone이 다시 보내게 한다.
 */
class WearAccountDeletionHandler(
    private val prep: WatchPrepStore,
    private val buffer: BufferedWatchSampleStore,
    private val clearRecords: suspend () -> Boolean = { true },
    private val isMeasuring: () -> Boolean = { false },
) {
    private val mutex = Mutex()

    suspend fun handle(command: DeleteAccountData): AccountDeletionAck? =
        mutex.withLock {
            if (command.validate() is DomainResult.Failure) {
                logger.warning("protocol version이 맞지 않는 계정 삭제 요청을 무시한다: ${command.protocolVersion}")
                return@withLock null
            }
            if (isMeasuring()) {
                logger.info("측정 중이라 계정 삭제를 미룬다. phone이 다시 보내면 측정이 끝난 뒤 지운다")
                return@withLock null
            }
            val bufferCleared = buffer.clear()
            val recordsCleared = clearRecords()
            val prepCleared = prep.clear()
            if (!bufferCleared || !recordsCleared || prepCleared is DomainResult.Failure) {
                logger.warning("워치 보관값을 다 지우지 못했다: buffer=$bufferCleared records=$recordsCleared prep=$prepCleared")
                return@withLock null
            }
            AccountDeletionAck(command.deletionRequestId)
        }

    private companion object {
        val logger: Logger = Logger.getLogger(WearAccountDeletionHandler::class.java.name)
    }
}
