package com.learnrun.app.simulator

import com.learnrun.core.data.network.NetworkJson
import com.learnrun.core.data.network.dto.CheckInDto
import com.learnrun.core.data.network.dto.RunDto
import com.learnrun.core.data.network.dto.RunStartDto
import com.learnrun.core.data.network.dto.SectionRevisionsDto
import com.learnrun.core.data.network.dto.WeatherHourDto
import com.learnrun.core.data.network.dto.toDomain
import com.learnrun.core.domain.assessment.AssessmentPlanFactory
import com.learnrun.core.domain.assessment.AssessmentStartMapper
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.common.flatMap
import com.learnrun.core.domain.common.map
import com.learnrun.core.domain.common.validationFailure
import com.learnrun.core.domain.interval.HeartRateBasis
import com.learnrun.core.domain.interval.IntervalPlanInput
import com.learnrun.core.domain.interval.IntervalPlanner
import com.learnrun.core.domain.model.Experience
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.PhonePosition
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.UserProfile
import com.learnrun.core.domain.model.run.CheckInInput
import com.learnrun.core.domain.model.run.IntervalSource
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.run.RunStartSnapshot
import com.learnrun.core.domain.model.run.WeatherHour
import com.learnrun.core.domain.model.stage.StageState
import com.learnrun.core.domain.port.StartRequest
import com.learnrun.core.domain.stage.model.ResolvedRunTarget
import com.learnrun.core.domain.stage.model.RunSelection
import com.learnrun.core.domain.stage.model.RunSlotKind
import com.learnrun.core.domain.stage.model.StageReadiness
import com.learnrun.core.domain.stage.model.StageSelection
import com.learnrun.core.domain.stage.model.TodayRunPlan
import com.learnrun.core.domain.stage.usecase.ResolveRunSelection
import com.learnrun.core.domain.tracking.NoPolicyInput
import com.learnrun.core.domain.tracking.PolicyInput
import com.learnrun.core.domain.tracking.RunStartRequest
import com.learnrun.core.simulator.scenario.Scenario
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonPrimitive
import java.time.Instant
import java.util.UUID

/**
 * 시나리오 initialData의 시작 조건(research 생성 규약)을 001 기록으로 읽는다.
 * `startCondition.start`는 001 OpenAPI RunStart 값 그대로이고, 시작 날씨는 `initialData.weather`(WeatherHour 배열)다.
 * 해석은 core:data의 001 wire decoder를 그대로 써서 015가 같은 필드를 새로 정의하지 않는다.
 */
object SimulatorStart {
    /** 시나리오의 논리 기록 ID. 실제 runId와는 결과 비교 때 이 이름으로 대응한다. */
    const val LOGICAL_RECORD_ID = "record-1"

    /** 같은 시나리오면 같은 runId가 나오게 시나리오 ID와 논리 기록 ID로 정한다. JVM 재생에서만 쓴다. */
    fun deterministicRunId(scenario: Scenario): Id =
        Id(UUID.nameUUIDFromBytes("${scenario.scenarioId}|$LOGICAL_RECORD_ID".toByteArray(Charsets.UTF_8)))

    fun record(
        scenario: Scenario,
        runId: Id,
        userId: Id,
    ): DomainResult<RunRecord> {
        val condition =
            scenario.initialData["startCondition"] as? JsonObject
                ?: return DomainResult.Failure(DomainError.Validation("initialData.startCondition"))
        val start =
            runCatching { NetworkJson.json.decodeFromJsonElement(RunStartDto.serializer(), condition.getValue("start")) }
                .getOrElse { return DomainResult.Failure(DomainError.Validation("initialData.startCondition.start")) }
        val dto =
            RunDto(
                id = runId.value,
                userId = userId.value,
                contractVersion = NetworkJson.CONTRACT_VERSION,
                start = start,
                tracking = null,
                report = null,
                judgement = null,
                sectionRevisions = SectionRevisionsDto(start = 1, tracking = 0, report = 0, judgement = 0),
                revision = 1,
                updatedAt = start.startedAt,
            )
        return dto.toDomain()
    }

