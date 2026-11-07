package com.learnrun.app.simulator.storage

import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.db.mapper.toDomain
import com.learnrun.core.data.debug.RoomFoundationSeedWriter
import com.learnrun.core.data.network.NetworkJson
import com.learnrun.core.data.network.dto.FoundationStateDto
import com.learnrun.core.data.network.dto.GoalDto
import com.learnrun.core.data.network.dto.PaceRangeDto
import com.learnrun.core.data.network.dto.ProfileViewDto
import com.learnrun.core.data.network.dto.toDomain
import com.learnrun.core.data.network.dto.toDto
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.UserProfile
import com.learnrun.core.domain.model.stage.JourneyEndReason
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.port.Patch
import com.learnrun.core.domain.port.ProfilePatch
import com.learnrun.core.domain.port.ProfileRepository
import com.learnrun.core.domain.port.StageRepository
import com.learnrun.core.domain.stage.LadderIds
import com.learnrun.core.domain.stage.model.AppliedProfileGoal
import com.learnrun.core.domain.stage.model.LadderSource
import com.learnrun.core.domain.stage.model.StageLadder
import com.learnrun.core.simulator.scenario.Scenario
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.time.Instant
import java.util.UUID
import javax.inject.Inject

/**
 * 실행 준비 때 시나리오 initialData를 새 테스트 저장 공간에 복원한다(scenario-format 초기 데이터, T080).
 * 순서는 profile → foundation(측정, 여정, 스테이지, 사다리 예약·이력, 목표 변경) → 사다리다. 값은 001 decoder와 004 모델 검증을 그대로 거친다.
 * 사용자 id는 지금 테스트 공간을 연 계정으로 바꿔 넣는다. 외부로 보내는 outbox는 테스트 공간이라 전송되지 않는다.
 */
