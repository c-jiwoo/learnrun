package com.learnrun.core.domain.stage

import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Experience
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.UserProfile
import com.learnrun.core.domain.model.stage.StageState
import com.learnrun.core.domain.stage.model.LadderBasis
import com.learnrun.core.domain.stage.model.LadderSource
import com.learnrun.core.domain.stage.model.ResolvedRunTarget
import com.learnrun.core.domain.stage.model.RunSelection
import com.learnrun.core.domain.stage.model.RunSlotKind
import com.learnrun.core.domain.stage.model.StageSelection
import com.learnrun.core.fixtures.fake.FixedClock
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.jupiter.api.Assertions.assertAll
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.TestFactory
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

/** T047: T049 구현 전에 공개 선택 계약과 공유 수치·페이스 기대값을 고정한다. */
class SelectionPolicyLowerStageTest {
    private val calculator = LadderCalculator()
    private val policy = SelectionPolicy(calculator)
    private val goldenFile = GoldenCases.load()
    private val now = Instant.parse("2026-10-19T00:00:00Z")
    private val clock = FixedClock(now, ZoneId.of("Asia/Seoul"))
    private val userId = Id(UUID(0, 1))
    private val measurementId = Id(UUID(0, 2))

    @TestFactory
    fun `공유 선택 케이스는 낮은 단계 범위 기본 선택 목표와 도전 전환을 검증한다`(): List<DynamicTest> {
        val cases = goldenFile.cases.filter { it.inputEvents.first() is GoldenInputEvent.SelectionState }
        assertTrue(cases.isNotEmpty(), "T047 선택 golden case가 필요하다")
        return cases.flatMap { case ->
            case.inputEvents.drop(1).mapIndexed { index, event ->
                DynamicTest.dynamicTest("${case.id}[$index]: $event (${case.fr.joinToString()})") {
                    val input = (case.inputEvents.first() as GoldenInputEvent.SelectionState).input
                    val firstGoal = GoldenCases.parseGoal(input.getValue("firstGoal").jsonObject)
                    val firstStage = input.getValue("firstStageNumber").jsonPrimitive.int
                    val ladder =
                        calculator.create(
                            source = if (firstStage == 1) LadderSource.FIRST_ASSESSMENT else LadderSource.REASSESSMENT,
                            axis = firstGoal.axis,
                            targetDistanceMeters = if (firstGoal.axis == Axis.RECORD) firstGoal.distanceMeters else null,
                            firstGoal = firstGoal,
                            firstPace = GoldenCases.parsePace(input.getValue("firstPace").jsonObject),
                            firstStageNumber = firstStage,
                            basis = LadderBasis(userId, ladderReservationId = Id(UUID(0, 3)), basisMeasurementId = measurementId),
                            clock = clock,
                        )
                    val current = input.getValue("currentStage").jsonPrimitive.int
                    val step = requireNotNull(calculator.stepAt(ladder, current))
                    val state =
                        StageState(
                            userId = userId,
                            currentStageNumber = current,
                            reachedAt = now,
                            axis = ladder.axis,
                            maintenanceGoal = step.maintenanceGoal,
                            challengeGoal = step.challengeGoal,
                            targetPace = step.paceRange,
                            ladderId = ladder.id,
                            firstStageNumber = firstStage,
                            firstStageGoal = ladder.firstStageGoal,
                            assessmentId = measurementId,
                            weeklyCompletedRuns = 0,
                            belongingWeek = LocalDate.of(2026, 10, 19),
                        )
                    val profile =
                        UserProfile.initial(userId).copy(
                            experience = Experience.CURRENT,
                            continuousRunAnswerMinutes = 20,
                            axis = ladder.axis,
                            goal = firstGoal,
                            targetDistanceMeters = ladder.targetDistanceMeters,
                            weeklyFrequency = 3,
                        )
                    val beforeState = state.copy()
                    val beforeLadder = ladder.copy()
                    val beforeProfile = profile.copy()
                    val selection =
                        if (event is GoldenInputEvent.ResolveSelection) {
                            val lower = event.input["lowerStage"]?.jsonPrimitive?.int
                            // 앞선 Lower 의도에서 종류만 바꾼다. 정책이 도전 대상을 Current로 해석해야 한다.
                            RunSelection(
                                RunSlotKind.MAINTENANCE,
                                lower?.let { StageSelection.Lower(it) } ?: StageSelection.Current,
                                event.input["challengeTarget"]?.jsonPrimitive?.int,
                            ).copy(
                                kind =
                                    RunSlotKind.valueOf(
                                        event.input
                                            .getValue("kind")
                                            .jsonPrimitive.content,
                                    ),
                            )
                        } else {
                            RunSelection(RunSlotKind.MAINTENANCE)
                        }
                    val beforeSelection = selection.copy()
                    val result = policy.resolve(state, ladder, selection, profile)
                    val actual =
                        when (event) {
                            GoldenInputEvent.SelectionOptions -> {
                                // 범위를 직접 만드는 대신 경계 바깥까지 공개 resolve를 호출해 허용 목록을 읽는다.
                                val selectable =
                                    (firstStage - 1..current + 1).mapNotNull { number ->
                                        val intent = if (number == current) StageSelection.Current else StageSelection.Lower(number)
                                        val resolved = policy.resolve(state, ladder, RunSelection(RunSlotKind.MAINTENANCE, intent), profile)
                                        if (resolved is DomainResult.Success) resolved.value.selectedStageNumber else null
                                    }
                                buildJsonObject {
                                    put("selectableStages", JsonArray(selectable.map { JsonPrimitive(it) }))
                                    put("defaultStage", if (selection.stage == StageSelection.Current) "Current" else "Lower")
                                    put("defaultTarget", result.toJson())
                                    put("maxStageNumber", ladder.maxStageNumber)
                                }
                            }

                            is GoldenInputEvent.ResolveSelection -> {
                                result.toJson()
                            }

                            else -> {
                                error("선택 검증 이벤트가 아니다: $event")
                            }
                        }

                    assertAll(
                        { GoldenCases.assertExpected(case.expected.getValue("selections").jsonArray[index], actual, "${case.id}[$index]") },
                        { assertEquals(goldenFile.ruleVersion, ladder.ruleVersion) },
                        { assertEquals(beforeState, state, "선택은 현재 단계와 주간 진도를 바꾸지 않는다") },
                        { assertEquals(beforeLadder, ladder) },
                        { assertEquals(beforeProfile, profile) },
                        { assertEquals(beforeSelection, selection, "도전 정규화는 전달된 선택을 변형하지 않는다") },
                        {
                            if (result is DomainResult.Success) {
                                val target = result.value
                                val targetStep =
                                    requireNotNull(
                                        calculator.stepAt(
                                            ladder,
                                            target.challengeStageNumber ?: target.selectedStageNumber,
                                        ),
                                    )
                                assertEquals(targetStep.maintenanceGoal, target.goal)
                                assertEquals(targetStep.paceRange, target.paceRange)
                                assertEquals(ladder.id, target.ladderId)
                            }
                        },
                        {
                            // 낮은 단계를 해석한 뒤 새 선택을 만들면 이전 난이도를 이어 쓰지 않는다.
                            val next = RunSelection(RunSlotKind.MAINTENANCE)
                            assertEquals(StageSelection.Current, next.stage)
                            val expectedCurrent =
                                ResolvedRunTarget(
                                    kind = RunSlotKind.MAINTENANCE,
                                    axis = ladder.axis,
                                    targetDistanceMeters = ladder.targetDistanceMeters,
                                    ladderId = ladder.id,
                                    currentStageNumber = current,
                                    selectedStageNumber = current,
                                    challengeStageNumber = null,
                                    challengeGoal = null,
                                    goal = step.maintenanceGoal,
                                    paceRange = step.paceRange,
                                    intervalStyle = null,
                                )
                            assertEquals(DomainResult.Success(expectedCurrent), policy.resolve(state, ladder, next, profile))
                        },
                    )
                }
            }
        }
    }
}

