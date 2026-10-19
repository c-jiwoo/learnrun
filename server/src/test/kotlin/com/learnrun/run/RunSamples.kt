package com.learnrun.run

import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.databind.node.ObjectNode
import com.learnrun.shared.model.Axis
import com.learnrun.shared.model.Goal
import com.learnrun.shared.model.PaceRange
import com.learnrun.stage.RunKind
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

/** run 동기화 테스트 표본. 2026-10-12(월) 서울 07:00에 시작한 RECORD 5km 유지 달리기다. */
object RunSamples {
    val startedAt: Instant = Instant.parse("2026-10-11T22:00:00Z")
    val endedAt: Instant = Instant.parse("2026-10-11T22:30:00Z")
    val monday: LocalDate = LocalDate.parse("2026-10-12")
    val goal = Goal(Axis.RECORD, distanceMeters = 5000.0, targetTimeMs = 1_800_000)
    val pace = PaceRange(fastSecPerKm = 360.0, slowSecPerKm = 420.0)

    fun start(
        kind: RunKind = RunKind.MAINTENANCE,
        startedAt: Instant = this.startedAt,
        checkIn: CheckIn? = CheckIn(pain = true, painArea = null, fatigue = 2, recordedAt = startedAt, painAreas = listOf("KNEE")),
        weightKg: Double = 65.0,
    ) = RunStart(
        kind = kind,
        goalSnapshot = GoalSnapshot(GoalSnapshotKind.STAGE, goal, LADDER_ID, 3, null, null),
        mode = RunMode.PHONE,
        startedAt = startedAt,
        axis = Axis.RECORD,
        targetDistanceMeters = 5000.0,
        ladderId = LADDER_ID,
        currentStageNumber = 3,
        selectedStageNumber = 3,
        challengeStageNumber = if (kind == RunKind.CHALLENGE) 4 else null,
        challengeGoal = if (kind == RunKind.CHALLENGE) goal.copy(targetTimeMs = 1_750_000) else null,
        targetPace = pace,
        zoneId = "Asia/Seoul",
        localDate = startedAt.atZone(java.time.ZoneId.of("Asia/Seoul")).toLocalDate(),
        belongingWeek = startedAt.atZone(java.time.ZoneId.of("Asia/Seoul")).toLocalDate().with(java.time.DayOfWeek.MONDAY),
        weightKg = weightKg,
        weightSource = WeightSource.DEFAULT,
        phonePosition = PhonePosition.ARMBAND,
        checkIn = checkIn,
        aiConsentId = null,
        trainingConsentId = null,
        autoPause = true,
    )

    fun split(
        index: Int,
        movingMs: Long = 360_000,
    ) = Split(index = index, distanceMeters = 1000.0, movingMs = movingMs, paceSecPerKm = movingMs / 1000.0)

    fun tracking(
        endedAt: Instant? = this.endedAt,
        distanceMeters: Double = 5000.0,
        completed: Boolean? = true,
        gapSplits: List<Split> = emptyList(),
        fatigueSignals: List<FatigueSignal> = emptyList(),
        fatigueEvaluation: FatigueEvaluation? = null,
        segments: List<TrackSegment> = emptyList(),
    ) = Tracking(
        endedAt = endedAt,
        elapsedMs = 1_800_000,
        movingMs = 1_790_000,
        maxContinuousMovingMs = null,
        durationGoalAchieved = null,
        distanceMeters = distanceMeters,
        averagePaceSecPerKm = 358.0,
        routePoints =
            listOf(
                RoutePoint(0, startedAt, 37.5665, 126.978, 30.0, 5.0),
                RoutePoint(1, startedAt.plusSeconds(5), 37.5666, 126.9781, null, 4.0),
            ),
        splits = (0 until 5).map { split(it) },
        gapSplits = gapSplits,
        cadenceSamples = listOf(CadenceSample(0, startedAt.plusSeconds(10), 168.0, CadenceSource.PHONE)),
        stepCount = 5000,
        pauses = listOf(Pause(startedAt.plusSeconds(600), startedAt.plusSeconds(610), PauseKind.AUTO)),
        weather = listOf(WeatherHour(startedAt, 2.5, 270.0)),
        heartRateSamples = null,
        fatigueSignals = fatigueSignals,
        voiceLogs = emptyList(),
        intervals = null,
        trackingEndReason = if (endedAt == null) null else TrackingEndReason.GOAL,
        segments = segments,
        completed = completed,
        goalCompletedAt = if (completed == true) startedAt.plusSeconds(1790) else null,
        cadenceValid = true,
        trackingRuleVersion = "006-1",
        intervalSummary = null,
        fatigueEvaluation = fatigueEvaluation,
    )

