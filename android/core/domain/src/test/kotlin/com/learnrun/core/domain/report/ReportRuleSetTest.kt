package com.learnrun.core.domain.report

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.double
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.io.File

// T008: shared/rules/report-rules.json 값이 생성 객체를 거쳐 ReportRuleSet 기본값에 그대로 들어가는지 본다(research 13절).
class ReportRuleSetTest {
    private val json: Map<String, JsonPrimitive> =
        flatten("", Json.parseToJsonElement(File("../../../shared/rules/report-rules.json").readText()))

    private val rules = ReportRuleSet.Default

    // 키 이름은 research 13절·JSON 키와 같다. 중첩 키는 점으로 잇는다.
    private val actual: Map<String, Any> =
        mapOf(
            "version" to rules.version,
            "passRatio" to rules.passRatio,
            "judgeStartExcludeMs" to rules.judgeStartExcludeMs,
            "judgeSmoothingWindows" to rules.judgeSmoothingWindows,
            "judgeSlowToleranceSecPerKm" to rules.judgeSlowToleranceSecPerKm,
            "collapseWindows" to rules.collapseWindows,
            "collapseMarginSecPerKm" to rules.collapseMarginSecPerKm,
            "fastHintMarginSecPerKm" to rules.fastHintMarginSecPerKm,
            "recordChallengeRequiresTargetTime" to rules.recordChallengeRequiresTargetTime,
            "largeVariationCv" to rules.largeVariationCv,
            "variationBands.evenBelowCv" to rules.variationBands.evenBelowCv,
            "variationBands.unevenFromCv" to rules.variationBands.unevenFromCv,
            "challengeRecommendRatio" to rules.challengeRecommendRatio,
            "suppressRpeMin" to rules.suppressRpeMin,
            "suppressCheckInFatigueMin" to rules.suppressCheckInFatigueMin,
            "minDistanceMeters" to rules.minDistanceMeters,
            "minMovingMs" to rules.minMovingMs,
            "paceSmoothingMs" to rules.paceSmoothingMs,
            "chartMaxPoints" to rules.chartMaxPoints,
            "defaultWeightKg" to rules.defaultWeightKg,
            "outOfRangeFixRatio" to rules.outOfRangeFixRatio,
            "demTimeoutMs" to rules.demTimeoutMs,
            "demSampleSpacingMeters" to rules.demSampleSpacingMeters,
            "demMaxPoints" to rules.demMaxPoints,
            "metVersion" to rules.metVersion,
            "cardSizePx.width" to rules.cardSizePx.width,
            "cardSizePx.height" to rules.cardSizePx.height,
        )

    @Test
    fun `JSON 키와 ReportRuleSet 필드가 하나도 빠지거나 남지 않는다`() {
        assertEquals(json.keys.sorted(), actual.keys.sorted())
    }

    @Test
    fun `JSON 값이 ReportRuleSet 기본값에 그대로 들어간다`() {
        json.forEach { (key, primitive) ->
            when (val value = actual.getValue(key)) {
                is Boolean -> assertEquals(primitive.boolean, value, key)
                is String -> assertEquals(primitive.content, value, key)
                is Number -> assertEquals(primitive.double, value.toDouble(), key)
                else -> error("$key 타입을 모른다: $value")
            }
        }
    }

    @Test
    fun `버전은 report-1_2_0이다`() {
        assertEquals("report-1.2.0", ReportRuleSet.Default.version)
        assertEquals("report-1.2.0", ReportRuleSet.VERSION)
    }

    @Test
    fun `기본 인스턴스는 인자 없이 만든 값과 같다`() {
        assertEquals(ReportRuleSet(), ReportRuleSet.Default)
    }

    @Test
    fun `판정 엔진 규칙과 짧은 기록 기준은 ReportRuleSet 값으로 만든다`() {
        assertEquals(ReportRules(), ReportRules.from(ReportRuleSet.Default))
        assertEquals(ShortRunRules(), ShortRunRules.DEFAULT)
        assertEquals(ShortRunRules.DEFAULT, ReportRules().shortRunRules())

        val changed = ReportRuleSet(version = "report-9.9.9", passRatio = 0.8, minDistanceMeters = 1_000, minMovingMs = 60_000)
        val rules = ReportRules.from(changed)
        assertEquals("report-9.9.9", rules.version)
        assertEquals(0.8, rules.passRatio)
        assertEquals(180_000L, rules.judgementWindow.startExcludeMs)
        assertEquals(5.0, rules.judgementWindow.slowToleranceSecPerKm)
        assertEquals(30.0, rules.judgementWindow.collapseMarginSecPerKm)
        assertEquals(ShortRunRules(1_000.0, 60_000), ShortRunRules.from(changed))
        assertEquals(ShortRunRules.from(changed), rules.shortRunRules())
    }

    private fun flatten(
        prefix: String,
        element: JsonElement,
    ): Map<String, JsonPrimitive> =
        when (element) {
            is JsonObject -> {
                element.entries
                    .flatMap { (k, v) -> flatten(if (prefix.isEmpty()) k else "$prefix.$k", v).entries }
                    .associate { it.toPair() }
            }

            is JsonPrimitive -> {
                mapOf(prefix to element)
            }

            else -> {
                error("$prefix 는 배열을 쓰지 않는다")
            }
        }
}
