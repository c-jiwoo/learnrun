package com.learnrun.core.domain.coach

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestFactory
import java.io.File

/**
 * S15P31E104-280: 서버 CoachRuleCheck와 같은 공용 사례(shared/coach/coach-phrase-cases.json)로 앱 검사기가 같은 판정을 내는지 본다.
 * 서버 AI 피드백 검사와 같은 범위(이름·해요체·금지 표현)만 보도록 숫자 예외·음성 규칙이 없는 NOTIFICATION 채널로 검사한다.
 */
class CoachPhraseCasesParityTest {
    private val rules = CoachRulesParser.parse(locate("shared/coach/coach-rules.json").readText())
    private val cases = Json.parseToJsonElement(locate("shared/coach/coach-phrase-cases.json").readText()).jsonObject
    private val checker = DefaultCoachPhraseRuleChecker()

    @Test
    fun `사례 파일은 지금 코치 규칙 버전으로 만들었다`() {
        assertEquals(rules.version, cases.getValue("rulesVersion").jsonPrimitive.content)
    }

    @TestFactory
    fun `공용 사례마다 기대한 위반 종류를 모두 낸다`(): List<DynamicTest> =
        cases.getValue("cases").jsonArray.map { element ->
            val case = element as JsonObject
            val text = case.getValue("text").jsonPrimitive.content
            val expected = case.getValue("expected").jsonArray.map { it.jsonPrimitive.content }
            val name = case.getValue("note").jsonPrimitive.content + " | " + text.replace("\t", "\\t").replace("\n", "\\n")
            val forbidden = case["forbiddenExpression"]?.jsonPrimitive?.content
            DynamicTest.dynamicTest(name) {
                val violations = checker.check(text, CoachChannel.NOTIFICATION, rules)
                assertEquals(expected, violations.map { it.type.name }.distinct())
                val forbiddenDetails =
                    violations
                        .filter { it.type == RuleViolationType.FORBIDDEN_EXPRESSION }
                        .map { it.detail }
                assertEquals(listOfNotNull(forbidden).map { "금지 표현 '$it'" }, forbiddenDetails)
            }
        }

    @Test
    fun `규칙의 금지 표현마다 그 표현에 걸리는 사례가 있다`() {
        val covered =
            cases
                .getValue("cases")
                .jsonArray
                .mapNotNull { (it as JsonObject)["forbiddenExpression"]?.jsonPrimitive?.content }
                .toSet()
        assertEquals(emptyList<String>(), rules.forbiddenExpressions.filterNot { it in covered })
    }

    private fun locate(path: String): File =
        generateSequence(File(System.getProperty("user.dir")).absoluteFile) { it.parentFile }
            .map { File(it, path) }
            .firstOrNull { it.isFile }
            ?: error("$path 파일을 찾을 수 없다(user.dir=${System.getProperty("user.dir")})")
}
