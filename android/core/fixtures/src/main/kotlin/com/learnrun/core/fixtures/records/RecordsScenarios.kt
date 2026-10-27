package com.learnrun.core.fixtures.records

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.RunCalendar
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.UserId
import com.learnrun.core.domain.model.run.CadenceSample
import com.learnrun.core.domain.model.run.CadenceSource
import com.learnrun.core.domain.model.run.CalorieEstimate
import com.learnrun.core.domain.model.run.Judgement
import com.learnrun.core.domain.model.run.JudgementStatus
import com.learnrun.core.domain.model.run.Pause
import com.learnrun.core.domain.model.run.PauseKind
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.run.Split
import com.learnrun.core.domain.model.run.SyncState
import com.learnrun.core.domain.model.run.Tracking
import com.learnrun.core.domain.model.run.TrackingEndReason
import com.learnrun.core.domain.model.stage.MeasurementType
import com.learnrun.core.domain.port.CompletionOrigin
import com.learnrun.core.domain.port.FeedbackEmptyReason
import com.learnrun.core.domain.port.FeedbackView
import com.learnrun.core.domain.records.DistanceMilestone
import com.learnrun.core.domain.records.HealthConnectWeight
import com.learnrun.core.domain.records.ManualWeightInput
import com.learnrun.core.domain.records.RecordXpEntry
import com.learnrun.core.domain.records.RecordXpReason
import com.learnrun.core.domain.records.RunCadenceSummary
import com.learnrun.core.domain.records.WeightEntryPoint
import com.learnrun.core.domain.records.WeightRecord
import com.learnrun.core.domain.records.WeightRecordSource
import com.learnrun.core.domain.report.card.CardContent
import com.learnrun.core.domain.report.card.CardKind
import com.learnrun.core.domain.report.card.RecordCard
import com.learnrun.core.domain.stage.model.RunSlotKind
import com.learnrun.core.domain.stage.model.WeeklyRunGuide
import com.learnrun.core.fixtures.MutationReplay
import com.learnrun.core.fixtures.SampleBundle
import com.learnrun.core.fixtures.SampleRepositories
import com.learnrun.core.fixtures.SampleRunGenerator
import com.learnrun.core.fixtures.SampleScenario
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.InMemoryRepositories
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

/** Android 조회·입력 검증에 필요한 quickstart §1~6의 원본 입력. 서버 학습 데이터는 만들지 않는다. */
enum class RecordsScenario {
    LIST_ORDER,
    LIST_500,
    DETAIL_EQUALS,
    NO_CADENCE,
    EMPTY_BEFORE_ASSESSMENT,
    NOT_UPLOADED,
    NEW_RESULT,
    PAST_LOWER_STAGE,
    LATE_RPE,
    LATE_FEEDBACK,
    REWARD_HEADER,
    DURATION_CONTINUOUS,
    WINDOW_7D,
    AGG_PACE,
    CADENCE_WEIGHTED,
    SPLIT_AVG,
    WEEK_BARS,
    WEEK_4_OF_3,
    NO_RECENT,
    SUNDAY_WATCH_LATE,
    DUP_RESEND,
    RECOGNIZED_INVARIANT,
    SUMMARY_500,
    DISTANCE_LINE,
    RECORD_SPLIT,
    RECORD_CALCULATING,
    DURATION_SPLIT,
    CONFIG_SPLIT,
    SINGLE_POINT,
    MISSING_INFO,
    INVALID_REASSESS,
    KEEP_LADDER,
    LOWER_STAGE_KEEP,
    LATE_OLD_LADDER,
    AXIS_CHANGED,
    SUM_ALL,
    MILESTONE_ONCE,
    MILESTONE_RESTORE,
    MILESTONE_ORIGIN,
    OTHER_USER,
    ZERO,
    ALBUM_8,
    ALBUM_KIND,
    ALBUM_TODAY,
    ALBUM_17,
    ALBUM_TWO_RUNS,
    ALBUM_EMPTY_MONTH,
    KCAL_WEEK,
    KCAL_MISSING,
    KCAL_FROZEN,
    WEIGHT_MIXED,
    WEIGHT_SAME_DAY,
    WEIGHT_TOO_FAST,
    WEIGHT_INSUFFICIENT,
    WEIGHT_EMPTY,
    WEIGHT_TOGGLE,
    WEIGHT_INPUT_RANGE,
    HC_DUP,
}

