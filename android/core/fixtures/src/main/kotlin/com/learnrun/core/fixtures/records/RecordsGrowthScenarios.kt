package com.learnrun.core.fixtures.records

import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.GoalChangeReservation
import com.learnrun.core.domain.model.GoalChangeValue
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.RunCalendar
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.UserId
import com.learnrun.core.domain.model.run.Judgement
import com.learnrun.core.domain.model.run.JudgementStatus
import com.learnrun.core.domain.model.run.Pause
import com.learnrun.core.domain.model.run.PauseKind
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.run.TargetDistanceMeasurement
import com.learnrun.core.domain.model.run.Tracking
import com.learnrun.core.domain.model.run.TrackingEndReason
import com.learnrun.core.domain.model.stage.AssessmentConfiguration
import com.learnrun.core.domain.model.stage.LadderChoice
import com.learnrun.core.domain.model.stage.LadderReservationStatus
import com.learnrun.core.domain.model.stage.MeasurementEndReason
import com.learnrun.core.domain.model.stage.MeasurementResult
import com.learnrun.core.domain.model.stage.MeasurementType
import com.learnrun.core.domain.model.stage.ReservationBoundary
import com.learnrun.core.domain.stage.model.RunSlotKind
import com.learnrun.core.domain.stage.model.WeeklyRunGuide
import com.learnrun.core.fixtures.SampleBundle
import com.learnrun.core.fixtures.SampleRunGenerator
import com.learnrun.core.fixtures.SampleScenario
import com.learnrun.core.fixtures.assessment.AssessmentFixtures
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import java.time.Duration
import java.time.Instant
import java.time.LocalDate

/**
 * 이전 저장소 행을 넣는 테스트용 입력. 현재 001 MeasurementResult는 configuration·sustainedMs가
 * non-null이라 결측 행을 만들 수 없다. 이 값은 RecordsSeedWriter에 그대로 넘기며 정상 측정으로 보정하지 않는다.
 */
data class LegacyRecordsMeasurementRow(
    val id: Id,
    val userId: UserId,
    val runId: Id,
    val type: MeasurementType,
    val configuration: AssessmentConfiguration?,
    val sustainedMs: Long?,
    val distanceMeters: Double,
    val comfortablePaceSecPerKm: Double?,
    val endReason: MeasurementEndReason,
    val perceivedExertion: Int?,
    val valid: Boolean,
    val invalidReason: String?,
    val measuredAt: Instant,
    val axis: Axis,
    val goal: Goal?,
    val estimatedTargetTimeMs: Long?,
)

internal data class RecordsGrowthInputs(
    val foundation: SampleBundle,
    val legacyMeasurements: List<LegacyRecordsMeasurementRow> = emptyList(),
)

/** quickstart §3의 저장 입력만 만든다. 성장점·선·최근 측정·예상 기록을 계산하지 않는다. */
internal object RecordsGrowthScenarios {
    fun generateOrNull(
        scenario: RecordsScenario,
        seed: Long,
        owner: UserId,
    ): RecordsGrowthInputs? {
        val source =
            when (scenario) {
                RecordsScenario.LOWER_STAGE_KEEP -> SampleScenario.STAGE_LOWER_SELECTION

                RecordsScenario.LATE_OLD_LADDER -> SampleScenario.STAGE_LATE_OLD_LADDER_PASS

                RecordsScenario.CONFIG_SPLIT -> SampleScenario.LADDER_REPLACED

                RecordsScenario.RECORD_SPLIT, RecordsScenario.RECORD_CALCULATING,
                RecordsScenario.SINGLE_POINT, RecordsScenario.MISSING_INFO, RecordsScenario.INVALID_REASSESS,
                RecordsScenario.KEEP_LADDER,
                -> SampleScenario.FIRST_VALID

                RecordsScenario.DISTANCE_LINE, RecordsScenario.DURATION_SPLIT,
                RecordsScenario.AXIS_RESERVED,
                -> SampleScenario.CHALLENGE_PASS

                else -> return null
            }
        val base = SampleRunGenerator.generate(source, seed, RecordsScenarios.clock(), owner)
        return when (scenario) {
            // 복잡한 004 판정·교체 결과는 001 공개 generator의 저장값을 그대로 쓴다.
            RecordsScenario.LOWER_STAGE_KEEP, RecordsScenario.LATE_OLD_LADDER -> RecordsGrowthInputs(base)

            else -> Builder(base, seed, owner).build(scenario)
        }
    }

