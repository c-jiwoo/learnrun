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
import com.learnrun.core.domain.model.run.TrackingEndReason
import com.learnrun.core.domain.model.run.TrackingSupplementGroup
import com.learnrun.core.domain.model.run.WeightSource
import com.learnrun.core.domain.model.stage.AssessmentConfiguration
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
    const val INTERVAL = "sample-interval-1"
    const val MET = "sample-met-1"

    // shared/coach/coach-rules.json version
    const val COACH = "1.0.0"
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
) {
    val ladderId: Id get() = state.ladderId

    val consentSnapshot: ConsentSnapshot
        get() =
            ConsentSnapshot(
                aiConsentId = consents.firstOrNull { it.kind == ConsentKind.AI_FEEDBACK }?.id,
                trainingConsentId = consents.firstOrNull { it.kind == ConsentKind.TRAINING }?.id,
            )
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
            autoPause = true,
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
            autoPause = true,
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
        val start = startSnapshot(runId, startedAt, axis, weightKg, consent)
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
        val estimated =
            if (valid && axis == Axis.RECORD && distance < RECORD_DISTANCE) {
                (track.movingMs * RECORD_DISTANCE / distance * 1.06).roundToLong()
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
                goal = profileGoal(axis),
                estimatedTargetTimeMs = estimated,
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
    ): StageSetup {
        require(axis != Axis.WEIGHT) { "체중 목표로 달리기 스테이지 표본을 만들 수 없다" }
        val signupAt = at(assessmentWeek.minusDays(1), 21)
        val consents = signupConsents(signupAt)
        val profile = profile(axis, weightKg)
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
            )
        val goalFor = { stage: Int -> stageGoal(axis, stage) }
        val pace = PaceRange(vary(390.0), vary(450.0))
        val ladderId = newId()
        val selectedAt = assessment.track.endedAt!!.plusSeconds(600)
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
            )
        val state =
            StageState(
                userId = owner,
                currentStageNumber = currentStage,
                reachedAt = if (currentStage == 1) selectedAt else at(lastMonday.minusDays(2), 8),
                axis = axis,
                maintenanceGoal = goalFor(currentStage),
                challengeGoal = goalFor(currentStage + 1),
                targetPace = pace,
                ladderId = ladderId,
                firstStageNumber = 1,
                firstStageGoal = goalFor(1),
                assessmentId = assessment.measurement.id,
                weeklyCompletedRuns = 0,
                belongingWeek = lastMonday,
            )
        return StageSetup(profile, consents, assessment, reservation, state, goalFor)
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
    ): StageRunDraft {
        val challenge = kind == RunKind.CHALLENGE
        val targetStage = if (challenge) stage + 1 else stage
        val goal = goalFor(targetStage)
        val track = track(if (spec.goalDistanceMeters == null) spec.copy(goalDistanceMeters = goal.distanceMeters) else spec)
        val axis = goal.axis
        val start =
            startSnapshot(id, spec.startedAt, axis, weightKg, consent, zoneId).copy(
                ladderId = ladderId,
                currentStageNumber = stage,
                selectedStageNumber = stage,
                challengeStageNumber = if (challenge) targetStage else null,
                challengeGoal = if (challenge) goal else null,
                targetPace = setup.state.targetPace,
            )
        val tracking = track.tracking
        val passed = if (track.spec.inProgress) null else tracking.completed == true
        val report = if (track.spec.inProgress) null else report(id, kind, start, track, passed == true, improvement, elevation)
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

    private fun report(
        runId: Id,
        kind: RunKind,
        start: RunStartSnapshot,
        track: SampleTrack,
        passed: Boolean,
        improvementKind: ImprovementKind,
        elevation: Boolean,
    ): Report {
        val tracking = track.tracking
        val cv = splitPaceCv(tracking.gapSplits)
        val endedAt = track.endedAt!!
        val target = start.targetDistanceMeters
        val measurement =
            target
                ?.takeIf { tracking.completed == true && it <= tracking.distanceMeters }
                ?.let {
                    val moving = track.movingAt(it)
                    TargetDistanceMeasurement(runId, it, moving, track.wall(moving), endedAt.plusSeconds(5), SampleVersions.REPORT)
                }
        @Suppress("DEPRECATION")
        return Report(
            perceivedExertion = if (passed) 3 else 4,
            // 인터벌은 전체 비율을 쓰지 않는다.
            inRangeTimeRatio = if (kind == RunKind.INTERVAL) null else round2((if (passed) 0.8 else 0.55) + random.nextDouble() * 0.1),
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
        )
    }

    companion object {
        const val RECORD_DISTANCE = 5_000.0
    }
}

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
