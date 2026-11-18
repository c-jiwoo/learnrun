@file:UseSerializers(InstantSerializer::class, UuidSerializer::class, LocalDateSerializer::class)

package com.learnrun.core.data.network.dto

import com.learnrun.core.data.network.NetworkJson
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.GoalChangeField
import com.learnrun.core.domain.model.GoalChangeReservation
import com.learnrun.core.domain.model.GoalChangeStatus
import com.learnrun.core.domain.model.GoalChangeValue
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.stage.AssessmentConfiguration
import com.learnrun.core.domain.model.stage.Journey
import com.learnrun.core.domain.model.stage.JourneyEndReason
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.model.stage.JourneyStartBasis
import com.learnrun.core.domain.model.stage.LadderChoice
import com.learnrun.core.domain.model.stage.LadderReplacementHistory
import com.learnrun.core.domain.model.stage.LadderReplacementReason
import com.learnrun.core.domain.model.stage.LadderReservation
import com.learnrun.core.domain.model.stage.LadderReservationStatus
import com.learnrun.core.domain.model.stage.MeasurementEndReason
import com.learnrun.core.domain.model.stage.MeasurementResult
import com.learnrun.core.domain.model.stage.MeasurementType
import com.learnrun.core.domain.model.stage.ReservationBoundary
import com.learnrun.core.domain.model.stage.StageState
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.EncodeDefault.Mode.NEVER
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.UseSerializers
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.intOrNull
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

// openapi.yaml 1.1.0 공통 값(Goal·PaceRange)과 /me/foundation 계열 DTO.

/** openapi Goal은 additionalProperties: false라 축에 없는 값은 키째 뺀다. */
@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class GoalDto(
    val axis: String,
    @EncodeDefault(NEVER) val durationMs: Long? = null,
    @EncodeDefault(NEVER) val distanceMeters: Double? = null,
    @EncodeDefault(NEVER) val targetTimeMs: Long? = null,
    @EncodeDefault(NEVER) val targetWeightKg: Double? = null,
    @EncodeDefault(NEVER) val periodWeeks: Int? = null,
)

@Serializable
data class PaceRangeDto(
    val fastSecPerKm: Double,
    val slowSecPerKm: Double,
)

/** previousValue·newValue는 field에 따라 Axis 문자열, Goal 객체, 정수다. */
@Serializable
data class GoalChangeDto(
    val id: UUID,
    val field: String,
    val previousValue: JsonElement,
    val newValue: JsonElement,
    val changedAt: Instant,
    val effectiveOn: LocalDate,
    val zoneId: String,
    val status: String,
    val appliedAt: Instant?,
    val cancelledAt: Instant?,
)

@Serializable
data class StageStateDto(
    val currentStageNumber: Int,
    val reachedAt: Instant,
    val axis: String,
    val maintenanceGoal: GoalDto,
    // 1.1.0부터 nullable.
    val challengeGoal: GoalDto?,
    val targetPace: PaceRangeDto,
    val ladderId: UUID,
    val firstStageNumber: Int,
    val firstStageGoal: GoalDto,
    val assessmentId: UUID,
    val weeklyCompletedRuns: Int,
    val belongingWeek: LocalDate,
    val journeyId: UUID? = null,
    val journeyKind: String? = null,
)

@Serializable
data class MeasurementResultDto(
    val id: UUID,
    val runId: UUID,
    val type: String,
    val configuration: String,
    val sustainedMs: Long,
    val distanceMeters: Double,
    val comfortablePaceSecPerKm: Double?,
    val endReason: String,
    val perceivedExertion: Int?,
    val valid: Boolean,
    val invalidReason: String?,
    val measuredAt: Instant,
    val axis: String,
    val goal: GoalDto?,
    // 1.1.0. 1.0.0 payload에는 없다.
    val estimatedTargetTimeMs: Long? = null,
    val stageRuleVersion: String? = null,
)

@Serializable
data class LadderReservationDto(
    val id: UUID,
    val measurementId: UUID,
    val axis: String,
    val goal: GoalDto?,
    val recommendedFirstGoal: GoalDto,
    val reason: String,
    val recommendedPace: PaceRangeDto,
    val choice: String?,
    val selectedFirstGoal: GoalDto?,
    val selectedAt: Instant?,
    val boundary: String,
    val status: String,
    val appliedLadderId: UUID?,
    val startStageNumber: Int?,
    val appliedAt: Instant?,
    val appliedWeek: LocalDate?,
    val appliedJourneyId: UUID? = null,
    val journeyKind: String? = null,
)

