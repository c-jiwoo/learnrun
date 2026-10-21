package com.learnrun.core.domain.onboarding

import com.learnrun.core.domain.model.Axis
import com.learnrun.core.fixtures.onboarding.GoalInputCase
import com.learnrun.core.fixtures.onboarding.OnboardingFixtures
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.io.File
import java.lang.reflect.Modifier

/** 서버 GoalInputPolicyTest가 읽는 공용 표(shared/onboarding/goal-input-cases.json)와 앱 표·코드 목록이 같은지 본다(SC-004). */
class GoalInputCasesParityTest {
    // 테스트는 android/core/domain에서 돈다.
    private val shared = File("../../../shared/onboarding/goal-input-cases.json")

    @Test
    fun `앱 goalInputCases와 공용 JSON 표가 같다`() {
        val fromJson =
            Json
                .parseToJsonElement(shared.readText())
                .jsonObject
                .getValue("cases")
                .jsonArray
                .map { it.jsonObject.toCase() }

        assertEquals(OnboardingFixtures.goalInputCases, fromJson)
    }

    // T084. 서버 GoalInputParityTest도 같은 codes와 서버 상수를 비교하므로 둘 다 통과하면 앱·서버 코드 목록이 같다.
    @Test
    fun `앱 GoalValidationCode 상수 목록이 공용 JSON codes와 같다`() {
        val codes =
            Json
                .parseToJsonElement(shared.readText())
                .jsonObject
                .getValue("codes")
                .jsonArray
                .map { it.jsonPrimitive.content }
                .toSortedSet()
        val appCodes =
            GoalValidationCode::class.java.declaredFields
                .filter { Modifier.isStatic(it.modifiers) && it.type == String::class.java }
                .map { it.get(null) as String }
                .toSortedSet()

        assertEquals(codes, appCodes)
    }

    private fun JsonObject.toCase(): GoalInputCase {
        val input = getValue("input").jsonObject
        return GoalInputCase(
            name = getValue("name").jsonPrimitive.content,
            axis = Axis.valueOf(getValue("axis").jsonPrimitive.content),
            input =
                GoalInput(
                    durationMs = input["durationMs"]?.jsonPrimitive?.long,
                    distanceMeters = input["distanceMeters"]?.jsonPrimitive?.doubleOrNull,
                    targetTimeMs = input["targetTimeMs"]?.jsonPrimitive?.long,
                    targetWeightKg = input["targetWeightKg"]?.jsonPrimitive?.doubleOrNull,
                    periodWeeks = input["periodWeeks"]?.jsonPrimitive?.int,
                ),
            currentWeightKg = getValue("currentWeightKg").jsonPrimitive.doubleOrNull,
            expected =
                getValue("expected").jsonArray.map {
                    val violation = it.jsonObject
                    GoalViolation(violation.getValue("code").jsonPrimitive.content, violation.getValue("field").jsonPrimitive.content)
                },
        )
    }
}