    private class Builder(
        private val base: SampleBundle,
        seed: Long,
        private val owner: UserId,
    ) {
        private val ids = SeededIdGenerator(seed xor owner.value.leastSignificantBits xor 0x47524f57L)
        private val assessmentSource = base.runs.first { it.kind == RunKind.ASSESSMENT }
        private val measurementSource = base.measurements.first()
        private val stageSource by lazy {
            base.runs.firstOrNull { it.kind.isStageRun }
                ?: SampleRunGenerator
                    .generate(SampleScenario.CHALLENGE_PASS, base.seed, RecordsScenarios.clock(), owner)
                    .runs
                    .last { it.kind == RunKind.CHALLENGE }
        }

        private fun at(day: Int): Instant =
            LocalDate
                .of(2026, 10, day)
                .atTime(7, 0)
                .atZone(RecordsScenarios.ZONE)
                .toInstant()

        private fun tracking(
            startedAt: Instant,
            distance: Double,
            moving: Long,
            completed: Boolean?,
        ): Tracking =
            Tracking.empty().copy(
                endedAt = startedAt.plusMillis(moving),
                elapsedMs = moving,
                movingMs = moving,
                distanceMeters = distance,
                averagePaceSecPerKm = moving.toDouble() / distance,
                cadenceValid = false,
                completed = completed,
                trackingEndReason = TrackingEndReason.USER,
            )

        private fun assessment(
            day: Int = 12,
            axis: Axis = Axis.DURATION,
            distance: Double = 2_000.0,
            sustained: Long = 600_000,
            configuration: AssessmentConfiguration = AssessmentConfiguration.COMFORTABLE,
            type: MeasurementType = MeasurementType.FIRST,
            estimated: Long? = null,
            valid: Boolean = true,
            invalidReason: String? = null,
        ): Pair<RunRecord, MeasurementResult> {
            val first = type == MeasurementType.FIRST
            val runId = if (first) assessmentSource.id else ids.newId()
            val startedAt = at(day)
            val goal = goal(axis)
            val run =
                assessmentSource.copy(
                    id = runId,
                    startedAt = startedAt,
                    start =
                        assessmentSource.start.copy(
                            runId = runId,
                            axis = axis,
                            targetDistanceMeters = if (axis == Axis.RECORD) 5_000.0 else null,
                            localDate = LocalDate.of(2026, 10, day),
                            belongingWeek = RunCalendar.belongingWeekOf(LocalDate.of(2026, 10, day)),
                        ),
                    goalSnapshot = assessmentSource.goalSnapshot.copy(goal = goal, assessmentConfiguration = configuration),
                    tracking = tracking(startedAt, distance, sustained, null),
                    report = assessmentSource.report!!.copy(perceivedExertion = if (valid) 3 else null, calories = null),
                    judgement = Judgement(JudgementStatus.NOT_APPLICABLE, startedAt.plusMillis(sustained), false, false),
                )
            return run to
                measurementSource.copy(
                    id = if (first) measurementSource.id else ids.newId(),
                    runId = runId,
                    type = type,
                    configuration = configuration,
                    sustainedMs = sustained,
                    distanceMeters = distance,
                    comfortablePaceSecPerKm = if (valid) run.tracking.averagePaceSecPerKm else null,
                    endReason = MeasurementEndReason.USER,
                    perceivedExertion = if (valid) 3 else null,
                    valid = valid,
                    invalidReason = invalidReason,
                    measuredAt = run.endedAt!!,
                    axis = axis,
                    goal = goal,
                    estimatedTargetTimeMs = estimated,
                )
        }

        private fun goal(axis: Axis): Goal =
            when (axis) {
                Axis.DURATION -> Goal(axis, durationMs = 1_200_000)
                Axis.RECORD -> Goal(axis, distanceMeters = 5_000.0, targetTimeMs = 1_920_000)
                Axis.DISTANCE -> Goal(axis, distanceMeters = 3_000.0)
                Axis.WEIGHT -> error("성장세에 체중 축을 넣지 않는다")
            }

        private fun challenge(
            day: Int,
            axis: Axis,
            distance: Double,
            moving: Long,
            passed: Boolean = true,
        ): RunRecord {
            val id = ids.newId()
            val startedAt = at(day)
            val goal = if (axis == Axis.DISTANCE) Goal(axis, distanceMeters = distance) else goal(axis)
            val ladderId = base.stageState!!.ladderId
            val current = base.stageState!!.currentStageNumber
            return stageSource.copy(
                id = id,
                kind = RunKind.CHALLENGE,
                startedAt = startedAt,
                start =
                    stageSource.start.copy(
                        runId = id,
                        axis = axis,
                        targetDistanceMeters = if (axis == Axis.RECORD) 5_000.0 else null,
                        ladderId = ladderId,
                        currentStageNumber = current,
                        selectedStageNumber = current,
                        challengeStageNumber = current + 1,
                        challengeGoal = goal,
                        aiConsentId = assessmentSource.start.aiConsentId,
                        trainingConsentId = assessmentSource.start.trainingConsentId,
                        localDate = LocalDate.of(2026, 10, day),
                        belongingWeek = RunCalendar.belongingWeekOf(LocalDate.of(2026, 10, day)),
                    ),
                goalSnapshot = stageSource.goalSnapshot.copy(goal = goal, ladderId = ladderId, stageNumber = current + 1),
                checkIn = null,
                tracking = tracking(startedAt, distance, moving, passed),
                report =
                    stageSource.report!!.copy(
                        perceivedExertion = 3,
                        inRangeTimeRatio = 0.82,
                        passed = passed,
                        calories = null,
                        targetDistanceMeasurement = null,
                        recommendation = null,
                        improvement = null,
                        gapSource = null,
                        elevationProfile = null,
                    ),
                judgement =
                    Judgement(
                        if (passed) JudgementStatus.PASSED else JudgementStatus.FAILED,
                        startedAt.plusMillis(moving),
                        false,
                        passed,
                    ),
                supplementedGroups = emptySet(),
            )
        }

        private fun bundle(
            axis: Axis,
            assessments: List<Pair<RunRecord, MeasurementResult>>,
            stageRuns: List<RunRecord> = emptyList(),
        ): SampleBundle {
            val goal = goal(axis)
            val measurements = assessments.map { it.second }
            val runs = (assessments.map { it.first } + stageRuns).sortedBy { it.startedAt }
            val guides =
                stageRuns.filter { it.judgement.stageRunRecognized == true }.groupBy { it.start.belongingWeek }.map { (week, recognized) ->
                    WeeklyRunGuide(
                        owner,
                        week,
                        RecordsScenarios.ZONE,
                        3,
                        axis,
                        listOf(RunSlotKind.MAINTENANCE, RunSlotKind.CHALLENGE, RunSlotKind.INTERVAL),
                        recognized.map { it.id }.toSet(),
                        null,
                        week.atStartOfDay(RecordsScenarios.ZONE).toInstant(),
                        0,
                        RecordsScenarios.NOW,
                    )
                }
            return base.copy(
                profile = base.profile.copy(axis = axis, goal = goal, targetDistanceMeters = if (axis == Axis.RECORD) 5_000.0 else null),
                runs = runs,
                measurements = measurements,
                stageState =
                    base.stageState!!.copy(
                        axis = axis,
                        maintenanceGoal = goal,
                        challengeGoal = goal,
                        firstStageGoal = goal,
                        belongingWeek = RecordsScenarios.WEEK_START,
                        weeklyCompletedRuns = guides.singleOrNull { it.weekStart == RecordsScenarios.WEEK_START }?.completedRuns ?: 0,
                    ),
                ladderReservations =
                    base.ladderReservations.filter { r -> measurements.any { it.id == r.measurementId } }.map { r ->
                        r.copy(axis = axis, goal = goal, recommendedFirstGoal = goal, selectedFirstGoal = r.selectedFirstGoal?.let { goal })
                    },
                weeklyRunGuides = guides,
            )
        }

        fun build(scenario: RecordsScenario): RecordsGrowthInputs =
            when (scenario) {
                RecordsScenario.DISTANCE_LINE -> {
                    RecordsGrowthInputs(
                        bundle(
                            Axis.DISTANCE,
                            listOf(assessment(axis = Axis.DISTANCE)),
                            listOf(
                                challenge(19, Axis.DISTANCE, 2_400.0, 960_000),
                                challenge(21, Axis.DISTANCE, 2_800.0, 1_120_000),
                                challenge(23, Axis.DISTANCE, 3_000.0, 1_200_000),
                            ),
                        ),
                    )
                }

                RecordsScenario.RECORD_SPLIT -> {
                    // 003·009 소유 저장 필드에 quickstart 수치를 넣는다. 예상·실측 계산기는 호출하지 않는다.
                    val measured =
                        challenge(21, Axis.RECORD, 5_000.0, 1_880_000).let { run ->
                            run.copy(
                                report =
                                    run.report!!.copy(
                                        targetDistanceMeasurement =
                                            TargetDistanceMeasurement(
                                                run.id,
                                                5_000.0,
                                                1_880_000,
                                                run.endedAt!!,
                                                run.endedAt!!,
                                                "fixture-009",
                                            ),
                                    ),
                            )
                        }
                    RecordsGrowthInputs(
                        bundle(
                            Axis.RECORD,
                            listOf(assessment(axis = Axis.RECORD, distance = 3_000.0, sustained = 1_158_000, estimated = 1_930_000)),
                            listOf(
                                measured,
                                challenge(23, Axis.RECORD, 4_000.0, 1_600_000, passed = false),
                            ),
                        ),
                    )
                }

                RecordsScenario.RECORD_CALCULATING -> {
                    val pending =
                        challenge(
                            23,
                            Axis.RECORD,
                            5_000.0,
                            1_880_000,
                        ).copy(mode = RunMode.WATCH, phonePosition = null, report = null, judgement = Judgement.initial())
                    RecordsGrowthInputs(
                        bundle(
                            Axis.RECORD,
                            listOf(assessment(axis = Axis.RECORD, distance = 3_000.0, sustained = 1_158_000, estimated = 1_930_000)),
                            listOf(pending),
                        ),
                    )
                }

                RecordsScenario.DURATION_SPLIT -> {
                    val run = challenge(23, Axis.DURATION, 2_000.0, 1_200_000, passed = false)
                    val endedAt = run.startedAt.plusMillis(1_500_000)
                    val paused =
                        run.copy(
                            tracking =
                                run.tracking.copy(
                                    endedAt = endedAt,
                                    elapsedMs = 1_500_000,
                                    maxContinuousMovingMs = 600_000,
                                    durationGoalAchieved = false,
                                    pauses =
                                        listOf(
                                            Pause(run.startedAt.plusMillis(600_000), run.startedAt.plusMillis(900_000), PauseKind.MANUAL),
                                        ),
                                ),
                            judgement = run.judgement.copy(finalizedAt = endedAt),
                        )
                    RecordsGrowthInputs(bundle(Axis.DURATION, listOf(assessment()), listOf(paused)))
                }

                RecordsScenario.CONFIG_SPLIT -> {
                    val first = assessment(configuration = AssessmentConfiguration.WALK_RUN)
                    val raw = assessment(21, sustained = 720_000, type = MeasurementType.REASSESSMENT)
                    val second = raw.first to raw.second.copy(id = base.measurements.last().id)
                    val goal = goal(Axis.DURATION)
                    val shift = Duration.ofDays(7)
                    val selectedAt = second.second.measuredAt.plusSeconds(600)
                    val appliedAt = at(23)
                    val stageRuns =
                        base.runs.filter { it.kind.isStageRun }.map { run ->
                            val startedAt = run.startedAt.plus(shift)
                            val date = RunCalendar.localDateOf(startedAt, run.start.zoneId)
                            // 001의 전후 기록 값은 유지하고 달력·표본 시각만 같은 간격으로 옮긴다.
                            run.copy(
                                startedAt = startedAt,
                                start =
                                    run.start.copy(
                                        axis = Axis.DURATION,
                                        localDate = date,
                                        belongingWeek = RunCalendar.belongingWeekOf(date),
                                    ),
                                goalSnapshot = run.goalSnapshot.copy(goal = goal),
                                checkIn = run.checkIn?.let { it.copy(recordedAt = it.recordedAt.plus(shift)) },
                                tracking =
                                    run.tracking.copy(
                                        endedAt = run.endedAt?.plus(shift),
                                        goalCompletedAt = run.tracking.goalCompletedAt?.plus(shift),
                                        routePoints = run.tracking.routePoints.map { it.copy(at = it.at.plus(shift)) },
                                        cadenceSamples = run.tracking.cadenceSamples.map { it.copy(at = it.at.plus(shift)) },
                                        weather = run.tracking.weather.map { it.copy(at = it.at.plus(shift)) },
                                    ),
                                report =
                                    run.report?.let { report ->
                                        report.copy(calories = report.calories?.let { it.copy(calculatedAt = it.calculatedAt.plus(shift)) })
                                    },
                                judgement = run.judgement.copy(finalizedAt = run.judgement.finalizedAt?.plus(shift)),
                            )
                        }
                    val generated = bundle(Axis.DURATION, listOf(first, second), stageRuns)
                    RecordsGrowthInputs(
                        generated.copy(
                            stageState = generated.stageState!!.copy(assessmentId = second.second.id, reachedAt = appliedAt),
                            ladderReservations =
                                generated.ladderReservations.map { reservation ->
                                    val isReplacement = reservation.measurementId == second.second.id
                                    val selection = if (isReplacement) selectedAt else first.second.measuredAt.plusSeconds(600)
                                    val application = if (isReplacement) appliedAt else selection
                                    reservation.copy(
                                        selectedAt = selection,
                                        appliedAt = application,
                                        appliedWeek =
                                            RunCalendar.belongingWeekOf(
                                                RunCalendar.localDateOf(application, RecordsScenarios.ZONE),
                                            ),
                                    )
                                },
                            ladderReplacements =
                                base.ladderReplacements.map {
                                    it.copy(
                                        referenceRunId = second.first.id,
                                        selectedAt = selectedAt,
                                        appliedAt = appliedAt,
                                        appliedWeek = RecordsScenarios.WEEK_START,
                                        newAxis = Axis.DURATION,
                                        newGoal = goal,
                                    )
                                },
                        ),
                    )
                }

                RecordsScenario.SINGLE_POINT -> {
                    RecordsGrowthInputs(bundle(Axis.DURATION, listOf(assessment())))
                }

                RecordsScenario.MISSING_INFO -> {
                    val inputs = listOf(assessment(), assessment(21, type = MeasurementType.REASSESSMENT))
                    val raw =
                        inputs.mapIndexed { index, (_, m) ->
                            LegacyRecordsMeasurementRow(
                                m.id,
                                m.userId,
                                m.runId,
                                m.type,
                                if (index == 0) null else m.configuration,
                                if (index == 1) null else m.sustainedMs,
                                m.distanceMeters,
                                m.comfortablePaceSecPerKm,
                                m.endReason,
                                m.perceivedExertion,
                                m.valid,
                                m.invalidReason,
                                m.measuredAt,
                                m.axis,
                                m.goal,
                                m.estimatedTargetTimeMs,
                            )
                        }
                    RecordsGrowthInputs(
                        bundle(Axis.DURATION, inputs).copy(measurements = emptyList(), stageState = null, ladderReservations = emptyList()),
                        raw,
                    )
                }

                RecordsScenario.INVALID_REASSESS -> {
                    val invalid = AssessmentFixtures.INVALID_SHORT_TIME.expected
                    RecordsGrowthInputs(
                        bundle(
                            Axis.DURATION,
                            listOf(
                                assessment(),
                                assessment(
                                    21,
                                    distance = invalid.distanceMeters,
                                    sustained = invalid.sustainedMs,
                                    type = MeasurementType.REASSESSMENT,
                                    valid = false,
                                    invalidReason = invalid.invalidReason!!.name,
                                ),
                            ),
                        ),
                    )
                }

                RecordsScenario.KEEP_LADDER -> {
                    val second = assessment(21, sustained = 720_000, type = MeasurementType.REASSESSMENT)
                    val generated = bundle(Axis.DURATION, listOf(assessment(), second))
                    val keep =
                        generated.ladderReservations.first().copy(
                            id = ids.newId(),
                            measurementId = second.second.id,
                            choice = LadderChoice.KEEP,
                            selectedAt = second.first.endedAt!!.plusSeconds(60),
                            boundary = ReservationBoundary.NEXT_STAGE_RUN,
                            status = LadderReservationStatus.KEPT,
                            appliedLadderId = null,
                            startStageNumber = null,
                            appliedAt = null,
                            appliedWeek = null,
                        )
                    RecordsGrowthInputs(generated.copy(ladderReservations = generated.ladderReservations + keep))
                }

                RecordsScenario.AXIS_RESERVED -> {
                    val generated = bundle(Axis.DISTANCE, listOf(assessment(axis = Axis.DISTANCE)))
                    val reservation =
                        GoalChangeReservation.create(
                            ids.newId(),
                            owner,
                            GoalChangeValue.AxisValue(Axis.DISTANCE),
                            GoalChangeValue.AxisValue(Axis.DURATION),
                            at(22),
                            RecordsScenarios.ZONE,
                        )
                    RecordsGrowthInputs(generated.copy(goalChangeReservations = listOf(reservation)))
                }

                else -> {
                    error("성장세 입력이 아닌 시나리오: $scenario")
                }
            }
    }
}