@Serializable
data class LadderHistoryDto(
    val id: UUID,
    val previousLadderId: UUID,
    val newLadderId: UUID,
    val reason: String,
    val referenceRunId: UUID?,
    val goalChangeReservationId: UUID?,
    val selectedAt: Instant,
    val appliedAt: Instant,
    val appliedWeek: LocalDate,
    val previousLastStageNumber: Int,
    val newStartStageNumber: Int,
    val newAxis: String,
    val newGoal: GoalDto,
    @OptIn(ExperimentalSerializationApi::class)
    @EncodeDefault(NEVER) val profileChangeId: UUID? = null,
    val previousJourneyId: UUID? = null,
    val newJourneyId: UUID? = null,
    val newJourneyKind: String? = null,
    val referenceMeasurementId: UUID? = null,
)

@Serializable
data class FoundationStateDto(
    val revision: Long,
    val updatedAt: Instant,
    val stage: StageStateDto?,
    val goalChanges: List<GoalChangeDto> = emptyList(),
    val measurements: List<MeasurementResultDto> = emptyList(),
    val ladderReservations: List<LadderReservationDto> = emptyList(),
    val ladderHistory: List<LadderHistoryDto> = emptyList(),
    val journeys: List<JourneyDto> = emptyList(),
)

/** 목록은 id 기준 upsert이고 stage=null은 유지다. */
@Serializable
data class FoundationMutationDto(
    val mutationId: UUID,
    val baseRevision: Long,
    val stage: StageStateDto?,
    val goalChanges: List<GoalChangeDto>,
    val measurements: List<MeasurementResultDto>,
    val ladderReservations: List<LadderReservationDto>,
    val ladderHistory: List<LadderHistoryDto>,
    val journeys: List<JourneyDto> = emptyList(),
)

/** 서버 기반 상태. 각 DTO에 없는 userId는 로그인 계정 값을 쓴다. */
data class FoundationSnapshot(
    val revision: Long,
    val updatedAt: Instant,
    val stage: StageState?,
    val goalChanges: List<GoalChangeReservation>,
    val measurements: List<MeasurementResult>,
    val ladderReservations: List<LadderReservation>,
    val ladderHistory: List<LadderReplacementHistory>,
    val journeys: List<Journey> = emptyList(),
)

// 도메인 → DTO

fun Goal.toDto(): GoalDto = GoalDto(axis.name, durationMs, distanceMeters, targetTimeMs, targetWeightKg, periodWeeks)

fun PaceRange.toDto(): PaceRangeDto = PaceRangeDto(fastSecPerKm, slowSecPerKm)

/** GoalChange 값의 wire 모양. Room goal_change_reservations도 같은 JSON을 쓴다. */
fun GoalChangeValue.toJson(): JsonElement =
    when (this) {
        is GoalChangeValue.AxisValue -> JsonPrimitive(axis.name)
        is GoalChangeValue.GoalValue -> NetworkJson.json.encodeToJsonElement(goal.toDto())
        is GoalChangeValue.WeeklyFrequency -> JsonPrimitive(count)
    }

fun GoalChangeReservation.toDto(): GoalChangeDto =
    GoalChangeDto(
        id = id.value,
        field = field.name,
        previousValue = previousValue.toJson(),
        newValue = newValue.toJson(),
        changedAt = changedAt,
        effectiveOn = effectiveOn,
        zoneId = zoneId.id,
        status = status.name,
        appliedAt = appliedAt,
        cancelledAt = cancelledAt,
    )

fun StageState.toDto(): StageStateDto =
    StageStateDto(
        currentStageNumber = currentStageNumber,
        reachedAt = reachedAt,
        axis = axis.name,
        maintenanceGoal = maintenanceGoal.toDto(),
        challengeGoal = challengeGoal?.toDto(),
        targetPace = targetPace.toDto(),
        ladderId = ladderId.value,
        firstStageNumber = firstStageNumber,
        firstStageGoal = firstStageGoal.toDto(),
        assessmentId = assessmentId.value,
        weeklyCompletedRuns = weeklyCompletedRuns,
        belongingWeek = belongingWeek,
        journeyId = journeyId?.value,
        journeyKind = journeyKind?.name,
    )

