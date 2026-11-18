package com.learnrun.app.simulator.server

import com.learnrun.app.simulator.storage.CourseStore
import com.learnrun.core.simulator.control.RunnerControl
import com.learnrun.core.simulator.course.CourseResources
import com.learnrun.core.simulator.input.InputGenerator
import com.learnrun.core.simulator.scenario.ScenarioParseResult
import com.learnrun.core.simulator.scenario.ScenarioResources
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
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
import java.io.File
import java.net.ConnectException
import java.net.Socket

// T039: loopback 바인딩, 토큰 없는 조회·조작 거절, Host·Origin 검사, 새 세션이 이전 세션을 닫음, 끄면 토큰·소켓 폐기.
// T061·T063: 인증한 소켓의 조작 명령은 처리기로 가고, 내보내기는 세션 키로만 받는다.
// T084: 계약 1.1.0만 받고, 시나리오 목록·판정 조회와 서버를 켠 동안의 토큰 파일.
class SimulatorServerAuthTest {
    private val stream = ObservationStream("sim-1", snapshotState = { JsonObject(mapOf("playback" to JsonPrimitive("PLAYING"))) })

    // 서버가 보는 지금 실행. 새 실행이 시작되는 경우를 흉내 낼 때 바꾼다.
    private var current: ObservationStream? = stream
    private val files = mapOf("index.html" to "<!doctype html>", "app.js" to "console.log(1)")
    private var processor: CommandProcessor? = null
    private var exported: JsonObject? = null
    private val courseDir =
        kotlin.io.path
            .createTempDirectory("courses")
            .toFile()
    private val courses = CourseStore(courseDir)
    private var judged: JsonObject? = null
    private val tokenFile = File(courseDir, "simulator/session-token")
    private val server =
        SimulatorServer(
            assets = { path -> files[path]?.byteInputStream() },
            observations = { current },
            commands = { processor },
            exports = { id -> exported?.takeIf { id == "sim-1" } },
            courses = courses,
            scenarios = { JsonArray(listOf(JsonObject(mapOf("name" to JsonPrimitive("normal-run"))))) },
            judgements = { id -> judged?.takeIf { id == "sim-1" } },
            tokenFile = tokenFile,
            port = 0,
            authTimeoutMs = 400,
        )

    private fun processor(): CommandProcessor {
        val scenario = (ScenarioResources.load("normal-run") as ScenarioParseResult.Valid).scenario
        val playback =
            object : CommandProcessor.Playback {
                override var state = "PLAYING"
                override val speed = 1
                override val virtualAtMs = 0L

                override fun pause() {
                    state = "PAUSED"
                }

                override fun resume() = Unit

                override fun speed(speed: Int) = Unit
            }
        return CommandProcessor(
            simulationId = "sim-1",
            control = RunnerControl(scenario, InputGenerator(scenario, watchEnabled = false)),
            playback = playback,
            watchEnabled = false,
            onSession = { it() },
            publish = { atMs, payload -> stream.publish(ObservationPublisher.COMMAND_RESULT, atMs, 0, payload) },
        )
    }

    private var token = ""
    private val port get() = server.listeningPort

