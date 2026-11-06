package com.learnrun.core.domain.stage

import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.stage.model.LadderStep
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import java.io.File

/** T003 공유 파일을 그대로 읽는다. 규칙 실행과 사다리 생성에 필요한 근거·Clock은 각 테스트가 제공한다. */
internal object GoldenCases {
    private const val SHARED_PATH = "shared/stage/stage-rule-cases.json"

    fun load(file: File = locateFile()): GoldenCaseFile = parse(file.readText(Charsets.UTF_8))

    fun parse(text: String): GoldenCaseFile {
        val root = Json.parseToJsonElement(text).jsonObject
        val schemaVersion = root.string("schemaVersion")
        require(schemaVersion == "1.0.0") { "지원하지 않는 golden schemaVersion: $schemaVersion" }
        val ruleVersion = root.string("ruleVersion")
        val cases =
            root.required("cases").jsonArray.map { element ->
                val entry = element.jsonObject
                val id = entry.string("id")
                val fr = entry.required("fr").jsonArray.map { it.jsonPrimitive.content }
                require(fr.isNotEmpty() && fr.all { it.matches(Regex("FR-\\d{3}")) }) { "$id: 근거 FR이 필요하다" }
                val events = entry.required("inputEvents").jsonArray.map { parseEvent(it.jsonObject) }
                when (events.firstOrNull()) {
                    is GoldenInputEvent.CreateLadder -> {
                        require(events.drop(1).all { it is GoldenInputEvent.StepAt }) {
                            "$id: 생성 뒤에는 stepAt만 올 수 있다"
                        }
                    }

                    is GoldenInputEvent.PlanWeek -> {
                        require(events.drop(1).all { it is GoldenInputEvent.NextRun }) {
                            "$id: 주간 배치 뒤에는 nextRun만 올 수 있다"
                        }
                    }

                    is GoldenInputEvent.JudgementState -> {
                        require(events.size > 1 && events.drop(1).all { it is GoldenInputEvent.ApplyJudgement }) {
                            "$id: 판정 초기 상태 뒤에는 applyJudgement가 필요하다"
                        }
                    }

                    is GoldenInputEvent.SelectionState -> {
                        require(
                            events.size > 1 &&
                                events.drop(1).all {
                                    it is GoldenInputEvent.SelectionOptions || it is GoldenInputEvent.ResolveSelection
                                },
                        ) { "$id: 선택 초기 상태 뒤에는 selectionOptions 또는 resolveSelection이 필요하다" }
                    }

                    else -> {
                        error("$id: 첫 이벤트는 createLadder, planWeek, judgementState 또는 selectionState여야 한다")
                    }
                }
                val expected = entry.required("expected").jsonObject
                require(expected.isNotEmpty()) { "$id: 기대 결과가 비어 있다" }
                expected["steps"]?.let { steps ->
                    require(steps.jsonArray.size == events.count { it is GoldenInputEvent.StepAt }) {
                        "$id: stepAt 이벤트와 expected.steps 개수가 다르다"
                    }
                }
                if (events.first() is GoldenInputEvent.PlanWeek) {
                    val plan = events.first() as GoldenInputEvent.PlanWeek
                    require(expected.required("slotKinds").jsonArray.size == plan.weeklyFrequency) {
                        "$id: slotKinds 길이가 주간 빈도와 다르다"
                    }
                    require(expected.required("nextRuns").jsonArray.size == events.count { it is GoldenInputEvent.NextRun }) {
                        "$id: nextRun 이벤트와 expected.nextRuns 개수가 다르다"
                    }
                }
                if (events.first() is GoldenInputEvent.JudgementState) {
                    require(expected.required("decisions").jsonArray.size == events.size - 1) {
                        "$id: applyJudgement 이벤트와 expected.decisions 개수가 다르다"
                    }
                }
                if (events.first() is GoldenInputEvent.SelectionState) {
                    require(expected.required("selections").jsonArray.size == events.size - 1) {
                        "$id: 선택 이벤트와 expected.selections 개수가 다르다"
                    }
                }
                GoldenCase(id, entry.string("description"), fr, events, expected, entry["replacementInput"]?.jsonObject)
            }
        require(cases.isNotEmpty()) { "golden case가 비어 있다" }
        require(cases.map { it.id }.distinct().size == cases.size) { "golden case id가 중복됐다" }
        return GoldenCaseFile(schemaVersion, ruleVersion, cases)
    }