data class RecordsFixture(
    val scenario: RecordsScenario,
    val foundation: SampleBundle,
    val otherUser: SampleBundle,
    val weights: List<WeightRecord>,
    val milestones: List<DistanceMilestone>,
    val cards: List<RecordCard>,
    val cadenceSummaries: List<RunCadenceSummary>,
    val feedback: Map<Id, FeedbackView>,
    val rewardSummary: RecordsRewardSummary,
    val xpEntries: Map<Id, List<RecordXpEntry>>,
    val seenRunIds: Set<Id>,
    val completionOrigins: Map<Id, CompletionOrigin>,
    val manualWeightInputs: List<ManualWeightInput>,
    val healthConnectInputs: List<HealthConnectWeight>,
    val legacyMeasurements: List<LegacyRecordsMeasurementRow> = emptyList(),
) {
    /** 여러 계정이 남은 DB의 조회 테스트용. SampleBundle은 계정별로 유지한다. */
    val allRuns: List<RunRecord> get() = foundation.runs + otherUser.runs

    /** 001과 011 소유 표의 seed 경계를 분리한다. 다른 사용자는 별도 계정 저장소에 넣는다. */
    suspend fun seedInto(
        repositories: SampleRepositories,
        records: RecordsSeedWriter,
    ): DomainResult<Unit> {
        val result = foundation.seedInto(repositories)
        if (result is DomainResult.Failure) return result
        return records.put(this)
    }

    suspend fun dependencies(): FakeRecordsDependencies {
        val repositories =
            InMemoryRepositories(
                foundation.owner,
                RecordsScenarios.clock(),
                SeededIdGenerator(foundation.seed),
                foundation.consentVersions,
            )
        val result = foundation.seedInto(repositories.asSampleRepositories())
        check(result is DomainResult.Success) { "${scenario.name}: $result" }
        return FakeRecordsDependencies(this, repositories.run)
    }
}

/** Room debug seed 등이 구현할 입력 통로. 검증할 사용자·원본 값을 그대로 받는다. */
fun interface RecordsSeedWriter {
    suspend fun put(fixture: RecordsFixture): DomainResult<Unit>
}

object RecordsScenarios {
    const val SEED = 11_008L
    val NOW: Instant = Instant.parse("2026-10-23T12:00:00Z")
    val ZONE: ZoneId = ZoneId.of("Asia/Seoul")
    val OWNER = Id(UUID.fromString("00000000-0000-4000-8000-000000000011"))
    val OTHER_OWNER = Id(UUID.fromString("00000000-0000-4000-8000-000000000012"))
    val WEEK_START: LocalDate = LocalDate.of(2026, 10, 19)

    fun clock(): FixedClock = FixedClock(NOW, ZONE)

    fun generate(
        scenario: RecordsScenario,
        seed: Long = SEED,
        owner: UserId = OWNER,
    ): RecordsFixture = Builder(scenario, seed, owner).build()

