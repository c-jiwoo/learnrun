package com.learnrun.core.domain.fatigue

import com.learnrun.core.domain.model.Experience
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.FatigueSignalKind
import com.learnrun.core.domain.model.run.IntervalKind
import com.learnrun.core.domain.model.run.RunKind
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put
import java.time.Duration
import java.time.Instant
import java.time.format.DateTimeParseException
import java.util.UUID

/** SC-001 라벨 기록 한 개. 형식은 `core/fixtures/src/test/resources/fatigue/labeled/README.md`를 따른다. */
internal data class LabeledFatigueRecord(
    val fileName: String,
    val runId: String,
    val fatigueExpected: Boolean,
    val labeledBy: String,
    val labeledAt: Instant,
    val context: FatigueContext,
    // 인터벌 구간 시작. kind가 null이면 마지막 구간 종료다. 일반 달리기는 빈 목록.
    val segments: List<Pair<IntervalKind?, Instant>>,
    val frames: List<LiveRunFrame>,
)

internal enum class LabeledOutcome { TP, FN, FP, TN }

internal data class LabeledFatigueResult(
    val record: LabeledFatigueRecord,
    // SC-001은 FATIGUE만 센다. OVERLOAD·DRIFT는 참고 열로만 보인다.
    val detected: Boolean,
    val firstFatigueAt: Instant?,
    val firstFatigueCauses: List<String>,
    val fatigueCount: Int,
    val overloadCount: Int,
    val driftCount: Int,
) {
    val outcome: LabeledOutcome
        get() =
            when {
                record.fatigueExpected && detected -> LabeledOutcome.TP
                record.fatigueExpected -> LabeledOutcome.FN
                detected -> LabeledOutcome.FP
                else -> LabeledOutcome.TN
            }

    /** 출발부터 첫 FATIGUE 시작까지 벽시계 시간. 신호가 없으면 null. */
    val firstFatigueElapsed: Duration? get() = firstFatigueAt?.let { Duration.between(record.context.startedAt, it) }
}

internal data class LabeledFatigueMetrics(
    val positives: Int,
    val negatives: Int,
    val truePositives: Int,
    val falsePositives: Int,
) {
    // 분모가 0이면 정의되지 않으므로 NaN. 기준 검사는 NaN을 미달로 본다.
    val recall: Double get() = if (positives == 0) Double.NaN else truePositives.toDouble() / positives
    val falsePositiveRate: Double get() = if (negatives == 0) Double.NaN else falsePositives.toDouble() / negatives

    val recallPasses: Boolean get() = recall >= LabeledFatigueEvaluation.MIN_RECALL
    val falsePositiveRatePasses: Boolean get() = falsePositiveRate <= LabeledFatigueEvaluation.MAX_FALSE_POSITIVE_RATE
}

/** SC-001 평가 틀. 파싱·판정·지표·표 출력을 나눠 합성 자료로도 검증할 수 있게 한다. */
internal object LabeledFatigueEvaluation {
    const val REQUIRED_POSITIVES = 20
    const val REQUIRED_NEGATIVES = 20
    const val MIN_RECALL = 0.8
    const val MAX_FALSE_POSITIVE_RATE = 0.1

    private val json = Json { prettyPrint = true }

    /**
     * JSON 한 개를 읽는다. 형식이 틀리면 파일 이름을 붙여 [IllegalArgumentException]을 던진다.
     * kotlinx `.boolean`·`.int` 등은 타입이 틀리면 [IllegalStateException]을 던지므로 이것도 함께 감싼다.
     */
    fun parse(
        fileName: String,
        text: String,
    ): LabeledFatigueRecord =
        try {
            parseObject(fileName, Json.parseToJsonElement(text).jsonObject)
        } catch (e: IllegalArgumentException) {
            throw IllegalArgumentException("$fileName: ${e.message}", e)
        } catch (e: IllegalStateException) {
            throw IllegalArgumentException("$fileName: 값 형식이 틀림 (${e.message})", e)
        } catch (e: NoSuchElementException) {
            throw IllegalArgumentException("$fileName: 필수 키 없음 (${e.message})", e)
        } catch (e: DateTimeParseException) {
            throw IllegalArgumentException("$fileName: ISO Instant 형식이 아님 (${e.parsedString})", e)
        }