    /**
     * `cases` 밖에 둔 stage-2.0.0 케이스 묶음(vdotCases·worldRecordCases 등)을 읽는다.
     * 서버의 stage-1.0.0 로더는 `cases`만 읽으므로 이 묶음과 섞이지 않는다. 이벤트 해석은 각 테스트가 맡는다.
     */
    fun loadSection(
        key: String,
        file: File = locateFile(),
    ): List<GoldenSectionCase> {
        val root = Json.parseToJsonElement(file.readText(Charsets.UTF_8)).jsonObject
        val cases =
            root.required(key).jsonArray.map { element ->
                val entry = element.jsonObject
                val id = entry.string("id")
                val fr = entry.required("fr").jsonArray.map { it.jsonPrimitive.content }
                require(fr.isNotEmpty() && fr.all { it.matches(Regex("FR-\\d{3}")) }) { "$id: 근거 FR이 필요하다" }
                val events = entry.required("inputEvents").jsonArray.map { it.jsonObject }
                require(events.isNotEmpty()) { "$id: 입력 이벤트가 비어 있다" }
                val expected = entry.required("expected").jsonObject
                require(expected.isNotEmpty()) { "$id: 기대 결과가 비어 있다" }
                GoldenSectionCase(id, entry.string("description"), fr, events, expected)
            }
        require(cases.isNotEmpty()) { "$key golden case가 비어 있다" }
        require(cases.map { it.id }.distinct().size == cases.size) { "$key golden case id가 중복됐다" }
        return cases
    }

    /** 명시한 필드만 비교한다. 배열은 길이·순서를 지키고 숫자는 3000과 3000.0을 같은 값으로 본다. */
    fun assertExpected(
        expected: JsonElement,
        actual: JsonElement,
        path: String = "expected",
    ) {
        when (expected) {
            is JsonObject -> {
                assertTrue(actual is JsonObject, "$path: 객체여야 한다")
                val actualObject = actual.jsonObject
                expected.forEach { (key, value) ->
                    assertTrue(actualObject.containsKey(key), "$path.$key: 필드가 없다")
                    assertExpected(value, actualObject.getValue(key), "$path.$key")
                }
            }

            is JsonArray -> {
                assertTrue(actual is JsonArray, "$path: 배열이어야 한다")
                val actualArray = actual.jsonArray
                assertEquals(expected.size, actualArray.size, "$path: 배열 길이")
                expected.forEachIndexed { index, value -> assertExpected(value, actualArray[index], "$path[$index]") }
            }

            is JsonPrimitive -> {
                val number = expected.takeUnless { it.isString }?.content?.toBigDecimalOrNull()
                if (number != null) {
                    val actualNumber =
                        (actual as? JsonPrimitive)?.takeUnless { it.isString }?.content?.toBigDecimalOrNull()
                    assertNotNull(actualNumber, "$path: 숫자여야 한다")
                    assertEquals(0, number.compareTo(requireNotNull(actualNumber)), "$path: expected=$expected, actual=$actual")
                } else {
                    assertEquals(expected, actual, path)
                }
            }
        }
    }

    private fun locateFile(): File =
        generateSequence(File(System.getProperty("user.dir")).absoluteFile) { it.parentFile }
            .map { File(it, SHARED_PATH) }
            .firstOrNull { it.isFile }
            ?: error("공유 golden 파일을 찾을 수 없다: $SHARED_PATH (user.dir=${System.getProperty("user.dir")})")

    private fun parseEvent(event: JsonObject): GoldenInputEvent =
        when (val type = event.string("type")) {
            "createLadder" -> {
                GoldenInputEvent.CreateLadder(
                    axis = Axis.valueOf(event.string("axis")),
                    targetDistanceMeters = event.required("targetDistanceMeters").nullablePrimitive()?.double,
                    firstStageNumber = event.required("firstStageNumber").jsonPrimitive.int,
                    firstGoal = parseGoal(event.required("firstGoal").jsonObject),
                    firstPace = parsePace(event.required("firstPace").jsonObject),
                )
            }

            "stepAt" -> {
                GoldenInputEvent.StepAt(event.required("stageNumber").jsonPrimitive.int)
            }

            "planWeek" -> {
                GoldenInputEvent.PlanWeek(event.required("weeklyFrequency").jsonPrimitive.int)
            }

            "nextRun" -> {
                GoldenInputEvent.NextRun(event.required("completedRuns").jsonPrimitive.int)
            }

            "judgementState" -> {
                GoldenInputEvent.JudgementState(event)
            }

            "applyJudgement" -> {
                GoldenInputEvent.ApplyJudgement(event)
            }

            "selectionState" -> {
                GoldenInputEvent.SelectionState(event)
            }

            "selectionOptions" -> {
                GoldenInputEvent.SelectionOptions
            }

            "resolveSelection" -> {
                GoldenInputEvent.ResolveSelection(event)
            }

            else -> {
                error("지원하지 않는 golden 이벤트: $type")
            }
        }

