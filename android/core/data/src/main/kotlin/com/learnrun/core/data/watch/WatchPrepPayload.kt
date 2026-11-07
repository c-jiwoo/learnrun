package com.learnrun.core.data.watch

import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.PhonePosition
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.CheckInInput
import com.learnrun.core.domain.model.run.GoalSnapshot
import com.learnrun.core.domain.model.run.GoalSnapshotKind
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.RunStartSnapshot
import com.learnrun.core.domain.model.run.WeatherHour
import com.learnrun.core.domain.model.run.WeightSource
import com.learnrun.core.domain.model.stage.AssessmentConfiguration
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.port.StartRequest
import com.learnrun.core.domain.stage.model.RunSelection
import com.learnrun.core.domain.stage.model.RunSlotKind
import com.learnrun.core.domain.stage.model.StageSelection
import com.learnrun.core.domain.tracking.NoPolicyInput
import com.learnrun.core.domain.tracking.RunStartRequest
import com.learnrun.core.domain.watch.WatchPrepEnvelope
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

/** WATCH 준비값 전용 wire 매핑. 기록 업로드 DTO와 달리 아직 확정되지 않은 nullable 시작값도 보존한다. */
internal object WatchPrepPayload {
    fun encode(envelope: WatchPrepEnvelope): JsonObject {
        require(envelope.request.policyInput == NoPolicyInput) { "WATCH 준비는 별도 정책 입력을 받지 않는다" }
        val start = envelope.request.start
        return obj(
            "sentAt" to value(envelope.sentAt),
            "ownerId" to value(envelope.ownerId),
            "snapshot" to snapshot(envelope.snapshot),
            "start" to
                obj(
                    "runId" to value(start.runId),
                    "kind" to value(start.kind),
                    "goalSnapshot" to start.goalSnapshot?.let(::goalSnapshot),
                    "mode" to value(start.mode),
                    "phonePosition" to value(start.phonePosition),
                    "startedAt" to value(start.startedAt),
                    "startSnapshot" to start.startSnapshot?.let(::snapshot),
                    "preparedPlanVersion" to JsonPrimitive(start.preparedPlanVersion),
                    "selection" to
                        start.selection?.let {
                            obj(
                                "kind" to value(it.kind),
                                "lowerStage" to (it.stage as? StageSelection.Lower)?.stageNumber?.let(::JsonPrimitive),
                                // 홈에서 고른 도전 대상. 없으면 기존 payload처럼 현재 + 1이다.
                                "challengeTarget" to it.challengeTargetStage?.let(::JsonPrimitive),
                            )
                        },
                    "checkIn" to
                        start.checkIn?.let {
                            obj(
                                "pain" to JsonPrimitive(it.pain),
                                "painAreas" to JsonArray(it.painAreas.map(::JsonPrimitive)),
                                "fatigue" to JsonPrimitive(it.fatigue),
                                "recordedAt" to value(it.recordedAt),
                            )
                        },
                    "weather" to
                        JsonArray(
                            start.weather.map {
                                obj(
                                    "at" to value(it.at),
                                    "windSpeedMps" to JsonPrimitive(it.windSpeedMps),
                                    "windDirectionDegrees" to JsonPrimitive(it.windDirectionDegrees),
                                )
                            },
                        ),
                ),
        )
    }

    fun decode(
        payload: JsonObject,
        version: String,
    ): WatchPrepEnvelope {
        val start = payload.getValue("start").jsonObject
        return WatchPrepEnvelope(
            RunStartRequest(
                StartRequest(
                    runId = start.text("runId")?.let(::id),
                    kind = RunKind.valueOf(start.requiredText("kind")),
                    goalSnapshot = start.objectOrNull("goalSnapshot")?.let(::readGoalSnapshot),
                    mode = RunMode.valueOf(start.requiredText("mode")),
                    phonePosition = start.text("phonePosition")?.let(PhonePosition::valueOf),
                    startedAt = start.text("startedAt")?.let(Instant::parse),
                    startSnapshot = start.objectOrNull("startSnapshot")?.let(::readSnapshot),
                    preparedPlanVersion = start.getValue("preparedPlanVersion").jsonPrimitive.long,
                    selection =
                        start.objectOrNull("selection")?.let {
                            RunSelection(
                                RunSlotKind.valueOf(it.requiredText("kind")),
                                it.optional("lowerStage")?.int?.let(StageSelection::Lower) ?: StageSelection.Current,
                                it.optional("challengeTarget")?.int,
                            )
                        },
                    checkIn =
                        start.objectOrNull("checkIn")?.let {
                            CheckInInput(
                                it.getValue("pain").jsonPrimitive.boolean,
                                it.getValue("painAreas").jsonArray.map { area ->
                                    area.jsonPrimitive.content
                                },
                                it.getValue("fatigue").jsonPrimitive.int,
                                Instant.parse(it.requiredText("recordedAt")),
                            )
                        },
                    weather =
                        start.getValue("weather").jsonArray.map { element ->
                            val hour = element.jsonObject
                            WeatherHour(
                                Instant.parse(hour.requiredText("at")),
                                hour.getValue("windSpeedMps").jsonPrimitive.double,
                                hour.getValue("windDirectionDegrees").jsonPrimitive.double,
                            )
                        },
                ),
            ),
            readSnapshot(payload.getValue("snapshot").jsonObject),
            Instant.parse(payload.requiredText("sentAt")),
            version,
            payload.text("ownerId")?.let { Id(UUID.fromString(it)) },
        )
    }