class InitialDataSeeder
    @Inject
    constructor(
        private val databases: UserDatabaseProvider,
        private val outbox: OutboxWriter,
        private val profiles: ProfileRepository,
        private val stages: StageRepository,
    ) {
        /**
         * 반영 모드로 운영 계정에 시나리오 초기 상태를 복원할 수 없는 이유. 없으면 null이다.
         * 스테이지가 있는 계정은 주간 횟수를 예약으로만 바꾸므로(001 RESERVATION_REQUIRED) 시나리오와 다르면 복원할 수 없다.
         * 세션이 백업 전에 부르므로, 막히면 백업도 계정 변경도 하지 않는다.
         */
        suspend fun reflectBlocker(scenario: Scenario): String? {
            val target = (profile(scenario) as? DomainResult.Success)?.value?.weeklyFrequency ?: return null
            if (stages.observe().first() == null) return null
            val current = profiles.observe().first().weeklyFrequency
            if (current == target) return null
            return "계정은 주 ${current ?: "-"}회인데 시나리오는 주 ${target}회다. 스테이지가 있는 계정은 주간 횟수를 바로 바꿀 수 없어 " +
                "시나리오 초기 상태로 만들 수 없다. 시작 상태를 \"지금 계정 상태\"로 바꿔 시작한다."
        }

        suspend fun restore(scenario: Scenario): DomainResult<Unit> {
            val userId = databases.currentUserId() ?: return failure("account")
            val data = scenario.initialData
            val restoredAt = scenario.clock.startedAt.toInstant()

            if (data["profile"] is JsonObject) {
                val restored =
                    when (val decoded = profile(scenario)) {
                        is DomainResult.Success -> decoded.value
                        is DomainResult.Failure -> return decoded
                    }
                // 스테이지가 있으면 주간 횟수는 예약으로만 바뀐다. 같은 값인지는 reflectBlocker가 먼저 확인한다.
                val hasStage = stages.observe().first() != null
                if (hasStage &&
                    profiles.observe().first().weeklyFrequency != restored.weeklyFrequency
                ) {
                    return failure("profile.weeklyFrequency")
                }
                val patch = restored.toPatch().let { if (hasStage) it.copy(weeklyFrequency = Patch.Keep) else it }
                profiles.patch(patch).let { if (it is DomainResult.Failure) return it }
            }

            val stage = data["stage"] as? JsonObject ?: return DomainResult.Success(Unit)
            val foundation =
                runCatching { NetworkJson.json.decodeFromJsonElement(FoundationStateDto.serializer(), stage.getValue("foundation")) }
                    .getOrElse { return failure("stage.foundation") }
                    .toDomain(userId)
                    .let {
                        when (it) {
                            is DomainResult.Success -> it.value
                            is DomainResult.Failure -> return it
                        }
                    }
            val ladders =
                (stage["ladders"] as? JsonArray ?: return failure("stage.ladders")).mapIndexed { i, element ->
                    when (val ladder = StageLadderJson.decode(element, userId, restoredAt)) {
                        is DomainResult.Success -> ladder.value
                        is DomainResult.Failure -> return failure("stage.ladders[$i]")
                    }
                }

            for (measurement in foundation.measurements) {
                stages.saveAssessment(measurement).let { if (it is DomainResult.Failure) return it }
            }
            val writer = RoomFoundationSeedWriter(databases, outbox)
            // 스테이지 상태가 가리키는 001 여정(stage-2.0.0)을 먼저 넣는다. 사용자당 진행 중인 여정은 하나라(001 JourneyDao),
            // 반영 모드 계정에 진행 중인 여정이 있으면 시나리오 측정에서 새 여정을 시작한 것처럼 REASSESSMENT로 끝낸다.
            if (foundation.journeys.isNotEmpty()) {
                val restored = foundation.journeys.map { it.id }.toSet()
                val ended =
                    databases
                        .currentOrNull()
                        ?.journeyDao()
                        ?.listJourneys(userId.toString())
                        .orEmpty()
                        .map { it.toDomain() }
                        .filter { it.endedAt == null && it.id !in restored }
                        .map { it.copy(endedAt = maxOf(restoredAt, it.startedAt), endReason = JourneyEndReason.REASSESSMENT) }
                writer.putJourneys(ended + foundation.journeys)
            }
            writer.putStage(foundation.stage, foundation.ladderReservations, foundation.ladderHistory, ladders)
            writer.putGoalChangeReservations(foundation.goalChanges)
            return DomainResult.Success(Unit)
        }

        /**
         * 테스트 저장 공간 전용. 온보딩 완료 행을 넣어, 실행 중 본 앱을 열어도 온보딩이 아니라 달리기 화면으로 가게 한다.
         * [restore]에 넣지 않는다. 반영 모드에서 운영 계정의 온보딩 행을 덮어쓰면 안 된다.
         */
        suspend fun markOnboarded(scenario: Scenario) {
            RoomFoundationSeedWriter(databases, outbox).putOnboardingCompleted(scenario.clock.startedAt.toInstant())
        }

        private fun profile(scenario: Scenario): DomainResult<UserProfile> {
            val json = scenario.initialData["profile"] as? JsonObject ?: return failure("profile")
            val view =
                runCatching { NetworkJson.json.decodeFromJsonElement(ProfileViewDto.serializer(), json) }
                    .getOrElse { return failure("profile") }
            return when (val decoded = view.toDomain(accountHint = null, currentYear = scenario.clock.startedAt.year)) {
                is DomainResult.Success -> DomainResult.Success(decoded.value.profile)
                is DomainResult.Failure -> decoded
            }
        }

        private fun failure(field: String): DomainResult<Nothing> = DomainResult.Failure(DomainError.Validation("initialData.$field"))

        private fun UserProfile.toPatch(): ProfilePatch =
            ProfilePatch(
                experience = Patch.Set(experience),
                continuousRunAnswerMinutes = Patch.Set(continuousRunAnswerMinutes),
                axis = Patch.Set(axis),
                targetDistanceMeters = Patch.Set(targetDistanceMeters),
                goal = Patch.Set(goal),
                weeklyFrequency = Patch.Set(weeklyFrequency),
                currentWeightKg = Patch.Set(currentWeightKg),
                birthYear = Patch.Set(birthYear),
                defaultRunMode = Patch.Set(defaultRunMode),
                defaultPhonePosition = Patch.Set(defaultPhonePosition),
                notificationTime = Patch.Set(notificationTime),
                notificationDays = Patch.Set(notificationDays),
                friendNotificationPublic = Patch.Set(friendNotificationPublic),
            )
    }

/**
 * 반영 모드로 시나리오 초기 상태를 복원할 때 initialData의 측정·사다리 예약·이력·목표 변경 ID를 실행마다 새로 매긴다(T104, research §14).
 * 같은 시나리오를 여러 번 반영해도 앞선 행을 덮어쓰지 않고 따로 쌓이게 한다. 사다리 ID와 여정 ID는 004 규칙대로 계정과 바뀐 기준 ID로 다시 계산한다.
 * 서로 참조하는 ID(스테이지 assessmentId·ladderId, 시작 조건 ladderId 등)는 같은 대응표로 함께 바꾼다. 사용자 ID는 바꾸지 않는다.
 */