fun MeasurementResult.toDto(): MeasurementResultDto =
    MeasurementResultDto(
        id = id.value,
        runId = runId.value,
        type = type.name,
        configuration = configuration.name,
        sustainedMs = sustainedMs,
        distanceMeters = distanceMeters,
        comfortablePaceSecPerKm = comfortablePaceSecPerKm,
        endReason = endReason.name,
        perceivedExertion = perceivedExertion,
        valid = valid,
        invalidReason = invalidReason,
        measuredAt = measuredAt,
        axis = axis.name,
        goal = goal?.toDto(),
        estimatedTargetTimeMs = estimatedTargetTimeMs,
        stageRuleVersion = stageRuleVersion,
    )

fun LadderReservation.toDto(): LadderReservationDto =
    LadderReservationDto(
        id = id.value,
        measurementId = measurementId.value,
        axis = axis.name,
        goal = goal?.toDto(),
        recommendedFirstGoal = recommendedFirstGoal.toDto(),
        reason = reason,
        recommendedPace = recommendedPace.toDto(),
        choice = choice?.name,
        selectedFirstGoal = selectedFirstGoal?.toDto(),
        selectedAt = selectedAt,
        boundary = boundary.name,
        status = status.name,
        appliedLadderId = appliedLadderId?.value,
        startStageNumber = startStageNumber,
        appliedAt = appliedAt,
        appliedWeek = appliedWeek,
        appliedJourneyId = appliedJourneyId?.value,
        journeyKind = journeyKind?.name,
    )

fun LadderReplacementHistory.toDto(): LadderHistoryDto =
    LadderHistoryDto(
        id = id.value,
        previousLadderId = previousLadderId.value,
        newLadderId = newLadderId.value,
        reason = reason.name,
        referenceRunId = referenceRunId?.value,
        goalChangeReservationId = goalChangeReservationId?.value,
        selectedAt = selectedAt,
        appliedAt = appliedAt,
        appliedWeek = appliedWeek,
        previousLastStageNumber = previousLastStageNumber,
        newStartStageNumber = newStartStageNumber,
        newAxis = newAxis.name,
        newGoal = newGoal.toDto(),
        profileChangeId = profileChangeId?.value,
        previousJourneyId = previousJourneyId?.value,
        newJourneyId = newJourneyId?.value,
        newJourneyKind = newJourneyKind?.name,
        referenceMeasurementId = referenceMeasurementId?.value,
    )

// DTO → 도메인. 알 수 없는 코드와 도메인 검증 실패는 Validation으로 돌려준다.

internal fun WireScope.goal(dto: GoalDto): Goal =
    valid(
        Goal(
            code<Axis>(dto.axis, "axis"),
            dto.durationMs,
            dto.distanceMeters,
            dto.targetTimeMs,
            dto.targetWeightKg,
            dto.periodWeeks,
        ).validate(),
    )

internal fun WireScope.goalOrNull(
    dto: GoalDto?,
    field: String,
): Goal? = dto?.let { nested(field) { goal(it) } }

internal fun WireScope.pace(
    dto: PaceRangeDto,
    field: String,
): PaceRange = nested(field) { valid(PaceRange(dto.fastSecPerKm, dto.slowSecPerKm).validate()) }

internal fun WireScope.paceOrNull(
    dto: PaceRangeDto?,
    field: String,
): PaceRange? = dto?.let { pace(it, field) }

/** [field]에 맞춰 GoalChange 값을 읽는다. */
internal fun WireScope.goalChangeValue(
    field: GoalChangeField,
    element: JsonElement,
    name: String,
): GoalChangeValue =
    nested(name) {
        when (field) {
            GoalChangeField.AXIS -> {
                val raw = (element as? JsonPrimitive)?.takeIf { it.isString }?.content ?: fail(ValidationCodes.INVALID_FORMAT, "")
                GoalChangeValue.AxisValue(code<Axis>(raw, "axis"))
            }

            GoalChangeField.GOAL -> {
                if (element !is JsonObject) fail(ValidationCodes.INVALID_FORMAT, "")
                GoalChangeValue.GoalValue(nested("goal") { goal(NetworkJson.json.decodeFromJsonElement<GoalDto>(element)) })
            }

            GoalChangeField.WEEKLY_FREQUENCY -> {
                val count = (element as? JsonPrimitive)?.takeIf { !it.isString }?.intOrNull ?: fail(ValidationCodes.INVALID_FORMAT, "")
                GoalChangeValue.WeeklyFrequency(count)
            }
        }
    }

/** Room에 둔 GoalChange 값 JSON을 다시 읽는다. */
fun goalChangeValueFromJson(
    field: GoalChangeField,
    text: String,
): DomainResult<GoalChangeValue> = decodeWire { goalChangeValue(field, NetworkJson.json.parseToJsonElement(text), "value") }

