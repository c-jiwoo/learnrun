package com.learnrun.app.simulator.server

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.util.concurrent.Executor
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/** 관찰 이벤트 한 줄. sequence는 실행 안에서 1부터 빠짐없이 늘어난다(web-protocol 2절). */
data class ObservationEvent(
    val sequence: Long,
    val virtualAtMs: Long,
    val order: Int,
    val type: String,
    val payload: JsonElement,
)

/** 관찰 메시지를 받는 쪽. 보내지 못하면(끊김) false다. 스트림이 구독을 끊으면 [close]를 부른다. */
interface ObservationClient {
    fun deliver(message: String): Boolean

    fun close() {}
}

/**
 * 앱→웹 관찰 스트림(web-protocol 5·6절).
 *
 * - [publish]한 이벤트는 모두 쌓는다. 웹이 느려도 버리지 않고, 화면용 묶음·생략은 브라우저가 한다. [sink]는 파일 로그(T043) 자리다.
 * - [subscribe]하면 snapshot과 그 경계 S를 한 번에 잡는다. snapshot → 누적 로그 1..S → replay.complete(S) → S 뒤 증분 순서로 보낸다.
 *   replay 중에 들어온 새 이벤트는 큐에 두었다가 replay.complete 뒤에 보내므로 같은 sequence를 두 번 보내지 않는다.
 * - 구독자마다 보낼 메시지 큐가 따로 있다. 큐가 넘치거나 보내기에 실패하면 그 구독만 끊는다. 실행은 계속되고 브라우저는 다시 붙어 cursor부터 읽는다.
 */
class ObservationStream(
    val simulationId: String,
    private val snapshotState: () -> JsonObject,
    private val sink: (ObservationEvent) -> Unit = {},
    private val senderFactory: () -> Executor = { Executors.newSingleThreadExecutor() },
    private val maxQueued: Int = DEFAULT_MAX_QUEUED,
) {
    private val lock = Any()
    private val events = mutableListOf<ObservationEvent>()
    private val subscriptions = mutableListOf<Subscription>()

    val lastSequence: Long get() = synchronized(lock) { events.size.toLong() }

    fun publish(
        type: String,
        virtualAtMs: Long,
        order: Int,
        payload: JsonElement,
    ): ObservationEvent =
        synchronized(lock) {
            val event = ObservationEvent(events.size + 1L, virtualAtMs, order, type, payload)
            sink(event)
            events += event
            subscriptions.toList().forEach { it.offerLive(event) }
            event
        }

    /** 지금 상태와 그 경계 sequence. 상태와 경계를 같은 잠금 안에서 잡는다. */
    fun snapshot(): Pair<JsonObject, Long> = synchronized(lock) { snapshotState() to events.size.toLong() }

    /** [afterSequence] 뒤의 이벤트를 순서대로 최대 [limit]개. */
    fun events(
        afterSequence: Long,
        limit: Int = MAX_PAGE,
    ): List<ObservationEvent> =
        synchronized(lock) {
            val from = afterSequence.coerceIn(0, events.size.toLong()).toInt()
            events.subList(from, minOf(events.size, from + limit.coerceIn(1, MAX_PAGE))).toList()
        }

    /** 종류가 [type]인 이벤트의 payload를 쌓인 순서대로. */
    fun payloads(type: String): List<JsonElement> = synchronized(lock) { events.filter { it.type == type }.map { it.payload } }

    /** 종류가 [types]에 드는 이벤트를 쌓인 순서대로. */
    fun ofTypes(types: Set<String>): List<ObservationEvent> = synchronized(lock) { events.filter { it.type in types } }

    fun subscribe(client: ObservationClient): Subscription {
        val subscription: Subscription
        val boundary: Long
        val state: JsonObject
        synchronized(lock) {
            state = snapshotState()
            boundary = events.size.toLong()
            subscription = Subscription(client, senderFactory())
            subscriptions += subscription
            subscription.enqueue(envelope(SNAPSHOT, state.plus("snapshotSequence" to JsonPrimitive(boundary))))
            var after = 0L
            while (after < boundary) {
                val page = events.subList(after.toInt(), minOf(boundary, after + MAX_PAGE).toInt())
                page.forEach { subscription.enqueue(envelope(it)) }
                after += page.size
            }
            subscription.enqueue(envelope(REPLAY_COMPLETE, JsonObject(mapOf("snapshotSequence" to JsonPrimitive(boundary)))))
            subscription.live = true
        }
        return subscription
    }

    /** 실행이 끝나거나 서버를 끌 때 모든 구독을 닫는다. */
    fun closeAll() {
        synchronized(lock) {
            subscriptions.toList().forEach { it.close() }
        }
    }

    fun envelope(event: ObservationEvent): String =
        JsonObject(
            mapOf(
                "protocolVersion" to JsonPrimitive(PROTOCOL_VERSION),
                "type" to JsonPrimitive(event.type),
                "simulationId" to JsonPrimitive(simulationId),
                "sequence" to JsonPrimitive(event.sequence),
                "virtualAtMs" to JsonPrimitive(event.virtualAtMs),
                "order" to JsonPrimitive(event.order),
                "payload" to event.payload,
            ),
        ).toString()

    private fun envelope(
        type: String,
        payload: JsonElement,
    ): String =
        JsonObject(
            mapOf(
                "protocolVersion" to JsonPrimitive(PROTOCOL_VERSION),
                "type" to JsonPrimitive(type),
                "simulationId" to JsonPrimitive(simulationId),
                "payload" to payload,
            ),
        ).toString()

    private fun JsonObject.plus(entry: Pair<String, JsonElement>): JsonObject = JsonObject(this + entry)

    /** 구독 하나. 메시지는 접수 순서대로 이 구독의 sender가 보낸다. */
    inner class Subscription internal constructor(
        private val client: ObservationClient,
        private val sender: Executor,
    ) {
        @Volatile
        internal var live = false

        @Volatile
        var closed = false
            private set
        private var queued = 0

        internal fun offerLive(event: ObservationEvent) {
            if (live) enqueue(envelope(event))
        }

        internal fun enqueue(message: String) {
            if (closed) return
            val accepted =
                synchronized(this) {
                    if (queued >= maxQueued) false else true.also { queued++ }
                }
            if (!accepted) {
                close()
                return
            }
            sender.execute {
                synchronized(this) { queued-- }
                if (!closed && !client.deliver(message)) close()
            }
        }

        fun close() {
            if (closed) return
            closed = true
            synchronized(lock) { subscriptions -= this }
            (sender as? ExecutorService)?.shutdown()
            client.close()
        }
    }

    companion object {
        const val PROTOCOL_VERSION = "1.0.0"
        const val SNAPSHOT = "snapshot"
        const val REPLAY_COMPLETE = "replay.complete"
        const val MAX_PAGE = 1_000
        const val DEFAULT_MAX_QUEUED = 50_000
    }
}
