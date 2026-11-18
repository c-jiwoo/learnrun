package com.learnrun.core.simulator.scenario

import com.learnrun.core.domain.tracking.Geo
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeParseException

enum class ScenarioErrorCode {
    INVALID_JSON,
    DUPLICATE_KEY,
    UNKNOWN_FIELD,
    MISSING_FIELD,
    INVALID_VALUE,
    OUT_OF_RANGE,
    VERSION_UNSUPPORTED,
    SIZE_LIMIT,
    BASELINE_MISMATCH,
    DUPLICATE_ID,
    DUPLICATE_ORDER,
    EVENT_ORDER,
    OVERLAPPING_SECTION,
    ALTITUDE_MISMATCH,
    UNKNOWN_OUTAGE,
    PAST_TIME,
    MISSING_FINISH,
    MISSING_ASSERTION,
}

/** 검증 오류 하나. path는 `$.events[2].order` 같은 JSON 경로다. */
data class ScenarioError(
    val path: String,
    val code: ScenarioErrorCode,
    val message: String,
)

sealed interface ScenarioParseResult {
    data class Valid(
        val scenario: Scenario,
    ) : ScenarioParseResult

    /** 오류가 하나라도 있으면 아무것도 받아들이지 않는다. */
    data class Invalid(
        val errors: List<ScenarioError>,
    ) : ScenarioParseResult
}

/** 앱 빌드가 기대하는 기준 버전. 시나리오 baseline과 다르면 BASELINE_MISMATCH로 거절한다. */
data class ExpectedBaseline(
    val appVersion: String,
    val ruleVersions: Map<String, String>,
)

/**
 * 시나리오 파일 계약 1.0.0 parser·검증기. 앱과 JVM이 같은 것을 쓴다.
 * 모르는 버전·미지 필드·중복 키·비유한 숫자를 거절하고, 찾은 오류를 모두 경로와 함께 돌려준다.
 */
object ScenarioParser {
    const val MAX_BYTES = 4 * 1024 * 1024
    const val MAX_EVENTS = 10_000
    const val MAX_POINTS = 100_000
    const val MAX_REPEAT = 1_000
    val SPEEDS = setOf(1, 10, 60)

    // 지속 시간이 있어야 하는 이벤트와 지정할 수 있는 이벤트.
    private val DURATION_REQUIRED = setOf("GPS_OUTAGE", "WATCH_DISCONNECT")
    private val DURATION_ALLOWED = DURATION_REQUIRED + "BATTERY"

    fun parse(
        text: String,
        expectedBaseline: ExpectedBaseline? = null,
    ): ScenarioParseResult {
        if (text.toByteArray(Charsets.UTF_8).size > MAX_BYTES) {
            return invalid(ScenarioError("$", ScenarioErrorCode.SIZE_LIMIT, "시나리오 파일은 ${MAX_BYTES}바이트 이하여야 한다"))
        }
        val json = StrictJson.parse(text)
        val root = json.element ?: return ScenarioParseResult.Invalid(json.errors)
        val errors = json.errors.toMutableList()
        if (root !is JsonObject) return invalid(ScenarioError("$", ScenarioErrorCode.INVALID_VALUE, "최상위는 JSON 객체여야 한다"))
        val scenario = Reader(errors, expectedBaseline).scenario(Node(root, "$"))
        return if (errors.isEmpty() && scenario != null) ScenarioParseResult.Valid(scenario) else ScenarioParseResult.Invalid(errors)
    }

    /** 코스 객체 하나만 읽는다. 시나리오 안의 코스와 같은 규칙이다(CourseValidator). 오류가 있으면 코스는 null이다. */
    fun parseCourse(obj: JsonObject): Pair<VirtualCourse?, List<ScenarioError>> {
        val errors = mutableListOf<ScenarioError>()
        val course = Reader(errors, null).course(Node(obj, "$"))
        return course.takeIf { errors.isEmpty() } to errors
    }

    /** 한 바퀴 거리(m). parser와 코스 보간이 같은 계산을 쓴다. */
    fun lapDistanceMeters(points: List<CoursePoint>): Double =
        points.zipWithNext().sumOf { (a, b) -> Geo.distanceMeters(a.lat, a.lon, b.lat, b.lon) }

    private fun invalid(error: ScenarioError) = ScenarioParseResult.Invalid(listOf(error))

    private class Node(
        val obj: JsonObject,
        val path: String,
    ) {
        val read = mutableSetOf<String>()

        fun at(key: String) = "$path.$key"
    }