fun GoalChangeValue.toJsonText(): String = toJson().toString()

fun GoalChangeDto.toDomain(userId: Id): DomainResult<GoalChangeReservation> = decodeWire { goalChange(this@toDomain, userId) }

internal fun WireScope.goalChange(
    dto: GoalChangeDto,
    userId: Id,
): GoalChangeReservation {
    val field = code<GoalChangeField>(dto.field, "field")
    val zone = runCatching { ZoneId.of(dto.zoneId) }.getOrElse { fail(ValidationCodes.INVALID_FORMAT, "zoneId") }
    return valid(
        GoalChangeReservation(
            id = dto.id.toId(),
            userId = userId,
            field = field,
            previousValue = goalChangeValue(field, dto.previousValue, "previousValue"),
            newValue = goalChangeValue(field, dto.newValue, "newValue"),
            changedAt = dto.changedAt,
            effectiveOn = dto.effectiveOn,
            zoneId = zone,
            status = code<GoalChangeStatus>(dto.status, "status"),
            appliedAt = dto.appliedAt,
            cancelledAt = dto.cancelledAt,
        ).validate(),
    )
}

fun StageStateDto.toDomain(userId: Id): DomainResult<StageState> = decodeWire { stage(this@toDomain, userId) }

internal fun WireScope.stage(
    dto: StageStateDto,
    userId: Id,
): StageState =
    valid(
        StageState(
            userId = userId,
            currentStageNumber = dto.currentStageNumber,
            reachedAt = dto.reachedAt,
            axis = code<Axis>(dto.axis, "axis"),
            maintenanceGoal = nested("maintenanceGoal") { goal(dto.maintenanceGoal) },
            challengeGoal = goalOrNull(dto.challengeGoal, "challengeGoal"),
            targetPace = pace(dto.targetPace, "targetPace"),
            ladderId = dto.ladderId.toId(),
            firstStageNumber = dto.firstStageNumber,
            firstStageGoal = nested("firstStageGoal") { goal(dto.firstStageGoal) },
            assessmentId = dto.assessmentId.toId(),
            weeklyCompletedRuns = dto.weeklyCompletedRuns,
            belongingWeek = dto.belongingWeek,
            journeyId = dto.journeyId?.toId(),
            journeyKind = codeOrNull<JourneyKind>(dto.journeyKind, "journeyKind"),
        ).validate(),
    )

internal fun WireScope.measurement(
    dto: MeasurementResultDto,
    userId: Id,
): MeasurementResult =
    valid(
        MeasurementResult(
            id = dto.id.toId(),
            userId = userId,
            runId = dto.runId.toId(),
            type = code<MeasurementType>(dto.type, "type"),
            configuration = code<AssessmentConfiguration>(dto.configuration, "configuration"),
            sustainedMs = dto.sustainedMs,
            distanceMeters = dto.distanceMeters,
            comfortablePaceSecPerKm = dto.comfortablePaceSecPerKm,
            endReason = code<MeasurementEndReason>(dto.endReason, "endReason"),
            perceivedExertion = dto.perceivedExertion,
            valid = dto.valid,
            invalidReason = dto.invalidReason,
            measuredAt = dto.measuredAt,
            axis = code<Axis>(dto.axis, "axis"),
            goal = goalOrNull(dto.goal, "goal"),
            estimatedTargetTimeMs = dto.estimatedTargetTimeMs,
            stageRuleVersion = dto.stageRuleVersion,
        ).validate(),
    )

internal fun WireScope.ladderReservation(
    dto: LadderReservationDto,
    userId: Id,
): LadderReservation =
    valid(
        LadderReservation(
            id = dto.id.toId(),
            userId = userId,
            measurementId = dto.measurementId.toId(),
            axis = code<Axis>(dto.axis, "axis"),
            goal = goalOrNull(dto.goal, "goal"),
            recommendedFirstGoal = nested("recommendedFirstGoal") { goal(dto.recommendedFirstGoal) },
            reason = dto.reason,
            recommendedPace = pace(dto.recommendedPace, "recommendedPace"),
            choice = codeOrNull<LadderChoice>(dto.choice, "choice"),
            selectedFirstGoal = goalOrNull(dto.selectedFirstGoal, "selectedFirstGoal"),
            selectedAt = dto.selectedAt,
            boundary = code<ReservationBoundary>(dto.boundary, "boundary"),
            status = code<LadderReservationStatus>(dto.status, "status"),
            appliedLadderId = dto.appliedLadderId?.toId(),
            startStageNumber = dto.startStageNumber,
            appliedAt = dto.appliedAt,
            appliedWeek = dto.appliedWeek,
            appliedJourneyId = dto.appliedJourneyId?.toId(),
            journeyKind = codeOrNull<JourneyKind>(dto.journeyKind, "journeyKind"),
        ).validate(),
    )