    /** 40개(피로 있음 20·없음 20) 구성이 아니면 이유를, 맞으면 null을 돌려준다. */
    fun compositionProblem(records: List<LabeledFatigueRecord>): String? {
        val positives = records.count { it.fatigueExpected }
        val negatives = records.size - positives
        if (positives == REQUIRED_POSITIVES && negatives == REQUIRED_NEGATIVES) return null
        return "SC-001 미검증: 라벨 기록 ${records.size}개(피로 있음 $positives·없음 $negatives), " +
            "필요 ${REQUIRED_POSITIVES + REQUIRED_NEGATIVES}개(피로 있음 $REQUIRED_POSITIVES·없음 $REQUIRED_NEGATIVES)"
    }

    /** 두 파일 이상에 나온 runId. */
    fun duplicateRunIds(records: List<LabeledFatigueRecord>): Map<String, List<String>> =
        records.groupBy({ it.runId }, { it.fileName }).filterValues { it.size > 1 }

    /** 실제 008 엔진(기본 감지기·기본 규칙)으로 프레임을 재생한다. 구간 처리는 [FatigueEngine.replay]와 같다. */
    fun evaluate(record: LabeledFatigueRecord): LabeledFatigueResult {
        val runId = record.context.runId
        val engine =
            FatigueEngine(record.context, FatigueEngine.defaultDetectors()) { kind, at ->
                FatigueEngine.replayId(runId, kind, at)
            }
        val segments = record.segments.toMutableList()
        record.frames.forEach { frame ->
            while (segments.isNotEmpty() && !segments.first().second.isAfter(frame.at)) {
                val (kind, startedAt) = segments.removeAt(0)
                engine.onSegment(kind, startedAt)
            }
            engine.step(frame)
        }
        val signals = engine.signals
        val fatigue = signals.filter { it.kind == FatigueSignalKind.FATIGUE }
        val first = fatigue.minByOrNull { it.startedAt }
        return LabeledFatigueResult(
            record = record,
            detected = fatigue.isNotEmpty(),
            firstFatigueAt = first?.startedAt,
            firstFatigueCauses = first?.causes.orEmpty(),
            fatigueCount = fatigue.size,
            overloadCount = signals.count { it.kind == FatigueSignalKind.OVERLOAD },
            driftCount = signals.count { it.kind == FatigueSignalKind.DRIFT },
        )
    }

    fun metrics(results: List<LabeledFatigueResult>): LabeledFatigueMetrics =
        LabeledFatigueMetrics(
            positives = results.count { it.record.fatigueExpected },
            negatives = results.count { !it.record.fatigueExpected },
            truePositives = results.count { it.outcome == LabeledOutcome.TP },
            falsePositives = results.count { it.outcome == LabeledOutcome.FP },
        )

    private val headers =
        listOf("file", "runId", "label", "detected", "outcome", "firstFatigue", "causes", "fatigue", "overload", "drift", "frames")

    private fun row(result: LabeledFatigueResult): List<String> =
        listOf(
            result.record.fileName,
            result.record.runId,
            if (result.record.fatigueExpected) "FATIGUE" else "NONE",
            result.detected.toString(),
            result.outcome.name,
            result.firstFatigueElapsed?.let(::formatElapsed) ?: "-",
            result.firstFatigueCauses.joinToString("+").ifEmpty { "-" },
            result.fatigueCount.toString(),
            result.overloadCount.toString(),
            result.driftCount.toString(),
            result.record.frames.size
                .toString(),
        )

    private fun summary(metrics: LabeledFatigueMetrics): String =
        "recall ${percent(metrics.recall)} (${metrics.truePositives}/${metrics.positives}, 기준 ≥ ${percent(MIN_RECALL)}) " +
            "${if (metrics.recallPasses) "PASS" else "FAIL"}\n" +
            "falsePositiveRate ${percent(metrics.falsePositiveRate)} (${metrics.falsePositives}/${metrics.negatives}, " +
            "기준 ≤ ${percent(MAX_FALSE_POSITIVE_RATE)}) ${if (metrics.falsePositiveRatePasses) "PASS" else "FAIL"}"

