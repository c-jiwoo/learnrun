package com.learnrun.app.simulator.judge

import com.learnrun.app.simulator.CoachingDecision
import com.learnrun.app.simulator.FatigueEvent
import com.learnrun.app.simulator.ResultEvent
import com.learnrun.app.simulator.SimulationResult
import com.learnrun.app.simulator.SpokenLog
import com.learnrun.core.data.network.NetworkJson
import com.learnrun.core.data.network.dto.TrackingDto
import com.learnrun.core.data.network.dto.toDto
import com.learnrun.core.domain.model.run.Tracking
import com.learnrun.core.simulator.result.AssertionEvaluator
import com.learnrun.core.simulator.scenario.Assertion
import com.learnrun.core.simulator.scenario.AssertionOperator
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

/** 실행 결과를 기대 결과와 비교할지(FR-026). 시나리오와 다르게 시작한 실행은 비교하지 않는다. */
sealed interface ComparisonMode {
    data object Enabled : ComparisonMode

    data class Disabled(
        val reasons: List<ComparisonReason>,
    ) : ComparisonMode
}

sealed interface ComparisonReason {
    /** 러너 시작 값을 바꿨다. [fields]는 바꾼 항목 이름이다. */
    data class RunnerEdited(
        val fields: List<String>,
    ) : ComparisonReason

    data object PreparedCourse : ComparisonReason

    /** 반영 모드에서 시나리오 초기 상태 대신 지금 계정 상태로 시작했다(FR-033). */
    data object CurrentAccount : ComparisonReason
}

enum class JudgementStatus { PASSED, FAILED, PARTIAL, NOT_COMPARED, NO_ASSERTIONS }

enum class ItemResult { PASS, FAIL, NOT_EVALUABLE }

data class JudgedItem(
    val id: String,
    val result: ItemResult,
    val expected: JsonElement?,
    val actual: JsonElement?,
    val reason: String?,
)

data class Mismatch(
    val atMs: Long,
    val id: String,
    val path: String,
    val expected: JsonElement?,
    val actual: JsonElement?,
)

/** 실행 하나의 판정(data-model 7절). */
data class ExecutionJudgement(
    val status: JudgementStatus,
    val comparison: ComparisonMode,
    val items: List<JudgedItem>,
    val firstMismatch: Mismatch?,
    val judgedAtMs: Long,
)

/** 실행 로그 한 줄에서 판정에 쓰는 부분. */
data class LoggedEvent(
    val atMs: Long,
    val type: String,
    val payload: JsonObject,
)

/**
 * 앱 실행의 기대 결과 판정(T089, research 10절). 결과 JSON은 JVM harness와 같은 [SimulationResult]·toJson으로 만들고
 * 판정은 같은 [AssertionEvaluator]로 한다. 판정은 그 실행의 결과를 보여 줄 뿐 앱 재생의 동일성 범위를 넓히지 않는다.
 */
object ExecutionJudge {
    const val RUN_EVENT = "run.event"
    const val COACHING = "coaching.decision"
    const val FATIGUE = "fatigue.signal"
    const val REQUESTED = "REQUESTED"

    /**
     * 실행 로그와 종료 확정 기록으로 결과를 조립한다. coaching은 요청(REQUESTED) 시각, transition은 엔진 이벤트,
     * fatigue는 달리는 동안 008이 열고 닫은 신호다. 기록의 fatigueSignals는 종료 뒤 008이 따로 보충하므로 판정 시점에는
     * 비어 있을 수 있어 쓰지 않는다. 입력 digest·샘플은 판정에 쓰지 않아 비운다.
     */
    fun resultFrom(
        log: List<LoggedEvent>,
        finished: Tracking?,
    ): SimulationResult {
        val coaching = log.filter { it.type == COACHING }
        return SimulationResult(
            inputDigest = "",
            fatigue =
                log.filter { it.type == FATIGUE }.map {
                    FatigueEvent(it.atMs, it.text("kind").orEmpty(), it.list("causes"), it.text("closed") == "true")
                },
            samples = emptyList(),
            events =
                log.filter { it.type == RUN_EVENT }.map {
                    ResultEvent(
                        it.atMs,
                        it.text("type").orEmpty(),
                        it.text("detail").orEmpty(),
                    )
                },
            coaching =
                coaching.filter { it.text("outcome") == REQUESTED }.map {
                    CoachingDecision(it.atMs, it.text("phraseKey").orEmpty(), it.text("source").orEmpty(), it.args())
                },
            voiceLogs =
                coaching.filter { it.text("outcome") == "SPOKEN" }.map {
                    SpokenLog(it.atMs, it.text("phraseKey").orEmpty(), it.text("text").orEmpty())
                },
            finished = finished?.let { NetworkJson.json.encodeToString(TrackingDto.serializer(), it.toDto()) },
        )
    }

