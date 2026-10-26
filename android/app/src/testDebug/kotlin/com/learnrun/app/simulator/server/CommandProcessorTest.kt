package com.learnrun.app.simulator.server

import com.learnrun.core.simulator.control.RunnerControl
import com.learnrun.core.simulator.input.InputGenerator
import com.learnrun.core.simulator.scenario.EventPayload
import com.learnrun.core.simulator.scenario.OverrideField
import com.learnrun.core.simulator.scenario.ScenarioParseResult
import com.learnrun.core.simulator.scenario.ScenarioResources
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

// T057: 명령 전체를 검증한 뒤 적용하고, 상태·과거 시각·범위 오류는 항목별 이유로 거절한다.
// 정지 중 입력은 QUEUED 뒤 재개 때 APPLIED, 실행이 끝나면 미적용 요청은 REJECTED, 쓰지 않는 기능은 FEATURE_UNAVAILABLE이다.
class CommandProcessorTest {
    private val scenario = (ScenarioResources.load("normal-run") as ScenarioParseResult.Valid).scenario
    private val generator = InputGenerator(scenario, watchEnabled = false)
    private val control = RunnerControl(scenario, generator)
    private val published = mutableListOf<JsonObject>()

    // 세션 대신 재생 상태만 흉내 낸다. 재개는 세션처럼 대기 입력을 먼저 적용한다.
    private val playback =
        object : CommandProcessor.Playback {
            override var state = "PLAYING"
            override var speed = 10
            override val virtualAtMs get() = generator.nextTickMs()?.minus(scenario.inputIntervalMs) ?: scenario.endAtMs

            override fun pause() {
                state = "PAUSED"
            }

            override fun resume() {
                state = "PLAYING"
                processor.resumed()
            }

            override fun speed(speed: Int) {
                this.speed = speed
            }
        }
    private val processor: CommandProcessor =
        CommandProcessor(
            simulationId = "sim-1",
            control = control,
            playback = playback,
            watchEnabled = false,
            onSession = { it() },
            publish = { _, payload -> published += payload },
        )

    private fun stepTo(atMs: Long) {
        while ((generator.nextTickMs() ?: Long.MAX_VALUE) <= atMs) generator.step()
    }

    private fun send(
        type: String,
        payload: String,
        requestId: String = "r-${published.size + 1}",
        simulationId: String = "sim-1",
    ): JsonObject =
        processor.handle(
            Json
                .parseToJsonElement(
                    """{"protocolVersion":"1.0.0","type":"$type","simulationId":"$simulationId","requestId":"$requestId","payload":$payload}""",
                ).jsonObject,
        )

    private val JsonObject.status get() = getValue("status").jsonPrimitive.content
    private val JsonObject.codes get() =
        (getValue("errors") as JsonArray).map {
            it.jsonObject
                .getValue("code")
                .jsonPrimitive.content
        }
    private val JsonObject.paths get() =
        (getValue("errors") as JsonArray).map {
            it.jsonObject
                .getValue("path")
                .jsonPrimitive.content
        }

    @Test
    fun `적용한 명령은 다음 경계 시각과 order로 응답하고 로그에 남긴다`() {
        stepTo(10_000)

        val result = send("runner.override", """{"field":"heartRate","value":160,"fault":false}""", requestId = "a")

        assertEquals("APPLIED", result.status)
        assertEquals("a", result.getValue("requestId").jsonPrimitive.content)
        assertEquals(1L, result.getValue("receivedOrdinal").jsonPrimitive.long)
        assertEquals(11_000L, result.getValue("appliedAtMs").jsonPrimitive.long)
        assertEquals(0, result.getValue("appliedOrder").jsonPrimitive.int)
        assertEquals(listOf(result), published)
        assertEquals(
            EventPayload.RunnerOverride(OverrideField.HEART_RATE, 160.0, false),
            control.applied
                .single()
                .event.payload,
        )
    }

    @Test
    fun `오류가 하나라도 있으면 아무것도 적용하지 않고 항목별로 알린다`() {
        stepTo(10_000)

        val result =
            send("source.battery", """{"target":"TABLET","percent":120,"atMs":5000,"durationMs":0,"extra":1}""")

        assertEquals("REJECTED", result.status)
        assertEquals(setOf("$.payload.target", "$.payload.extra"), result.paths.toSet())
        assertTrue(control.applied.isEmpty())
        // 형식이 맞으면 범위·시각 오류를 RunnerControl 규칙대로 모두 모은다.
        val range = send("source.battery", """{"target":"PHONE","percent":120,"atMs":5000}""")
        assertEquals(listOf("OUT_OF_RANGE", "PAST_TIME"), range.codes)
        assertTrue(control.applied.isEmpty())
    }

