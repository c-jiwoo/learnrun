package com.learnrun.core.fixtures

import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Experience
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.PhonePosition
import com.learnrun.core.domain.model.RunCalendar
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.UserId
import com.learnrun.core.domain.model.UserProfile
import com.learnrun.core.domain.model.consent.ConsentKind
import com.learnrun.core.domain.model.consent.ConsentRecord
import com.learnrun.core.domain.model.consent.ConsentSnapshot
import com.learnrun.core.domain.model.run.CalorieEstimate
import com.learnrun.core.domain.model.run.CheckIn
import com.learnrun.core.domain.model.run.ElevationPoint
import com.learnrun.core.domain.model.run.ElevationProfile
import com.learnrun.core.domain.model.run.FixedTimeDistanceMeasurement
import com.learnrun.core.domain.model.run.GapSource
import com.learnrun.core.domain.model.run.GoalSnapshot
import com.learnrun.core.domain.model.run.GoalSnapshotKind
import com.learnrun.core.domain.model.run.Improvement
import com.learnrun.core.domain.model.run.ImprovementKind
import com.learnrun.core.domain.model.run.Judgement
import com.learnrun.core.domain.model.run.JudgementStatus
import com.learnrun.core.domain.model.run.Recommendation
import com.learnrun.core.domain.model.run.RecommendationKind
import com.learnrun.core.domain.model.run.Report
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.run.RunStartSnapshot
import com.learnrun.core.domain.model.run.SyncState
import com.learnrun.core.domain.model.run.TargetDistanceMeasurement
import com.learnrun.core.domain.model.run.Tracking
import com.learnrun.core.domain.model.run.TrackingEndReason
import com.learnrun.core.domain.model.run.TrackingSupplementGroup
import com.learnrun.core.domain.model.run.WeightSource
import com.learnrun.core.domain.model.stage.AssessmentConfiguration
import com.learnrun.core.domain.model.stage.Journey
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.model.stage.JourneyStartBasis
import com.learnrun.core.domain.model.stage.LadderChoice
import com.learnrun.core.domain.model.stage.LadderReservation
import com.learnrun.core.domain.model.stage.LadderReservationStatus
import com.learnrun.core.domain.model.stage.MeasurementEndReason
import com.learnrun.core.domain.model.stage.MeasurementResult
import com.learnrun.core.domain.model.stage.MeasurementType
import com.learnrun.core.domain.model.stage.ReservationBoundary
import com.learnrun.core.domain.model.stage.StageState
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.UUID
import kotlin.math.roundToLong
import kotlin.random.Random

internal object SampleVersions {
    const val CONSENT_V1 = "2026-10-01"
    const val CONSENT_V2 = "2026-11-01"
    const val TRACKING = "sample-tracking-1"
    const val REPORT = "sample-report-1"
    const val FATIGUE = "sample-fatigue-1"
    const val MET = "sample-met-1"

    // 1.6.0 run·측정의 시작 당시 004 스테이지 규칙 버전. 1.6.0 전 기록은 null이다.
    const val STAGE_RULE = "stage-2.0.0"

    // shared/coach/coach-rules.json version
    const val COACH = "1.0.1"
}

/** UUIDv4 비트를 맞춘 결정적 id. */
internal fun uuidV4(random: Random): Id {
    val msb = (random.nextLong() and -0xF001L) or 0x4000L
    val lsb = (random.nextLong() and 0x3FFF_FFFF_FFFF_FFFFL) or Long.MIN_VALUE
    return Id(UUID(msb, lsb))
}

internal data class AssessmentSample(
    val run: RunRecord,
    val measurement: MeasurementResult,
    val track: SampleTrack,
)

