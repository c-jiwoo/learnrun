package com.learnrun.app.simulator.server

import com.learnrun.app.simulator.SimulatorSession.State
import com.learnrun.core.simulator.scenario.Scenario
import com.learnrun.core.simulator.scenario.ScenarioParseResult
import com.learnrun.core.simulator.scenario.ScenarioResources
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

// T083: 웹 실행 시작·중단(FR-028, web-protocol 8절). 앱 버튼과 같은 진입점을 쓰고, 웹 시작은 늘 테스트 저장 공간·시나리오 러너 값이다.
class ExecutionCommandTest {
    private var state = State.READY
    private var signedIn = true
    private var appRun = false
    private val started = mutableListOf<Pair<Scenario, Int>>()
    private var stops = 0

    private val control =
        WebExecutionControl(
            state = { state },
            signedIn = { signedIn },
            appRunActive = { appRun },
            loadScenario = { name -> (ScenarioResources.load(name) as? ScenarioParseResult.Valid)?.scenario },
            startRun = { scenario, speed -> started += scenario to speed },
            stopRun = { stops++ },
            launch = { block -> runBlocking { block() } },
        )

    @Test
    fun `대기·끝난 상태에서만 시작하고 시나리오 러너 값 그대로 쓴다`() {
        for (ready in listOf(State.READY, State.COMPLETED, State.STOPPED, State.FAILED)) {
            state = ready
            assertEquals(WebExecutionControl.Outcome.Applied, control.start("normal-run", 10), "$ready")
        }
        val (scenario, speed) = started.last()
        assertEquals("normal-run", scenario.scenarioId)
        assertEquals(10, speed)
        // 웹 명령에는 러너 값이 없다. 시나리오 원본 값으로 시작한다.
        val original = (ScenarioResources.load("normal-run") as ScenarioParseResult.Valid).scenario
        assertEquals(original.runner, scenario.runner)
    }

    @Test
    fun `시작 거절 이유`() {
        state = State.PLAYING
        assertEquals("INVALID_STATE", (control.start("normal-run", 10) as WebExecutionControl.Outcome.Rejected).code)
        state = State.READY
        assertEquals("UNKNOWN_SCENARIO", (control.start("no-such", 10) as WebExecutionControl.Outcome.Rejected).code)
        assertEquals("INVALID_VALUE", (control.start("normal-run", 5) as WebExecutionControl.Outcome.Rejected).code)
        signedIn = false
        assertEquals("NOT_SIGNED_IN", (control.start("normal-run", 10) as WebExecutionControl.Outcome.Rejected).code)
        signedIn = true
        appRun = true
        assertEquals("APP_RUN_ACTIVE", (control.start("normal-run", 10) as WebExecutionControl.Outcome.Rejected).code)
        assertTrue(started.isEmpty())
    }

    @Test
    fun `재생·일시정지 중에만 중단한다`() {
        state = State.READY
        assertEquals("INVALID_STATE", (control.stop() as WebExecutionControl.Outcome.Rejected).code)
        for (running in listOf(State.PLAYING, State.PAUSED)) {
            state = running
            assertEquals(WebExecutionControl.Outcome.Applied, control.stop())
        }
        assertEquals(2, stops)
    }

    private val server =
        SimulatorServer(
            assets = { null },
            observations = { null },
            executions = control,
            port = 0,
        )

    @AfterEach
    fun tearDown() {
        runCatching { server.close() }
    }

    private fun socket(key: String) =
        RawWebSocket(server.listeningPort).also {
            it.send("""{"protocolVersion":"1.1.0","type":"auth","simulationId":null,"payload":{"sessionKey":"$key"}}""")
        }

    // command.result는 누적 로그에 쌓지 않고 보낸 소켓에만 간다.
    @Test
    fun `웹 실행 명령의 응답은 보낸 소켓에만 간다`() {
        val token = server.open()
        val key =
            Json
                .parseToJsonElement(RawHttp.request(server.listeningPort, "POST", "/session", body = """{"token":"$token"}""").body)
                .jsonObject
                .getValue("sessionKey")
                .jsonPrimitive.content
        socket(key).use { sender ->
            sender.send(
                """{"protocolVersion":"1.1.0","type":"execution.start","simulationId":null,"requestId":"r-1","payload":{"scenario":"normal-run","speed":60}}""",
            )
            val reply = Json.parseToJsonElement(sender.receive()!!).jsonObject
            assertEquals("command.result", reply.getValue("type").jsonPrimitive.content)
            assertNull(reply["sequence"])
            val payload = reply.getValue("payload").jsonObject
            assertEquals("r-1", payload.getValue("requestId").jsonPrimitive.content)
            assertEquals("APPLIED", payload.getValue("status").jsonPrimitive.content)

            state = State.PLAYING
            sender.send(
                """{"protocolVersion":"1.1.0","type":"execution.start","simulationId":null,"requestId":"r-2","payload":{"scenario":"normal-run","speed":60}}""",
            )
            val rejected =
                Json
                    .parseToJsonElement(sender.receive()!!)
                    .jsonObject
                    .getValue("payload")
                    .jsonObject
            assertEquals("REJECTED", rejected.getValue("status").jsonPrimitive.content)
            assertEquals(
                "INVALID_STATE",
                rejected
                    .getValue("errors")
                    .jsonArray
                    .first()
                    .jsonObject
                    .getValue("code")
                    .jsonPrimitive.content,
            )
        }
        assertEquals(1, started.size)
    }
}
