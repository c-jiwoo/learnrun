package com.learnrun.app.simulator

import com.learnrun.core.data.network.NetworkJson
import com.learnrun.core.data.network.dto.RunStartDto
import com.learnrun.core.data.network.dto.toStartDto
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.run.Judgement
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.run.SyncState
import com.learnrun.core.domain.model.run.Tracking
import com.learnrun.core.domain.port.StartRequest
import com.learnrun.core.fixtures.tracking.TrackReplaySource
import com.learnrun.core.fixtures.tracking.TrackingStarts
import com.learnrun.core.simulator.scenario.Baseline
import com.learnrun.core.simulator.scenario.CanonicalJson
import com.learnrun.core.simulator.scenario.Capability
import com.learnrun.core.simulator.scenario.Comparison
import com.learnrun.core.simulator.scenario.CoursePoint
import com.learnrun.core.simulator.scenario.EventPayload
import com.learnrun.core.simulator.scenario.Expected
import com.learnrun.core.simulator.scenario.FatigueCurve
import com.learnrun.core.simulator.scenario.Feature
import com.learnrun.core.simulator.scenario.Fitness
import com.learnrun.core.simulator.scenario.Movement
import com.learnrun.core.simulator.scenario.RunAction
import com.learnrun.core.simulator.scenario.RunnerOverrides
import com.learnrun.core.simulator.scenario.Scenario
import com.learnrun.core.simulator.scenario.ScenarioClock
import com.learnrun.core.simulator.scenario.ScenarioParser
import com.learnrun.core.simulator.scenario.ScheduledEvent
import com.learnrun.core.simulator.scenario.VirtualCourse
import com.learnrun.core.simulator.scenario.VirtualRunner
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * harness 테스트용 시나리오. 시작 조건은 006 테스트 fixture(TrackingStarts)를 001 RunStart wire 값으로 바꿔 넣는다.
 * 파일 계약 검증은 core:simulator ScenarioParserTest가 하므로 여기서는 모델을 바로 만든다.
 */
object HarnessScenarios {
    /** 직선 왕복이 아닌 한 방향 직선. 정상 페이스로 30분을 달려도 끝나지 않는 길이다. */
    private val straight =
        listOf(
            CoursePoint(37.50, 127.00, 10.0),
            CoursePoint(37.50, 127.08, 10.0),
        )

    fun startCondition(request: StartRequest = TrackingStarts.maintenance25Min()): JsonObject {
        val record =
            RunRecord(
                id = request.runId!!,
                userId = Id(java.util.UUID(0, 0)),
                kind = request.kind,
                goalSnapshot = request.goalSnapshot!!,
                mode = request.mode,
                startedAt = request.startedAt ?: TrackReplaySource.DEFAULT_START,
                start = request.startSnapshot!!,
                phonePosition = request.phonePosition,
                checkIn = null,
                tracking = Tracking.empty(),
                report = null,
                judgement = Judgement.initial(),
                syncState = SyncState.PENDING,
            )
        return buildJsonObject {
            put("start", NetworkJson.json.encodeToJsonElement(RunStartDto.serializer(), record.toStartDto()))
            put("policyInput", JsonNull)
        }
    }

    fun scenario(
        endAtMs: Long = 120_000,
        paceSecPerKm: Double = 435.0,
        events: List<ScheduledEvent> = emptyList(),
        seed: Long = 1,
        request: StartRequest = TrackingStarts.maintenance25Min(),
    ): Scenario {
        val initialData =
            buildJsonObject {
                put("profile", JsonNull)
                put("history", buildJsonArray { })
                put("checkIn", JsonNull)
                put("weather", buildJsonArray { })
                put("startCondition", startCondition(request))
                put("stage", JsonNull)
                put(
                    "externalResponses",
                    buildJsonObject {
                        put("weather", JsonNull)
                        put("dem", JsonNull)
                        put("watchRetry", JsonNull)
                        put("healthConnect", JsonNull)
                    },
                )
            }
        val startedAt = (request.startedAt ?: TrackReplaySource.DEFAULT_START).atOffset(ZoneOffset.UTC)
        return Scenario(
            schemaVersion = Scenario.SCHEMA_VERSION,
            scenarioId = "harness",
            revision = 1,
            name = "harness",
            seed = seed,
            generatorVersion = Scenario.GENERATOR_VERSION,
            baseline = Baseline("test", mapOf("tracking" to "test"), CanonicalJson.sha256(initialData)),
            initialData = initialData,
            clock = ScenarioClock(startedAt, ZoneId.of("Asia/Seoul"), monotonicOriginNanos = 0, bootCount = 1),
            endAtMs = endAtMs,
            inputIntervalMs = 1_000,
            initialSpeed = 1,
            runner =
                VirtualRunner(
                    fitness = Fitness.NORMAL,
                    basePaceSecPerKm = paceSecPerKm,
                    baseHeartRateBpm = 150.0,
                    maxHeartRateBpm = 190.0,
                    baseCadenceSpm = 170.0,
                    movement = Movement.RUN,
                    walkPaceSecPerKm = 720.0,
                    walkCadenceSpm = 100.0,
                    overrides = RunnerOverrides(),
                    fatigueCurve = FatigueCurve(false, 0, 1, paceSecPerKm, 150.0, null),
                ),
            course = VirtualCourse("straight", 1, "직선", straight, ScenarioParser.lapDistanceMeters(straight), 1, emptyList()),
            events = events + ScheduledEvent("finish", endAtMs, 0, null, EventPayload.RunCommand(RunAction.FINISH)),
            recovery = null,
            capabilities = Feature.entries.associateWith { if (it == Feature.TRACKING) Capability.REQUIRED else Capability.UNUSED },
            comparison = Comparison(Scenario.GENERATOR_VERSION, "logical-mapping"),
            expected = Expected("0".repeat(64), emptyList()),
        )
    }
}