/** 첫 측정으로 사다리를 받은 사용자. 스테이지 달리기 시나리오의 공통 바탕이다. */
internal data class StageSetup(
    val profile: UserProfile,
    val consents: List<ConsentRecord>,
    val assessment: AssessmentSample,
    val reservation: LadderReservation,
    val state: StageState,
    val goalFor: (Int) -> Goal,
    // 1.6.0 첫 여정. null이면 1.6.0 전 기록으로 만든다.
    val journey: Journey? = null,
) {
    val ladderId: Id get() = state.ladderId

    val consentSnapshot: ConsentSnapshot
        get() =
            ConsentSnapshot(
                aiConsentId = consents.firstOrNull { it.kind == ConsentKind.AI_FEEDBACK }?.id,
                trainingConsentId = consents.firstOrNull { it.kind == ConsentKind.TRAINING }?.id,
            )
}

/**
 * 1.6.0 여정 표본. 단계 목표는 표본 값이며 004 `JourneyRules`가 아니다. 마지막 단계 목표가 여정 목표다.
 * EXTEND는 [firstValue]m에서 100m씩, REDUCE는 1km당 500초에서 10초씩, HOLD는 마지막 단계가 고정값이 되게 2분·200m씩 늘린다.
 */
internal data class JourneySpec(
    val kind: JourneyKind,
    val fixedGoal: Goal,
    val stageCount: Int,
    val firstValue: Double = 4_200.0,
) {
    val axis: Axis get() = fixedGoal.axis

    val finalGoal: Goal get() = goalFor(stageCount)

    fun goalFor(stage: Int): Goal {
        val step = stage - 1
        return when (kind) {
            JourneyKind.EXTEND -> {
                fixedGoal.copy(distanceMeters = firstValue + 100.0 * step)
            }

            JourneyKind.REDUCE -> {
                val distance = fixedGoal.distanceMeters!!
                fixedGoal.copy(targetTimeMs = (distance * (500 - 10 * step)).roundToLong())
            }

            JourneyKind.HOLD -> {
                val left = stageCount - stage
                if (axis == Axis.DURATION) {
                    fixedGoal.copy(durationMs = fixedGoal.durationMs!! - 120_000L * left)
                } else {
                    fixedGoal.copy(distanceMeters = fixedGoal.distanceMeters!! - 200.0 * left)
                }
            }
        }
    }
}

internal data class StageRunDraft(
    val run: RunRecord,
    val track: SampleTrack,
)

/**
 * 시나리오 공통 표본 생성기. 난수는 seed·시나리오 이름·owner로만 정해지고 시각은 [clock] 기준이다.
 * 모든 시각은 지난주 이전에 두어 clock 현재 시각을 넘지 않는다.
 */