    private class Builder(
        val scenario: RecordsScenario,
        val seed: Long,
        val owner: UserId,
    ) {
        private val ids = SeededIdGenerator(seed xor owner.value.leastSignificantBits)

        // 001의 공개 generator API와 원본 snapshot·동의·판정 모델을 재사용한다.
        private val base = SampleRunGenerator.generate(SampleScenario.CHALLENGE_PASS, seed, clock(), owner)
        private val template = base.runs.last { it.kind == RunKind.CHALLENGE }
        private val weights = mutableListOf<WeightRecord>()
        private val weeklyAssessment by lazy {
            val source = base.runs.first { it.kind == RunKind.ASSESSMENT }
            val raw = run(22, distance = 2_000.0, moving = 600_000)
            val run =
                raw.copy(
                    kind = RunKind.ASSESSMENT,
                    goalSnapshot = source.goalSnapshot,
                    start = raw.start.copy(ladderId = null, currentStageNumber = null, selectedStageNumber = null),
                    tracking = raw.tracking.copy(completed = null),
                    report = raw.report!!.copy(passed = null),
                    judgement = Judgement(JudgementStatus.NOT_APPLICABLE, raw.endedAt, false, false),
                )
            val measurement =
                base.measurements.first().copy(
                    id = ids.newId(),
                    runId = run.id,
                    type = MeasurementType.REASSESSMENT,
                    distanceMeters = 2_000.0,
                    sustainedMs = 600_000,
                    measuredAt = run.endedAt!!,
                )
            run to measurement
        }

        private fun at(
            day: Int,
            hour: Int = 7,
            month: Int = 10,
        ): Instant =
            LocalDate
                .of(2026, month, day)
                .atTime(hour, 0)
                .atZone(ZONE)
                .toInstant()

        /** 수치는 quickstart의 저장값이다. MET·통과·보상 계산기를 호출하지 않는다. */
        private fun run(
            day: Int = 23,
            distance: Double = 3_000.0,
            moving: Long = 1_200_000,
            kind: RunKind = RunKind.MAINTENANCE,
            cadence: Double? = 170.0,
            kcal: Double? = 250.0,
            hour: Int = 7,
            month: Int = 10,
        ): RunRecord {
            val id = ids.newId()
            val started = at(day, hour, month)
            val pace = moving.toDouble() / distance
            val splits =
                (0 until (distance / 1_000).toInt()).map { Split(it, 1_000.0, (pace * 1_000).toLong(), pace) } +
                    (distance % 1_000)
                        .takeIf { it > 0 }
                        ?.let {
                            listOf(
                                Split((distance / 1_000).toInt(), it, (pace * it).toLong(), pace),
                            )
                        }.orEmpty()
            val start =
                template.start.copy(
                    runId = id,
                    axis = Axis.DISTANCE,
                    targetDistanceMeters = null,
                    currentStageNumber = 6,
                    selectedStageNumber = if (kind == RunKind.CHALLENGE) 6 else 5,
                    challengeStageNumber = if (kind == RunKind.CHALLENGE) 7 else null,
                    challengeGoal = if (kind == RunKind.CHALLENGE) Goal(Axis.DISTANCE, distanceMeters = distance) else null,
                    localDate = LocalDate.of(2026, month, day),
                    belongingWeek = RunCalendar.belongingWeekOf(LocalDate.of(2026, month, day)),
                )
            val tracking =
                Tracking.empty().copy(
                    endedAt = started.plusMillis(moving),
                    elapsedMs = moving,
                    movingMs = moving,
                    distanceMeters = distance,
                    averagePaceSecPerKm = pace,
                    splits = splits,
                    stepCount = 5_400,
                    cadenceSamples =
                        cadence
                            ?.let { spm ->
                                (0L..moving step 10_000L).mapIndexed {
                                    i,
                                    ms,
                                    ->
                                    CadenceSample(i, started.plusMillis(ms), spm, CadenceSource.PHONE)
                                }
                            }.orEmpty(),
                    cadenceValid = cadence != null,
                    completed = true,
                    trackingEndReason = TrackingEndReason.USER,
                )
            return template.copy(
                id = id,
                kind = kind,
                startedAt = started,
                start = start,
                checkIn = null,
                goalSnapshot =
                    template.goalSnapshot.copy(
                        goal = Goal(Axis.DISTANCE, distanceMeters = distance),
                        stageNumber =
                            if (kind ==
                                RunKind.CHALLENGE
                            ) {
                                7
                            } else {
                                5
                            },
                    ),
                tracking = tracking,
                supplementedGroups = emptySet(),
                syncState = SyncState.SYNCED,
                report =
                    template.report!!.copy(
                        perceivedExertion = 3,
                        inRangeTimeRatio = if (kind == RunKind.INTERVAL) null else 0.82,
                        calories =
                            kcal?.let {
                                CalorieEstimate(
                                    id,
                                    start.weightKg,
                                    start.weightSource,
                                    moving,
                                    pace,
                                    "fixture-011",
                                    it,
                                    tracking.endedAt!!,
                                )
                            },
                        targetDistanceMeasurement = null,
                        elevationProfile = null,
                        gapSource = null,
                    ),
                judgement = Judgement(JudgementStatus.PASSED, tracking.endedAt, kind == RunKind.CHALLENGE, true),
            )
        }

        fun build(): RecordsFixture {
            val growth = RecordsGrowthScenarios.generateOrNull(scenario, seed, owner)
            var runs =
                growth?.foundation?.runs ?: when (scenario) {
                    RecordsScenario.EMPTY_BEFORE_ASSESSMENT,
                    RecordsScenario.ZERO,
                    RecordsScenario.WEIGHT_EMPTY,
                    RecordsScenario.ALBUM_EMPTY_MONTH,
                    -> {
                        emptyList()
                    }

                    RecordsScenario.LIST_ORDER -> {
                        listOf(15, 17, 19, 21, 23).map { run(it) }
                    }

                    RecordsScenario.LIST_500, RecordsScenario.SUMMARY_500 -> {
                        (0 until 500).map { i -> run(23 - i % 20, hour = i % 6 + 6) }
                    }

                    RecordsScenario.AGG_PACE -> {
                        listOf(run(distance = 1_000.0, moving = 360_000), run(distance = 5_000.0, moving = 2_400_000))
                    }

                    RecordsScenario.CADENCE_WEIGHTED -> {
                        listOf(
                            run(moving = 600_000, cadence = 160.0),
                            run(moving = 1_200_000, cadence = 180.0),
                            run(moving = 600_000, cadence = null),
                        )
                    }

                    RecordsScenario.SPLIT_AVG -> {
                        listOf(run(distance = 3_000.0), run(distance = 1_400.0))
                    }

                    RecordsScenario.WINDOW_7D -> {
                        listOf(16, 18, 20, 22).map { run(it) }
                    }

                    RecordsScenario.WEEK_BARS -> {
                        listOf(19, 21, 23).map { run(it) }
                    }

                    RecordsScenario.NO_RECENT -> {
                        listOf(run(15))
                    }

                    RecordsScenario.WEEK_4_OF_3, RecordsScenario.RECOGNIZED_INVARIANT, RecordsScenario.REWARD_HEADER -> {
                        listOf(run(19), run(20, kind = RunKind.CHALLENGE), run(21, kind = RunKind.INTERVAL), run(23)) +
                            base.runs.first { it.kind == RunKind.ASSESSMENT } + weeklyAssessment.first
                    }

                    RecordsScenario.ALBUM_8 -> {
                        (16..23).map { run(it) }
                    }

                    RecordsScenario.ALBUM_17 -> {
                        (7..23).map { run(it) } + run(21, hour = 19) + run(30, month = 9)
                    }

                    RecordsScenario.ALBUM_TWO_RUNS -> {
                        listOf(run(21), run(21, hour = 19))
                    }

                    RecordsScenario.ALBUM_KIND, RecordsScenario.LATE_FEEDBACK -> {
                        listOf(run(21), run(22), run(23))
                    }

                    RecordsScenario.SUNDAY_WATCH_LATE -> {
                        listOf(run(18, hour = 23).let { it.copy(mode = RunMode.WATCH) })
                    }

                    RecordsScenario.DUP_RESEND -> {
                        listOf(run(), run())
                    }

                    RecordsScenario.SUM_ALL -> {
                        listOf(run(distance = 10_000.0), assessment(5_000.0))
                    }

                    RecordsScenario.MILESTONE_ONCE, RecordsScenario.MILESTONE_ORIGIN, RecordsScenario.MILESTONE_RESTORE -> {
                        listOf(run(21, distance = 40_000.0), run(distance = 3_000.0))
                    }

                    RecordsScenario.OTHER_USER -> {
                        listOf(run(distance = 10_000.0))
                    }

                    RecordsScenario.KCAL_WEEK, RecordsScenario.KCAL_FROZEN -> {
                        listOf(run(19, kcal = 250.0), run(21, kcal = 300.0), run(23, kcal = 280.0))
                    }

                    RecordsScenario.KCAL_MISSING -> {
                        listOf(run(19, kcal = 250.0), run(21, kcal = 300.0), run(23, kcal = 280.0), run(kcal = null))
                    }

                    RecordsScenario.DETAIL_EQUALS -> {
                        listOf(run(distance = 5_000.0, moving = 1_800_000, kcal = 320.0))
                    }

                    RecordsScenario.NO_CADENCE -> {
                        listOf(run(cadence = null))
                    }

                    RecordsScenario.LATE_RPE -> {
                        listOf(run(kind = RunKind.CHALLENGE).let { it.copy(report = it.report!!.copy(perceivedExertion = null)) })
                    }

                    RecordsScenario.PAST_LOWER_STAGE -> {
                        listOf(run(), base.runs.first { it.kind == RunKind.ASSESSMENT })
                    }

                    RecordsScenario.DURATION_CONTINUOUS -> {
                        listOf(durationRun())
                    }

                    else -> {
                        listOf(run())
                    }
                }
            if (scenario == RecordsScenario.NOT_UPLOADED) runs = runs.map { it.copy(syncState = SyncState.PENDING) }
            val measurements =
                base.measurements.filter { m -> runs.any { it.id == m.runId } }.map { m ->
                    if (scenario == RecordsScenario.SUM_ALL) m.copy(distanceMeters = 5_000.0) else m
                } +
                    if (scenario in
                        setOf(RecordsScenario.WEEK_4_OF_3, RecordsScenario.RECOGNIZED_INVARIANT, RecordsScenario.REWARD_HEADER)
                    ) {
                        listOf(weeklyAssessment.second)
                    } else {
                        emptyList()
                    }
            val guides =
                runs.filter { it.judgement.stageRunRecognized == true }.groupBy { it.start.belongingWeek }.map { (week, recognized) ->
                    WeeklyRunGuide(
                        owner,
                        week,
                        ZONE,
                        3,
                        Axis.DISTANCE,
                        listOf(RunSlotKind.MAINTENANCE, RunSlotKind.MAINTENANCE, RunSlotKind.CHALLENGE),
                        recognized.map { it.id }.toSet(),
                        null,
                        week.atStartOfDay(ZONE).toInstant(),
                        0,
                        NOW,
                    )
                }
            val foundation =
                growth?.foundation ?: base.copy(
                    runs = runs.sortedBy { it.startedAt },
                    measurements = measurements,
                    stageState =
                        if (measurements.isEmpty()) {
                            null
                        } else {
                            base.stageState!!.copy(
                                belongingWeek = WEEK_START,
                                currentStageNumber = 8,
                                weeklyCompletedRuns = guides.singleOrNull { it.weekStart == WEEK_START }?.completedRuns ?: 0,
                            )
                        },
                    ladderReservations = base.ladderReservations.filter { r -> measurements.any { it.id == r.measurementId } },
                    weeklyRunGuides = guides,
                    mutationReplays =
                        if (scenario ==
                            RecordsScenario.DUP_RESEND
                        ) {
                            runs.first().let { listOf(MutationReplay(ids.newId(), it, true)) }
                        } else {
                            emptyList()
                        },
                )
            weightInputs()
            val cards = cards(runs)
            val milestoneRun = runs.lastOrNull()
            val milestones =
                if (scenario in setOf(RecordsScenario.MILESTONE_ONCE, RecordsScenario.MILESTONE_ORIGIN) &&
                    milestoneRun != null
                ) {
                    listOf(
                        DistanceMilestone(
                            ids.newId(),
                            owner,
                            "FULL_MARATHON",
                            "draft-2026-10-19",
                            milestoneRun.id,
                            40_000.0,
                            43_000.0,
                            NOW,
                            null,
                            null,
                            null,
                            null,
                            SyncState.PENDING,
                        ),
                    )
                } else {
                    emptyList()
                }
            val other =
                SampleRunGenerator.generate(
                    SampleScenario.MAINTENANCE,
                    seed,
                    clock(),
                    if (owner ==
                        OTHER_OWNER
                    ) {
                        OWNER
                    } else {
                        OTHER_OWNER
                    },
                )
            val feedback =
                runs
                    .mapIndexed { index, r ->
                        r.id to
                            when {
                                scenario != RecordsScenario.LATE_FEEDBACK || index == 0 -> {
                                    FeedbackView.Ready(
                                        listOf("저장된 피드백이에요"),
                                        false,
                                        NOW,
                                        false,
                                    )
                                }

                                index == 1 -> {
                                    FeedbackView.Empty(FeedbackEmptyReason.HIDDEN)
                                }

                                else -> {
                                    FeedbackView.Empty(FeedbackEmptyReason.FAILED)
                                }
                            }
                    }.toMap()
            val origin =
                when (scenario) {
                    RecordsScenario.MILESTONE_RESTORE -> CompletionOrigin.SYNC_RESTORE
                    RecordsScenario.NEW_RESULT, RecordsScenario.SUNDAY_WATCH_LATE -> CompletionOrigin.WATCH_TRANSFER
                    else -> CompletionOrigin.LOCAL_FINISH
                }
            return RecordsFixture(
                scenario,
                foundation,
                other,
                weights.toList(),
                milestones,
                cards,
                runs.mapNotNull { r ->
                    r.tracking.cadenceSamples
                        .firstOrNull()
                        ?.let { RunCadenceSummary(r.id, it.spm, r.tracking.movingMs, 1) }
                },
                feedback,
                RecordsRewardSummary(1_240, 3, 5),
                runs.associate {
                    it.id to
                        when (it.kind) {
                            RunKind.ASSESSMENT -> {
                                listOf(RecordXpEntry(RecordXpReason.ASSESSMENT_COMPLETE, 20))
                            }

                            RunKind.MAINTENANCE -> {
                                listOf(RecordXpEntry(RecordXpReason.MAINTENANCE_COMPLETE, 20))
                            }

                            RunKind.INTERVAL -> {
                                listOf(RecordXpEntry(RecordXpReason.INTERVAL_COMPLETE, 20))
                            }

                            RunKind.CHALLENGE -> {
                                listOf(RecordXpEntry(RecordXpReason.CHALLENGE_COMPLETE, 20)) +
                                    if (it.judgement.promotionApplied) {
                                        listOf(RecordXpEntry(RecordXpReason.CHALLENGE_PASS_BONUS, 10))
                                    } else {
                                        emptyList()
                                    }
                            }
                        }
                },
                if (origin == CompletionOrigin.SYNC_RESTORE) {
                    runs
                        .map {
                            it.id
                        }.toSet()
                } else {
                    emptySet()
                },
                runs.associate { it.id to origin },
                if (scenario ==
                    RecordsScenario.WEIGHT_INPUT_RANGE
                ) {
                    listOf(29.9, 200.1, 70.25, 70.2).map { ManualWeightInput(at(22), ZONE, it) }
                } else {
                    emptyList()
                },
                if (scenario ==
                    RecordsScenario.HC_DUP
                ) {
                    List(2) { HealthConnectWeight("hc-011-same", at(22), ZONE.rules.getOffset(at(22)), 70.1) }
                } else {
                    emptyList()
                },
                growth?.legacyMeasurements.orEmpty(),
            )
        }

        private fun assessment(distance: Double): RunRecord =
            base.runs
                .first {
                    it.kind == RunKind.ASSESSMENT
                }.let { it.copy(tracking = it.tracking.copy(distanceMeters = distance)) }

        private fun durationRun(): RunRecord {
            val r = run(distance = 2_000.0, moving = 1_200_000)
            val goal = Goal(Axis.DURATION, durationMs = 1_200_000)
            return r.copy(
                start = r.start.copy(axis = Axis.DURATION),
                goalSnapshot = r.goalSnapshot.copy(goal = goal),
                tracking =
                    r.tracking.copy(
                        endedAt = r.startedAt.plusMillis(1_500_000),
                        elapsedMs = 1_500_000,
                        maxContinuousMovingMs = 600_000,
                        durationGoalAchieved = false,
                        completed = false,
                        pauses = listOf(Pause(r.startedAt.plusMillis(600_000), r.startedAt.plusMillis(900_000), PauseKind.MANUAL)),
                        cadenceSamples = emptyList(),
                        cadenceValid = false,
                    ),
                report = r.report!!.copy(passed = false),
                judgement = Judgement(JudgementStatus.FAILED, r.startedAt.plusMillis(1_500_000), false, false),
            )
        }

        private fun cards(runs: List<RunRecord>): List<RecordCard> =
            runs.flatMapIndexed { index, r ->
                val kinds =
                    if (index == 0) {
                        listOf(CardKind.PHOTO, CardKind.AUTO)
                    } else if (index == 2) {
                        emptyList()
                    } else {
                        listOf(CardKind.AUTO)
                    }
                kinds.map { kind ->
                    val id = ids.newId()
                    RecordCard(
                        id,
                        r.id,
                        owner,
                        kind,
                        CardContent(
                            r.start.selectedStageNumber,
                            r.tracking.elapsedMs,
                            r.report?.inRangeTimeRatio?.let {
                                (
                                    it *
                                        100
                                ).toInt()
                            },
                            null,
                        ),
                        "cards/$id.png",
                        NOW,
                        null,
                    )
                }
            }

        private fun weight(
            day: Int,
            hour: Int,
            kg: Double,
            source: WeightRecordSource,
        ) {
            val id = ids.newId()
            weights +=
                WeightRecord(
                    id,
                    owner,
                    at(day, hour),
                    ZONE,
                    LocalDate.of(2026, 10, day),
                    kg,
                    source,
                    if (source == WeightRecordSource.MANUAL) WeightEntryPoint.RECORDS else WeightEntryPoint.HEALTH_CONNECT,
                    if (source == WeightRecordSource.HEALTH_CONNECT) "hc-$id" else null,
                    NOW,
                    null,
                    null,
                    null,
                    SyncState.PENDING,
                )
        }

        private fun weightInputs() {
            when (scenario) {
                RecordsScenario.WEIGHT_EMPTY -> {
                    Unit
                }

                RecordsScenario.WEIGHT_SAME_DAY -> {
                    weight(22, 8, 70.5, WeightRecordSource.MANUAL)
                    weight(22, 21, 70.1, WeightRecordSource.HEALTH_CONNECT)
                }

                RecordsScenario.WEIGHT_INSUFFICIENT -> {
                    weight(22, 8, 70.5, WeightRecordSource.MANUAL)
                }

                else -> {
                    weight(15, 8, 72.0, WeightRecordSource.MANUAL)
                    weight(18, 8, 72.0, WeightRecordSource.HEALTH_CONNECT)
                    weight(20, 8, 71.0, WeightRecordSource.MANUAL)
                    weight(22, 8, 70.5, WeightRecordSource.MANUAL)
                    weight(22, 21, 70.1, WeightRecordSource.HEALTH_CONNECT)
                }
            }
        }
    }
}