private fun DomainResult<ResolvedRunTarget>.toJson(): JsonObject =
    when (this) {
        is DomainResult.Failure -> {
            buildJsonObject {
                put("error", (error as? DomainError.Validation)?.code ?: error.javaClass.simpleName)
            }
        }

        is DomainResult.Success -> {
            buildJsonObject {
                put("kind", value.kind.name)
                put("axis", value.axis.name)
                put("targetDistanceMeters", value.targetDistanceMeters?.let { JsonPrimitive(it) } ?: JsonNull)
                put("currentStageNumber", value.currentStageNumber)
                put("selectedStageNumber", value.selectedStageNumber)
                put("challengeStageNumber", value.challengeStageNumber?.let { JsonPrimitive(it) } ?: JsonNull)
                put("challengeGoal", value.challengeGoal?.selectionJson() ?: JsonNull)
                put("goal", value.goal.selectionJson())
                put("paceRange", value.paceRange.selectionJson())
                put("intervalStyle", value.intervalStyle?.let { JsonPrimitive(it.name) } ?: JsonNull)
            }
        }
    }

private fun Goal.selectionJson(): JsonObject =
    buildJsonObject {
        put("axis", axis.name)
        put("durationMs", durationMs?.let { JsonPrimitive(it) } ?: JsonNull)
        put("distanceMeters", distanceMeters?.let { JsonPrimitive(it) } ?: JsonNull)
        put("targetTimeMs", targetTimeMs?.let { JsonPrimitive(it) } ?: JsonNull)
    }

private fun PaceRange.selectionJson(): JsonObject =
    buildJsonObject {
        put("fastSecPerKm", fastSecPerKm)
        put("slowSecPerKm", slowSecPerKm)
    }
