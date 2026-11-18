package com.learnrun.core.domain.stage

import com.learnrun.core.domain.model.UserProfile
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.TestFactory

/** 004 T013: T014 구현 전에 FR-002의 기본 배치와 완료 수 기준 다음 회차를 고정한다. */
class WeeklyPlannerTest {
    private val planner = WeeklyPlanner()
    private val goldenFile = GoldenCases.load()

    @TestFactory
    fun `주 1에서 7회 기본 배치와 추가 회차가 공유 golden case와 일치한다`(): List<DynamicTest> {
        val cases = goldenFile.cases.filter { it.inputEvents.first() is GoldenInputEvent.PlanWeek }
        val frequencies = cases.map { (it.inputEvents.first() as GoldenInputEvent.PlanWeek).weeklyFrequency }
        assertEquals(UserProfile.WEEKLY_FREQUENCY.toSet(), frequencies.toSet(), "주 1~7회 golden case가 모두 필요하다")

        return cases.map { case ->
            DynamicTest.dynamicTest("${case.id}: ${case.description}") {
                val input = case.inputEvents.first() as GoldenInputEvent.PlanWeek
                val nextRuns = case.inputEvents.filterIsInstance<GoldenInputEvent.NextRun>()
                assertTrue(
                    nextRuns.map { it.completedRuns }.containsAll((0..input.weeklyFrequency + 2).toList()),
                    "${case.id}: 첫 회차부터 마지막 기본 회차와 추가 세 회차까지 필요하다",
                )

                val slotKinds = planner.slotKinds(weeklyFrequency = input.weeklyFrequency)
                val actual =
                    buildJsonObject {
                        put("slotKinds", JsonArray(slotKinds.map { JsonPrimitive(it.name) }))
                        put(
                            "nextRuns",
                            JsonArray(
                                nextRuns.map { event ->
                                    buildJsonObject {
                                        put("nextSlotIndex", planner.nextSlotIndex(completedRuns = event.completedRuns))
                                        put(
                                            "defaultKind",
                                            planner
                                                .nextDefaultKind(
                                                    weeklyFrequency = input.weeklyFrequency,
                                                    completedRuns = event.completedRuns,
                                                ).name,
                                        )
                                    }
                                },
                            ),
                        )
                    }

                GoldenCases.assertExpected(case.expected, actual, "${case.id} (${case.fr.joinToString()})")
            }
        }
    }
}
