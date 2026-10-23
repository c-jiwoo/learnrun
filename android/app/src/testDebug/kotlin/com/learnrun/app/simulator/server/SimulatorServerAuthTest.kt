package com.learnrun.app.simulator.server

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.net.ConnectException
import java.net.Socket

// T039: loopback 바인딩, 토큰 없는 조회·조작 거절, Host·Origin 검사, 새 세션이 이전 세션을 닫음, 끄면 토큰·소켓 폐기.
class SimulatorServerAuthTest {
    private val stream = ObservationStream("sim-1", snapshotState = { JsonObject(mapOf("playback" to JsonPrimitive("PLAYING"))) })
    private val files = mapOf("index.html" to "<!doctype html>", "app.js" to "console.log(1)")
    private val server =
        SimulatorServer(
            assets = { path -> files[path]?.byteInputStream() },
            observations = { stream },
            port = 0,
            authTimeoutMs = 400,
        )
    private var token = ""
    private val port get() = server.listeningPort

    @AfterEach
    fun tearDown() = runCatching { server.close() }.let { }

    private fun open() {
        token = server.open()
    }

    private fun session(candidate: String = token): RawHttp.Reply =
        RawHttp.request(port, "POST", "/session", body = """{"token":"$candidate"}""")

    private fun sessionKey(): String =
        Json
            .parseToJsonElement(session().body)
            .jsonObject
            .getValue("sessionKey")
            .jsonPrimitive.content

    private fun authenticatedSocket(key: String): RawWebSocket =
        RawWebSocket(port).also {
            it.send("""{"protocolVersion":"1.0.0","type":"auth","simulationId":null,"payload":{"sessionKey":"$key"}}""")
        }

    @Test
    fun `서버는 loopback에만 열고 128비트 넘는 토큰을 만든다`() {
        open()

        assertEquals("127.0.0.1", server.hostname)
        assertTrue(port > 0)
        // 32바이트 base64url = 43자.
        assertEquals(43, token.length)
        assertTrue(server.access.active)
    }

    @Test
    fun `토큰이 틀리거나 세션 키가 없으면 조회를 거절한다`() {
        open()

        assertEquals(401, RawHttp.request(port, "GET", "/executions/sim-1/snapshot").status)
        assertEquals(401, session("wrong").status)
        assertEquals(401, RawHttp.request(port, "GET", "/executions/sim-1/snapshot", authorization = "Bearer not-a-key").status)

        val key = sessionKey()
        val snapshot = RawHttp.request(port, "GET", "/executions/sim-1/snapshot", authorization = "Bearer $key")
        assertEquals(200, snapshot.status)
        assertEquals(
            0L,
            Json
                .parseToJsonElement(snapshot.body)
                .jsonObject
                .getValue("snapshotSequence")
                .jsonPrimitive.long,
        )
        // 다른 실행은 자동으로 잇지 않는다.
        assertEquals(404, RawHttp.request(port, "GET", "/executions/other/snapshot", authorization = "Bearer $key").status)
        // 토큰·세션 키는 query로 받지 않는다.
        assertEquals(401, RawHttp.request(port, "GET", "/executions/sim-1/snapshot?sessionKey=$key").status)
    }

    @Test
    fun `Host와 Origin이 이 서버 loopback 주소가 아니면 거절한다`() {
        open()

        assertEquals(403, RawHttp.request(port, "GET", "/", host = "evil.example:$port").status)
        assertEquals(403, RawHttp.request(port, "GET", "/", host = "192.168.0.10:$port").status)
        assertEquals(403, RawHttp.request(port, "POST", "/session", origin = "http://evil.example", body = """{"token":"$token"}""").status)
        assertEquals(200, RawHttp.request(port, "GET", "/", host = "localhost:$port", origin = "http://localhost:$port").status)
        assertEquals(403, RawWebSocket(port, origin = "http://evil.example").use { it.handshakeStatus })
    }

    @Test
    fun `정적 파일만 주고 경로 traversal은 거절한다`() {
        open()

        assertEquals("<!doctype html>", RawHttp.request(port, "GET", "/").body)
        assertEquals("console.log(1)", RawHttp.request(port, "GET", "/assets/app.js").body)
        assertEquals(403, RawHttp.request(port, "GET", "/assets/../secret").status)
        assertEquals(403, RawHttp.request(port, "GET", "/assets/%2e%2e/secret").status)
        assertEquals(404, RawHttp.request(port, "GET", "/assets/missing.js").status)
    }

    @Test
    fun `WS는 첫 메시지로 인증해야 하고 늦으면 닫는다`() {
        open()
        val key = sessionKey()

        RawWebSocket(port).use { silent ->
            assertEquals(101, silent.handshakeStatus)
            assertTrue(silent.awaitClosed(), "인증 시간이 지나면 닫아야 한다")
        }
        RawWebSocket(port).use { wrong ->
            wrong.send("""{"protocolVersion":"1.0.0","type":"runner.override","simulationId":"sim-1","payload":{}}""")
            assertTrue(wrong.awaitClosed(), "인증 전 다른 메시지는 거절한다")
        }
        authenticatedSocket(key).use { socket ->
            val snapshot = Json.parseToJsonElement(socket.receive()!!).jsonObject
            assertEquals("snapshot", snapshot.getValue("type").jsonPrimitive.content)
            val complete = Json.parseToJsonElement(socket.receive()!!).jsonObject
            assertEquals("replay.complete", complete.getValue("type").jsonPrimitive.content)
            // 인증 시간이 지나도 인증한 소켓은 열려 있다.
            Thread.sleep(600)
            assertFalse(socket.closed)
            assertNull(socket.receive(200))
            assertFalse(socket.closed)
        }
    }

    @Test
    fun `US1에서 조작 명령은 FEATURE_UNAVAILABLE로 거절한다`() {
        open()

        authenticatedSocket(sessionKey()).use { socket ->
            socket.receive()
            socket.receive()
            socket.send("""{"protocolVersion":"1.0.0","type":"playback.pause","simulationId":"sim-1","requestId":"r-1","payload":{}}""")
            val result = Json.parseToJsonElement(socket.receive()!!).jsonObject
            assertEquals("command.result", result.getValue("type").jsonPrimitive.content)
            assertTrue(result.toString().contains("FEATURE_UNAVAILABLE"))
            assertTrue(result.toString().contains("\"requestId\":\"r-1\""))
        }
    }

    @Test
    fun `새 세션을 열면 이전 세션 키와 소켓을 닫는다`() {
        open()
        val first = sessionKey()
        authenticatedSocket(first).use { socket ->
            assertNotNull(socket.receive())

            val second = sessionKey()

            assertTrue(socket.awaitClosed(), "이전 세션 소켓은 닫혀야 한다")
            assertEquals(401, RawHttp.request(port, "GET", "/executions/sim-1/snapshot", authorization = "Bearer $first").status)
            assertEquals(200, RawHttp.request(port, "GET", "/executions/sim-1/snapshot", authorization = "Bearer $second").status)
        }
    }

    @Test
    fun `서버를 끄면 토큰·세션·소켓을 버린다`() {
        open()
        val key = sessionKey()
        val listening = port
        authenticatedSocket(key).use { socket ->
            assertNotNull(socket.receive())

            server.close()

            assertTrue(socket.awaitClosed())
            assertFalse(server.access.active)
            assertFalse(server.access.isValidSession(key))
            assertThrows(ConnectException::class.java) { Socket("127.0.0.1", listening).close() }
        }
    }
}
