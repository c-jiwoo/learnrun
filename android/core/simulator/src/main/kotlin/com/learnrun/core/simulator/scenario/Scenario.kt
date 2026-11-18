package com.learnrun.core.simulator.scenario

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import java.time.OffsetDateTime
import java.time.ZoneId

// 시나리오 파일 계약 1.0.0(contracts/scenario-format.md)을 읽은 결과다. 파일에서 읽을 때는 ScenarioParser만 쓴다.
// 실행 중 바뀌지 않는 정의라 모두 불변이다. 조작 이력은 원본을 고치지 않고 새 revision으로 내보낸다(T063).

/** 하나의 실행 정의. 같은 Scenario로 여러 실행을 만든다. */
data class Scenario(
    val schemaVersion: String,
    val scenarioId: String,
    val revision: Int,
    val name: String,
    val seed: Long,
    val generatorVersion: String,
    val baseline: Baseline,
    /** 001·005·009·013 계약 값의 고정 사본. 015는 내용을 새로 정의하지 않고 그대로 넘긴다. */
    val initialData: JsonObject,
    val clock: ScenarioClock,
    val endAtMs: Long,
    val inputIntervalMs: Long,
    val initialSpeed: Int,
    val runner: VirtualRunner,
    val course: VirtualCourse,
    /** (atMs, order) 오름차순이다. */
    val events: List<ScheduledEvent>,
    val recovery: Recovery?,
    val capabilities: Map<Feature, Capability>,
    val comparison: Comparison,
    val expected: Expected,
    /** 결과별 시나리오의 목표 대비 비율(FR-039). 없으면 지금 계정 상태에서도 시나리오 값을 그대로 쓴다. */
    val outcome: ScenarioOutcome? = null,
) {
    companion object {
        const val SCHEMA_VERSION = "1.0.0"
        const val GENERATOR_VERSION = "simulator-1"
    }
}

data class Baseline(
    val appVersion: String,
    /** 기능 이름 → 규칙 버전. */
    val ruleVersions: Map<String, String>,
    /** 정규화한 initialData의 SHA-256(소문자 hex). */
    val initialDataHash: String,
)

/** 가상 시간의 기준. 벽시계 시작, 시간대, 부팅 뒤 경과 시간 원점, 부팅 횟수를 함께 고정한다(research 3절). */
data class ScenarioClock(
    val startedAt: OffsetDateTime,
    val zoneId: ZoneId,
    val monotonicOriginNanos: Long,
    val bootCount: Int,
)

data class Recovery(
    val resumeAtMs: Long,
)

enum class Feature(
    val wireName: String,
) {
    TRACKING("tracking"),
    FATIGUE("fatigue"),
    REPORT("report"),
    WATCH("watch"),
}

/** SAMPLE은 의존 기능이 없을 때의 별도 결과라 통합 통과로 세지 않는다. */
enum class Capability { REQUIRED, UNUSED, SAMPLE }

data class Comparison(
    val precisionVersion: String,
    val recordIdentity: String,
)

data class Expected(
    /** 정규화 입력 배열의 SHA-256. */
    val inputDigest: String,
    val assertions: List<Assertion>,
)

data class Assertion(
    val id: String,
    val feature: Feature,
    val atMs: Long,
    val target: AssertionTarget,
    /** 결과 JSON Pointer. */
    val path: String,
    val operator: AssertionOperator,
    val value: JsonElement?,
)

enum class AssertionTarget { RECORD, TRANSITION, FATIGUE, REPORT, COACHING }

enum class AssertionOperator { EQUALS, COUNT, ABSENT }

enum class Fitness { BEGINNER, NORMAL, TRAINED }

enum class Movement { RUN, WALK, STOP }

/** 가상 러너 입력 기본값. maxHeartRateBpm은 생성 입력일 뿐 008·013 판정 상한을 바꾸지 않는다. */
data class VirtualRunner(
    val fitness: Fitness,
    val basePaceSecPerKm: Double,
    val baseHeartRateBpm: Double,
    val maxHeartRateBpm: Double,
    val baseCadenceSpm: Double,
    val movement: Movement,
    val walkPaceSecPerKm: Double,
    val walkCadenceSpm: Double,
    val overrides: RunnerOverrides,
    val fatigueCurve: FatigueCurve,
)

/** 항목별 직접 지정 값. null이면 자동 값을 쓴다. */
data class RunnerOverrides(
    val paceSecPerKm: Double? = null,
    val heartRateBpm: Double? = null,
    val cadenceSpm: Double? = null,
)

/** 시작 시각의 자동 값에서 끝값까지 선형으로 바뀐 뒤 유지한다. */
data class FatigueCurve(
    val enabled: Boolean,
    val startAtMs: Long,
    val durationMs: Long,
    val endPaceSecPerKm: Double,
    val endHeartRateBpm: Double,
    val endCadenceSpm: Double?,
)

data class CoursePoint(
    val lat: Double,
    val lon: Double,
    val altitudeMeters: Double,
)

/** 한 바퀴 거리 기준 [fromMeters, toMeters) 구간 설정. 마지막 구간만 끝점을 포함한다. */
data class CourseSection(
    val sectionId: String,
    val fromMeters: Double,
    val toMeters: Double,
    val fromAltitudeMeters: Double,
    val toAltitudeMeters: Double,
    /** 바람이 불어오는 방위 [0, 360). */
    val windFromDegrees: Double,
    val windMps: Double,
    val gpsErrorMeters: Double,
    val gpsOutage: Boolean,
)

data class VirtualCourse(
    val courseId: String,
    val revision: Int,
    val name: String,
    val points: List<CoursePoint>,
    /** 앱이 points로 다시 계산한 한 바퀴 거리. 파일에 적힌 값을 그대로 믿지 않는다. */
    val totalDistanceMeters: Double,
    val repeatCount: Int,
    /** fromMeters 오름차순, 서로 겹치지 않는다. */
    val sections: List<CourseSection>,
)

enum class BatteryTarget { PHONE, WATCH }

enum class RunAction { PAUSE, RESUME, FINISH }

enum class OverrideField { PACE, HEART_RATE, CADENCE }

/** 예약 이벤트. 지속 이벤트는 [atMs, atMs + durationMs) 동안 유효하다. */
data class ScheduledEvent(
    val eventId: String,
    val atMs: Long,
    val order: Int,
    val durationMs: Long?,
    val payload: EventPayload,
) {
    val endAtMs: Long? get() = durationMs?.let { atMs + it }
}

sealed interface EventPayload {
    /** [value]가 null이면 자동 값으로 돌아간다. fault면 정상 범위 밖 값도 허용한다. */
    data class RunnerOverride(
        val field: OverrideField,
        val value: Double?,
        val fault: Boolean,
    ) : EventPayload

    data class FatigueCurveChange(
        val curve: FatigueCurve,
    ) : EventPayload

    data class MovementChange(
        val state: Movement,
        val walkPaceSecPerKm: Double?,
        val walkCadenceSpm: Double?,
    ) : EventPayload

    /** fix만 빠진다. 위치 서비스 OFF가 아니다. */
    data class GpsOutage(
        val outageId: String,
    ) : EventPayload

    /** 전송만 끊긴다. 측정은 계속한다. */
    data class WatchDisconnect(
        val outageId: String,
    ) : EventPayload

    data class OutageEnd(
        val outageId: String,
    ) : EventPayload

    data class Battery(
        val target: BatteryTarget,
        val percent: Int,
    ) : EventPayload

    data class RunCommand(
        val action: RunAction,
    ) : EventPayload
}