internal class SampleFactory(
    val scenario: SampleScenario,
    val seed: Long,
    val clock: Clock,
    val owner: UserId,
) {
    val zone: ZoneId = clock.zoneId()
    val now: Instant = clock.now()
    val random: Random =
        Random(seed * 1_000_003 + scenario.name.hashCode() * 31L + owner.value.mostSignificantBits xor owner.value.leastSignificantBits)

    // 지난주 월요일. 표본 기록은 이 주와 그 앞 주에 둔다.
    val lastMonday: LocalDate = RunCalendar.belongingWeekOf(RunCalendar.localDateOf(now, zone)).minusWeeks(1)

    fun newId(): Id = uuidV4(random)

    fun at(
        date: LocalDate,
        hour: Int,
        minute: Int = 0,
        zoneId: ZoneId = zone,
    ): Instant = date.atTime(hour, minute).atZone(zoneId).toInstant()

    /** base ± ratio 범위의 표본 값. */
    fun vary(
        base: Double,
        ratio: Double = 0.03,
    ): Double = round1(base * (1 + (random.nextDouble() * 2 - 1) * ratio))

    fun track(spec: TrackSpec): SampleTrack = SampleTrack.create(spec, random)

    fun stageGoal(
        axis: Axis,
        stage: Int,
        distanceBase: Double = 2_000.0,
    ): Goal =
        when (axis) {
            Axis.DISTANCE -> Goal(Axis.DISTANCE, distanceMeters = distanceBase + 500.0 * (stage - 1))
            Axis.DURATION -> Goal(Axis.DURATION, durationMs = (10L + 5L * (stage - 1)) * 60_000)
            Axis.RECORD -> Goal(Axis.RECORD, distanceMeters = RECORD_DISTANCE, targetTimeMs = (40L - (stage - 1)) * 60_000)
            Axis.WEIGHT -> Goal(Axis.WEIGHT, targetWeightKg = 63.0, periodWeeks = 12)
        }

    fun profileGoal(axis: Axis): Goal =
        when (axis) {
            Axis.RECORD -> Goal(Axis.RECORD, distanceMeters = RECORD_DISTANCE, targetTimeMs = 30L * 60_000)
            Axis.DISTANCE -> Goal(Axis.DISTANCE, distanceMeters = 5_000.0)
            Axis.DURATION -> Goal(Axis.DURATION, durationMs = 30L * 60_000)
            Axis.WEIGHT -> Goal(Axis.WEIGHT, targetWeightKg = 63.0, periodWeeks = 12)
        }

    fun profile(
        axis: Axis,
        weightKg: Double? = 68.0,
    ): UserProfile {
        val goal = profileGoal(axis)
        return UserProfile(
            userId = owner,
            experience = Experience.PAST,
            continuousRunAnswerMinutes = 10,
            axis = axis,
            targetDistanceMeters = if (axis == Axis.RECORD) goal.distanceMeters else null,
            goal = goal,
            weeklyFrequency = 3,
            currentWeightKg = weightKg,
            birthYear = 1995,
            defaultRunMode = RunMode.PHONE,
            defaultPhonePosition = PhonePosition.POCKET,
            notificationTime = LocalTime.of(7, 0),
            notificationDays = setOf(1, 3, 5),
            watchConnected = false,
            friendNotificationPublic = false,
        )
    }

    /** 가입 때 AI 피드백(필수)과 학습 활용 동의. */
    fun signupConsents(agreedAt: Instant): List<ConsentRecord> =
        listOf(ConsentKind.AI_FEEDBACK, ConsentKind.TRAINING).map { kind ->
            consent(kind, SampleVersions.CONSENT_V1, agreedAt)
        }

    fun consent(
        kind: ConsentKind,
        textVersion: String,
        agreedAt: Instant,
    ): ConsentRecord = ConsentRecord(newId(), owner, kind, textVersion, agreedAt, null, null, agreedAt.plusSeconds(2))

    fun startSnapshot(
        runId: Id,
        startedAt: Instant,
        axis: Axis,
        weightKg: Double?,
        consent: ConsentSnapshot,
        zoneId: ZoneId = zone,
    ): RunStartSnapshot {
        val placement = RunCalendar.placementOf(startedAt, zoneId)
        return RunStartSnapshot(
            runId = runId,
            axis = axis,
            targetDistanceMeters = if (axis == Axis.RECORD) RECORD_DISTANCE else null,
            ladderId = null,
            currentStageNumber = null,
            selectedStageNumber = null,
            challengeStageNumber = null,
            challengeGoal = null,
            targetPace = null,
            zoneId = zoneId,
            localDate = placement.localDate,
            belongingWeek = placement.belongingWeek,
            weightKg = weightKg ?: RunStartSnapshot.DEFAULT_WEIGHT_KG,
            weightSource = if (weightKg == null) WeightSource.DEFAULT else WeightSource.PROFILE,
            aiConsentId = consent.aiConsentId,
            trainingConsentId = consent.trainingConsentId,
        )
    }

    fun finalized(
        status: JudgementStatus,
        endedAt: Instant,
        promotionApplied: Boolean = false,
        recognized: Boolean? = null,
    ): Judgement = Judgement(status, endedAt.plusSeconds(2), promotionApplied, recognized)

    fun calories(
        runId: Id,
        start: RunStartSnapshot,
        track: SampleTrack,
    ): CalorieEstimate =
        CalorieEstimate(
            runId = runId,
            weightKg = start.weightKg,
            weightSource = start.weightSource,
            movingMs = track.movingMs,
            paceSecPerKm = track.tracking.averagePaceSecPerKm,
            metVersion = SampleVersions.MET,
            // 표본 값. 009 MET 계산식이 아니다.
            caloriesKcal = round1(start.weightKg * track.spec.distanceMeters / 1_000),
            calculatedAt = track.endedAt!!.plusSeconds(5),
        )

    /** 측정 run과 결과. RECORD 축 유효 측정이 목표 거리보다 짧으면 예상 기록(표본 값)을 넣는다. */
    fun assessment(
        type: MeasurementType,
        axis: Axis,
        startedAt: Instant,
        valid: Boolean,
        distanceMeters: Double,
        consent: ConsentSnapshot,
        weightKg: Double? = 68.0,
        endReason: MeasurementEndReason = MeasurementEndReason.USER,
        invalidReason: String? = null,
        goal: Goal = profileGoal(axis),
        // 1.6.0 측정이면 측정 run 시작 조건과 결과에 함께 남긴다.
        stageRuleVersion: String? = null,
    ): AssessmentSample {
        val runId = newId()
        val track =
            track(
                TrackSpec(
                    startedAt = startedAt,
                    distanceMeters = vary(distanceMeters, 0.02),
                    paceSecPerKm = vary(420.0),
                    endReason = TrackingEndReason.valueOf(endReason.name),
                    completed = null,
                    withGap = false,
                ),
            )
        val start = startSnapshot(runId, startedAt, axis, weightKg, consent).copy(stageRuleVersion = stageRuleVersion)
        val exertion = if (valid) 3 else null
        val run =
            RunRecord(
                id = runId,
                userId = owner,
                kind = RunKind.ASSESSMENT,
                goalSnapshot =
                    GoalSnapshot(
                        kind = GoalSnapshotKind.ASSESSMENT,
                        goal = null,
                        ladderId = null,
                        stageNumber = null,
                        assessmentConfiguration = AssessmentConfiguration.COMFORTABLE,
                        safetyLimitMs = 40L * 60_000,
                    ),
                mode = RunMode.PHONE,
                startedAt = startedAt,
                start = start,
                phonePosition = PhonePosition.POCKET,
                checkIn = null,
                tracking = track.tracking,
                report =
                    @Suppress("DEPRECATION")
                    Report(
                        perceivedExertion = exertion,
                        inRangeTimeRatio = null,
                        splitPaceVariationSecPerKm = null,
                        splitPaceCv = null,
                        passed = null,
                        calories = calories(runId, start, track),
                        targetDistanceMeasurement = null,
                        recommendation = null,
                        ruleVersion = SampleVersions.REPORT,
                        improvement = null,
                        gapSource = null,
                        elevationProfile = null,
                    ),
                judgement = finalized(JudgementStatus.NOT_APPLICABLE, track.endedAt!!),
                syncState = SyncState.PENDING,
            )
        val distance = track.spec.distanceMeters
        // 거리 고정 축(1.6.0 전 기록은 RECORD 축)에서 목표 거리보다 짧게 쟀으면 예상 기록을 남긴다.
        val fixedDistanceAxis = axis == Axis.RECORD || (stageRuleVersion != null && axis == Axis.DISTANCE)
        val targetDistance = if (axis == Axis.RECORD) RECORD_DISTANCE else goal.distanceMeters
        val estimated =
            if (valid && fixedDistanceAxis && targetDistance != null && distance < targetDistance) {
                (track.movingMs * targetDistance / distance * 1.06).roundToLong()
            } else {
                null
            }
        val measurement =
            MeasurementResult(
                id = newId(),
                userId = owner,
                runId = runId,
                type = type,
                configuration = AssessmentConfiguration.COMFORTABLE,
                sustainedMs = track.movingMs,
                distanceMeters = distance,
                comfortablePaceSecPerKm = if (valid) track.tracking.averagePaceSecPerKm else null,
                endReason = endReason,
                perceivedExertion = exertion,
                valid = valid,
                invalidReason = if (valid) null else invalidReason ?: "TOO_SHORT",
                measuredAt = track.endedAt,
                axis = axis,
                goal = goal,
                estimatedTargetTimeMs = estimated,
                stageRuleVersion = stageRuleVersion,
            )
        return AssessmentSample(run, measurement, track)
    }

    /**
     * 첫 측정(2주 전 월요일)과 사다리 선택까지 끝낸 상태. 스테이지 번호는 [currentStage]로 둔다.
     * 사다리 단계 목표는 표본 값이며 004 규칙이 아니다.
     */
    fun stageSetup(
        axis: Axis = Axis.DISTANCE,
        currentStage: Int = 3,
        weightKg: Double? = 68.0,
        // 첫 측정 주(월요일). 012 연속 기록 샘플은 여러 주 전 기록을 두려고 더 앞으로 옮긴다.
        assessmentWeek: LocalDate = lastMonday.minusWeeks(1),
        // 1.6.0 첫 여정. 주면 축·단계 목표·프로필 목표를 여정에서 가져오고 [axis]는 쓰지 않는다.
        journeySpec: JourneySpec? = null,
        // 프로필 목표. 여정이 있으면 기본값은 여정 목표다.
        goal: Goal? = journeySpec?.finalGoal,
    ): StageSetup {
        val axis = journeySpec?.axis ?: axis
        require(axis != Axis.WEIGHT) { "체중 목표로 달리기 스테이지 표본을 만들 수 없다" }
        val signupAt = at(assessmentWeek.minusDays(1), 21)
        val consents = signupConsents(signupAt)
        val profile = profile(axis, weightKg).let { if (goal == null) it else it.copy(goal = goal) }
        val snapshot = ConsentSnapshot(consents[0].id, consents[1].id)
        val assessment =
            assessment(
                type = MeasurementType.FIRST,
                axis = axis,
                startedAt = at(assessmentWeek, 7),
                valid = true,
                distanceMeters = if (axis == Axis.RECORD) 3_200.0 else 2_600.0,
                consent = snapshot,
                weightKg = weightKg,
                goal = profile.goal ?: profileGoal(axis),
                stageRuleVersion = journeySpec?.let { SampleVersions.STAGE_RULE },
            )
        val goalFor = journeySpec?.let { spec -> { stage: Int -> spec.goalFor(stage) } } ?: { stage: Int -> stageGoal(axis, stage) }
        val pace = PaceRange(vary(390.0), vary(450.0))
        val ladderId = newId()
        val selectedAt = assessment.track.endedAt!!.plusSeconds(600)
        val journey =
            journeySpec?.let { spec ->
                Journey(
                    id = newId(),
                    userId = owner,
                    kind = spec.kind,
                    axis = axis,
                    fixedGoal = spec.fixedGoal,
                    finalGoal = spec.finalGoal,
                    ladderId = ladderId,
                    stageCount = spec.stageCount,
                    startBasis = JourneyStartBasis.MEASUREMENT,
                    startBasisId = assessment.measurement.id,
                    startedAt = selectedAt,
                    endedAt = null,
                    endReason = null,
                )
            }
        val reservation =
            LadderReservation(
                id = newId(),
                userId = owner,
                measurementId = assessment.measurement.id,
                axis = axis,
                goal = profile.goal,
                recommendedFirstGoal = goalFor(1),
                reason = "SAMPLE_RECOMMENDATION",
                recommendedPace = pace,
                choice = LadderChoice.DEFAULT,
                selectedFirstGoal = goalFor(1),
                selectedAt = selectedAt,
                boundary = ReservationBoundary.INITIAL_SELECTION,
                status = LadderReservationStatus.APPLIED,
                appliedLadderId = ladderId,
                startStageNumber = 1,
                appliedAt = selectedAt,
                appliedWeek = RunCalendar.belongingWeekOf(RunCalendar.localDateOf(selectedAt, zone)),
                appliedJourneyId = journey?.id,
                journeyKind = journey?.kind,
            )
        val state =
            StageState(
                userId = owner,
                currentStageNumber = currentStage,
                reachedAt = if (currentStage == 1) selectedAt else at(lastMonday.minusDays(2), 8),
                axis = axis,
                maintenanceGoal = goalFor(currentStage),
                challengeGoal = journey.challengeGoalAfter(currentStage, goalFor),
                targetPace = pace,
                ladderId = ladderId,
                firstStageNumber = 1,
                firstStageGoal = goalFor(1),
                assessmentId = assessment.measurement.id,
                weeklyCompletedRuns = 0,
                belongingWeek = lastMonday,
                journeyId = journey?.id,
                journeyKind = journey?.kind,
            )
        return StageSetup(profile, consents, assessment, reservation, state, goalFor, journey)
    }

    /**
     * 스테이지 달리기 하나. CHALLENGE는 현재 단계 +1 목표에 도전한다.
     * 판정은 tracking.completed로 정한다(표본 값, 004 규칙이 아니다).
     */
    fun stageRun(
        setup: StageSetup,
        kind: RunKind,
        spec: TrackSpec,
        stage: Int = setup.state.currentStageNumber,
        ladderId: Id = setup.ladderId,
        goalFor: (Int) -> Goal = setup.goalFor,
        mode: RunMode = RunMode.PHONE,
        zoneId: ZoneId = zone,
        consent: ConsentSnapshot = setup.consentSnapshot,
        weightKg: Double? = setup.profile.currentWeightKg,
        checkIn: CheckIn? = null,
        improvement: ImprovementKind = ImprovementKind.VARIATION,
        elevation: Boolean = false,
        id: Id = newId(),
        // 1.6.0 run이면 시작 당시 여정. null이면 1.6.0 전 run으로 만든다.
        journey: Journey? = setup.journey,
    ): StageRunDraft {
        val challenge = kind == RunKind.CHALLENGE
        val targetStage = if (challenge) stage + 1 else stage
        val goal = goalFor(targetStage)
        val axis = goal.axis
        // 시간 고정 여정의 목표 거리는 완료 조건이 아니라 009 통과 조건이다(006 FR-039).
        val completionDistance = if (journey != null && axis == Axis.DURATION) null else goal.distanceMeters
        val track = track(if (spec.goalDistanceMeters == null) spec.copy(goalDistanceMeters = completionDistance) else spec)
        val start =
            startSnapshot(id, spec.startedAt, axis, weightKg, consent, zoneId)
                .copy(
                    ladderId = ladderId,
                    currentStageNumber = stage,
                    selectedStageNumber = stage,
                    challengeStageNumber = if (challenge) targetStage else null,
                    challengeGoal = if (challenge) goal else null,
                    targetPace = setup.state.targetPace,
                ).let {
                    if (journey == null) {
                        it
                    } else {
                        it.copy(
                            targetDistanceMeters = if (axis == Axis.DISTANCE) goal.distanceMeters else null,
                            journeyId = journey.id,
                            journeyKind = journey.kind,
                            stageRuleVersion = SampleVersions.STAGE_RULE,
                        )
                    }
                }
        val finished = !track.spec.inProgress
        val tracking = if (journey != null && finished) journeyTracking(journey.kind, goal, track) else track.tracking
        val targetMeasurement = if (finished) targetDistanceMeasurement(id, start, track, tracking) else null
        val fixedMeasurement = if (finished && journey?.kind == JourneyKind.EXTEND) fixedTimeDistanceMeasurement(id, goal, track) else null
        // 표본 통과 기준. 늘리기는 고정 시간 안 거리, 줄이기는 목표 거리 실측 기록으로 본다(009 FR-003 요지, 계산식은 아니다).
        val passed =
            if (!finished) {
                null
            } else {
                tracking.completed == true &&
                    when (journey?.kind) {
                        JourneyKind.EXTEND -> fixedMeasurement != null && fixedMeasurement.distanceMeters >= goal.distanceMeters!!
                        JourneyKind.REDUCE -> targetMeasurement != null && targetMeasurement.movingMs <= goal.targetTimeMs!!
                        else -> true
                    }
            }
        val report =
            if (finished) {
                report(id, start, track, tracking, passed == true, improvement, elevation, targetMeasurement, fixedMeasurement)
            } else {
                null
            }
        val judgement =
            when (passed) {
                null -> Judgement.initial()
                true -> finalized(JudgementStatus.PASSED, track.endedAt!!, promotionApplied = challenge, recognized = true)
                false -> finalized(JudgementStatus.FAILED, track.endedAt!!, recognized = false)
            }
        val run =
            RunRecord(
                id = id,
                userId = owner,
                kind = kind,
                goalSnapshot = GoalSnapshot(GoalSnapshotKind.STAGE, goal, ladderId, targetStage, null, null),
                mode = mode,
                startedAt = spec.startedAt,
                start = start,
                phonePosition = if (mode == RunMode.WATCH) null else PhonePosition.POCKET,
                checkIn = checkIn ?: checkIn(id, spec.startedAt),
                tracking = tracking,
                report = report,
                judgement = judgement,
                syncState = SyncState.PENDING,
            )
        return StageRunDraft(run, track)
    }

    fun checkIn(
        runId: Id,
        startedAt: Instant,
        fatigue: Int = 2,
    ): CheckIn =
        CheckIn(runId, pain = false, painArea = null, painAreas = emptyList(), fatigue = fatigue, recordedAt = startedAt.minusSeconds(60))

    /** 1.6.0 여정 run의 연속 구간 값. 일시정지·멈춤·앱 공백에서 연속 구간을 끊는다(006 FR-038, 표본 값). */
    private fun journeyTracking(
        kind: JourneyKind,
        goal: Goal,
        track: SampleTrack,
    ): Tracking {
        val tracking = track.tracking
        val stretches = track.continuousStretches()
        return when {
            goal.axis == Axis.DURATION -> {
                val need = goal.durationMs!!
                val reached = stretches.firstOrNull { it.last - it.first >= need }
                tracking.copy(
                    maxContinuousMovingMs = stretches.maxOf { it.last - it.first },
                    durationGoalAchieved = reached != null,
                    completed = reached != null,
                    goalCompletedAt = reached?.let { track.wall(it.first + need) },
                )
            }

            kind == JourneyKind.HOLD -> {
                val need = goal.distanceMeters!!
                val spans = stretches.map { it to track.distanceAt(it.last) - track.distanceAt(it.first) }
                val reached = spans.firstOrNull { it.second >= need }?.first
                tracking.copy(
                    maxContinuousDistanceMeters = floor1(spans.maxOf { it.second }),
                    completed = reached != null,
                    goalCompletedAt = reached?.let { track.wall(track.movingAt(track.distanceAt(it.first) + need)) },
                )
            }

            else -> {
                tracking
            }
        }
    }

    private fun targetDistanceMeasurement(
        runId: Id,
        start: RunStartSnapshot,
        track: SampleTrack,
        tracking: Tracking,
    ): TargetDistanceMeasurement? =
        start.targetDistanceMeters
            ?.takeIf { tracking.completed == true && it <= tracking.distanceMeters }
            ?.let {
                val moving = track.movingAt(it)
                TargetDistanceMeasurement(runId, it, moving, track.wall(moving), track.endedAt!!.plusSeconds(5), SampleVersions.REPORT)
            }

    // 출발부터 이동 시간이 고정 시간에 처음 닿은 시점까지의 거리. 못 닿았으면 없다(data-model 8-1절).
    private fun fixedTimeDistanceMeasurement(
        runId: Id,
        goal: Goal,
        track: SampleTrack,
    ): FixedTimeDistanceMeasurement? {
        val fixed = goal.durationMs ?: return null
        if (track.movingMs < fixed) return null
        return FixedTimeDistanceMeasurement(
            runId = runId,
            fixedDurationMs = fixed,
            distanceMeters = floor1(track.distanceAt(fixed)),
            reachedAt = track.wall(fixed),
            calculatedAt = track.endedAt!!.plusSeconds(5),
            ruleVersion = SampleVersions.REPORT,
        )
    }

    private fun report(
        runId: Id,
        start: RunStartSnapshot,
        track: SampleTrack,
        tracking: Tracking,
        passed: Boolean,
        improvementKind: ImprovementKind,
        elevation: Boolean,
        measurement: TargetDistanceMeasurement?,
        fixedTimeMeasurement: FixedTimeDistanceMeasurement?,
    ): Report {
        val cv = splitPaceCv(tracking.gapSplits)
        val endedAt = track.endedAt!!
        @Suppress("DEPRECATION")
        return Report(
            perceivedExertion = if (passed) 3 else 4,
            inRangeTimeRatio = round2((if (passed) 0.8 else 0.55) + random.nextDouble() * 0.1),
            splitPaceVariationSecPerKm = null,
            splitPaceCv = cv,
            passed = passed,
            calories = calories(runId, start, track),
            targetDistanceMeasurement = measurement,
            recommendation =
                Recommendation(
                    if (passed) RecommendationKind.CHALLENGE else RecommendationKind.MAINTENANCE,
                    "SAMPLE",
                    null,
                    null,
                ),
            ruleVersion = SampleVersions.REPORT,
            improvement =
                Improvement(
                    kind = improvementKind,
                    phraseKey = "sample.improvement.${improvementKind.name.lowercase()}",
                    numbers = cv?.let { mapOf("splitPaceCv" to it) } ?: emptyMap(),
                ),
            gapSource = if (tracking.gapSplits.isEmpty()) null else GapSource.DEM,
            elevationProfile =
                if (elevation) {
                    ElevationProfile(
                        dataset = "sample-dem",
                        points =
                            (0..tracking.distanceMeters.toInt() step 10).map {
                                ElevationPoint(it.toDouble(), round1(30 + 6 * kotlin.math.sin(it / 700.0)))
                            },
                        fetchedAt = endedAt.plusSeconds(8),
                    )
                } else {
                    null
                },
            fixedTimeDistanceMeasurement = fixedTimeMeasurement,
        )
    }

    companion object {
        const val RECORD_DISTANCE = 5_000.0
    }
}

/** 1.6.0 여정의 도전 목표. 여정 마지막 단계면 다음 여정을 만들기 전까지 도전 목표가 없다(data-model 4절). */
internal fun Journey?.challengeGoalAfter(
    stage: Int,
    goalFor: (Int) -> Goal,
): Goal? = if (this != null && stage >= stageCount) null else goalFor(stage + 1)

/** 종료된 run이면 실제로 채운 보충 묶음을 supplementedGroups에 적는다. */
internal fun RunRecord.withSupplementGroups(): RunRecord {
    if (inProgress) return copy(supplementedGroups = emptySet())
    val groups =
        buildSet {
            if (tracking.gapSplits.isNotEmpty() && report?.gapSource != null) add(TrackingSupplementGroup.GAP)
            if (tracking.fatigueEvaluation != null) add(TrackingSupplementGroup.FATIGUE)
        }
    return copy(supplementedGroups = groups)
}