    internal fun parseGoal(goal: JsonObject): Goal =
        Goal(
            axis = Axis.valueOf(goal.string("axis")),
            durationMs = goal["durationMs"]?.nullablePrimitive()?.long,
            distanceMeters = goal["distanceMeters"]?.nullablePrimitive()?.double,
            targetTimeMs = goal["targetTimeMs"]?.nullablePrimitive()?.long,
            targetWeightKg = goal["targetWeightKg"]?.nullablePrimitive()?.double,
            periodWeeks = goal["periodWeeks"]?.nullablePrimitive()?.int,
        )

    internal fun parsePace(pace: JsonObject): PaceRange =
        PaceRange(
            fastSecPerKm = pace.required("fastSecPerKm").jsonPrimitive.double,
            slowSecPerKm = pace.required("slowSecPerKm").jsonPrimitive.double,
        )

    private fun JsonObject.required(key: String): JsonElement = get(key) ?: error("golden 필드가 없다: $key")

    private fun JsonObject.string(key: String): String {
        val value = required(key).jsonPrimitive
        require(value.isString && value.content.isNotBlank()) { "$key: 비어 있지 않은 문자열이 필요하다" }
        return value.content
    }

    private fun JsonElement.nullablePrimitive(): JsonPrimitive? = if (this == JsonNull) null else jsonPrimitive
}

/** `cases` 밖 묶음의 케이스 하나. inputEvents의 type별 해석은 읽는 테스트가 맡는다. */
internal data class GoldenSectionCase(
    val id: String,
    val description: String,
    val fr: List<String>,
    val inputEvents: List<JsonObject>,
    val expected: JsonObject,
)

internal data class GoldenCaseFile(
    val schemaVersion: String,
    val ruleVersion: String,
    val cases: List<GoldenCase>,
)

internal sealed interface GoldenInputEvent {
    data class CreateLadder(
        val axis: Axis,
        val targetDistanceMeters: Double?,
        val firstStageNumber: Int,
        val firstGoal: Goal,
        val firstPace: PaceRange,
    ) : GoldenInputEvent

    data class StepAt(
        val stageNumber: Int,
    ) : GoldenInputEvent

    data class PlanWeek(
        val weeklyFrequency: Int,
    ) : GoldenInputEvent

    data class NextRun(
        val completedRuns: Int,
    ) : GoldenInputEvent

    // 판정 이벤트의 RunRecord 조립은 JudgementRuleTest에 둔다. 기존 로더는 T041 API에 의존하지 않는다.
    data class JudgementState(
        val input: JsonObject,
    ) : GoldenInputEvent

    data class ApplyJudgement(
        val input: JsonObject,
    ) : GoldenInputEvent

    data class SelectionState(
        val input: JsonObject,
    ) : GoldenInputEvent

    data object SelectionOptions : GoldenInputEvent

    data class ResolveSelection(
        val input: JsonObject,
    ) : GoldenInputEvent
}

internal data class GoldenCase(
    val id: String,
    val description: String,
    val fr: List<String>,
    val inputEvents: List<GoldenInputEvent>,
    val expected: JsonObject,
    // T066 교체 규칙 입력. 기존 createLadder·stepAt 이벤트와 서버 로더의 해석은 유지한다.
    val replacementInput: JsonObject? = null,
) {
    /** steps는 inputEvents의 stepAt 순서대로 계산한 결과다. 범위 밖 조회의 null도 그대로 넘긴다. */
    fun assertResult(
        maxStageNumber: Int,
        steps: List<LadderStep?>,
    ) {
        val actual =
            buildJsonObject {
                put("maxStageNumber", maxStageNumber)
                put("steps", JsonArray(steps.map { it?.toJson() ?: JsonNull }))
            }
        GoldenCases.assertExpected(expected, actual, "$id (${fr.joinToString()})")
    }
}

private fun LadderStep.toJson(): JsonObject =
    buildJsonObject {
        put("stageNumber", stageNumber)
        put("maintenanceGoal", maintenanceGoal.toJson())
        put("challengeGoal", challengeGoal?.toJson() ?: JsonNull)
        put(
            "paceRange",
            buildJsonObject {
                put("fastSecPerKm", paceRange.fastSecPerKm)
                put("slowSecPerKm", paceRange.slowSecPerKm)
            },
        )
        put("isMaxStage", isMaxStage)
    }

private fun Goal.toJson(): JsonObject =
    buildJsonObject {
        put("axis", axis.name)
        put("durationMs", durationMs?.let { JsonPrimitive(it) } ?: JsonNull)
        put("distanceMeters", distanceMeters?.let { JsonPrimitive(it) } ?: JsonNull)
        put("targetTimeMs", targetTimeMs?.let { JsonPrimitive(it) } ?: JsonNull)
        put("targetWeightKg", targetWeightKg?.let { JsonPrimitive(it) } ?: JsonNull)
        put("periodWeeks", periodWeeks?.let { JsonPrimitive(it) } ?: JsonNull)
    }