    /**
     * [assertions]를 [result]로 판정한다. [judgedAtMs]보다 늦은 항목, 결과에 target이 없는 항목, equals 경로가 없는 항목은
     * 판정 불가다. 판정 불가는 실패로 세지 않는다.
     */
    fun judge(
        assertions: List<Assertion>,
        comparison: ComparisonMode,
        judgedAtMs: Long,
        result: JsonObject,
    ): ExecutionJudgement {
        if (comparison is ComparisonMode.Disabled) {
            return ExecutionJudgement(JudgementStatus.NOT_COMPARED, comparison, emptyList(), null, judgedAtMs)
        }
        if (assertions.isEmpty()) {
            return ExecutionJudgement(JudgementStatus.NO_ASSERTIONS, comparison, emptyList(), null, judgedAtMs)
        }
        val judged = assertions.map { it to item(it, judgedAtMs, result) }
        val items = judged.map { it.second }
        val status =
            when {
                items.any { it.result == ItemResult.FAIL } -> JudgementStatus.FAILED
                items.any { it.result == ItemResult.NOT_EVALUABLE } -> JudgementStatus.PARTIAL
                else -> JudgementStatus.PASSED
            }
        val first =
            judged
                .filter { it.second.result == ItemResult.FAIL }
                .minByOrNull { it.first.atMs }
                ?.let { (assertion, item) -> Mismatch(assertion.atMs, assertion.id, assertion.path, item.expected, item.actual) }
        return ExecutionJudgement(status, comparison, items, first, judgedAtMs)
    }

    private fun item(
        assertion: Assertion,
        judgedAtMs: Long,
        result: JsonObject,
    ): JudgedItem {
        val expected = assertion.value
        if (assertion.atMs > judgedAtMs) {
            return JudgedItem(assertion.id, ItemResult.NOT_EVALUABLE, expected, null, "실행이 가상 시각 ${clock(assertion.atMs)}까지 가지 않았다")
        }
        val root = result[AssertionEvaluator.targetKey(assertion.target)]
        if (root == null || root is JsonNull) {
            return JudgedItem(assertion.id, ItemResult.NOT_EVALUABLE, expected, null, "결과에 ${assertion.target.name.lowercase()}가 없다")
        }
        val outcome = AssertionEvaluator.evaluate(assertion, result)
        if (assertion.operator == AssertionOperator.EQUALS && outcome.actual == null) {
            return JudgedItem(assertion.id, ItemResult.NOT_EVALUABLE, expected, null, "${assertion.path} 값이 결과에 없다")
        }
        val actual =
            if (assertion.operator ==
                AssertionOperator.COUNT
            ) {
                JsonPrimitive(count(outcome.actual, assertion.atMs))
            } else {
                outcome.actual
            }
        return JudgedItem(assertion.id, if (outcome.passed) ItemResult.PASS else ItemResult.FAIL, expected, actual, outcome.message)
    }