    /** 사람이 읽는 기록별 결과 표. 열 너비를 맞춘 텍스트다. */
    fun table(
        results: List<LabeledFatigueResult>,
        metrics: LabeledFatigueMetrics,
    ): String {
        val rows = listOf(headers) + results.map(::row)
        val widths = headers.indices.map { column -> rows.maxOf { it[column].length } }
        val lines = rows.map { cells -> cells.mapIndexed { i, cell -> cell.padEnd(widths[i]) }.joinToString(" | ").trimEnd() }
        val rule = widths.joinToString("-+-") { "-".repeat(it) }
        return (listOf(lines.first(), rule) + lines.drop(1)).joinToString("\n") + "\n\n" + summary(metrics) + "\n"
    }

    /** `build/reports/fatigue/labeled.csv`에 쓰는 표. 마지막 두 줄이 지표다. */
    fun csv(
        results: List<LabeledFatigueResult>,
        metrics: LabeledFatigueMetrics,
    ): String =
        (listOf(headers) + results.map(::row)).joinToString("\n") { cells -> cells.joinToString(",") { csvCell(it) } } +
            "\nrecall,${metrics.recall}\nfalsePositiveRate,${metrics.falsePositiveRate}\n"

    /** [parse]의 역. 형식 기준과 합성 자료 왕복 테스트에 쓴다. */
    fun encode(
        runId: String,
        fatigueExpected: Boolean,
        labeledBy: String,
        labeledAt: Instant,
        context: FatigueContext,
        segments: List<Pair<IntervalKind?, Instant>>,
        frames: List<LiveRunFrame>,
    ): String =
        json.encodeToString(
            JsonObject.serializer(),
            buildJsonObject {
                put("runId", runId)
                put("fatigueExpected", fatigueExpected)
                put("labeledBy", labeledBy)
                put("labeledAt", labeledAt.toString())
                put("context", encodeContext(context))
                put("segments", buildJsonArray { segments.forEach { (kind, at) -> add(segment(kind, at)) } })
                put("frames", buildJsonArray { frames.forEach { add(encodeFrame(it)) } })
            },
        )

    private fun parseObject(
        fileName: String,
        root: JsonObject,
    ): LabeledFatigueRecord {
        val runId = root.text("runId")
        val uuid = UUID.fromString(runId)
        val labeledBy = root.text("labeledBy")
        require(labeledBy.isNotBlank()) { "labeledBy가 비어 있음" }
        val context = parseContext(Id(uuid), root.getValue("context").jsonObject)
        val segments =
            root.getValue("segments").jsonArray.map {
                val segment = it.jsonObject
                segment.nullableText("kind")?.let(IntervalKind::valueOf) to Instant.parse(segment.text("startedAt"))
            }
        require(segments.zipWithNext().all { (a, b) -> !b.second.isBefore(a.second) }) { "segments 시각은 순서대로여야 함" }
        require(context.runKind == RunKind.INTERVAL || segments.isEmpty()) { "인터벌이 아닌 기록은 segments가 []여야 함" }
        val frames = root.getValue("frames").jsonArray.map { parseFrame(it.jsonObject) }
        require(frames.isNotEmpty()) { "측정 프레임 없음" }
        require(frames.zipWithNext().all { (a, b) -> b.at.isAfter(a.at) }) { "프레임 시각은 단조 증가해야 함" }
        return LabeledFatigueRecord(
            fileName = fileName,
            runId = runId,
            fatigueExpected = root.strictBoolean("fatigueExpected"),
            labeledBy = labeledBy,
            labeledAt = Instant.parse(root.text("labeledAt")),
            context = context,
            segments = segments,
            frames = frames,
        )
    }

    private fun parseContext(
        runId: Id,
        context: JsonObject,
    ): FatigueContext =
        FatigueContext(
            runId = runId,
            runKind = RunKind.valueOf(context.text("runKind")),
            mode = RunMode.valueOf(context.text("mode")),
            startedAt = Instant.parse(context.text("startedAt")),
            experience = context.nullableText("experience")?.let(Experience::valueOf),
            birthYear = context.nullable("birthYear")?.jsonPrimitive?.int,
            checkIn =
                context.nullable("checkIn")?.jsonObject?.let {
                    CheckInSummary(pain = it.getValue("pain").jsonPrimitive.boolean, fatigue = it.getValue("fatigue").jsonPrimitive.int)
                },
            previousPerceivedExertion = context.nullable("previousPerceivedExertion")?.jsonPrimitive?.int,
            previousStagePassed = context.nullable("previousStagePassed")?.jsonPrimitive?.boolean,
        )

