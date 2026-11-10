package com.learnrun.app.simulator

import com.learnrun.app.simulator.storage.StageLadderJson
import com.learnrun.core.data.network.NetworkJson
import com.learnrun.core.data.network.dto.GoalDto
import com.learnrun.core.data.network.dto.toDomain
import com.learnrun.core.data.network.dto.toDto
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.stage.JourneyLadderInput
import com.learnrun.core.domain.stage.LadderCalculator
import com.learnrun.core.domain.stage.model.StageLadder
import com.learnrun.core.simulator.scenario.OutcomeScaling
import com.learnrun.core.simulator.scenario.Scenario
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

/**
 * 늘리기 여정 계정(고정 30분, 1단계 3,590m, 범위 8:06.4~8:36.4/km, 최종 목표 없이 30단계). 실기기 테스트 계정과 같은 모양이다.
 * 결과별 시나리오의 initialData를 이 계정의 1단계 기록 유지로 바꾸고, 지금 계정 상태처럼 1단계 목표·범위에 outcome을 적용한다.
 */
class ExtendAccount private constructor(
    val scenario: Scenario,
    private val ladder: StageLadder,
) {
    private val calculator = LadderCalculator()

    /** [n]단계 목표 거리(m). */
    fun stageDistance(n: Int): Double = calculator.stepAt(ladder, n)!!.maintenanceGoal.distanceMeters!!

    /** 고정 시간 안 거리 [meters]로 닿는 가장 높은 단계. */
    fun highestStageWithin(meters: Double): Int =
        (ladder.maxStageNumber downTo 1).first { calculator.stepAt(ladder, it)!!.maintenanceGoal.distanceMeters!! <= meters }

    companion object {
        private const val FIXED_MS = 1_800_000L
        private val range = PaceRange(486.4, 516.4)

        private fun goal(goal: Goal): JsonElement = NetworkJson.json.encodeToJsonElement(GoalDto.serializer(), goal.toDto())

        private fun JsonObject.with(vararg entries: Pair<String, JsonElement>) = JsonObject(this + entries)

        fun scenario(source: Scenario): ExtendAccount {
            val calculator = LadderCalculator()
            val first = Goal(Axis.DURATION, durationMs = FIXED_MS, distanceMeters = 3_590.0)
            val plan = calculator.create(JourneyLadderInput(JourneyKind.EXTEND, Axis.DURATION, FIXED_MS, null, first, null, range))
            val data = source.initialData
            val stage = data.getValue("stage").jsonObject
            val ladderJson =
                (stage.getValue("ladders") as JsonArray).single().jsonObject.with(
                    "kind" to JsonPrimitive("EXTEND"),
                    "fixedDurationMs" to JsonPrimitive(FIXED_MS),
                    "firstStageGoal" to goal(first),
                    "firstPaceRange" to
                        NetworkJson.json.encodeToJsonElement(
                            com.learnrun.core.data.network.dto.PaceRangeDto
                                .serializer(),
                            range.toDto(),
                        ),
                    "journeyGoal" to goal(plan.journeyGoal),
                    "maxStageNumber" to JsonPrimitive(plan.maxStageNumber),
                    "startVdot" to JsonPrimitive(plan.startVdot!!),
                    "firstGap" to JsonPrimitive(plan.firstGap),
                )
            val userId = SimulationHarness.USER_ID
            val ladder = (StageLadderJson.decode(ladderJson, userId, source.clock.startedAt.toInstant()) as DomainResult.Success).value
            val step1 = calculator.stepAt(ladder, 1)!!
            val step2 = calculator.stepAt(ladder, 2)!!
            val rangeJson =
                NetworkJson.json.encodeToJsonElement(
                    com.learnrun.core.data.network.dto.PaceRangeDto
                        .serializer(),
                    step1.paceRange.toDto(),
                )
            val foundation = stage.getValue("foundation").jsonObject
            val state =
                foundation.getValue("stage").jsonObject.with(
                    "currentStageNumber" to JsonPrimitive(1),
                    "maintenanceGoal" to goal(step1.maintenanceGoal),
                    "challengeGoal" to goal(step2.maintenanceGoal),
                    "targetPace" to rangeJson,
                    "firstStageGoal" to goal(first),
                    "journeyKind" to JsonPrimitive("EXTEND"),
                )
            val journey =
                (foundation.getValue("journeys") as JsonArray).single().jsonObject.with(
                    "kind" to JsonPrimitive("EXTEND"),
                    "fixedGoal" to goal(Goal(Axis.DURATION, durationMs = FIXED_MS)),
                    "finalGoal" to goal(plan.journeyGoal),
                    "stageCount" to JsonPrimitive(plan.maxStageNumber),
                )
            val condition = data.getValue("startCondition").jsonObject
            val start =
                condition.getValue("start").jsonObject.let { s ->
                    s.with(
                        "goalSnapshot" to
                            s.getValue("goalSnapshot").jsonObject.with(
                                "goal" to goal(step1.maintenanceGoal),
                                "stageNumber" to JsonPrimitive(1),
                            ),
                        "currentStageNumber" to JsonPrimitive(1),
                        "selectedStageNumber" to JsonPrimitive(1),
                        "challengeStageNumber" to JsonNull,
                        "challengeGoal" to JsonNull,
                        "targetPace" to rangeJson,
                        "journeyKind" to JsonPrimitive("EXTEND"),
                    )
                }
            val initialData =
                data.with(
                    "stage" to
                        JsonObject(
                            mapOf(
                                "foundation" to foundation.with("stage" to state, "journeys" to JsonArray(listOf(journey))),
                                "ladders" to JsonArray(listOf(ladderJson)),
                            ),
                        ),
                    "startCondition" to condition.with("start" to start),
                )
            val check =
                NetworkJson.json
                    .decodeFromJsonElement(
                        com.learnrun.core.data.network.dto.FoundationStateDto
                            .serializer(),
                        initialData.getValue("stage").jsonObject.getValue("foundation"),
                    )
            val decoded = check.toDomain(userId)
            check(decoded is DomainResult.Success) { "늘리기 여정 계정 상태를 읽지 못했다: $decoded" }
            val applied = OutcomeScaling.apply(source, step1.maintenanceGoal, step1.paceRange)!!.scenario
            return ExtendAccount(applied.copy(initialData = initialData), ladder)
        }
    }
}