    @AfterEach
    fun tearDown() {
        runCatching { server.close() }
        courseDir.deleteRecursively()
    }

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
            it.send("""{"protocolVersion":"1.1.0","type":"auth","simulationId":null,"payload":{"sessionKey":"$key"}}""")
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
            wrong.send("""{"protocolVersion":"1.1.0","type":"runner.override","simulationId":"sim-1","payload":{}}""")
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
    fun `조작 명령은 처리기 응답이 관찰 스트림으로 오고 실행이 없으면 거절한다`() {
        open()

        authenticatedSocket(sessionKey()).use { socket ->
            socket.receive()
            socket.receive()
            val pause = """{"protocolVersion":"1.1.0","type":"playback.pause","simulationId":"sim-1","requestId":"r-1","payload":{}}"""
            socket.send(pause)
            val none = Json.parseToJsonElement(socket.receive()!!).jsonObject
            assertEquals("command.result", none.getValue("type").jsonPrimitive.content)
            assertTrue(none.toString().contains("INVALID_STATE"))

            processor = processor()
            socket.send(pause.replace("r-1", "r-2"))
            val applied = Json.parseToJsonElement(socket.receive()!!).jsonObject
            // 누적 로그에 쌓인 이벤트라 sequence가 있다. 재접속해도 다시 받는다.
            assertEquals(1L, applied.getValue("sequence").jsonPrimitive.long)
            val payload = applied.getValue("payload").jsonObject
            assertEquals("r-2", payload.getValue("requestId").jsonPrimitive.content)
            assertEquals("APPLIED", payload.getValue("status").jsonPrimitive.content)
        }
    }

    // T070: course.save는 실행이 없어도 받고 검증을 통과한 코스만 저장한다. 응답은 보낸 소켓에만 간다.
    @Test
    fun `코스 저장과 코스 목록`() {
        open()
        val key = sessionKey()
        assertEquals(401, RawHttp.request(port, "GET", "/courses").status)

        authenticatedSocket(key).use { socket ->
            socket.receive()
            socket.receive()
            val hill = CourseResources.text("hill").replace("\"name\": \"언덕 코스\"", "\"name\": \"내 언덕\"")
            socket.send(
                """{"protocolVersion":"1.1.0","type":"course.save","simulationId":null,"requestId":"c-1","payload":{"course":$hill}}""",
            )
            val saved =
                Json
                    .parseToJsonElement(socket.receive()!!)
                    .jsonObject
                    .getValue("payload")
                    .jsonObject
            assertEquals("APPLIED", saved.getValue("status").jsonPrimitive.content)
            assertEquals(
                "내 언덕",
                saved
                    .getValue("course")
                    .jsonObject
                    .getValue("name")
                    .jsonPrimitive.content,
            )

            val broken =
                """{"courseId":"bad","revision":1,"name":"x","points":[{"lat":91,"lon":0,"altitudeMeters":0}],""" +
                    """"repeatCount":1,"sections":[]}"""
            socket.send(
                """{"protocolVersion":"1.1.0","type":"course.save","simulationId":null,"requestId":"c-2","payload":{"course":$broken}}""",
            )
            val rejected =
                Json
                    .parseToJsonElement(socket.receive()!!)
                    .jsonObject
                    .getValue("payload")
                    .jsonObject
            assertEquals("REJECTED", rejected.getValue("status").jsonPrimitive.content)
            assertTrue(rejected.toString().contains("$.payload.course.points"))

            val big = "x".repeat(1024 * 1024)
            socket.send(
                """{"protocolVersion":"1.1.0","type":"course.save","simulationId":null,"requestId":"c-3","payload":{"course":{"name":"$big"}}}""",
            )
            assertTrue(socket.receive()!!.contains("SIZE_LIMIT"))
        }
        // 코스 명령 응답은 실행 로그에 쌓지 않는다.
        assertEquals(0L, stream.lastSequence)

        val list = Json.parseToJsonElement(RawHttp.request(port, "GET", "/courses", authorization = "Bearer $key").body).jsonObject
        assertEquals(3, (list.getValue("defaults") as JsonArray).size)
        assertEquals("hill", list.getValue("next").jsonPrimitive.content)
        assertEquals(
            listOf("hill"),
            (list.getValue("saved") as JsonArray).map {
                it.jsonObject
                    .getValue("courseId")
                    .jsonPrimitive.content
            },
        )
    }