    /**
     * 정책 입력. 인터벌이면 `startCondition.policyInput`의 007 IntervalPlanInput(contracts/interval-plan.md)으로 실제 IntervalPlanner가 구성을 만든다.
     * 다른 종류는 입력이 없다(null이어야 한다).
     */
    fun policyInput(
        scenario: Scenario,
        kind: RunKind,
    ): DomainResult<PolicyInput> {
        val element = (scenario.initialData["startCondition"] as? JsonObject)?.get("policyInput")
        if (kind != RunKind.INTERVAL) {
            return if (element == null || element is JsonNull) DomainResult.Success(NoPolicyInput) else invalid("policyInput")
        }
        val input = element as? JsonObject ?: return invalid("policyInput")
        val plan =
            runCatching {
                IntervalPlanInput(
                    selectedKind = RunKind.valueOf(input.text("selectedKind")),
                    source = IntervalSource.valueOf(input.text("source")),
                    experience = Experience.valueOf(input.text("experience")),
                    selectedStageNumber = input.number("selectedStageNumber").toInt(),
                    stageTargetPace =
                        (input.getValue("stageTargetPace") as JsonObject).let {
                            PaceRange(fastSecPerKm = it.number("fastSecPerKm"), slowSecPerKm = it.number("slowSecPerKm"))
                        },
                    mode = RunMode.valueOf(input.text("mode")),
                    heartRateBasis =
                        (input["heartRateBasis"] as? JsonObject)?.let {
                            HeartRateBasis(
                                maxHeartRate = it.number("maxHeartRate").toInt(),
                                estimated = it.getValue("estimated").jsonPrimitive.boolean,
                            )
                        },
                )
            }.getOrElse { return invalid("policyInput") }
        return IntervalPlanner.build(plan)
    }

    private fun JsonObject.text(key: String): String = getValue(key).jsonPrimitive.content

    private fun JsonObject.number(key: String): Double = getValue(key).jsonPrimitive.double

    private fun invalid(field: String): DomainResult<Nothing> =
        DomainResult.Failure(DomainError.Validation("initialData.startCondition.$field"))

    /** 시나리오 시작 조건으로 만든 006·004 시작 요청. 실제 시작 때 runId는 새로 만든다. */
    fun startRequest(
        scenario: Scenario,
        record: RunRecord,
        runId: Id,
    ): StartRequest =
        StartRequest(
            runId = runId,
            kind = record.kind,
            goalSnapshot = record.goalSnapshot,
            mode = record.mode,
            phonePosition = record.phonePosition,
            checkIn = null,
            autoPause = record.start.autoPause ?: true,
            weather = weather(scenario),
            startSnapshot = record.start.copy(runId = runId),
        )

    /**
     * 앱이 준비한 시작 조건에서 시나리오 시작 조건과 다른 항목 이름. 비어 있으면 같다(scenario-format 초기 데이터).
     * 스테이지 달리기는 004가 저장된 사다리로 목표·페이스를 다시 정하므로 그 결과가 시나리오와 같아야 한다.
     */
    fun startMismatches(
        expected: RunRecord,
        prepared: RunStartSnapshot,
    ): List<String> {
        val start = expected.start
        return buildList {
            if (prepared.axis != start.axis) add("axis")
            if (prepared.targetDistanceMeters != start.targetDistanceMeters) add("targetDistanceMeters")
            if (prepared.ladderId != start.ladderId) add("ladderId")
            if (prepared.currentStageNumber != start.currentStageNumber) add("currentStageNumber")
            if (prepared.selectedStageNumber != start.selectedStageNumber) add("selectedStageNumber")
            if (prepared.challengeStageNumber != start.challengeStageNumber) add("challengeStageNumber")
            if (prepared.challengeGoal != start.challengeGoal) add("challengeGoal")
            if (prepared.targetPace != start.targetPace) add("targetPace")
            if (prepared.autoPause != start.autoPause) add("autoPause")
            prepared.preparedGoalSnapshot?.let { if (it.goal != expected.goalSnapshot.goal) add("goal") }
        }
    }