    fun segment(
        seq: Int,
        kind: TrackSegmentKind,
        fromSec: Long,
        toSec: Long?,
    ) = TrackSegment(
        seq = seq,
        kind = kind,
        startedAt = startedAt.plusSeconds(fromSec),
        endedAt = toSec?.let { startedAt.plusSeconds(it) },
        headingDegrees = if (kind == TrackSegmentKind.HEADWIND) 90.0 else null,
        headwindMps = if (kind == TrackSegmentKind.HEADWIND) 3.0 else null,
        announced = false,
    )

    fun fatigueSignal() =
        FatigueSignal(
            id = UUID.fromString("00000000-0000-4000-8000-0000000000f1"),
            kind = FatigueSignalKind.FATIGUE,
            startedAt = startedAt.plusSeconds(1200),
            endedAt = startedAt.plusSeconds(1300),
            causes = listOf("PACE_DROP"),
            evidence = mapOf("paceDropPct" to 8.5),
            sensitive = false,
            spoken = true,
            ruleVersion = "008-1",
        )

    fun fatigueEvaluation() =
        FatigueEvaluation(
            ruleVersion = "008-1",
            evaluated = true,
            notEvaluatedReason = null,
            sensitive = false,
            sensitiveReasons = emptyList(),
            cadenceAvailable = true,
            gapAvailable = false,
            hrLimitBpm = null,
            hrLimitSource = null,
            decouplingPct = null,
            driftDetected = null,
            overloadTotalMs = null,
            liveEvaluated = true,
            evaluatedAt = endedAt.plusSeconds(5),
        )

    fun report(
        passed: Boolean? = true,
        splitPaceCv: Double? = 0.04,
        gapSource: GapSource? = null,
    ) = Report(
        perceivedExertion = 3,
        inRangeTimeRatio = 0.82,
        splitPaceVariationSecPerKm = null,
        passed = passed,
        calories = CalorieEstimate(65.0, WeightSource.DEFAULT, 1_790_000, 358.0, "met-1", 330.0, endedAt.plusSeconds(10)),
        targetDistanceMeasurement =
            TargetDistanceMeasurement(
                5000.0,
                1_790_000,
                startedAt.plusSeconds(1790),
                endedAt.plusSeconds(10),
                "009-1",
            ),
        recommendation = Recommendation(RecommendationKind.MAINTENANCE, "KEEP_PACE", null, null),
        ruleVersion = "009-1",
        splitPaceCv = splitPaceCv,
        improvement = Improvement(ImprovementKind.VARIATION, "improvement.variation", mapOf("cv" to 0.04)),
        gapSource = gapSource,
        elevationProfile = null,
    )

    fun judgement(
        status: JudgementStatus = JudgementStatus.PASSED,
        promotionApplied: Boolean = false,
    ) = Judgement(
        status = status,
        finalizedAt = if (status == JudgementStatus.PENDING) null else endedAt.plusSeconds(20),
        promotionApplied = promotionApplied,
        stageRunRecognized = if (status == JudgementStatus.PENDING) null else true,
    )

    /** 직렬화한 payload. 1.0.0 payload를 만들 때는 [dropFields]으로 1.1.0 필드를 뺀다. */
    fun node(
        mapper: ObjectMapper,
        value: Any,
    ): ObjectNode = mapper.valueToTree(value)

    fun ObjectNode.dropFields(vararg names: String): ObjectNode = apply { names.forEach { remove(it) } }

    fun item(
        mapper: ObjectMapper,
        runId: UUID,
        section: String,
        payload: Any,
        baseRevision: Long = 0,
        mutationId: UUID = UUID.randomUUID(),
    ): ObjectNode =
        mapper.createObjectNode().apply {
            put("mutationId", mutationId.toString())
            put("runId", runId.toString())
            put("section", section)
            put("baseRevision", baseRevision)
            set<ObjectNode>("payload", if (payload is ObjectNode) payload else mapper.valueToTree(payload))
        }

    fun batch(
        mapper: ObjectMapper,
        vararg items: ObjectNode,
        contractVersion: String = "1.1.0",
    ): ObjectNode =
        mapper.createObjectNode().apply {
            put("contractVersion", contractVersion)
            putArray("items").addAll(items.toList())
        }

    val LADDER_ID: UUID = UUID.fromString("00000000-0000-4000-8000-00000000a001")

    /** 1.1.0에서 더한 tracking 필드. */
    val TRACKING_1_1_0 =
        arrayOf("segments", "completed", "goalCompletedAt", "cadenceValid", "trackingRuleVersion", "intervalSummary", "fatigueEvaluation")
    val REPORT_1_1_0 = arrayOf("splitPaceCv", "improvement", "gapSource", "elevationProfile")
}
