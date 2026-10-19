package com.learnrun.stage

import com.fasterxml.jackson.databind.node.DoubleNode
import com.fasterxml.jackson.databind.node.TextNode
import com.learnrun.shared.error.ValidationException
import com.learnrun.shared.model.Axis
import com.learnrun.shared.model.Goal
import com.learnrun.stage.FoundationSamples.mutation
import com.learnrun.stage.FoundationSamples.weeklyFrequencyChange
import com.learnrun.support.TestObjectMapper
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class FoundationPayloadValidatorTest {
    private val mapper = TestObjectMapper.instance
    private val validator = FoundationPayloadValidator(mapper)

    @Test
    fun `Goal은 축에 맞는 값만 채운다`() {
        assertEquals(emptyList(), Goal(Axis.RECORD, distanceMeters = 5000.0).violations())
        assertEquals(emptyList(), Goal(Axis.WEIGHT).violations())
        assertTrue(Goal(Axis.RECORD, targetTimeMs = 1).violations().isNotEmpty())
        assertTrue(Goal(Axis.DURATION, durationMs = 60_000, distanceMeters = 1.0).violations().isNotEmpty())
        assertTrue(Goal(Axis.DISTANCE, distanceMeters = Double.NaN).violations().isNotEmpty())
    }

    @Test
    fun `stage 범위·월요일·PaceRange 순서를 400으로 거절한다`() {
        val stage =
            FoundationSamples
                .firstStage(UUID.randomUUID(), UUID.randomUUID())
                .copy(belongingWeek = LocalDate.parse("2026-10-13"), targetPace = FoundationSamples.pace.copy(fastSecPerKm = 500.0))

        val e = assertFailsWith<ValidationException> { validator.validate(mutation(0, stage = stage)) }

        assertEquals(400, e.status.value())
        @Suppress("UNCHECKED_CAST")
        val violations = e.details["violations"] as List<String>
        assertTrue(violations.any { "belongingWeek" in it })
        assertTrue(violations.any { "fastSecPerKm must be <= slowSecPerKm" in it })
    }

    @Test
    fun `목표 변경 값은 field 타입과 맞아야 하고 Goal 값은 정규화한다`() {
        val wrong = weeklyFrequencyChange().copy(field = GoalChangeField.AXIS)
        assertFailsWith<ValidationException> { validator.validate(mutation(0, goalChanges = listOf(wrong))) }

        val goalNode = mapper.createObjectNode().put("axis", "RECORD").put("distanceMeters", 5000)
        val goalChange =
            weeklyFrequencyChange().copy(field = GoalChangeField.GOAL, previousValue = goalNode, newValue = goalNode.deepCopy())
        val normalized = validator.validate(mutation(0, goalChanges = listOf(goalChange))).goalChanges.single()
        assertEquals(DoubleNode(5000.0), normalized.newValue["distanceMeters"])

        val axisChange =
            weeklyFrequencyChange().copy(
                field = GoalChangeField.AXIS,
                previousValue = TextNode("RECORD"),
                newValue = TextNode("SPEED"),
            )
        assertFailsWith<ValidationException> { validator.validate(mutation(0, goalChanges = listOf(axisChange))) }
    }

    @Test
    fun `목록 안 id 중복과 잘못된 시간대를 거절한다`() {
        val change = weeklyFrequencyChange()
        assertFailsWith<ValidationException> { validator.validate(mutation(0, goalChanges = listOf(change, change))) }
        assertFailsWith<ValidationException> {
            validator.validate(mutation(0, goalChanges = listOf(change.copy(zoneId = "Mars/Base"))))
        }
    }
}
