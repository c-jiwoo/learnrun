package com.learnrun.core.simulator.scenario

import com.learnrun.core.simulator.control.ControlCommand
import com.learnrun.core.simulator.control.OutageKind
import com.learnrun.core.simulator.control.RunnerControl
import com.learnrun.core.simulator.control.RunnerControl.Status
import com.learnrun.core.simulator.input.InputEnvelope
import com.learnrun.core.simulator.input.InputGenerator
import com.learnrun.core.simulator.scenario.ScenarioFixtures.finish
import com.learnrun.core.simulator.scenario.ScenarioFixtures.with
import com.learnrun.core.simulator.scenario.ScenarioFixtures.withEvents
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

// T058: 정지 중 여러 변경 → 재개 → 내보내기 → JVM 재생에서 적용 시각·값·순서가 같고, 거절·미적용 명령은 재생에 없다.
class ScenarioExporterTest {
    private val endAtMs = 120_000L
    private val source: JsonObject =
        ScenarioFixtures
            .valid()
            .with("endAtMs", JsonPrimitive(endAtMs))
            .with(
                "runner.fatigueCurve",
                ScenarioFixtures.fatigueCurve().with("startAtMs", JsonPrimitive(0)).with("durationMs", JsonPrimitive(60_000)),
            ).with(
                "expected.assertions",
                buildJsonArray {
                    addJsonObject {
                        put("id", "distance")
                        put("feature", "tracking")
                        put("atMs", endAtMs)
                        put("target", "record")
                        put("path", "/distanceMeters")
                        put("operator", "equals")
                        put("value", 300.0)
                    }
                },
            ).withEvents(finish(endAtMs))
    private val scenario = (ScenarioParser.parse(source.toString()) as ScenarioParseResult.Valid).scenario

    @Test
    fun `내보낸 시나리오를 재생하면 실행 중 입력과 같다`() {
        val generator = InputGenerator(scenario, watchEnabled = true)
        val control = RunnerControl(scenario, generator)
        val live = mutableListOf<InputEnvelope>()

        fun stepTo(atMs: Long) {
            while ((generator.nextTickMs() ?: Long.MAX_VALUE) <= atMs) live += generator.step()!!.envelopes
        }

        stepTo(20_000)
        control.paused = true
        val queued =
            listOf(
                control.submit(ControlCommand.Override(OverrideField.PACE, 300.0)),
                control.submit(ControlCommand.Override(OverrideField.HEART_RATE, 250.0)),
                control.submit(ControlCommand.MovementChange(Movement.WALK, walkPaceSecPerKm = 800.0, walkCadenceSpm = 110.0)),
                control.submit(ControlCommand.Override(OverrideField.HEART_RATE, 165.0)),
            )
        assertEquals(listOf(Status.QUEUED, Status.REJECTED, Status.QUEUED, Status.QUEUED), queued.map { it.status })
        control.resume()
        stepTo(40_000)
        control.submit(ControlCommand.Battery(BatteryTarget.WATCH, 0, atMs = 70_000, durationMs = 10_000))
        control.submit(ControlCommand.Outage(OutageKind.GPS, "tunnel", atMs = null, durationMs = 30_000))
        stepTo(50_000)
        control.submit(ControlCommand.Restore("tunnel"))
        stepTo(90_000)
        control.paused = true
        control.submit(ControlCommand.Override(OverrideField.PACE, null))
        control.close()
        stepTo(endAtMs)

        val exported = ScenarioExporter.export(source, control.applied, watchEnabled = true) as ScenarioExporter.Result.Exported

        val digest = InputGenerator.digest(live)
        assertEquals(
            digest,
            InputGenerator.digest(InputGenerator(exported.scenario, watchEnabled = true).generateAll().flatMap { it.envelopes }),
        )
        assertEquals(
            digest,
            exported.json["expected"]!!
                .jsonObject["inputDigest"]!!
                .jsonPrimitive.content,
        )
        assertEquals(2, exported.scenario.revision)
    }

    @Test
    fun `적용한 명령만 적용 시각과 order로 들어간다`() {
        val generator = InputGenerator(scenario, watchEnabled = false)
        val control = RunnerControl(scenario, generator)
        repeat(10) { generator.step() }
        control.paused = true
        control.submit(ControlCommand.Override(OverrideField.PACE, 300.0))
        control.submit(ControlCommand.Override(OverrideField.CADENCE, -1.0))
        control.submit(ControlCommand.Override(OverrideField.CADENCE, 999.0, fault = true))
        control.resume()
        control.paused = true
        control.submit(ControlCommand.MovementChange(Movement.STOP, null, null))
        control.close()

        val exported = ScenarioExporter.export(source, control.applied, watchEnabled = false) as ScenarioExporter.Result.Exported
        val events = exported.scenario.events

        assertEquals(listOf(10_000L to 0, 10_000L to 1, endAtMs to 0), events.map { it.atMs to it.order })
        assertEquals(
            listOf(
                EventPayload.RunnerOverride(OverrideField.PACE, 300.0, fault = false),
                EventPayload.RunnerOverride(OverrideField.CADENCE, 999.0, fault = true),
            ),
            events.take(2).map { it.payload },
        )
        // 원본 이벤트와 다른 필드는 그대로 둔다.
        val sourceEvents = source["events"] as JsonArray
        assertTrue((exported.json["events"] as JsonArray).containsAll(sourceEvents))
        assertEquals(source - "revision" - "events" - "expected", exported.json - "revision" - "events" - "expected")
    }
}
