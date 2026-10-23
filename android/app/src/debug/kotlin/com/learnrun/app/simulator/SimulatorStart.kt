package com.learnrun.app.simulator

import com.learnrun.core.data.network.NetworkJson
import com.learnrun.core.data.network.dto.RunDto
import com.learnrun.core.data.network.dto.RunStartDto
import com.learnrun.core.data.network.dto.SectionRevisionsDto
import com.learnrun.core.data.network.dto.WeatherHourDto
import com.learnrun.core.data.network.dto.toDomain
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.run.WeatherHour
import com.learnrun.core.simulator.scenario.Scenario
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonObject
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

    fun weather(scenario: Scenario): List<WeatherHour> {
        val element = scenario.initialData["weather"] ?: return emptyList()
        return NetworkJson.json
            .decodeFromJsonElement(ListSerializer(WeatherHourDto.serializer()), element)
            .map { WeatherHour(at = it.at, windSpeedMps = it.windSpeedMps, windDirectionDegrees = it.windDirectionDegrees) }
    }
}