    private fun snapshot(s: RunStartSnapshot) =
        obj(
            "runId" to value(s.runId),
            "journeyId" to value(s.journeyId),
            "journeyKind" to value(s.journeyKind),
            "stageRuleVersion" to value(s.stageRuleVersion),
            "axis" to value(s.axis),
            "targetDistanceMeters" to s.targetDistanceMeters?.let(::JsonPrimitive),
            "ladderId" to value(s.ladderId),
            "currentStageNumber" to s.currentStageNumber?.let(::JsonPrimitive),
            "selectedStageNumber" to s.selectedStageNumber?.let(::JsonPrimitive),
            "challengeStageNumber" to s.challengeStageNumber?.let(::JsonPrimitive),
            "challengeGoal" to s.challengeGoal?.let(::goal),
            "targetPace" to
                s.targetPace?.let {
                    obj("fastSecPerKm" to JsonPrimitive(it.fastSecPerKm), "slowSecPerKm" to JsonPrimitive(it.slowSecPerKm))
                },
            "zoneId" to value(s.zoneId),
            "localDate" to value(s.localDate),
            "belongingWeek" to value(s.belongingWeek),
            "weightKg" to JsonPrimitive(s.weightKg),
            "weightSource" to value(s.weightSource),
            "aiConsentId" to value(s.aiConsentId),
            "trainingConsentId" to value(s.trainingConsentId),
            "preparedGoalSnapshot" to s.preparedGoalSnapshot?.let(::goalSnapshot),
        )

    private fun readSnapshot(s: JsonObject) =
        RunStartSnapshot(
            runId = id(s.requiredText("runId")),
            journeyId = s.text("journeyId")?.let(::id),
            journeyKind = s.text("journeyKind")?.let(JourneyKind::valueOf),
            stageRuleVersion = s.text("stageRuleVersion"),
            axis = Axis.valueOf(s.requiredText("axis")),
            targetDistanceMeters = s.optional("targetDistanceMeters")?.double,
            ladderId = s.text("ladderId")?.let(::id),
            currentStageNumber = s.optional("currentStageNumber")?.int,
            selectedStageNumber = s.optional("selectedStageNumber")?.int,
            challengeStageNumber = s.optional("challengeStageNumber")?.int,
            challengeGoal = s.objectOrNull("challengeGoal")?.let(::readGoal),
            targetPace =
                s.objectOrNull("targetPace")?.let {
                    PaceRange(it.getValue("fastSecPerKm").jsonPrimitive.double, it.getValue("slowSecPerKm").jsonPrimitive.double)
                },
            zoneId = ZoneId.of(s.requiredText("zoneId")),
            localDate = LocalDate.parse(s.requiredText("localDate")),
            belongingWeek = LocalDate.parse(s.requiredText("belongingWeek")),
            weightKg = s.getValue("weightKg").jsonPrimitive.double,
            weightSource = WeightSource.valueOf(s.requiredText("weightSource")),
            aiConsentId = s.text("aiConsentId")?.let(::id),
            trainingConsentId = s.text("trainingConsentId")?.let(::id),
            preparedGoalSnapshot = s.objectOrNull("preparedGoalSnapshot")?.let(::readGoalSnapshot),
        )

    private fun goal(g: Goal) =
        obj(
            "axis" to value(g.axis),
            "durationMs" to g.durationMs?.let(::JsonPrimitive),
            "distanceMeters" to g.distanceMeters?.let(::JsonPrimitive),
            "targetTimeMs" to g.targetTimeMs?.let(::JsonPrimitive),
            "targetWeightKg" to g.targetWeightKg?.let(::JsonPrimitive),
            "periodWeeks" to g.periodWeeks?.let(::JsonPrimitive),
        )

    private fun readGoal(g: JsonObject) =
        Goal(
            Axis.valueOf(g.requiredText("axis")),
            g.optional("durationMs")?.long,
            g.optional("distanceMeters")?.double,
            g.optional("targetTimeMs")?.long,
            g.optional("targetWeightKg")?.double,
            g.optional("periodWeeks")?.int,
        )

    private fun goalSnapshot(g: GoalSnapshot) =
        obj(
            "kind" to value(g.kind),
            "goal" to g.goal?.let(::goal),
            "ladderId" to value(g.ladderId),
            "stageNumber" to g.stageNumber?.let(::JsonPrimitive),
            "assessmentConfiguration" to value(g.assessmentConfiguration),
            "safetyLimitMs" to g.safetyLimitMs?.let(::JsonPrimitive),
        )

    private fun readGoalSnapshot(g: JsonObject) =
        GoalSnapshot(
            GoalSnapshotKind.valueOf(g.requiredText("kind")),
            g.objectOrNull("goal")?.let(::readGoal),
            g.text("ladderId")?.let(::id),
            g.optional("stageNumber")?.int,
            g.text("assessmentConfiguration")?.let(AssessmentConfiguration::valueOf),
            g.optional("safetyLimitMs")?.long,
        )

    private fun obj(vararg fields: Pair<String, JsonElement?>) = JsonObject(fields.associate { it.first to (it.second ?: JsonNull) })

    private fun value(value: Any?): JsonElement = value?.let { JsonPrimitive(if (it is Enum<*>) it.name else it.toString()) } ?: JsonNull

    /** null이거나 없는 필드는 null, 있으면 타입 변환 전의 primitive다. 숫자·불리언·문자열 공용이다. */
    private fun JsonObject.optional(key: String) = get(key)?.takeUnless { it == JsonNull }?.jsonPrimitive

    private fun JsonObject.text(key: String) = optional(key)?.also { require(it.isString) }?.content

    private fun JsonObject.requiredText(key: String) = requireNotNull(text(key)) { "누락된 준비 필드: $key" }

    private fun JsonObject.objectOrNull(key: String) = get(key)?.takeUnless { it == JsonNull }?.jsonObject

    private fun id(value: String) = Id(UUID.fromString(value))
}
