package com.learnrun.core.domain.watch

import com.learnrun.core.domain.common.Checks
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.common.validated
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.RunId

/**
 * phone·watch가 주고받는 메시지의 버전 규칙. 형식은 `major.minor`이고 major가 같으면 서로 읽을 수 있다.
 * 필드를 지우거나 의미를 바꾸면 major를, 읽지 않아도 되는 필드를 더하면 minor를 올린다.
 */
object WatchProtocol {
    // 1.3: 준비 취소([WatchPrepCancel]) 추가(S15P31E104-598). 1.2 워치는 모르는 종류라 버린다.
    const val VERSION = "1.3"

    private val FORMAT = Regex("^(\\d+)\\.(\\d+)$")

    fun isCompatible(version: String): Boolean = major(version)?.let { it == major(VERSION) } ?: false

    private fun major(version: String): Int? =
        FORMAT
            .matchEntire(version)
            ?.groupValues
            ?.get(1)
            ?.toIntOrNull()

    internal fun Checks.protocolVersion(version: String) {
        when {
            !FORMAT.matches(version) -> fail("protocolVersion", ValidationCodes.INVALID_FORMAT)
            !isCompatible(version) -> fail("protocolVersion", ValidationCodes.NOT_ALLOWED)
        }
    }
}

/** phone↔watch Data Layer로 오가는 메시지. 직렬화와 전송 경로는 adapter가 정한다. */
sealed interface WatchMessage {
    val protocolVersion: String
}

enum class WatchRunCommandType {
    // PHONE_WATCH 측정 시작.
    START_MEASUREMENT,
    PAUSE,
    RESUME,
    FINISH,
}

/**
 * phone이 PHONE_WATCH 달리기 수명주기를 워치에 알리는 명령(contracts/watch-live.md 2절).
 * [commandSeq]는 run 안에서 1부터 늘어나며, 워치는 이미 적용한 seq를 다시 적용하지 않는다.
 */
data class WatchRunCommand(
    val runId: RunId,
    val commandSeq: Long,
    val type: WatchRunCommandType,
    override val protocolVersion: String = WatchProtocol.VERSION,
    // PHONE_WATCH 시작 때 phone이 계산한 표시 기준. 구버전에서 생략하면 게이지를 비운다.
    val maxHeartRateBpm: Int? = null,
) : WatchMessage {
    fun validate(): DomainResult<WatchRunCommand> =
        validated {
            with(WatchProtocol) { protocolVersion(protocolVersion) }
            atLeast(commandSeq, 1, "commandSeq")
            atLeast(maxHeartRateBpm, 1, "maxHeartRateBpm")
        }
}

enum class WatchCommandResult {
    APPLIED,

    // 이미 적용한 seq를 다시 받았다. phone은 성공으로 본다.
    DUPLICATE,

    // 워치 상태상 적용할 수 없다(예: 모르는 run의 PAUSE).
    REJECTED,
}

data class WatchCommandAck(
    val runId: RunId,
    val commandSeq: Long,
    val result: WatchCommandResult,
    override val protocolVersion: String = WatchProtocol.VERSION,
) : WatchMessage

/** 워치가 [WatchPrepEnvelope]를 보관했다는 응답. [WatchPrepSender] 성공의 근거다. */
data class WatchPrepAck(
    val runId: RunId,
    override val protocolVersion: String = WatchProtocol.VERSION,
) : WatchMessage

/**
 * phone이 워치에 보관된 "워치만" 준비값을 거둔다(S15P31E104-598). 설정에서 워치 연결을 끊었을 때 보낸다.
 * [runId]가 있으면 그 준비만, 없으면 지금 보관한 준비를 지운다. 워치는 달리는 중이면 무시한다. ACK는 없다(다시 보내도 결과가 같다).
 */
data class WatchPrepCancel(
    val runId: RunId? = null,
    override val protocolVersion: String = WatchProtocol.VERSION,
) : WatchMessage

/**
 * 계정 삭제 명령(contracts/watch-transfer.md 6절). run 수명주기와 무관해 [WatchRunCommand]와 나눴다.
 * 워치는 같은 [deletionRequestId]를 여러 번 받아도 준비값·버퍼·미전송 기록을 모두 지운 상태로 만든 뒤 같은 ID로 ACK한다.
 */
data class DeleteAccountData(
    val deletionRequestId: Id,
    override val protocolVersion: String = WatchProtocol.VERSION,
) : WatchMessage {
    fun validate(): DomainResult<DeleteAccountData> = validated { with(WatchProtocol) { protocolVersion(protocolVersion) } }
}

data class AccountDeletionAck(
    val deletionRequestId: Id,
    override val protocolVersion: String = WatchProtocol.VERSION,
) : WatchMessage

/**
 * phone에 지금 로그인한 계정(S15P31E104-415). 로그아웃이면 [ownerId]가 null이다.
 * 워치는 보관한 준비값의 주인이 이 계정이 아니면 지운다. 다른 계정의 준비값으로 달린 기록이 이전 계정에 들어가지 않게 한다.
 * 답은 없다. phone은 계정이 바뀔 때와 워치가 다시 연결될 때 보낸다. 이 메시지를 모르는 이전 워치 앱은 무시한다.
 */
data class WatchAccountState(
    val ownerId: Id?,
    override val protocolVersion: String = WatchProtocol.VERSION,
) : WatchMessage

/**
 * PHONE_WATCH 달리는 중 워치가 보내는 실시간 값(013 data-model 4절).
 * [watchElapsedRealtimeNanos]는 워치 단조 시각이고, phone이 연결 때 구한 offset으로 `WatchLiveSample` 시각에 맞춘다.
 * 같은 `(runId, seq)`는 한 번만 반영한다. 범위 밖 심박도 지우지 않고 [trusted]=false로 보낸다.
 */
data class WatchLivePacket(
    val runId: RunId,
    val seq: Long,
    val watchElapsedRealtimeNanos: Long,
    val cadenceSpm: Double?,
    val heartRateBpm: Int?,
    val trusted: Boolean,
    override val protocolVersion: String = WatchProtocol.VERSION,
) : WatchMessage {
    fun validate(): DomainResult<WatchLivePacket> =
        validated {
            with(WatchProtocol) { protocolVersion(protocolVersion) }
            atLeast(seq, 0, "seq")
            atLeast(watchElapsedRealtimeNanos, 0, "watchElapsedRealtimeNanos")
            number(cadenceSpm, "cadenceSpm", min = 0.0)
            atLeast(heartRateBpm, 1, "heartRateBpm")
        }
}
