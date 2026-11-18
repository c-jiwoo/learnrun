package com.learnrun.app.simulator.server

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.concurrent.Executor

// T040: snapshot 경계 S 이후 증분만 보내고, 재접속하면 1..S 누적 로그를 페이지로 다시 보낸 뒤 replay.complete, sequence 중복 없음.
class ObservationStreamTest {
    private var virtualAtMs = 0L

    // 보내기를 붙잡아 두었다가 [release]로 흘리는 sender. replay 중에 새 이벤트가 들어오는 상황을 만든다.
    private class HeldSender : Executor {
        val pending = ArrayDeque<Runnable>()
        var held = false

        override fun execute(command: Runnable) {
            if (held) pending.addLast(command) else command.run()
        }

        fun release() {
            held = false
            while (pending.isNotEmpty()) pending.removeFirst().run()
        }
    }

    private class Recorder(
        var accept: Boolean = true,
    ) : ObservationClient {
        val messages = mutableListOf<JsonObject>()
        var closed = false

        override fun deliver(message: String): Boolean {
            if (!accept) return false
            messages += Json.parseToJsonElement(message).jsonObject
            return true
        }

        override fun close() {
            closed = true
        }

        val types get() = messages.map { it.getValue("type").jsonPrimitive.content }
        val sequences get() = messages.mapNotNull { it["sequence"]?.jsonPrimitive?.long }
    }

    private fun stream(
        sender: () -> Executor = { Executor { it.run() } },
        maxQueued: Int = ObservationStream.DEFAULT_MAX_QUEUED,
    ) = ObservationStream(
        simulationId = "sim-1",
        snapshotState = { JsonObject(mapOf("virtualAtMs" to JsonPrimitive(virtualAtMs))) },
        senderFactory = sender,
        maxQueued = maxQueued,
    )

    private fun ObservationStream.emit(n: Int) =
        repeat(n) {
            virtualAtMs += 1_000
            publish("input.batch", virtualAtMs, 0, JsonObject(mapOf("i" to JsonPrimitive(lastSequence + 1))))
        }

    @Test
    fun `구독하면 snapshot과 경계 S를 잡고 1부터 S까지 다시 보낸 뒤 replay complete와 증분을 보낸다`() {
        val stream = stream()
        stream.emit(3)
        val client = Recorder()

        stream.subscribe(client)
        stream.emit(2)

        assertEquals(
            listOf("snapshot", "input.batch", "input.batch", "input.batch", "replay.complete", "input.batch", "input.batch"),
            client.types,
        )
        val snapshot =
            client.messages
                .first()
                .getValue("payload")
                .jsonObject
        assertEquals(3L, snapshot.getValue("snapshotSequence").jsonPrimitive.long)
        assertEquals(3_000L, snapshot.getValue("virtualAtMs").jsonPrimitive.long)
        assertEquals(
            3L,
            client.messages[4]
                .getValue("payload")
                .jsonObject
                .getValue("snapshotSequence")
                .jsonPrimitive.long,
        )
        assertEquals(listOf(1L, 2L, 3L, 4L, 5L), client.sequences)
        // 모든 이벤트에 봉투 필드가 있다.
        client.messages.filter { it.containsKey("sequence") }.forEach {
            assertEquals("1.1.0", it.getValue("protocolVersion").jsonPrimitive.content)
            assertEquals("sim-1", it.getValue("simulationId").jsonPrimitive.content)
            assertTrue(it.containsKey("virtualAtMs") && it.containsKey("order"))
        }
    }

    @Test
    fun `누적 로그가 길면 1000개씩 페이지로 다시 보낸다`() {
        val stream = stream()
        stream.emit(2_500)

        assertEquals(1_000, stream.events(0).size)
        assertEquals(500, stream.events(2_000).size)
        assertEquals(10, stream.events(100, limit = 10).size)
        assertEquals(101L, stream.events(100, limit = 10).first().sequence)
        // 상한을 넘는 limit은 1000으로 줄인다.
        assertEquals(1_000, stream.events(0, limit = 5_000).size)

        val client = Recorder()
        stream.subscribe(client)
        assertEquals((1L..2_500L).toList(), client.sequences)
    }

    @Test
    fun `replay를 보내는 사이 들어온 이벤트는 replay complete 뒤에 한 번만 보낸다`() {
        val sender = HeldSender()
        val stream = stream(sender = { sender })
        stream.emit(3)
        val client = Recorder()

        sender.held = true
        stream.subscribe(client)
        stream.emit(2)
        sender.release()
        stream.emit(1)

        assertEquals(listOf(1L, 2L, 3L, 4L, 5L, 6L), client.sequences)
        assertEquals(client.sequences.toSet().size, client.sequences.size)
        val complete = client.types.indexOf("replay.complete")
        val afterComplete = client.messages.drop(complete + 1).mapNotNull { it["sequence"]?.jsonPrimitive?.long }
        assertEquals(listOf(4L, 5L, 6L), afterComplete)
    }

    @Test
    fun `재접속하면 새 snapshot 기준으로 전체 누적 로그를 다시 보낸다`() {
        val stream = stream()
        stream.emit(4)
        val first = Recorder()
        stream.subscribe(first).close()
        assertTrue(first.closed)
        stream.emit(3)

        val again = Recorder()
        stream.subscribe(again)

        assertEquals((1L..7L).toList(), again.sequences)
        assertEquals(
            7L,
            again.messages
                .first()
                .getValue("payload")
                .jsonObject
                .getValue("snapshotSequence")
                .jsonPrimitive.long,
        )
        // 닫은 구독에는 더 보내지 않는다.
        assertEquals((1L..4L).toList(), first.sequences)
    }

    @Test
    fun `느리거나 끊긴 구독만 끊고 이벤트는 버리지 않는다`() {
        val sender = HeldSender()
        val stream = stream(sender = { sender }, maxQueued = 5)
        val slow = Recorder()
        sender.held = true
        stream.subscribe(slow)
        stream.emit(10)

        assertTrue(slow.closed)
        assertEquals(10L, stream.lastSequence)
        assertEquals(10, stream.events(0).size)

        val broken = Recorder(accept = false)
        stream(sender = { Executor { it.run() } }).subscribe(broken)
        assertTrue(broken.closed)
    }
}