internal fun WireScope.ladderHistory(
    dto: LadderHistoryDto,
    userId: Id,
): LadderReplacementHistory =
    valid(
        LadderReplacementHistory(
            id = dto.id.toId(),
            userId = userId,
            previousLadderId = dto.previousLadderId.toId(),
            newLadderId = dto.newLadderId.toId(),
            reason = code<LadderReplacementReason>(dto.reason, "reason"),
            referenceRunId = dto.referenceRunId?.toId(),
            goalChangeReservationId = dto.goalChangeReservationId?.toId(),
            selectedAt = dto.selectedAt,
            appliedAt = dto.appliedAt,
            appliedWeek = dto.appliedWeek,
            previousLastStageNumber = dto.previousLastStageNumber,
            newStartStageNumber = dto.newStartStageNumber,
            newAxis = code<Axis>(dto.newAxis, "newAxis"),
            newGoal = nested("newGoal") { goal(dto.newGoal) },
            profileChangeId = dto.profileChangeId?.toId(),
            previousJourneyId = dto.previousJourneyId?.toId(),
            newJourneyId = dto.newJourneyId?.toId(),
            newJourneyKind = codeOrNull<JourneyKind>(dto.newJourneyKind, "newJourneyKind"),
            referenceMeasurementId = dto.referenceMeasurementId?.toId(),
        ).validate(),
    )

fun FoundationStateDto.toDomain(userId: Id): DomainResult<FoundationSnapshot> =
    decodeWire {
        FoundationSnapshot(
            revision = revision,
            updatedAt = updatedAt,
            stage = stage?.let { nested("stage") { stage(it, userId) } },
            goalChanges = each("goalChanges", goalChanges) { goalChange(it, userId) },
            measurements = each("measurements", measurements) { measurement(it, userId) },
            ladderReservations = each("ladderReservations", ladderReservations) { ladderReservation(it, userId) },
            ladderHistory = each("ladderHistory", ladderHistory) { ladderHistory(it, userId) },
            journeys = each("journeys", journeys) { journey(it, userId) },
        )
    }

fun FoundationSnapshot.toMutationDto(
    mutationId: UUID,
    baseRevision: Long,
): FoundationMutationDto =
    FoundationMutationDto(
        mutationId = mutationId,
        baseRevision = baseRevision,
        stage = stage?.toDto(),
        goalChanges = goalChanges.map { it.toDto() },
        measurements = measurements.map { it.toDto() },
        ladderReservations = ladderReservations.map { it.toDto() },
        ladderHistory = ladderHistory.map { it.toDto() },
        journeys = journeys.map { it.toDto() },
    )

@Serializable
data class JourneyDto(
    val id: UUID,
    val kind: String,
    val axis: String,
    val fixedGoal: GoalDto,
    val finalGoal: GoalDto,
    val ladderId: UUID,
    val stageCount: Int,
    val startBasis: String,
    val startBasisId: UUID?,
    val startedAt: Instant,
    val endedAt: Instant?,
    val endReason: String?,
)

fun Journey.toDto(): JourneyDto =
    JourneyDto(
        id.value,
        kind.name,
        axis.name,
        fixedGoal.toDto(),
        finalGoal.toDto(),
        ladderId.value,
        stageCount,
        startBasis.name,
        startBasisId?.value,
        startedAt,
        endedAt,
        endReason?.name,
    )

internal fun WireScope.journey(
    dto: JourneyDto,
    userId: Id,
): Journey =
    valid(
        Journey(
            dto.id.toId(),
            userId,
            code<JourneyKind>(dto.kind, "kind"),
            code<Axis>(dto.axis, "axis"),
            nested("fixedGoal") { goal(dto.fixedGoal) },
            nested("finalGoal") { goal(dto.finalGoal) },
            dto.ladderId.toId(),
            dto.stageCount,
            code<JourneyStartBasis>(dto.startBasis, "startBasis"),
            dto.startBasisId?.toId(),
            dto.startedAt,
            dto.endedAt,
            codeOrNull<JourneyEndReason>(dto.endReason, "endReason"),
        ).validate(),
    )
