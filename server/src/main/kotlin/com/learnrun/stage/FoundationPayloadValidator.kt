package com.learnrun.stage

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.databind.node.IntNode
import com.fasterxml.jackson.databind.node.TextNode
import com.learnrun.shared.error.ValidationException
import com.learnrun.shared.model.Axis
import com.learnrun.shared.model.Goal
import com.learnrun.shared.model.PaceRange
import org.springframework.stereotype.Component
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId

/**
 * 상태와 무관한 형식 검사(400). OpenAPI schema의 범위·형식과 data-model의 값 규칙을 본다.
 * 통과하면 GoalChange 값을 field에 맞는 타입으로 정규화한 mutation을 돌려준다.
 */
@Component
class FoundationPayloadValidator(
    private val objectMapper: ObjectMapper,
) {
    fun validate(mutation: FoundationMutation): FoundationMutation {
        val issues = mutableListOf<String>()
        if (mutation.baseRevision < 0) issues += "baseRevision must be >= 0"
        mutation.stage?.let { checkStage("stage", it, issues) }
        val goalChanges =
            mutation.goalChanges.mapIndexed { i, change -> checkGoalChange("goalChanges[$i]", change, issues) }
        mutation.measurements.forEachIndexed { i, m -> checkMeasurement("measurements[$i]", m, issues) }
        mutation.ladderReservations.forEachIndexed { i, r -> checkReservation("ladderReservations[$i]", r, issues) }
        mutation.ladderHistory.forEachIndexed { i, h -> checkHistory("ladderHistory[$i]", h, issues) }
        checkUniqueIds("goalChanges", mutation.goalChanges.map { it.id }, issues)
        checkUniqueIds("measurements", mutation.measurements.map { it.id }, issues)
        checkUniqueIds("ladderReservations", mutation.ladderReservations.map { it.id }, issues)
        checkUniqueIds("ladderHistory", mutation.ladderHistory.map { it.id }, issues)
        if (issues.isNotEmpty()) {
            throw ValidationException("기반 상태 값이 계약 규칙과 맞지 않아요.", mapOf("violations" to issues))
        }
        return mutation.copy(goalChanges = goalChanges)
    }

    private fun checkStage(
        path: String,
        s: StageState,
        issues: MutableList<String>,
    ) {
        if (s.currentStageNumber < 1) issues += "$path.currentStageNumber must be >= 1"
        if (s.firstStageNumber < 1) issues += "$path.firstStageNumber must be >= 1"
        if (s.weeklyCompletedRuns < 0) issues += "$path.weeklyCompletedRuns must be >= 0"
        checkMonday("$path.belongingWeek", s.belongingWeek, issues)
        checkGoal("$path.maintenanceGoal", s.maintenanceGoal, issues)
        s.challengeGoal?.let { checkGoal("$path.challengeGoal", it, issues) }
        checkGoal("$path.firstStageGoal", s.firstStageGoal, issues)
        checkPace("$path.targetPace", s.targetPace, issues)
        if (s.maintenanceGoal.axis != s.axis) issues += "$path.maintenanceGoal.axis must equal axis"
        if (s.challengeGoal != null && s.challengeGoal.axis != s.axis) issues += "$path.challengeGoal.axis must equal axis"
    }

    private fun checkGoalChange(
        path: String,
        c: GoalChange,
        issues: MutableList<String>,
    ): GoalChange {
        if (runCatching { ZoneId.of(c.zoneId) }.isFailure) issues += "$path.zoneId must be an IANA zone id"
        checkMonday("$path.effectiveOn", c.effectiveOn, issues)
        val previous = normalizeValue("$path.previousValue", c.field, c.previousValue, issues)
        val next = normalizeValue("$path.newValue", c.field, c.newValue, issues)
        return c.copy(previousValue = previous ?: c.previousValue, newValue = next ?: c.newValue)
    }

    private fun normalizeValue(
        path: String,
        field: GoalChangeField,
        value: JsonNode,
        issues: MutableList<String>,
    ): JsonNode? =
        when (field) {
            GoalChangeField.AXIS -> {
                if (value.isTextual && Axis.entries.any { it.name == value.asText() }) {
                    TextNode(value.asText())
                } else {
                    issues += "$path must be an Axis for AXIS"
                    null
                }
            }

            GoalChangeField.WEEKLY_FREQUENCY -> {
                if (value.isIntegralNumber && value.canConvertToInt() && value.asInt() in 2..5) {
                    IntNode(value.asInt())
                } else {
                    issues += "$path must be an integer 2..5 for WEEKLY_FREQUENCY"
                    null
                }
            }

            GoalChangeField.GOAL -> {
                val goal = if (value.isObject) runCatching { objectMapper.treeToValue(value, Goal::class.java) }.getOrNull() else null
                if (goal == null) {
                    issues += "$path must be a Goal for GOAL"
                    null
                } else {
                    checkGoal(path, goal, issues)
                    // DB에서 읽은 값과 같은 node 타입이 되도록 문자열로 한 번 왕복한다.
                    objectMapper.readTree(objectMapper.writeValueAsString(goal))
                }
            }
        }

    private fun checkMeasurement(
        path: String,
        m: MeasurementResult,
        issues: MutableList<String>,
    ) {
        if (m.sustainedMs < 0) issues += "$path.sustainedMs must be >= 0"
        if (!m.distanceMeters.isFinite() || m.distanceMeters < 0) issues += "$path.distanceMeters must be >= 0"
        m.comfortablePaceSecPerKm?.let { if (!it.isFinite() || it <= 0) issues += "$path.comfortablePaceSecPerKm must be > 0" }
        m.perceivedExertion?.let { if (it !in 1..5) issues += "$path.perceivedExertion must be 1..5" }
        m.estimatedTargetTimeMs?.let { if (it < 1) issues += "$path.estimatedTargetTimeMs must be >= 1" }
        m.goal?.let { checkGoal("$path.goal", it, issues) }
    }

    private fun checkReservation(
        path: String,
        r: LadderReservation,
        issues: MutableList<String>,
    ) {
        r.goal?.let { checkGoal("$path.goal", it, issues) }
        checkGoal("$path.recommendedFirstGoal", r.recommendedFirstGoal, issues)
        r.selectedFirstGoal?.let { checkGoal("$path.selectedFirstGoal", it, issues) }
        checkPace("$path.recommendedPace", r.recommendedPace, issues)
        r.startStageNumber?.let { if (it < 1) issues += "$path.startStageNumber must be >= 1" }
        r.appliedWeek?.let { checkMonday("$path.appliedWeek", it, issues) }
    }

    private fun checkHistory(
        path: String,
        h: LadderHistory,
        issues: MutableList<String>,
    ) {
        if (h.previousLastStageNumber < 1) issues += "$path.previousLastStageNumber must be >= 1"
        if (h.newStartStageNumber < 1) issues += "$path.newStartStageNumber must be >= 1"
        checkMonday("$path.appliedWeek", h.appliedWeek, issues)
        checkGoal("$path.newGoal", h.newGoal, issues)
    }

    private fun checkGoal(
        path: String,
        goal: Goal,
        issues: MutableList<String>,
    ) {
        goal.violations().forEach { issues += "$path: $it" }
    }

    private fun checkPace(
        path: String,
        pace: PaceRange,
        issues: MutableList<String>,
    ) {
        pace.violations().forEach { issues += "$path: $it" }
    }

    private fun checkMonday(
        path: String,
        date: LocalDate,
        issues: MutableList<String>,
    ) {
        if (date.dayOfWeek != DayOfWeek.MONDAY) issues += "$path must be a Monday"
    }

    private fun checkUniqueIds(
        path: String,
        ids: List<Any>,
        issues: MutableList<String>,
    ) {
        if (ids.size != ids.toSet().size) issues += "$path ids must be unique"
    }
}