    @Test
    fun `내보내기는 세션 키가 있어야 하고 원본이 없으면 거절한다`() {
        open()
        val key = sessionKey()

        assertEquals(401, RawHttp.request(port, "GET", "/executions/sim-1/export").status)
        assertEquals(409, RawHttp.request(port, "GET", "/executions/sim-1/export", authorization = "Bearer $key").status)
        exported = JsonObject(mapOf("scenario" to JsonObject(mapOf("revision" to JsonPrimitive(2)))))
        val reply = RawHttp.request(port, "GET", "/executions/sim-1/export", authorization = "Bearer $key")
        assertEquals(200, reply.status)
        assertEquals(exported, Json.parseToJsonElement(reply.body))
    }

    // 브라우저는 조작할 때만 보낸다. 서버 ping에 pong이 오면 소켓 읽기 시간 제한(5초)을 넘겨도 끊지 않는다.
    @Test
    fun `조용한 대시보드도 ping으로 이어 둔다`() {
        open()
        authenticatedSocket(sessionKey()).use { socket ->
            socket.receive()
            socket.receive()
            val until = System.currentTimeMillis() + 6_500
            while (System.currentTimeMillis() < until) assertNull(socket.receive(1_000))
            assertFalse(socket.closed)
        }
    }

    // 실행이 없을 때 붙은 대시보드도 새 실행이 시작되면 다시 붙어 그 실행을 본다. 1008로 닫으면 브라우저가 토큰을 다시 묻는다.
    @Test
    fun `새 실행이 시작되면 다른 실행을 보던 소켓을 다시 붙게 닫는다`() {
        current = null
        open()
        val key = sessionKey()
        authenticatedSocket(key).use { socket ->
            // 실행이 없으면 구독하지 않아 아무것도 오지 않는다.
            assertNull(socket.receive(300))

            current = stream
            server.follow(stream)

            assertTrue(socket.awaitClosed(), "다른 실행을 보던 소켓은 닫혀야 한다")
            assertEquals(1001, socket.closeCode)
        }
        authenticatedSocket(key).use { socket ->
            val snapshot = Json.parseToJsonElement(socket.receive()!!).jsonObject
            assertEquals("sim-1", snapshot.getValue("simulationId").jsonPrimitive.content)
            socket.receive()

            // 이미 그 실행을 보는 소켓은 그대로 둔다.
            server.follow(stream)
            assertNull(socket.receive(300))
            assertFalse(socket.closed)
        }
    }

    @Test
    fun `계약 1_1_0만 받는다`() {
        open()
        authenticatedSocket(sessionKey()).use { socket ->
            socket.receive()
            socket.receive()
            socket.send("""{"protocolVersion":"1.0.0","type":"playback.pause","simulationId":"sim-1","requestId":"r-1","payload":{}}""")
            val reply = Json.parseToJsonElement(socket.receive()!!).jsonObject
            assertTrue(reply.toString().contains("VERSION_UNSUPPORTED"))
        }
    }

    @Test
    fun `시나리오 목록과 판정 조회는 세션 키가 있어야 한다`() {
        open()
        val key = sessionKey()
        assertEquals(401, RawHttp.request(port, "GET", "/scenarios").status)
        val list = RawHttp.request(port, "GET", "/scenarios", authorization = "Bearer $key")
        assertEquals(200, list.status)
        assertTrue(list.body.contains("normal-run"))

        val before = RawHttp.request(port, "GET", "/executions/sim-1/judgement", authorization = "Bearer $key")
        assertEquals(404, before.status)
        assertTrue(before.body.contains("NOT_JUDGED"))
        judged = JsonObject(mapOf("status" to JsonPrimitive("PASSED")))
        val after = RawHttp.request(port, "GET", "/executions/sim-1/judgement", authorization = "Bearer $key")
        assertEquals(200, after.status)
        assertTrue(after.body.contains("PASSED"))
    }

    // 연결 명령(FR-027)이 run-as로 읽는다. 서버를 켠 동안만 있다.
    @Test
    fun `서버를 켜면 토큰 파일이 생기고 끄면 지워진다`() {
        assertFalse(tokenFile.exists())
        open()
        assertEquals(token, tokenFile.readText())
        server.close()
        assertFalse(tokenFile.exists())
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
