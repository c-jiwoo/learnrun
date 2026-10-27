package com.learnrun.core.simulator.result

import com.learnrun.core.simulator.input.InputEnvelope
import com.learnrun.core.simulator.input.InputGenerator
import com.learnrun.core.simulator.scenario.CanonicalJson
import kotlinx.serialization.json.JsonElement
import java.security.MessageDigest
import java.time.Instant

/**
 * 실행 로그 한 줄(data-model 6절). sequence는 실행 안에서 빠짐없이 늘어난다.
 * [realAt]과 실행 식별자는 기록만 하고 결과 비교에서는 뺀다.
 */
data class LogEntry(
    val sequence: Long,
    val atMs: Long,
    val kind: String,
    val payload: JsonElement,
    val realAt: Instant?,
)

/**
 * simulationId별 append-only 실행 로그. 지운 줄이나 고친 줄은 없고, 웹이 느려도 줄을 버리지 않는다.
 * [sink]는 파일 저장(T043)처럼 줄마다 내보낼 곳이다. 실패하면 예외가 그대로 올라가 실행을 FAILED로 끝내게 한다.
 * 공급한 입력은 [recordInput]으로 넣으면 [inputDigest]가 InputGenerator.digest와 같은 값을 이어서 계산한다.
 */
class ExecutionLog(
    val simulationId: String,
    private val realClock: () -> Instant? = { null },
    private val sink: (LogEntry) -> Unit = {},
) {
    private val lock = Any()
    private val lines = mutableListOf<LogEntry>()
    private val digest = MessageDigest.getInstance("SHA-256").apply { update('['.code.toByte()) }
    private var inputCount = 0L

    val entries: List<LogEntry> get() = synchronized(lock) { lines.toList() }

    val lastSequence: Long get() = synchronized(lock) { lines.lastOrNull()?.sequence ?: -1 }

    fun append(
        atMs: Long,
        kind: String,
        payload: JsonElement,
    ): LogEntry =
        synchronized(lock) {
            val previous = lines.lastOrNull()
            require(previous == null || atMs >= previous.atMs) { "로그는 가상 시각 순서로만 쌓는다(${previous?.atMs} > $atMs)" }
            val entry = LogEntry(lines.size.toLong(), atMs, kind, payload, realClock())
            sink(entry)
            lines += entry
            entry
        }

    /** 공급한 입력을 로그에 남기고 입력 digest에 더한다. */
    fun recordInput(envelope: InputEnvelope): LogEntry =
        synchronized(lock) {
            val normalized = InputGenerator.normalized(envelope)
            if (inputCount++ > 0) digest.update(','.code.toByte())
            digest.update(CanonicalJson.write(normalized).toByteArray(Charsets.UTF_8))
            append(envelope.arrivedAtMs, INPUT_KIND, normalized)
        }

    /** 지금까지 넣은 입력의 digest. 계속 넣을 수 있게 복사본으로 마무리한다. */
    fun inputDigest(): String =
        synchronized(lock) {
            val copy = digest.clone() as MessageDigest
            copy.update(']'.code.toByte())
            copy.digest().joinToString("") { "%02x".format(it) }
        }

    companion object {
        const val INPUT_KIND = "input"
    }
}