    @Test
    fun `정지 중 입력은 QUEUED이고 재개하면 접수 순서대로 APPLIED가 따로 온다`() {
        stepTo(30_000)
        assertEquals("APPLIED", send("playback.pause", "{}").status)
        assertEquals(
            true,
            send("playback.pause", "{}")
                .getValue("noChange")
                .jsonPrimitive.content
                .toBoolean(),
        )

        val first = send("runner.override", """{"field":"pace","value":330,"fault":false}""", requestId = "q1")
        val second = send("runner.movement", """{"state":"WALK"}""", requestId = "q2")
        assertEquals(listOf("QUEUED", "QUEUED"), listOf(first.status, second.status))
        assertEquals(JsonNull, first.getValue("appliedAtMs"))
        published.clear()

        val resume = send("playback.resume", "{}", requestId = "go")

        // 대기 입력 적용 결과가 재개 응답보다 먼저 쌓인다. 시간은 아직 가지 않았다.
        assertEquals(listOf("q1", "q2", "go"), published.map { it.getValue("requestId").jsonPrimitive.content })
        assertEquals(listOf("APPLIED", "APPLIED", "APPLIED"), published.map { it.status })
        assertEquals(listOf(31_000L, 31_000L), published.take(2).map { it.getValue("appliedAtMs").jsonPrimitive.long })
        assertEquals(listOf(0, 1), published.take(2).map { it.getValue("appliedOrder").jsonPrimitive.int })
        assertEquals(listOf(first, second).map { it.getValue("receivedOrdinal") }, published.take(2).map { it.getValue("receivedOrdinal") })
        assertEquals("APPLIED", resume.status)
    }

    @Test
    fun `실행이 끝나면 대기 요청을 EXECUTION_ENDED로 마감한다`() {
        stepTo(30_000)
        send("playback.pause", "{}")
        send("runner.override", """{"field":"cadence","value":175,"fault":false}""", requestId = "late")
        published.clear()

        processor.ended()
        playback.state = "COMPLETED"

        assertEquals(listOf("late"), published.map { it.getValue("requestId").jsonPrimitive.content })
        assertEquals(listOf("EXECUTION_ENDED"), published.single().codes)
        assertEquals(listOf("EXECUTION_ENDED"), send("runner.override", """{"field":"pace","value":null,"fault":false}""").codes)
        assertEquals(listOf("INVALID_STATE"), send("playback.resume", "{}").codes)
        assertTrue(control.applied.isEmpty())
    }

    @Test
    fun `쓰지 않는 기능과 다른 실행 명령은 거절한다`() {
        stepTo(10_000)

        assertEquals(listOf("FEATURE_UNAVAILABLE"), send("source.outage", """{"kind":"WATCH","outageId":"w","durationMs":1000}""").codes)
        assertEquals(listOf("FEATURE_UNAVAILABLE"), send("source.battery", """{"target":"WATCH","percent":0}""").codes)
        // 코스 명령은 실행과 무관해 서버가 CourseCommands로 보낸다. 실행 처리기로 오면 simulationId가 틀린 것이다.
        assertEquals(listOf("INVALID_VALUE"), send("course.save", "{}").codes)
        assertEquals(listOf("INVALID_VALUE"), send("runner.teleport", "{}").codes)
        assertEquals(listOf("STALE_EXECUTION"), send("playback.pause", "{}", simulationId = "old").codes)
        assertEquals(listOf("OUT_OF_RANGE"), send("playback.speed", """{"speed":5}""").codes)
        assertEquals("PLAYING", playback.state)
        assertTrue(control.applied.isEmpty())

        assertEquals("APPLIED", send("playback.speed", """{"speed":60}""").status)
        assertEquals(60, playback.speed)
        // 모든 응답에 접수 순번이 빠짐없이 붙는다.
        assertEquals((1L..published.size).toList(), published.map { it.getValue("receivedOrdinal").jsonPrimitive.long })
    }
}
