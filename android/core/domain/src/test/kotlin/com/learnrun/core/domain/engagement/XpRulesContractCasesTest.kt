package com.learnrun.core.domain.engagement

import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.run.JudgementStatus
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.stage.MeasurementEndReason
import com.learnrun.core.fixtures.SampleRunGenerator
import com.learnrun.core.fixtures.SampleScenario
import com.learnrun.core.fixtures.fake.FixedClock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestFactory
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

/**
 * T014·T020: 서버 XpRulesContractTest와 같은 사례 파일(shared/engagement/xp-rule-cases.json)을 앱 규칙으로 돌린다. 두 쪽이 같은 파일을
 * 통과해야 앱 임시 행과 서버 확정 행이 같다(research R1).
 */
class XpRulesContractCasesTest {
    private val clock = FixedClock(Instant.parse("2026-10-22T03:00:00Z"), ZoneId.of("Asia/Seoul"))
    private val owner = Id(UUID.fromString("11111111-1111-4111-8111-111111111111"))
    private val file = Json.parseToJsonElement(locate().readText(Charsets.UTF_8)).jsonObject
    private val stageBase =
        SampleRunGenerator.generate(SampleScenario.MAINTENANCE, 12L, clock, owner).runs.single { it.kind == RunKind.MAINTENANCE }
    private val assessment = SampleRunGenerator.generate(SampleScenario.FIRST_VALID, 12L, clock, owner)

    @Test
    fun `사례 파일의 규칙 버전이 xp-rules json과 같다`() {
        assertEquals(file.getValue("ruleVersion").jsonPrimitive.content, XpRuleTable.DEFAULT.version)
    }

    @TestFactory
    fun `사례마다 서버와 같은 적립 내역을 만든다`(): List<DynamicTest> =
        file.getValue("cases").jsonArray.map { element ->
            val case = element.jsonObject
            DynamicTest.dynamicTest(case.string("id")) {
                val expected =
                    case.getValue("expectedLines").jsonArray.map {
                        val line = it.jsonObject
                        XpLine(XpReason.valueOf(line.string("reason")), line.getValue("amount").jsonPrimitive.int)
                    }
                val (run, measurement) = input(case)

                assertEquals(expected, XpRules.award(run, measurement)?.lines.orEmpty())
            }
        }

    private fun input(case: JsonObject): Pair<RunRecord, com.learnrun.core.domain.model.stage.MeasurementResult?> {
        val kind = RunKind.valueOf(case.string("runKind"))
        val endReason = case.nullableString("measurementEndReason")?.let(MeasurementEndReason::valueOf)
        if (kind == RunKind.ASSESSMENT) {
            val run = assessment.runs.single { it.kind == RunKind.ASSESSMENT }
            return run to endReason?.let { assessment.measurements.single().copy(endReason = it) }
        }
        val status = JudgementStatus.valueOf(case.string("judgementStatus"))
        val run =
            stageBase.copy(
                kind = kind,
                tracking = stageBase.tracking.copy(completed = (case.getValue("completed") as? JsonPrimitive)?.booleanOrNull),
                judgement =
                    stageBase.judgement.copy(
                        status = status,
                        finalizedAt = if (status == JudgementStatus.PENDING) null else clock.now(),
                        promotionApplied =
                            case
                                .getValue("promotionApplied")
                                .jsonPrimitive.content
                                .toBoolean(),
                        stageRunRecognized = (case.getValue("stageRunRecognized") as? JsonPrimitive)?.booleanOrNull,
                    ),
            )
        return run to null
    }

    private fun JsonObject.string(key: String) = getValue(key).jsonPrimitive.content

    private fun JsonObject.nullableString(key: String) = (get(key) as? JsonPrimitive)?.takeIf { it.isString }?.content

    private fun locate(): File =
        generateSequence(File(System.getProperty("user.dir")).absoluteFile) { it.parentFile }
            .map { File(it, "shared/engagement/xp-rule-cases.json") }
            .firstOrNull { it.isFile }
            ?: error("XP 계약 사례 파일을 찾을 수 없다(user.dir=${System.getProperty("user.dir")})")
}