    // AssertionEvaluator의 count와 같은 규칙: 원소가 가상 시각(정수)이거나 atMs가 있는 객체면 atMs 이하인 것만 센다.
    private fun count(
        actual: JsonElement?,
        atMs: Long,
    ): Int =
        (actual as? JsonArray)?.count { element ->
            val at =
                when (element) {
                    is JsonPrimitive -> if (element.isString) null else element.longOrNull
                    is JsonObject -> (element["atMs"] as? JsonPrimitive)?.longOrNull
                    else -> null
                }
            at == null || at <= atMs
        } ?: 0

    /** 웹 계약 8절 execution.judged·snapshot.judgement 형식. */
    fun toJson(judgement: ExecutionJudgement): JsonObject =
        JsonObject(
            mapOf(
                "status" to JsonPrimitive(judgement.status.name),
                "comparison" to toJson(judgement.comparison),
                "judgedAtVirtualMs" to JsonPrimitive(judgement.judgedAtMs),
                "items" to
                    JsonArray(
                        judgement.items.map {
                            JsonObject(
                                mapOf(
                                    "id" to JsonPrimitive(it.id),
                                    "result" to JsonPrimitive(it.result.name),
                                    "expected" to (it.expected ?: JsonNull),
                                    "actual" to (it.actual ?: JsonNull),
                                    "reason" to (it.reason?.let(::JsonPrimitive) ?: JsonNull),
                                ),
                            )
                        },
                    ),
                "firstMismatch" to (
                    judgement.firstMismatch?.let {
                        JsonObject(
                            mapOf(
                                "atMs" to JsonPrimitive(it.atMs),
                                "id" to JsonPrimitive(it.id),
                                "path" to JsonPrimitive(it.path),
                                "expected" to (it.expected ?: JsonNull),
                                "actual" to (it.actual ?: JsonNull),
                            ),
                        )
                    } ?: JsonNull
                ),
            ),
        )

    fun toJson(comparison: ComparisonMode): JsonObject =
        when (comparison) {
            ComparisonMode.Enabled -> {
                JsonObject(mapOf("enabled" to JsonPrimitive(true), "reasons" to JsonArray(emptyList())))
            }

            is ComparisonMode.Disabled -> {
                JsonObject(
                    mapOf(
                        "enabled" to JsonPrimitive(false),
                        "reasons" to
                            JsonArray(
                                comparison.reasons.map { reason ->
                                    when (reason) {
                                        is ComparisonReason.RunnerEdited -> {
                                            JsonObject(
                                                mapOf(
                                                    "code" to JsonPrimitive("RUNNER_EDITED"),
                                                    "fields" to JsonArray(reason.fields.map(::JsonPrimitive)),
                                                ),
                                            )
                                        }

                                        ComparisonReason.PreparedCourse -> {
                                            JsonObject(mapOf("code" to JsonPrimitive("PREPARED_COURSE")))
                                        }

                                        ComparisonReason.CurrentAccount -> {
                                            JsonObject(mapOf("code" to JsonPrimitive("CURRENT_ACCOUNT")))
                                        }
                                    }
                                },
                            ),
                    ),
                )
            }
        }

    private fun LoggedEvent.text(key: String): String? = (payload[key] as? JsonPrimitive)?.contentOrNull

    private fun LoggedEvent.list(key: String): List<String> = (payload[key] as? JsonArray)?.map { it.jsonPrimitive.content }.orEmpty()

    private fun LoggedEvent.args(): Map<String, String> =
        (payload["args"] as? JsonObject)
            ?.mapValues { (_, value) -> value.jsonPrimitive.content }
            ?.toSortedMap()
            .orEmpty()

    // 판정 이유는 앱과 웹이 그대로 보이므로 가상 시각을 화면과 같은 m:ss(1시간 넘으면 h:mm:ss)로 쓴다.
    private fun clock(atMs: Long): String {
        val total = atMs / 1_000
        val (h, m, s) = Triple(total / 3_600, total % 3_600 / 60, total % 60)

        fun two(value: Long) = value.toString().padStart(2, '0')
        return if (h > 0) "$h:${two(m)}:${two(s)}" else "$m:${two(s)}"
    }
}