    private fun parseFrame(frame: JsonObject): LiveRunFrame =
        LiveRunFrame(
            at = Instant.parse(frame.text("at")),
            movingMs = frame.getValue("movingMs").jsonPrimitive.long,
            distanceMeters = frame.getValue("distanceMeters").jsonPrimitive.double,
            state = FrameState.valueOf(frame.text("state")),
            routeDeltaMeters = frame.getValue("routeDeltaMeters").jsonPrimitive.double,
            gapDistanceMeters = frame.nullable("gapDistanceMeters")?.jsonPrimitive?.double,
            cadence =
                frame.getValue("cadence").jsonArray.map {
                    val c = it.jsonObject
                    CadenceReading(Instant.parse(c.text("at")), c.getValue("spm").jsonPrimitive.double)
                },
            heartRate =
                frame.getValue("heartRate").jsonArray.map {
                    val h = it.jsonObject
                    HeartRateReading(
                        Instant.parse(h.text("at")),
                        h.getValue("bpm").jsonPrimitive.int,
                        h.getValue("trusted").jsonPrimitive.boolean,
                    )
                },
            dropped = frame.getValue("dropped").jsonPrimitive.boolean,
        )

    private fun encodeContext(context: FatigueContext): JsonObject =
        buildJsonObject {
            put("runKind", context.runKind.name)
            put("mode", context.mode.name)
            put("startedAt", context.startedAt.toString())
            put("experience", context.experience?.name)
            put("birthYear", context.birthYear)
            put(
                "checkIn",
                context.checkIn?.let {
                    buildJsonObject {
                        put("pain", it.pain)
                        put("fatigue", it.fatigue)
                    }
                } ?: JsonNull,
            )
            put("previousPerceivedExertion", context.previousPerceivedExertion)
            put("previousStagePassed", context.previousStagePassed)
        }

    private fun segment(
        kind: IntervalKind?,
        at: Instant,
    ): JsonObject =
        buildJsonObject {
            put("kind", kind?.name)
            put("startedAt", at.toString())
        }

    private fun encodeFrame(frame: LiveRunFrame): JsonObject =
        buildJsonObject {
            put("at", frame.at.toString())
            put("movingMs", frame.movingMs)
            put("distanceMeters", frame.distanceMeters)
            put("state", frame.state.name)
            put("routeDeltaMeters", frame.routeDeltaMeters)
            put("gapDistanceMeters", frame.gapDistanceMeters)
            put(
                "cadence",
                JsonArray(
                    frame.cadence.map {
                        buildJsonObject {
                            put("at", it.at.toString())
                            put("spm", it.spm)
                        }
                    },
                ),
            )
            put(
                "heartRate",
                JsonArray(
                    frame.heartRate.map {
                        buildJsonObject {
                            put("at", it.at.toString())
                            put("bpm", it.bpm)
                            put("trusted", it.trusted)
                        }
                    },
                ),
            )
            put("dropped", frame.dropped)
        }

    private fun JsonObject.text(key: String): String = getValue(key).jsonPrimitive.content

    // 정답 라벨은 문자열 "true"도 받지 않고 JSON boolean만 받는다.
    private fun JsonObject.strictBoolean(key: String): Boolean {
        val value = getValue(key).jsonPrimitive
        require(!value.isString) { "${key}는 JSON boolean이어야 함 (${value.content})" }
        return value.boolean
    }

    // 키가 없거나 null이면 null.
    private fun JsonObject.nullable(key: String): JsonElement? = get(key)?.takeUnless { it is JsonNull }

    private fun JsonObject.nullableText(key: String): String? = (nullable(key) as? JsonPrimitive)?.content

    private fun formatElapsed(duration: Duration): String = "%d:%02d".format(duration.toMinutes(), duration.toSecondsPart())

    private fun percent(value: Double): String = if (value.isNaN()) "-" else "%.1f%%".format(value * 100)

    private fun csvCell(value: String): String = if (value.any { it == ',' || it == '"' }) "\"${value.replace("\"", "\"\"")}\"" else value
}
