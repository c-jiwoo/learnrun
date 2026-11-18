package com.learnrun.core.domain.fatigue

import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.common.errorOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource
import java.io.File
import java.lang.reflect.Modifier

class FatigueRuleSetTest {
    private val json: JsonObject = Json.parseToJsonElement(File("../../../shared/rules/fatigue-rules.json").readText()).jsonObject

    @Test
    fun `기본 세트는 shared 원본 JSON 값과 같다`() {
        val rules = FatigueRuleSet.DEFAULT
        assertEquals(json.getValue("version").jsonPrimitive.content, rules.version)
        val fields =
            FatigueRuleSet::class.java.declaredFields
                .filterNot { Modifier.isStatic(it.modifiers) }
                .onEach { it.isAccessible = true }
                .associateBy { it.name }
        val keys = json.keys - "version"
        assertEquals(keys, fields.keys - "version", "JSON 키와 FatigueRuleSet 필드가 같아야 한다")
        keys.forEach { key ->
            val actual = (fields.getValue(key).get(rules) as Number).toDouble()
            assertEquals(json.getValue(key).jsonPrimitive.double, actual, 1e-9, key)
        }
    }

    @Test
    fun `기본 세트는 스키마 검사를 통과한다`() {
        assertTrue(FatigueRuleSet.DEFAULT.validate() is DomainResult.Success)
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidSets")
    fun `범위를 벗어난 값은 해당 필드로 거절한다`(
        field: String,
        rules: FatigueRuleSet,
    ) {
        val error = rules.validate().errorOrNull() as DomainError.Validation
        assertEquals(field, error.field)
    }

    @Test
    fun `version 형식이 아니면 INVALID_FORMAT이다`() {
        val error =
            FatigueRuleSet.DEFAULT
                .copy(version = "fatigue-1")
                .validate()
                .errorOrNull() as DomainError.Validation
        assertEquals(ValidationCodes.INVALID_FORMAT, error.code)
    }

    companion object {
        private val base = FatigueRuleSet.DEFAULT

        @JvmStatic
        fun invalidSets() =
            listOf(
                arrayOf("persistMs", base.copy(persistMs = 0)),
                arrayOf("hrLimitDefaultBpm", base.copy(hrLimitDefaultBpm = 0)),
                arrayOf("cadenceDropRatio", base.copy(cadenceDropRatio = 1.0)),
                arrayOf("hrUntrustedShare", base.copy(hrUntrustedShare = 0.0)),
                arrayOf("instabilityRangeMultiplier", base.copy(instabilityRangeMultiplier = 1.0)),
                arrayOf("noGapPersistMultiplier", base.copy(noGapPersistMultiplier = 1)),
                arrayOf("instabilityBaselineFloorSecPerKm", base.copy(instabilityBaselineFloorSecPerKm = -5.0)),
            )
    }
}