    private class Reader(
        private val errors: MutableList<ScenarioError>,
        private val expectedBaseline: ExpectedBaseline?,
    ) {
        fun scenario(root: Node): Scenario? {
            val schemaVersion = string(root, "schemaVersion") ?: return null
            if (schemaVersion != Scenario.SCHEMA_VERSION) {
                error(
                    root.at("schemaVersion"),
                    ScenarioErrorCode.VERSION_UNSUPPORTED,
                    "schemaVersion은 ${Scenario.SCHEMA_VERSION}만 읽는다: $schemaVersion",
                )
                return null
            }
            val scenarioId = nonBlank(root, "scenarioId")
            val revision = int(root, "revision")?.also { atLeast(root.at("revision"), it.toLong(), 1) }
            val name = nonBlank(root, "name")
            val seed = decimalLong(root, "seed")
            val generatorVersion = string(root, "generatorVersion")
            if (generatorVersion != null && generatorVersion != Scenario.GENERATOR_VERSION) {
                error(
                    root.at("generatorVersion"),
                    ScenarioErrorCode.VERSION_UNSUPPORTED,
                    "generatorVersion은 ${Scenario.GENERATOR_VERSION}만 읽는다: $generatorVersion",
                )
            }
            val initialData = obj(root, "initialData")?.let { initialData(it) }
            val baseline = obj(root, "baseline")?.let { baseline(it, initialData) }
            val clock = obj(root, "clock")?.let { clock(it) }
            val endAtMs = long(root, "endAtMs")?.also { positive(root.at("endAtMs"), it) }?.takeIf { it > 0 }
            val inputIntervalMs = long(root, "inputIntervalMs")?.also { positive(root.at("inputIntervalMs"), it) }
            val initialSpeed =
                int(root, "initialSpeed")?.also {
                    if (it !in SPEEDS) error(root.at("initialSpeed"), ScenarioErrorCode.OUT_OF_RANGE, "initialSpeed는 1, 10, 60 중 하나다")
                }
            val runner = obj(root, "runner")?.let { runner(it, endAtMs) }
            val course = obj(root, "course")?.let { course(it) }
            val events = array(root, "events")?.let { events(it, root.at("events"), endAtMs, runner) }
            val recovery = optionalObj(root, "recovery")?.let { recovery(it, endAtMs) }
            val capabilities = obj(root, "capabilities")?.let { capabilities(it) }
            val comparison = obj(root, "comparison")?.let { comparison(it) }
            val expected = obj(root, "expected")?.let { expected(it, endAtMs, capabilities) }
            val outcome = optionalObj(root, "outcome")?.let { outcome(it) }
            finish(root)
            if (errors.isNotEmpty()) return null
            return Scenario(
                schemaVersion = schemaVersion,
                scenarioId = scenarioId!!,
                revision = revision!!,
                name = name!!,
                seed = seed!!,
                generatorVersion = generatorVersion!!,
                baseline = baseline!!,
                initialData = initialData!!,
                clock = clock!!,
                endAtMs = endAtMs!!,
                inputIntervalMs = inputIntervalMs!!,
                initialSpeed = initialSpeed!!,
                runner = runner!!,
                course = course!!,
                events = events!!,
                recovery = recovery,
                capabilities = capabilities!!,
                comparison = comparison!!,
                expected = expected!!,
                outcome = outcome,
            )
        }

        // 결과별 시나리오 비율(FR-039). 키는 모두 적고, 쓰지 않는 lengthRatio·swing·fatigue는 null로 둔다.
        private fun outcome(node: Node): ScenarioOutcome? {
            val lengthRatio =
                if (require(node, "lengthRatio") && node.obj["lengthRatio"] !is JsonNull) positiveDouble(node, "lengthRatio") else null
            val pace = obj(node, "pace")?.let { outcomePace(it) }
            val swing =
                optionalObj(node, "swing", presenceRequired = true)?.let { swing ->
                    val swingPace = obj(swing, "pace")?.let { outcomePace(it) }
                    val every = positiveDouble(swing, "everyMeters")
                    finish(swing)
                    if (swingPace != null && every != null) OutcomeSwing(swingPace, every) else null
                }
            val fatigue =
                optionalObj(node, "fatigue", presenceRequired = true)?.let { fatigue ->
                    val start =
                        double(fatigue, "startRatio")?.also {
                            if (it <= 0.0 || it >= 1.0) {
                                error(fatigue.at("startRatio"), ScenarioErrorCode.OUT_OF_RANGE, "startRatio는 0보다 크고 1보다 작다")
                            }
                        }
                    val endPace = obj(fatigue, "endPace")?.let { outcomePace(it) }
                    finish(fatigue)
                    if (start != null && endPace != null && !fatigue.hasError()) OutcomeFatigue(start, endPace) else null
                }
            finish(node)
            return if (pace != null && !node.hasError()) ScenarioOutcome(lengthRatio, pace, swing, fatigue) else null
        }

        private fun outcomePace(node: Node): OutcomePace? {
            val anchor = enum<PaceAnchor>(node, "anchor")
            val offset =
                double(node, "offsetRatio")?.also {
                    if (it <= -1.0) error(node.at("offsetRatio"), ScenarioErrorCode.OUT_OF_RANGE, "offsetRatio는 -1보다 커야 한다")
                }
            finish(node)
            return if (anchor != null && offset != null && !node.hasError()) OutcomePace(anchor, offset) else null
        }

        private fun initialData(node: Node): JsonObject? {
            for (key in listOf("checkIn", "startCondition")) any(node, key)
            for (key in listOf("history", "weather")) array(node, key)
            // profile은 001 ProfileView, stage는 {foundation: 001 FoundationState, ladders: 004 StageLadder[]}다.
            // 내용은 실행 준비 때 소유 decoder가 검증하고, 여기서는 모양만 본다.
            optionalObj(node, "profile", presenceRequired = true)?.let { it.read.addAll(it.obj.keys) }
            optionalObj(node, "stage", presenceRequired = true)?.let { stage ->
                obj(stage, "foundation")?.let { it.read.addAll(it.obj.keys) }
                array(stage, "ladders")?.forEachIndexed { i, ladder -> asNode(ladder, "${stage.at("ladders")}[$i]") }
                finish(stage)
            }
            obj(node, "externalResponses")?.let { external ->
                for (key in listOf("weather", "dem", "watchRetry", "healthConnect")) {
                    optionalObj(external, key, presenceRequired = true)?.let { adapter ->
                        nonBlank(adapter, "contractVersion")
                        array(adapter, "responses")?.let { responses ->
                            responses.forEachIndexed { i, item ->
                                asNode(item, "${adapter.at("responses")}[$i]")?.let { response ->
                                    long(response, "atMs")?.also { atLeast(response.at("atMs"), it, 0) }
                                    nonBlank(response, "requestKey")
                                    any(response, "result")
                                    finish(response)
                                }
                            }
                        }
                        finish(adapter)
                    }
                }
                finish(external)
            }
            finish(node)
            return node.obj
        }

        private fun baseline(
            node: Node,
            initialData: JsonObject?,
        ): Baseline? {
            val appVersion = nonBlank(node, "appVersion")
            val ruleVersions =
                obj(node, "ruleVersions")?.let { rules ->
                    rules.obj.keys
                        .associateWith { key -> string(rules, key) ?: "" }
                        .also { finish(rules) }
                }
            val hash = sha256Field(node, "initialDataHash")
            finish(node)
            if (hash != null && initialData != null) {
                val actual = CanonicalJson.sha256(initialData)
                if (actual != hash) {
                    error(node.at("initialDataHash"), ScenarioErrorCode.BASELINE_MISMATCH, "initialData 해시가 다르다: 기대 $hash, 계산 $actual")
                }
            }
            if (expectedBaseline != null && appVersion != null && ruleVersions != null) {
                if (appVersion != expectedBaseline.appVersion) {
                    error(
                        node.at("appVersion"),
                        ScenarioErrorCode.BASELINE_MISMATCH,
                        "앱 버전이 다르다: 시나리오 $appVersion, 앱 ${expectedBaseline.appVersion}",
                    )
                }
                if (ruleVersions != expectedBaseline.ruleVersions) {
                    error(
                        node.at("ruleVersions"),
                        ScenarioErrorCode.BASELINE_MISMATCH,
                        "규칙 버전이 다르다: 시나리오 $ruleVersions, 앱 ${expectedBaseline.ruleVersions}",
                    )
                }
            }
            return if (appVersion != null && ruleVersions != null && hash != null) Baseline(appVersion, ruleVersions, hash) else null
        }

        private fun clock(node: Node): ScenarioClock? {
            val startedAt =
                string(node, "startedAt")?.let {
                    try {
                        OffsetDateTime.parse(it)
                    } catch (_: DateTimeParseException) {
                        fail(node.at("startedAt"), ScenarioErrorCode.INVALID_VALUE, "ISO-8601 offset 시각이어야 한다: $it")
                    }
                }
            val zoneId =
                string(node, "zoneId")?.let {
                    runCatching { ZoneId.of(it) }.getOrNull()
                        ?: fail(node.at("zoneId"), ScenarioErrorCode.INVALID_VALUE, "IANA 시간대가 아니다: $it")
                }
            val origin = decimalLong(node, "monotonicOriginNanos")?.also { atLeast(node.at("monotonicOriginNanos"), it, 0) }
            val bootCount = int(node, "bootCount")?.also { atLeast(node.at("bootCount"), it.toLong(), 0) }
            finish(node)
            return if (startedAt != null && zoneId != null && origin != null && bootCount != null) {
                ScenarioClock(startedAt, zoneId, origin, bootCount)
            } else {
                null
            }
        }

        private fun runner(
            node: Node,
            endAtMs: Long?,
        ): VirtualRunner? {
            val fitness = enum<Fitness>(node, "fitness")
            val basePace = positiveDouble(node, "basePaceSecPerKm")
            val maxHr = positiveDouble(node, "maxHeartRateBpm")
            val baseHr = positiveDouble(node, "baseHeartRateBpm")?.also { heartRateWithin(node.at("baseHeartRateBpm"), it, maxHr) }
            val baseCadence = positiveDouble(node, "baseCadenceSpm")
            val movement = enum<Movement>(node, "movement")
            val walkPace = positiveDouble(node, "walkPaceSecPerKm")
            val walkCadence = positiveDouble(node, "walkCadenceSpm")
            val overrides =
                obj(node, "overrides")?.let { o ->
                    RunnerOverrides(
                        paceSecPerKm = nullablePositiveDouble(o, "pace"),
                        heartRateBpm = nullablePositiveDouble(o, "heartRate")?.also { heartRateWithin(o.at("heartRate"), it, maxHr) },
                        cadenceSpm = nullablePositiveDouble(o, "cadence"),
                    ).also { finish(o) }
                }
            val curve = obj(node, "fatigueCurve")?.let { fatigueCurve(it, endAtMs, maxHr, notBeforeMs = null) }
            finish(node)
            return if (listOf(fitness, basePace, baseHr, maxHr, baseCadence, movement, walkPace, walkCadence, overrides, curve).all {
                    it !=
                        null
                }
            ) {
                VirtualRunner(
                    fitness!!,
                    basePace!!,
                    baseHr!!,
                    maxHr!!,
                    baseCadence!!,
                    movement!!,
                    walkPace!!,
                    walkCadence!!,
                    overrides!!,
                    curve!!,
                )
            } else {
                null
            }
        }

        private fun fatigueCurve(
            node: Node,
            endAtMs: Long?,
            maxHr: Double?,
            notBeforeMs: Long?,
        ): FatigueCurve? {
            val enabled = boolean(node, "enabled")
            val start = long(node, "startAtMs")?.also { atLeast(node.at("startAtMs"), it, 0) }
            val duration = long(node, "durationMs")?.also { positive(node.at("durationMs"), it) }
            val endPace = positiveDouble(node, "endPaceSecPerKm")
            val endHr = positiveDouble(node, "endHeartRateBpm")?.also { heartRateWithin(node.at("endHeartRateBpm"), it, maxHr) }
            val endCadence = nullablePositiveDouble(node, "endCadenceSpm")
            finish(node)
            if (start != null && duration != null && endAtMs != null && start + duration > endAtMs) {
                error(node.at("durationMs"), ScenarioErrorCode.OUT_OF_RANGE, "startAtMs + durationMs가 endAtMs($endAtMs)를 넘는다")
            }
            if (enabled == true && start != null && notBeforeMs != null && start < notBeforeMs) {
                error(node.at("startAtMs"), ScenarioErrorCode.PAST_TIME, "이미 지난 시각($start < $notBeforeMs)부터 곡선을 시작할 수 없다")
            }
            return if (enabled != null && start != null && duration != null && endPace != null && endHr != null && !node.hasError()) {
                FatigueCurve(enabled, start, duration, endPace, endHr, endCadence)
            } else {
                null
            }
        }

        fun course(node: Node): VirtualCourse? {
            val courseId = nonBlank(node, "courseId")
            val revision = int(node, "revision")?.also { atLeast(node.at("revision"), it.toLong(), 1) }
            val name = nonBlank(node, "name")
            val points = array(node, "points")?.let { points(it, node.at("points")) }
            val repeatCount =
                int(node, "repeatCount")?.also {
                    if (it !in
                        1..MAX_REPEAT
                    ) {
                        error(node.at("repeatCount"), ScenarioErrorCode.OUT_OF_RANGE, "repeatCount는 1~${MAX_REPEAT}이다")
                    }
                }
            val lap = points?.let { lapDistanceMeters(it) }
            if (points != null && lap != null && lap <= 0.0) {
                error(node.at("points"), ScenarioErrorCode.INVALID_VALUE, "같은 점만 있어 코스 길이가 0이다")
            }
            if (points != null && repeatCount != null && repeatCount >= 2) {
                val first = points.first()
                val last = points.last()
                if (first.lat != last.lat || first.lon != last.lon) {
                    error(node.at("repeatCount"), ScenarioErrorCode.INVALID_VALUE, "2회 이상 반복은 첫 점과 끝 점이 같은 폐경로만 된다")
                }
            }
            if (node.obj.containsKey("totalDistanceMeters")) {
                val claimed = positiveDouble(node, "totalDistanceMeters")
                if (claimed != null && lap != null && round6(claimed) != round6(lap)) {
                    error(node.at("totalDistanceMeters"), ScenarioErrorCode.INVALID_VALUE, "코스 길이가 다시 계산한 값(${round6(lap)})과 다르다")
                }
            }
            val sections = array(node, "sections")?.let { sections(it, node.at("sections"), lap) }
            finish(node)
            return if (courseId != null && revision != null && name != null && points != null && repeatCount != null && sections != null &&
                lap != null
            ) {
                VirtualCourse(courseId, revision, name, points, lap, repeatCount, sections)
            } else {
                null
            }
        }

        private fun points(
            items: JsonArray,
            path: String,
        ): List<CoursePoint>? {
            if (items.size !in 2..MAX_POINTS) {
                error(path, ScenarioErrorCode.OUT_OF_RANGE, "코스 점은 2~${MAX_POINTS}개다")
                return null
            }
            val points =
                items.mapIndexedNotNull { i, item ->
                    asNode(item, "$path[$i]")?.let { p ->
                        val lat = double(p, "lat")?.also { inRange(p.at("lat"), it, -90.0, 90.0) }
                        val lon = double(p, "lon")?.also { inRange(p.at("lon"), it, -180.0, 180.0) }
                        val altitude = double(p, "altitudeMeters")
                        finish(p)
                        if (lat != null && lon != null && altitude != null) CoursePoint(lat, lon, altitude) else null
                    }
                }
            return points.takeIf { it.size == items.size }
        }

        private fun sections(
            items: JsonArray,
            path: String,
            lap: Double?,
        ): List<CourseSection>? {
            val ids = mutableSetOf<String>()
            val sections =
                items.mapIndexedNotNull { i, item ->
                    asNode(item, "$path[$i]")?.let { s ->
                        val id =
                            nonBlank(s, "sectionId")?.also {
                                if (!ids.add(it)) error(s.at("sectionId"), ScenarioErrorCode.DUPLICATE_ID, "sectionId '$it'가 중복이다")
                            }
                        val from = double(s, "fromMeters")
                        val to = double(s, "toMeters")
                        val fromAlt = double(s, "fromAltitudeMeters")
                        val toAlt = double(s, "toAltitudeMeters")
                        val windFrom =
                            double(s, "windFromDegrees")?.also {
                                if (it < 0.0 ||
                                    it >= 360.0
                                ) {
                                    error(s.at("windFromDegrees"), ScenarioErrorCode.OUT_OF_RANGE, "풍향은 [0, 360)이다")
                                }
                            }
                        val windMps = double(s, "windMps")?.also { atLeast(s.at("windMps"), it, 0.0) }
                        val gpsError = double(s, "gpsErrorMeters")?.also { atLeast(s.at("gpsErrorMeters"), it, 0.0) }
                        val outage = boolean(s, "gpsOutage")
                        finish(s)
                        if (from != null && to != null && (from < 0.0 || from >= to || (lap != null && to > lap))) {
                            error(s.path, ScenarioErrorCode.OUT_OF_RANGE, "구간은 0 ≤ fromMeters < toMeters ≤ 한 바퀴 길이여야 한다")
                        }
                        if (listOf(id, from, to, fromAlt, toAlt, windFrom, windMps, gpsError, outage).all { it != null }) {
                            CourseSection(id!!, from!!, to!!, fromAlt!!, toAlt!!, windFrom!!, windMps!!, gpsError!!, outage!!) to s.path
                        } else {
                            null
                        }
                    }
                }
            if (sections.size != items.size) return null
            val sorted = sections.sortedBy { it.first.fromMeters }
            sorted.zipWithNext().forEach { (a, b) ->
                if (b.first.fromMeters < a.first.toMeters) {
                    error(b.second, ScenarioErrorCode.OVERLAPPING_SECTION, "구간 '${b.first.sectionId}'가 '${a.first.sectionId}'와 겹친다")
                } else if (b.first.fromMeters == a.first.toMeters && b.first.fromAltitudeMeters != a.first.toAltitudeMeters) {
                    error(b.second, ScenarioErrorCode.ALTITUDE_MISMATCH, "맞닿은 구간 '${a.first.sectionId}'의 끝 고도와 시작 고도가 다르다")
                }
            }
            return sorted.map { it.first }
        }

        private fun events(
            items: JsonArray,
            path: String,
            endAtMs: Long?,
            runner: VirtualRunner?,
        ): List<ScheduledEvent>? {
            if (items.size > MAX_EVENTS) {
                error(path, ScenarioErrorCode.SIZE_LIMIT, "이벤트는 ${MAX_EVENTS}개 이하다")
                return null
            }
            val ids = mutableSetOf<String>()
            val events =
                items.mapIndexedNotNull { i, item ->
                    asNode(item, "$path[$i]")?.let { event(it, endAtMs, runner, ids) }
                }
            if (events.size != items.size) return null
            val keys = mutableSetOf<Pair<Long, Int>>()
            events.forEachIndexed { i, event ->
                if (!keys.add(event.atMs to event.order)) {
                    error("$path[$i].order", ScenarioErrorCode.DUPLICATE_ORDER, "같은 시각 ${event.atMs}에 order ${event.order}가 이미 있다")
                }
                if (i > 0) {
                    val previous = events[i - 1]
                    if (event.atMs < previous.atMs || (event.atMs == previous.atMs && event.order < previous.order)) {
                        error("$path[$i]", ScenarioErrorCode.EVENT_ORDER, "이벤트는 (atMs, order) 오름차순이어야 한다")
                    }
                }
            }
            checkOutages(events, path)
            if (endAtMs != null &&
                events.none { it.atMs == endAtMs && (it.payload as? EventPayload.RunCommand)?.action == RunAction.FINISH }
            ) {
                error(path, ScenarioErrorCode.MISSING_FINISH, "endAtMs($endAtMs) 시각의 RUN_COMMAND FINISH가 필요하다")
            }
            return events
        }

        private fun checkOutages(
            events: List<ScheduledEvent>,
            path: String,
        ) {
            val started = mutableSetOf<String>()
            events.forEachIndexed { i, event ->
                when (val payload = event.payload) {
                    is EventPayload.GpsOutage -> {
                        if (!started.add(
                                payload.outageId,
                            )
                        ) {
                            error("$path[$i].payload.outageId", ScenarioErrorCode.DUPLICATE_ID, "outageId '${payload.outageId}'가 중복이다")
                        }
                    }

                    is EventPayload.WatchDisconnect -> {
                        if (!started.add(
                                payload.outageId,
                            )
                        ) {
                            error("$path[$i].payload.outageId", ScenarioErrorCode.DUPLICATE_ID, "outageId '${payload.outageId}'가 중복이다")
                        }
                    }

                    is EventPayload.OutageEnd -> {
                        if (payload.outageId !in
                            started
                        ) {
                            error(
                                "$path[$i].payload.outageId",
                                ScenarioErrorCode.UNKNOWN_OUTAGE,
                                "앞에서 시작한 끊김 '${payload.outageId}'가 없다",
                            )
                        }
                    }

                    else -> {
                        Unit
                    }
                }
            }
        }

        private fun event(
            node: Node,
            endAtMs: Long?,
            runner: VirtualRunner?,
            ids: MutableSet<String>,
        ): ScheduledEvent? {
            val eventId =
                nonBlank(node, "eventId")?.also {
                    if (!ids.add(it)) error(node.at("eventId"), ScenarioErrorCode.DUPLICATE_ID, "eventId '$it'가 중복이다")
                }
            val atMs =
                long(node, "atMs")?.also {
                    if (it < 0 ||
                        (endAtMs != null && it > endAtMs)
                    ) {
                        error(node.at("atMs"), ScenarioErrorCode.OUT_OF_RANGE, "atMs는 0~endAtMs다")
                    }
                }
            val order = int(node, "order")?.also { atLeast(node.at("order"), it.toLong(), 0) }
            val kind = string(node, "kind")
            val duration =
                if (node.obj.containsKey("durationMs")) {
                    long(node, "durationMs")?.also { positive(node.at("durationMs"), it) }
                } else {
                    null
                }
            if (kind != null) {
                if (kind in DURATION_REQUIRED && !node.obj.containsKey("durationMs")) {
                    error(node.at("durationMs"), ScenarioErrorCode.MISSING_FIELD, "$kind 이벤트는 durationMs가 필요하다")
                }
                if (kind !in DURATION_ALLOWED && node.obj.containsKey("durationMs")) {
                    error(node.at("durationMs"), ScenarioErrorCode.INVALID_VALUE, "$kind 이벤트는 durationMs를 쓰지 않는다")
                }
            }
            if (atMs != null && duration != null && endAtMs != null && atMs + duration > endAtMs) {
                error(node.at("durationMs"), ScenarioErrorCode.OUT_OF_RANGE, "지속 구간 끝이 endAtMs($endAtMs)를 넘는다")
            }
            val payload = obj(node, "payload")?.let { p -> kind?.let { payload(it, p, node.at("kind"), atMs, endAtMs, runner) } }
            finish(node)
            return if (eventId != null && atMs != null && order != null && payload != null && !node.hasError()) {
                ScheduledEvent(eventId, atMs, order, duration, payload)
            } else {
                null
            }
        }

        private fun payload(
            kind: String,
            node: Node,
            kindPath: String,
            atMs: Long?,
            endAtMs: Long?,
            runner: VirtualRunner?,
        ): EventPayload? {
            val payload =
                when (kind) {
                    "RUNNER_OVERRIDE" -> {
                        runnerOverride(node, runner)
                    }

                    "FATIGUE_CURVE" -> {
                        obj(node, "curve")
                            ?.let {
                                fatigueCurve(it, endAtMs, runner?.maxHeartRateBpm, notBeforeMs = atMs)
                            }?.let { EventPayload.FatigueCurveChange(it) }
                    }

                    "MOVEMENT" -> {
                        val state = enum<Movement>(node, "state")
                        val walkPace = if (node.obj.containsKey("walkPaceSecPerKm")) positiveDouble(node, "walkPaceSecPerKm") else null
                        val walkCadence = if (node.obj.containsKey("walkCadenceSpm")) positiveDouble(node, "walkCadenceSpm") else null
                        state?.let { EventPayload.MovementChange(it, walkPace, walkCadence) }
                    }

                    "GPS_OUTAGE" -> {
                        nonBlank(node, "outageId")?.let { EventPayload.GpsOutage(it) }
                    }

                    "WATCH_DISCONNECT" -> {
                        nonBlank(node, "outageId")?.let { EventPayload.WatchDisconnect(it) }
                    }

                    "OUTAGE_END" -> {
                        nonBlank(node, "outageId")?.let { EventPayload.OutageEnd(it) }
                    }

                    "BATTERY" -> {
                        val target = enum<BatteryTarget>(node, "target")
                        val percent = int(node, "percent")?.also { inRange(node.at("percent"), it.toDouble(), 0.0, 100.0) }
                        if (target != null && percent != null) EventPayload.Battery(target, percent) else null
                    }

                    "RUN_COMMAND" -> {
                        enum<RunAction>(node, "action")?.let { EventPayload.RunCommand(it) }
                    }

                    else -> {
                        error(kindPath, ScenarioErrorCode.INVALID_VALUE, "알 수 없는 이벤트 종류: $kind")
                        node.read.addAll(node.obj.keys)
                        null
                    }
                }
            finish(node)
            return payload.takeIf { !node.hasError() }
        }

        private fun runnerOverride(
            node: Node,
            runner: VirtualRunner?,
        ): EventPayload.RunnerOverride? {
            val field =
                string(node, "field")?.let {
                    when (it) {
                        "pace" -> OverrideField.PACE
                        "heartRate" -> OverrideField.HEART_RATE
                        "cadence" -> OverrideField.CADENCE
                        else -> fail(node.at("field"), ScenarioErrorCode.INVALID_VALUE, "field는 pace, heartRate, cadence 중 하나다: $it")
                    }
                }
            val fault = boolean(node, "fault")
            val hasValue = require(node, "value")
            val value = if (hasValue && node.obj["value"] !is JsonNull) double(node, "value") else null
            if (value != null && fault == false) {
                if (value <= 0.0) error(node.at("value"), ScenarioErrorCode.OUT_OF_RANGE, "정상 값은 양수다. 오류 값은 fault=true로 지정한다")
                if (field == OverrideField.HEART_RATE) heartRateWithin(node.at("value"), value, runner?.maxHeartRateBpm)
            }
            return if (field != null && fault != null && hasValue) EventPayload.RunnerOverride(field, value, fault) else null
        }

        private fun recovery(
            node: Node,
            endAtMs: Long?,
        ): Recovery? {
            val resume =
                long(node, "resumeAtMs")?.also {
                    if (it < 0 ||
                        (endAtMs != null && it >= endAtMs)
                    ) {
                        error(node.at("resumeAtMs"), ScenarioErrorCode.OUT_OF_RANGE, "resumeAtMs는 0 이상 endAtMs 미만이다")
                    }
                }
            finish(node)
            return resume?.let { Recovery(it) }
        }

        private fun capabilities(node: Node): Map<Feature, Capability>? {
            val result = Feature.entries.mapNotNull { feature -> enum<Capability>(node, feature.wireName)?.let { feature to it } }.toMap()
            finish(node)
            return result.takeIf { it.size == Feature.entries.size }
        }

        private fun comparison(node: Node): Comparison? {
            val precision = string(node, "precisionVersion")
            if (precision != null && precision != Scenario.GENERATOR_VERSION) {
                error(
                    node.at("precisionVersion"),
                    ScenarioErrorCode.VERSION_UNSUPPORTED,
                    "precisionVersion은 ${Scenario.GENERATOR_VERSION}만 읽는다",
                )
            }
            val identity = string(node, "recordIdentity")
            if (identity != null && identity != "logical-mapping") {
                error(node.at("recordIdentity"), ScenarioErrorCode.INVALID_VALUE, "recordIdentity는 logical-mapping이다")
            }
            finish(node)
            return if (precision != null && identity != null) Comparison(precision, identity) else null
        }

        private fun expected(
            node: Node,
            endAtMs: Long?,
            capabilities: Map<Feature, Capability>?,
        ): Expected? {
            val digest = sha256Field(node, "inputDigest")
            val path = node.at("assertions")
            val ids = mutableSetOf<String>()
            val assertions =
                array(node, "assertions")?.let { items ->
                    items
                        .mapIndexedNotNull { i, item -> asNode(item, "$path[$i]")?.let { assertion(it, endAtMs, ids) } }
                        .takeIf { it.size == items.size }
                }
            finish(node)
            if (assertions != null && capabilities != null) {
                capabilities.filterValues { it == Capability.REQUIRED }.keys.forEach { feature ->
                    if (assertions.none { it.feature == feature }) {
                        error(path, ScenarioErrorCode.MISSING_ASSERTION, "REQUIRED 기능 ${feature.wireName}에 assertion이 하나도 없다")
                    }
                }
            }
            return if (digest != null && assertions != null) Expected(digest, assertions) else null
        }

        private fun assertion(
            node: Node,
            endAtMs: Long?,
            ids: MutableSet<String>,
        ): Assertion? {
            val id =
                nonBlank(
                    node,
                    "id",
                )?.also { if (!ids.add(it)) error(node.at("id"), ScenarioErrorCode.DUPLICATE_ID, "assertion id '$it'가 중복이다") }
            val feature = wire(node, "feature", Feature.entries.associateBy { it.wireName })
            val atMs =
                long(node, "atMs")?.also {
                    if (it < 0 ||
                        (endAtMs != null && it > endAtMs)
                    ) {
                        error(node.at("atMs"), ScenarioErrorCode.OUT_OF_RANGE, "atMs는 0~endAtMs다")
                    }
                }
            val target = wire(node, "target", AssertionTarget.entries.associateBy { it.name.lowercase() })
            val pointer =
                string(node, "path")?.also {
                    if (it.isNotEmpty() &&
                        !it.startsWith("/")
                    ) {
                        error(node.at("path"), ScenarioErrorCode.INVALID_VALUE, "path는 JSON Pointer다: $it")
                    }
                }
            val operator = wire(node, "operator", AssertionOperator.entries.associateBy { it.name.lowercase() })
            val value = node.obj["value"]?.also { node.read += "value" }
            when (operator) {
                AssertionOperator.EQUALS -> {
                    if (value == null) error(node.at("value"), ScenarioErrorCode.MISSING_FIELD, "equals에는 value가 필요하다")
                }

                AssertionOperator.COUNT -> {
                    if ((value as? JsonPrimitive)
                            ?.takeIf { !it.isString }
                            ?.content
                            ?.toLongOrNull()
                            ?.takeIf { it >= 0 } == null
                    ) {
                        error(node.at("value"), ScenarioErrorCode.INVALID_VALUE, "count의 value는 0 이상 정수다")
                    }
                }

                AssertionOperator.ABSENT -> {
                    if (value != null &&
                        value !is JsonNull
                    ) {
                        error(node.at("value"), ScenarioErrorCode.INVALID_VALUE, "absent에는 value를 쓰지 않는다")
                    }
                }

                null -> {
                    Unit
                }
            }
            finish(node)
            return if (id != null && feature != null && atMs != null && target != null && pointer != null && operator != null &&
                !node.hasError()
            ) {
                Assertion(id, feature, atMs, target, pointer, operator, value?.takeIf { it !is JsonNull })
            } else {
                null
            }
        }

        // ---- 필드 읽기. 실패하면 오류를 남기고 null을 돌려준다. ----

        private fun Node.hasError(): Boolean =
            errors.any { it.path == path || it.path.startsWith("$path.") || it.path.startsWith("$path[") }

        private fun error(
            path: String,
            code: ScenarioErrorCode,
            message: String,
        ) {
            errors += ScenarioError(path, code, message)
        }

        private fun <T> fail(
            path: String,
            code: ScenarioErrorCode,
            message: String,
        ): T? {
            error(path, code, message)
            return null
        }

        private fun finish(node: Node) {
            (node.obj.keys - node.read).sorted().forEach { error(node.at(it), ScenarioErrorCode.UNKNOWN_FIELD, "알 수 없는 필드 '$it'") }
        }

        private fun require(
            node: Node,
            key: String,
        ): Boolean {
            node.read += key
            if (!node.obj.containsKey(key)) {
                error(node.at(key), ScenarioErrorCode.MISSING_FIELD, "필수 필드 '$key'가 없다")
                return false
            }
            return true
        }

        private fun element(
            node: Node,
            key: String,
        ): JsonElement? = if (require(node, key)) node.obj.getValue(key) else null

        private fun any(
            node: Node,
            key: String,
        ) = element(node, key)

        private fun asNode(
            element: JsonElement,
            path: String,
        ): Node? =
            (element as? JsonObject)?.let { Node(it, path) }
                ?: fail(path, ScenarioErrorCode.INVALID_VALUE, "객체여야 한다")

        private fun obj(
            node: Node,
            key: String,
        ): Node? = element(node, key)?.let { asNode(it, node.at(key)) }

        /** 없거나 null이면 null. [presenceRequired]면 키 자체는 있어야 한다. */
        private fun optionalObj(
            node: Node,
            key: String,
            presenceRequired: Boolean = false,
        ): Node? {
            node.read += key
            val value = node.obj[key]
            if (value == null) {
                if (presenceRequired) error(node.at(key), ScenarioErrorCode.MISSING_FIELD, "필수 필드 '$key'가 없다. 쓰지 않으면 null로 둔다")
                return null
            }
            if (value is JsonNull) return null
            return asNode(value, node.at(key))
        }

        private fun array(
            node: Node,
            key: String,
        ): JsonArray? =
            element(node, key)?.let {
                it as? JsonArray ?: fail(node.at(key), ScenarioErrorCode.INVALID_VALUE, "배열이어야 한다")
            }

        private fun primitive(
            node: Node,
            key: String,
            string: Boolean,
        ): JsonPrimitive? =
            element(node, key)?.let {
                (it as? JsonPrimitive)?.takeIf { p -> it !is JsonNull && p.isString == string }
                    ?: fail(node.at(key), ScenarioErrorCode.INVALID_VALUE, if (string) "문자열이어야 한다" else "숫자여야 한다")
            }

        private fun string(
            node: Node,
            key: String,
        ): String? = primitive(node, key, string = true)?.content

        private fun nonBlank(
            node: Node,
            key: String,
        ): String? =
            string(node, key)?.let {
                it.takeIf { s -> s.isNotBlank() } ?: fail(node.at(key), ScenarioErrorCode.INVALID_VALUE, "비어 있으면 안 된다")
            }

        private fun boolean(
            node: Node,
            key: String,
        ): Boolean? =
            element(node, key)?.let {
                (it as? JsonPrimitive)?.takeIf { p -> !p.isString && it !is JsonNull }?.content?.toBooleanStrictOrNull()
                    ?: fail(node.at(key), ScenarioErrorCode.INVALID_VALUE, "true 또는 false여야 한다")
            }

        private fun long(
            node: Node,
            key: String,
        ): Long? =
            primitive(node, key, string = false)?.content?.let {
                it.toLongOrNull() ?: fail(node.at(key), ScenarioErrorCode.INVALID_VALUE, "정수여야 한다: $it")
            }

        private fun int(
            node: Node,
            key: String,
        ): Int? =
            long(node, key)?.let {
                if (it in Int.MIN_VALUE..Int.MAX_VALUE) it.toInt() else fail(node.at(key), ScenarioErrorCode.OUT_OF_RANGE, "정수 범위를 넘는다")
            }

        /** JS 정밀도 손실을 막으려고 십진 문자열로 쓰는 64bit 정수. */
        private fun decimalLong(
            node: Node,
            key: String,
        ): Long? =
            string(node, key)?.let {
                it.takeIf { s -> DECIMAL.matches(s) }?.toLongOrNull()
                    ?: fail(node.at(key), ScenarioErrorCode.INVALID_VALUE, "64bit 정수의 십진 문자열이어야 한다: $it")
            }

        private fun double(
            node: Node,
            key: String,
        ): Double? =
            primitive(node, key, string = false)?.content?.toDouble()?.let {
                it.takeIf { d -> d.isFinite() } ?: fail(node.at(key), ScenarioErrorCode.INVALID_VALUE, "유한한 숫자여야 한다")
            }

        private fun positiveDouble(
            node: Node,
            key: String,
        ): Double? =
            double(node, key)?.let {
                it.takeIf { d -> d > 0.0 } ?: fail(node.at(key), ScenarioErrorCode.OUT_OF_RANGE, "양수여야 한다")
            }

        private fun nullablePositiveDouble(
            node: Node,
            key: String,
        ): Double? {
            if (!require(node, key)) return null
            return if (node.obj[key] is JsonNull) null else positiveDouble(node, key)
        }

        private fun sha256Field(
            node: Node,
            key: String,
        ): String? =
            string(node, key)?.let {
                it.takeIf { s -> SHA256.matches(s) } ?: fail(node.at(key), ScenarioErrorCode.INVALID_VALUE, "소문자 SHA-256 hex여야 한다")
            }

        private inline fun <reified E : Enum<E>> enum(
            node: Node,
            key: String,
        ): E? = wire(node, key, enumValues<E>().associateBy { it.name })

        private fun <E> wire(
            node: Node,
            key: String,
            values: Map<String, E>,
        ): E? =
            string(node, key)?.let {
                values[it] ?: fail(node.at(key), ScenarioErrorCode.INVALID_VALUE, "${values.keys.joinToString()} 중 하나여야 한다: $it")
            }

        private fun positive(
            path: String,
            value: Long,
        ) {
            if (value <= 0) error(path, ScenarioErrorCode.OUT_OF_RANGE, "양수여야 한다")
        }

        private fun atLeast(
            path: String,
            value: Long,
            min: Long,
        ) {
            if (value < min) error(path, ScenarioErrorCode.OUT_OF_RANGE, "$min 이상이어야 한다")
        }

        private fun atLeast(
            path: String,
            value: Double,
            min: Double,
        ) {
            if (value < min) error(path, ScenarioErrorCode.OUT_OF_RANGE, "$min 이상이어야 한다")
        }

        private fun inRange(
            path: String,
            value: Double,
            min: Double,
            max: Double,
        ) {
            if (value < min || value > max) error(path, ScenarioErrorCode.OUT_OF_RANGE, "$min~$max 범위여야 한다")
        }

        private fun heartRateWithin(
            path: String,
            value: Double,
            max: Double?,
        ) {
            if (max != null && value > max) error(path, ScenarioErrorCode.OUT_OF_RANGE, "심박은 maxHeartRateBpm($max) 이하여야 한다")
        }
    }

    private val DECIMAL = Regex("-?(0|[1-9][0-9]*)")
    private val SHA256 = Regex("[0-9a-f]{64}")

    private fun round6(value: Double): BigDecimal = BigDecimal(value).setScale(6, RoundingMode.HALF_EVEN)
}
