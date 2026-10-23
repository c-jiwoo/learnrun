package com.learnrun.core.domain.fatigue

import com.learnrun.core.domain.model.Experience
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.FatigueSignalKind
import com.learnrun.core.domain.model.run.IntervalKind
import com.learnrun.core.domain.model.run.RunKind
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import java.io.File
import java.time.Instant
import java.util.UUID

/** 팀의 독립 라벨과 실제 측정 프레임을 비교한다. 합성 fixture를 정답 데이터로 대체하지 않는다. */
class FatigueLabeledEvaluationTest {
    @Test
    fun `팀 라벨 40개에서 재현율 80퍼센트 거짓 신호율 10퍼센트를 만족한다`() {
        val directory = File("../fixtures/src/test/resources/fatigue/labeled")
        val files = directory.listFiles { file -> file.extension == "json" }.orEmpty().sortedBy { it.name }
        val report = File("build/reports/fatigue/labeled.csv").apply { parentFile.mkdirs() }
        if (files.isEmpty()) report.writeText("NOT_EVALUATED: 팀 라벨 기록 40개 없음\n")
        assumeTrue(files.isNotEmpty(), "SC-001 미검증: 팀 라벨 기록 40개 없음")
        assertEquals(40, files.size, "피로 있음 20개 + 없음 20개가 필요하다")
        val ids = mutableSetOf<String>()
        val results =
            files.map { file ->
                val root = Json.parseToJsonElement(file.readText()).jsonObject
                val runId = root.text("runId")
                assertTrue(ids.add(runId), "중복 runId: $runId")
                assertTrue(root.text("labeledBy").isNotBlank())
                Instant.parse(root.text("labeledAt"))
                val expected = root.getValue("fatigueExpected").jsonPrimitive.boolean
                val context = root.getValue("context").jsonObject
                val engine =
                    FatigueEngine(
                        FatigueContext(
                            Id(UUID.fromString(runId)),
                            RunKind.valueOf(context.text("runKind")),
                            RunMode.valueOf(context.text("mode")),
                            Instant.parse(context.text("startedAt")),
                            context.optional("experience")?.let(Experience::valueOf),
                            context.optional("birthYear")?.toInt(),
                            context["checkIn"]?.takeUnless { it.toString() == "null" }?.jsonObject?.let {
                                CheckInSummary(it.getValue("pain").jsonPrimitive.boolean, it.getValue("fatigue").jsonPrimitive.int)
                            },
                            context.optional("previousPerceivedExertion")?.toInt(),
                            context.optional("previousStagePassed")?.toBooleanStrict(),
                        ),
                        FatigueEngine.defaultDetectors(),
                    ) { kind, at -> FatigueEngine.replayId(Id(UUID.fromString(runId)), kind, at) }
                val segments =
                    root
                        .getValue("segments")
                        .jsonArray
                        .map { it.jsonObject }
                        .iterator()
                var next = if (segments.hasNext()) segments.next() else null
                val frames = root.getValue("frames").jsonArray
                assertTrue(frames.isNotEmpty(), "측정 프레임 없음: ${file.name}")
                var previousAt: Instant? = null
                frames.forEach { element ->
                    val f = element.jsonObject
                    val at = Instant.parse(f.text("at"))
                    assertTrue(previousAt == null || at.isAfter(previousAt), "프레임 시각은 단조 증가해야 한다")
                    previousAt = at
                    while (next != null && !Instant.parse(next!!.text("startedAt")).isAfter(at)) {
                        engine.onSegment(next!!.optional("kind")?.let(IntervalKind::valueOf), Instant.parse(next!!.text("startedAt")))
                        next = if (segments.hasNext()) segments.next() else null
                    }
                    engine.step(
                        LiveRunFrame(
                            at,
                            f.getValue("movingMs").jsonPrimitive.long,
                            f.getValue("distanceMeters").jsonPrimitive.double,
                            FrameState.valueOf(f.text("state")),
                            f.getValue("routeDeltaMeters").jsonPrimitive.double,
                            f.optional("gapDistanceMeters")?.toDouble(),
                            f.getValue("cadence").jsonArray.map {
                                it.jsonObject.let { c ->
                                    CadenceReading(Instant.parse(c.text("at")), c.getValue("spm").jsonPrimitive.double)
                                }
                            },
                            f.getValue("heartRate").jsonArray.map {
                                it.jsonObject.let { h ->
                                    HeartRateReading(
                                        Instant.parse(h.text("at")),
                                        h.getValue("bpm").jsonPrimitive.int,
                                        h.getValue("trusted").jsonPrimitive.boolean,
                                    )
                                }
                            },
                            f.getValue("dropped").jsonPrimitive.boolean,
                        ),
                    )
                }
                Triple(runId, expected, engine.signals.any { it.kind == FatigueSignalKind.FATIGUE })
            }
        assertEquals(20, results.count { it.second })
        assertEquals(20, results.count { !it.second })
        val recall = results.count { it.second && it.third } / 20.0
        val falsePositiveRate = results.count { !it.second && it.third } / 20.0
        report.writeText(
            "runId,expected,detected\n" + results.joinToString("\n") { "${it.first},${it.second},${it.third}" } +
                "\nrecall,$recall\nfalsePositiveRate,$falsePositiveRate\n",
        )
        assertTrue(recall >= 0.8, "재현율=$recall; ${report.absolutePath}")
        assertTrue(falsePositiveRate <= 0.1, "거짓 신호율=$falsePositiveRate; ${report.absolutePath}")
    }

    private fun JsonObject.text(key: String): String = getValue(key).jsonPrimitive.content

    private fun JsonObject.optional(key: String): String? = get(key)?.jsonPrimitive?.contentOrNull
}