    /**
     * "지금 계정 상태 그대로" 시작 요청(T105, FR-033, research §14). 시나리오 initialData를 복원하지 않고 앱 시작 준비 화면(005)과 같은 경로로 만든다.
     * ASSESSMENT는 003 측정 계획([profile]·[stage]), MAINTENANCE·CHALLENGE·INTERVAL은 004 오늘 계획([plan])의 현재 단계와
     * 체크인(시나리오 initialData.checkIn, 없으면 통증 없음·피로 3)이다. 운동 방식은 시나리오 시작 조건을 따라 가상 입력과 맞춘다.
     */
    fun currentAccountRequest(
        scenario: Scenario,
        kind: RunKind,
        mode: RunMode,
        profile: UserProfile,
        stage: StageState?,
        plan: TodayRunPlan?,
        now: Instant,
    ): DomainResult<RunStartRequest> {
        val position = if (mode == RunMode.PHONE) profile.defaultPhonePosition ?: PhonePosition.POCKET else null
        val weather = weather(scenario)
        if (kind == RunKind.ASSESSMENT) {
            // 스테이지가 없으면 첫 측정, 있으면 재측정이다(003).
            return AssessmentPlanFactory
                .create(profile, stage)
                .flatMap { assessment ->
                    AssessmentStartMapper.toStartRequest(assessment, mode, position, profile.autoPause)
                }.map { RunStartRequest(it.copy(weather = weather), NoPolicyInput) }
        }
        val today = plan ?: return validationFailure(ValidationCodes.REQUIRED, "todayPlan")
        val selection = RunSelection(RunSlotKind.valueOf(kind.name), StageSelection.Current)
        val target =
            when (val resolved = currentAccountTarget(kind, today)) {
                is DomainResult.Success -> resolved.value
                is DomainResult.Failure -> return resolved
            }
        val policy: PolicyInput =
            if (kind == RunKind.INTERVAL) {
                val experience = profile.experience ?: return validationFailure(ValidationCodes.REQUIRED, "experience")
                val source =
                    if (today.defaultSelection?.kind ==
                        RunSlotKind.INTERVAL
                    ) {
                        IntervalSource.PLACEMENT
                    } else {
                        IntervalSource.USER_SELECTED
                    }
                when (
                    val interval =
                        IntervalPlanner.build(
                            IntervalPlanInput(
                                RunKind.INTERVAL,
                                source,
                                experience,
                                target.selectedStageNumber,
                                target.paceRange,
                                mode,
                                null,
                            ),
                        )
                ) {
                    is DomainResult.Success -> interval.value
                    is DomainResult.Failure -> return interval
                }
            } else {
                NoPolicyInput
            }
        val start =
            StartRequest(
                runId = null,
                kind = kind,
                goalSnapshot = null,
                mode = mode,
                phonePosition = position,
                checkIn = checkIn(scenario, now),
                autoPause = profile.autoPause,
                weather = weather,
                selection = selection,
                preparedPlanVersion = today.version,
            )
        return DomainResult.Success(RunStartRequest(start, policy))
    }

    /**
     * 지금 계정 상태에서 [kind] 달리기의 004 목표(현재 단계 목표, 기록 도전이면 바로 다음 단계 목표와 그 페이스).
     * 앱 시작 준비 화면과 같이 오늘 계획을 [ResolveRunSelection]으로 해석한다. 측정은 오늘 계획을 쓰지 않아 대상이 아니다.
     */
    fun currentAccountTarget(
        kind: RunKind,
        plan: TodayRunPlan?,
    ): DomainResult<ResolvedRunTarget> {
        val today = plan ?: return validationFailure(ValidationCodes.REQUIRED, "todayPlan")
        if (today.readiness != StageReadiness.READY) return validationFailure(today.readiness.name, "readiness")
        return ResolveRunSelection()(today, RunSelection(RunSlotKind.valueOf(kind.name), StageSelection.Current))
    }

    /** 시나리오 시작 조건의 달리기 종류. 읽지 못하면 null이다. */
    fun kind(scenario: Scenario): RunKind? =
        ((scenario.initialData["startCondition"] as? JsonObject)?.get("start") as? JsonObject)
            ?.get("kind")
            ?.jsonPrimitive
            ?.contentOrNull
            ?.let { name -> RunKind.entries.firstOrNull { it.name == name } }

    /** 시나리오 initialData.checkIn(001 CheckIn). 없으면 통증 없음·피로 3이다. */
    fun checkIn(
        scenario: Scenario,
        now: Instant,
    ): CheckInInput {
        val dto =
            (scenario.initialData["checkIn"] as? JsonObject)?.let {
                runCatching { NetworkJson.json.decodeFromJsonElement(CheckInDto.serializer(), it) }.getOrNull()
            }
        return dto?.let { CheckInInput(it.pain, it.painAreas ?: listOfNotNull(it.painArea), it.fatigue, now) }
            ?: CheckInInput(pain = false, painAreas = emptyList(), fatigue = DEFAULT_FATIGUE, recordedAt = now)
    }

    private const val DEFAULT_FATIGUE = 3

    fun weather(scenario: Scenario): List<WeatherHour> {
        val element = scenario.initialData["weather"] ?: return emptyList()
        return NetworkJson.json
            .decodeFromJsonElement(ListSerializer(WeatherHourDto.serializer()), element)
            .map { WeatherHour(at = it.at, windSpeedMps = it.windSpeedMps, windDirectionDegrees = it.windDirectionDegrees) }
    }
}