object InitialDataIds {
    fun renumber(
        data: JsonObject,
        userId: Id,
        newId: () -> UUID = UUID::randomUUID,
    ): JsonObject {
        val stage = data["stage"] as? JsonObject ?: return data
        val foundation = stage["foundation"] as? JsonObject
        val ladders = (stage["ladders"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>()
        val mapping = linkedMapOf<String, String>()

        fun map(value: String?) {
            if (value != null && value !in mapping) mapping[value] = newId().toString()
        }
        listOf("measurements", "ladderReservations", "ladderHistory", "goalChanges").forEach { key ->
            (foundation?.get(key) as? JsonArray).orEmpty().filterIsInstance<JsonObject>().forEach {
                map(it.text("id"))
                map(it.text("runId"))
            }
        }
        ladders.forEach { ladder ->
            listOf("ladderReservationId", "goalChangeReservationId", "profileChangeId", "basisMeasurementId", "basisRunId")
                .forEach { map(ladder.text(it)) }
        }
        ladders.forEach { ladder ->
            val old = ladder.text("id") ?: return@forEach
            val basis =
                when (ladder.text("source")?.let(LadderSource::valueOf)) {
                    LadderSource.GOAL_CHANGE -> ladder.text("goalChangeReservationId") ?: ladder.text("profileChangeId")
                    else -> ladder.text("ladderReservationId")
                } ?: return@forEach
            val ladderId = LadderIds.create(userId, Id(UUID.fromString(mapping.getValue(basis))))
            mapping[old] = ladderId.toString()
            // stage-2.0.0 여정 id는 사다리 id에서 나온다(LadderIds.journeyId). 여정·스테이지 상태가 같은 id를 가리키게 함께 바꾼다.
            ladder.text("journeyId")?.let { mapping[it] = LadderIds.journeyId(ladderId).toString() }
        }
        return replace(data, mapping) as JsonObject
    }

    private fun replace(
        element: JsonElement,
        mapping: Map<String, String>,
    ): JsonElement =
        when (element) {
            is JsonObject -> JsonObject(element.mapValues { (_, value) -> replace(value, mapping) })
            is JsonArray -> JsonArray(element.map { replace(it, mapping) })
            is JsonPrimitive -> if (element.isString) mapping[element.content]?.let(::JsonPrimitive) ?: element else element
        }

    private fun JsonObject.text(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull
}

/**
 * 004 StageLadder의 시나리오 JSON(scenario-format 초기 데이터). 001 wire DTO가 없어 004 data-model §1 이름을 그대로 쓴다.
 * userId는 쓰지 않고 복원하는 계정으로 채운다. revision·updatedAt은 복원 때 정한다.
 * stage-2.0.0 여정 필드(journeyId~firstGap)도 data-model §1 이름 그대로 쓰고, 없으면 stage-1.x 사다리로 읽는다.
 */
object StageLadderJson {
    fun encode(ladder: StageLadder): JsonObject =
        JsonObject(
            mapOf(
                "id" to JsonPrimitive(ladder.id.toString()),
                "axis" to JsonPrimitive(ladder.axis.name),
                "targetDistanceMeters" to (ladder.targetDistanceMeters?.let(::JsonPrimitive) ?: JsonNull),
                "source" to JsonPrimitive(ladder.source.name),
                "ladderReservationId" to id(ladder.ladderReservationId),
                "goalChangeReservationId" to id(ladder.goalChangeReservationId),
                "basisRunId" to id(ladder.basisRunId),
                "basisMeasurementId" to id(ladder.basisMeasurementId),
                "profileChangeId" to id(ladder.profileChangeId),
                "firstStageNumber" to JsonPrimitive(ladder.firstStageNumber),
                "firstStageGoal" to NetworkJson.json.encodeToJsonElement(GoalDto.serializer(), ladder.firstStageGoal.toDto()),
                "firstPaceRange" to NetworkJson.json.encodeToJsonElement(PaceRangeDto.serializer(), ladder.firstPaceRange.toDto()),
                "maxStageNumber" to JsonPrimitive(ladder.maxStageNumber),
                "ruleVersion" to JsonPrimitive(ladder.ruleVersion),
                "createdAt" to JsonPrimitive(ladder.createdAt.toString()),
                "appliedAt" to JsonPrimitive(ladder.appliedAt.toString()),
                "appliedProfileGoal" to (
                    ladder.appliedProfileGoal?.let {
                        JsonObject(
                            mapOf(
                                "axis" to JsonPrimitive(it.axis.name),
                                "goal" to
                                    (
                                        it.goal?.let { goal -> NetworkJson.json.encodeToJsonElement(GoalDto.serializer(), goal.toDto()) }
                                            ?: JsonNull
                                    ),
                                "targetDistanceMeters" to (it.targetDistanceMeters?.let(::JsonPrimitive) ?: JsonNull),
                            ),
                        )
                    } ?: JsonNull
                ),
                "journeyId" to id(ladder.journeyId),
                "journeyIndex" to (ladder.journeyIndex?.let(::JsonPrimitive) ?: JsonNull),
                "kind" to (ladder.kind?.name?.let(::JsonPrimitive) ?: JsonNull),
                "fixedDurationMs" to (ladder.fixedDurationMs?.let(::JsonPrimitive) ?: JsonNull),
                "finalTargetDistanceMeters" to (ladder.finalTargetDistanceMeters?.let(::JsonPrimitive) ?: JsonNull),
                "finalTargetRecordMs" to (ladder.finalTargetRecordMs?.let(::JsonPrimitive) ?: JsonNull),
                "journeyGoal" to
                    (ladder.journeyGoal?.let { NetworkJson.json.encodeToJsonElement(GoalDto.serializer(), it.toDto()) } ?: JsonNull),
                "intermediateGoal" to (ladder.intermediateGoal?.let(::JsonPrimitive) ?: JsonNull),
                "previousLadderId" to id(ladder.previousLadderId),
                "startVdot" to (ladder.startVdot?.let(::JsonPrimitive) ?: JsonNull),
                "firstGap" to (ladder.firstGap?.let(::JsonPrimitive) ?: JsonNull),
            ),
        )

    fun decode(
        element: JsonElement,
        userId: Id,
        restoredAt: Instant,
    ): DomainResult<StageLadder> {
        val ladder =
            runCatching {
                val json = element as JsonObject
                StageLadder(
                    id = Id(UUID.fromString(json.text("id"))),
                    userId = userId,
                    axis = Axis.valueOf(json.text("axis")),
                    targetDistanceMeters = json.double("targetDistanceMeters"),
                    source = LadderSource.valueOf(json.text("source")),
                    ladderReservationId = json.id("ladderReservationId"),
                    goalChangeReservationId = json.id("goalChangeReservationId"),
                    basisRunId = json.id("basisRunId"),
                    basisMeasurementId = json.id("basisMeasurementId"),
                    profileChangeId = json.id("profileChangeId"),
                    firstStageNumber = json.getValue("firstStageNumber").jsonPrimitive.intOrNull!!,
                    firstStageGoal = goal(json.getValue("firstStageGoal")),
                    firstPaceRange =
                        NetworkJson.json.decodeFromJsonElement(PaceRangeDto.serializer(), json.getValue("firstPaceRange")).let {
                            PaceRange(fastSecPerKm = it.fastSecPerKm, slowSecPerKm = it.slowSecPerKm)
                        },
                    maxStageNumber = json.getValue("maxStageNumber").jsonPrimitive.intOrNull!!,
                    ruleVersion = json.text("ruleVersion"),
                    createdAt = Instant.parse(json.text("createdAt")),
                    appliedAt = Instant.parse(json.text("appliedAt")),
                    revision = 0,
                    updatedAt = restoredAt,
                    appliedProfileGoal =
                        (json["appliedProfileGoal"] as? JsonObject)?.let {
                            AppliedProfileGoal(
                                axis = Axis.valueOf(it.text("axis")),
                                goal = (it["goal"] as? JsonObject)?.let(::goal),
                                targetDistanceMeters = it.double("targetDistanceMeters"),
                            )
                        },
                    // stage-2.0.0 여정 필드. stage-1.x 사다리는 적지 않는다.
                    journeyId = json.id("journeyId"),
                    journeyIndex = json.value("journeyIndex")?.intOrNull,
                    kind = json.value("kind")?.contentOrNull?.let(JourneyKind::valueOf),
                    fixedDurationMs = json.value("fixedDurationMs")?.longOrNull,
                    finalTargetDistanceMeters = json.double("finalTargetDistanceMeters"),
                    finalTargetRecordMs = json.value("finalTargetRecordMs")?.longOrNull,
                    journeyGoal = (json["journeyGoal"] as? JsonObject)?.let(::goal),
                    intermediateGoal = json.value("intermediateGoal")?.booleanOrNull,
                    previousLadderId = json.id("previousLadderId"),
                    startVdot = json.double("startVdot"),
                    firstGap = json.double("firstGap"),
                )
            }.getOrElse { return DomainResult.Failure(DomainError.Validation("stageLadder")) }
        return ladder.validate()
    }

    private fun goal(element: JsonElement): Goal =
        NetworkJson.json.decodeFromJsonElement(GoalDto.serializer(), element).let {
            Goal(Axis.valueOf(it.axis), it.durationMs, it.distanceMeters, it.targetTimeMs, it.targetWeightKg, it.periodWeeks)
        }

    private fun id(value: Id?): JsonElement = value?.let { JsonPrimitive(it.toString()) } ?: JsonNull

    private fun JsonObject.text(key: String): String = getValue(key).jsonPrimitive.content

    private fun JsonObject.double(key: String): Double? = value(key)?.doubleOrNull

    private fun JsonObject.value(key: String): JsonPrimitive? = (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }

    private fun JsonObject.id(key: String): Id? =
        (this[key] as? JsonPrimitive)
            ?.takeIf {
                it !is JsonNull
            }?.contentOrNull
            ?.let { Id(UUID.fromString(it)) }
}
