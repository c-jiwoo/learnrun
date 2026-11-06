package com.learnrun.core.fixtures.stage

import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.run.Judgement
import com.learnrun.core.domain.model.run.RecommendationKind
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.stage.Journey
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.model.stage.LadderChoice
import com.learnrun.core.domain.model.stage.LadderReplacementHistory
import com.learnrun.core.domain.model.stage.LadderReplacementReason
import com.learnrun.core.domain.model.stage.MeasurementType
import com.learnrun.core.domain.model.stage.ReservationBoundary
import com.learnrun.core.domain.model.stage.StageState
import com.learnrun.core.domain.stage.DefaultJourneyRules
import com.learnrun.core.domain.stage.JudgementRule
import com.learnrun.core.domain.stage.LadderCalculator
import com.learnrun.core.domain.stage.ProfileStageTarget
import com.learnrun.core.domain.stage.ResultLevelRule
import com.learnrun.core.domain.stage.SelectionPolicy
import com.learnrun.core.domain.stage.StageRuleEngineImpl
import com.learnrun.core.domain.stage.WeekCalendar
import com.learnrun.core.domain.stage.WeeklyPlanner
import com.learnrun.core.domain.stage.model.AppliedProfileGoal
import com.learnrun.core.domain.stage.model.JudgementContext
import com.learnrun.core.domain.stage.model.LadderBasis
import com.learnrun.core.domain.stage.model.LadderSource
import com.learnrun.core.domain.stage.model.ReplacementPreparationContext
import com.learnrun.core.domain.stage.model.RunSelection
import com.learnrun.core.domain.stage.model.RunSlotKind
import com.learnrun.core.domain.stage.model.StageLadder
import com.learnrun.core.domain.stage.model.StageSelection
import com.learnrun.core.domain.stage.model.WeeklyPreparationContext
import com.learnrun.core.domain.stage.model.WeeklyRunGuide
import com.learnrun.core.fixtures.JourneySpec
import com.learnrun.core.fixtures.SampleBundle
import com.learnrun.core.fixtures.SampleFactory
import com.learnrun.core.fixtures.StageSetup
import com.learnrun.core.fixtures.TrackSpec
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.stageBundle
import com.learnrun.core.fixtures.tracking.FakeRunEngine
import com.learnrun.core.fixtures.tracking.ReplayClock
import java.time.Instant
import java.time.LocalDate

/** 004 샘플 등록 지점. 기존 측정·동의 표본에 실제 사다리 규칙과 주간 안내를 더한다. */
internal object StageSampleScenarios {
    /** 프로필에 바로 저장한 거리 목표를 조회 시 반영한다. 주간 안내와 이전 기록은 교체 입력으로만 쓴다. */
    fun goalChangeImmediate(f: SampleFactory): SampleBundle {
        // 목표 변경 여정(FR-042)은 아직 stage-1.0.0 교체 규칙으로 만든다. 여정 전환이 들어오면 여정 표본으로 바꾼다.
        val saved = legacySetup(f)
        val old =
            saved.ladder.copy(
                basisRunId = saved.setup.assessment.run.id,
                appliedProfileGoal = AppliedProfileGoal.from(saved.setup.profile.axis!!, saved.setup.profile.goal),
            )
        val maintenance = completedRun(f, saved, RunKind.MAINTENANCE, f.now.minusSeconds(7_200))
        val draft = completedRun(f, saved, RunKind.CHALLENGE, f.now.minusSeconds(3_600))
        // 정수 속도 구간으로 22분·3100m를 재현한다. 사다리 첫 목표는 이 기록에서 교체 규칙이 계산한다.
        val engine = FakeRunEngine(draft.start, draft.kind, clock = ReplayClock(draft.startedAt, f.zone))
        engine.begin()
        engine.speedMps = 2.5
        engine.advanceSeconds(920)
        engine.speedMps = 2.0
        engine.advanceSeconds(400)
        val measured = engine.finish().tracking
        val goalMs = requireNotNull(draft.start.challengeGoal?.durationMs)
        val tracking =
            measured.copy(
                averagePaceSecPerKm = measured.movingMs / measured.distanceMeters,
                maxContinuousMovingMs = measured.movingMs,
                durationGoalAchieved = measured.movingMs >= goalMs,
                goalCompletedAt = draft.startedAt.plusMillis(goalMs),
                completed = measured.movingMs >= goalMs,
            )
        val challenge =
            draft.copy(
                tracking = tracking,
                report =
                    requireNotNull(draft.report).copy(
                        calories =
                            draft.report?.calories?.copy(
                                movingMs = tracking.movingMs,
                                paceSecPerKm = tracking.averagePaceSecPerKm,
                                caloriesKcal = draft.start.weightKg * tracking.distanceMeters / 1_000,
                                calculatedAt = requireNotNull(tracking.endedAt).plusSeconds(5),
                            ),
                    ),
            )
        val judged = judge(f, saved, listOf(maintenance, challenge))
        val profile = saved.setup.profile.copy(axis = Axis.DISTANCE, goal = f.profileGoal(Axis.DISTANCE), targetDistanceMeters = null)
        val currentWeek = WeekCalendar.weekOf(f.now, f.zone)
        val beforeGuide = judged.guides.single { it.weekStart == currentWeek }
        val decision =
            StageRuleEngineImpl().prepare(
                judged.state,
                listOf(saved.setup.reservation),
                FixedClock(f.now, f.zone),
                WeeklyPreparationContext(
                    weeklyFrequency = requireNotNull(profile.weeklyFrequency),
                    guide = beforeGuide,
                    replacement =
                        ReplacementPreparationContext(
                            profile = profile,
                            ladder = old,
                            goalChanges = emptyList(),
                            runs = listOf(saved.setup.assessment.run) + judged.runs,
                            measurements = listOf(saved.setup.assessment.measurement),
                            applyReassessment = false,
                        ),
                ),
            )
        check(decision.replacementFailure == null) { "Goal change sample failed: ${decision.replacementFailure}" }
        val ladder = requireNotNull(decision.newLadder)
        val history = requireNotNull(decision.replacement)
        return f
            .stageBundle(
                setup = saved.setup,
                stageRuns = judged.runs,
                state = requireNotNull(decision.stageState),
                reservations = decision.reservations,
                replacements = listOf(history),
                profile = profile,
            ).copy(stageLadders = listOf(old, ladder), weeklyRunGuides = judged.guides)
    }

    fun lowerSelection(f: SampleFactory): SampleBundle {
        val saved = savedSetup(f, currentStage = 6)
        val run =
            completedRun(
                f,
                saved,
                RunKind.MAINTENANCE,
                f.now.minusSeconds(3_600),
                stage = StageSelection.Lower(5),
            )
        val judged = judge(f, saved, listOf(run))
        return bundle(f, saved, judged.runs, state = judged.state, weeklyGuides = judged.guides)
    }

    fun secondRunChallengePass(f: SampleFactory): SampleBundle {
        val saved = savedSetup(f)
        val maintenance = completedRun(f, saved, RunKind.MAINTENANCE, f.now.minusSeconds(7_200))
        val challenge = completedRun(f, saved, RunKind.CHALLENGE, f.now.minusSeconds(3_600))
        val judged = judge(f, saved, listOf(maintenance, challenge))
        return bundle(
            f,
            saved,
            judged.runs,
            state = judged.state,
            weeklyGuides = judged.guides,
        )
    }

    /** 10km 줄이기 여정(4km/26분 측정 → 1단계 75:59) 5단계에서 도전을 마쳤고 report가 아직 없다(판정 중). */
    fun reducePending(f: SampleFactory): SampleBundle {
        val saved = savedSetup(f, profileGoal = Goal(Axis.DISTANCE, distanceMeters = 10_000.0), measured = 4_000.0 to 1_560_000L)
        // 10km를 70분 넘게 달리므로 지금보다 충분히 앞에 시작한다.
        val run = completedRun(f, saved, RunKind.CHALLENGE, f.now.minusSeconds(14_400)).copy(report = null)
        return bundle(f, saved, listOf(run))
    }

    /**
     * 최종 목표 없는 30분 늘리기 여정(1단계 3.97km, 2단계 4.10km) 1단계에서 2단계에 도전해 쉬지 않고 30분을 채웠지만
     * 고정 시간 안 거리 4.05km로 목표에 못 미쳤다(US2-11). 완료로 인정하고 실패로 판정하며 판정 중이 아니다(FR-037).
     */
    fun extendCompleteNotPassed(f: SampleFactory): SampleBundle =
        fixedTimeChallenge(f, fixedTimeDistanceMeters = 4_050.0, inRangeTimeRatio = 0.75)

    /**
     * 최종 목표 없는 30분 늘리기 여정 1단계에서 2단계(4.10km)에 도전해 고정 시간 안 거리 4.25km로 통과했다(US2-12).
     * 현재 2단계가 되고 결과 수준 안내는 "3단계(4.22km)도 깰 수 있어요"다(FR-038).
     */
    fun resultLevelHigher(f: SampleFactory): SampleBundle = fixedTimeChallenge(f, fixedTimeDistanceMeters = 4_250.0, inRangeTimeRatio = 0.8)

    private fun fixedTimeChallenge(
        f: SampleFactory,
        fixedTimeDistanceMeters: Double,
        inRangeTimeRatio: Double,
    ): SampleBundle {
        val fixedMs = 30L * 60_000
        val saved = savedSetup(f, profileGoal = Goal(Axis.DURATION, durationMs = fixedMs), currentStage = 1)
        // 고정 시간 안 거리가 목표 값 근처가 되는 페이스로 달리고, 표본 궤적의 km별 흔들림은 측정값에서 지운다.
        val pace = fixedMs / fixedTimeDistanceMeters
        val draft = completedRun(f, saved, RunKind.CHALLENGE, f.now.minusSeconds(3_600), paceSecPerKm = pace)
        val report = requireNotNull(draft.report)
        val measurement = requireNotNull(report.fixedTimeDistanceMeasurement)
        val goalDistance = requireNotNull(draft.goalSnapshot.goal?.distanceMeters)
        val passed = fixedTimeDistanceMeters >= goalDistance
        val run =
            draft.copy(
                report =
                    report.copy(
                        passed = passed,
                        inRangeTimeRatio = inRangeTimeRatio,
                        fixedTimeDistanceMeasurement = measurement.copy(distanceMeters = fixedTimeDistanceMeters),
                    ),
            )
        val judged = judge(f, saved, listOf(run))
        val judgedRun = judged.runs.single()
        // 009가 report를 확정할 때 붙이는 결과 수준 안내를 판정 뒤 상태로 계산해 둔다.
        val guidance = ResultLevelRule().evaluate(saved.ladder, judged.state, judgedRun, paceCriteriaMet = inRangeTimeRatio >= 0.7)
        val withGuidance =
            guidance.toLevelGuidance()?.let { level ->
                val judgedReport = requireNotNull(judgedRun.report)
                val recommendation = requireNotNull(judgedReport.recommendation)
                judgedRun.copy(
                    report =
                        judgedReport.copy(
                            // levelGuidance는 CHALLENGE 추천에만 붙는다(001 Recommendation 검증).
                            recommendation = recommendation.copy(kind = RecommendationKind.CHALLENGE, levelGuidance = level),
                        ),
                )
            } ?: judgedRun
        return bundle(f, saved, listOf(withGuidance), state = judged.state, weeklyGuides = judged.guides)
    }

    /**
     * [streakWeeks]가 0보다 크면 그만큼 앞선 주마다 이전 사다리로 인정 run 3개를 더한다(012 quickstart 14, 사다리 교체 주가 낀 연속 기록).
     */
    fun lateOldLadderPass(
        f: SampleFactory,
        streakWeeks: Int = 0,
    ): SampleBundle {
        // 재측정 새 여정(FR-041) 전까지 이전 사다리 교체 표본은 stage-1.0.0으로 둔다.
        val old = legacySetup(f)
        val history = pastWeekRuns(f, old, (1..streakWeeks).associate { it.toLong() to 3 })
        val late = completedRun(f, old, RunKind.CHALLENGE, f.now.minusSeconds(21_600))
        val reassessment =
            f.assessment(
                type = MeasurementType.REASSESSMENT,
                axis = old.ladder.axis,
                startedAt = f.now.minusSeconds(14_400),
                valid = true,
                distanceMeters = 3_000.0,
                consent = old.setup.consentSnapshot,
            )
        val selectedAt = reassessment.run.endedAt!!.plusSeconds(60)
        val appliedAt = f.now.minusSeconds(7_200)
        val firstStage = old.setup.state.currentStageNumber + 1
        val firstGoal = Goal(Axis.DURATION, durationMs = 24L * 60_000)
        val reservation =
            old.setup.reservation.copy(
                id = f.newId(),
                measurementId = reassessment.measurement.id,
                recommendedFirstGoal = firstGoal,
                selectedFirstGoal = firstGoal,
                reason = "SAMPLE_REASSESSMENT",
                selectedAt = selectedAt,
                boundary = ReservationBoundary.NEXT_STAGE_RUN,
                startStageNumber = firstStage,
                appliedAt = appliedAt,
                appliedWeek = WeekCalendar.weekOf(appliedAt, f.zone),
            )
        // 교체 규칙을 실행하는 대신 이미 적용된 교체 표본을 저장한다. 출발 경로 구현은 T072 범위다.
        val ladder =
            LadderCalculator().create(
                source = LadderSource.REASSESSMENT,
                axis = old.ladder.axis,
                targetDistanceMeters = null,
                firstGoal = firstGoal,
                firstPace = reservation.recommendedPace,
                firstStageNumber = firstStage,
                basis =
                    LadderBasis(
                        userId = f.owner,
                        ladderReservationId = reservation.id,
                        basisMeasurementId = reassessment.measurement.id,
                    ),
                clock = FixedClock(appliedAt, f.zone),
            )
        val step = requireNotNull(LadderCalculator().stepAt(ladder, firstStage))
        val state =
            old.setup.state.copy(
                currentStageNumber = firstStage,
                reachedAt = appliedAt,
                ladderId = ladder.id,
                firstStageNumber = firstStage,
                firstStageGoal = ladder.firstStageGoal,
                maintenanceGoal = step.maintenanceGoal,
                challengeGoal = step.challengeGoal,
                targetPace = step.paceRange,
                assessmentId = reassessment.measurement.id,
            )
        val saved =
            SavedSetup(
                old.setup.copy(
                    state = state,
                    goalFor = { n -> requireNotNull(LadderCalculator().stepAt(ladder, n)).maintenanceGoal },
                ),
                ladder,
            )
        val after = completedRun(f, saved, RunKind.MAINTENANCE, appliedAt)
        val judged =
            // 지난 주 기록 유지는 완료 여부만 보므로 새 사다리 문맥으로 같이 판정해도 결과가 같다.
            judge(f, saved, history + listOf(after, late)) { run ->
                if (run.id == late.id) f.now.minusSeconds(60) else run.endedAt!!.plusSeconds(2)
            }
        val replacement =
            LadderReplacementHistory(
                id = f.newId(),
                userId = f.owner,
                previousLadderId = old.ladder.id,
                newLadderId = ladder.id,
                reason = LadderReplacementReason.REASSESSMENT,
                referenceRunId = reassessment.run.id,
                goalChangeReservationId = null,
                selectedAt = selectedAt,
                appliedAt = appliedAt,
                appliedWeek = reservation.appliedWeek!!,
                previousLastStageNumber = old.setup.state.currentStageNumber,
                newStartStageNumber = firstStage,
                newAxis = ladder.axis,
                newGoal = ladder.firstStageGoal,
            )
        return f
            .stageBundle(
                setup = old.setup,
                stageRuns = judged.runs,
                state = judged.state,
                extraRuns = listOf(reassessment.run),
                extraMeasurements = listOf(reassessment.measurement),
                reservations = listOf(old.setup.reservation, reservation.copy(appliedLadderId = ladder.id)),
                replacements = listOf(replacement),
            ).copy(
                stageLadders = listOf(old.ladder, ladder),
                weeklyRunGuides = judged.guides,
                runArrivals = if (streakWeeks > 0) arrivedOnFinish(judged.runs) else emptyMap(),
            )
    }

    /** quickstart 10: 3주 전부터 3·3·2회, 이번 주 0회. */
    fun streakBroken332(f: SampleFactory): SampleBundle = streak(f, pastWeeks = mapOf(3L to 3, 2L to 3, 1L to 2), thisWeek = 0)

    /** quickstart 11·12·18·20·23: 4주 연속 3/3(지난주 세 번째는 일요일 밤 시작), 이번 주 2/3. */
    fun streakFourWeeksThisWeekTwo(f: SampleFactory): SampleBundle =
        streak(f, pastWeeks = (1L..4L).associateWith { 3 }, thisWeek = 2, sundayNightLast = true)

    /** quickstart 11a·12a·13: 4주 연속 뒤 이번 주 세 번째(도전 미통과·완료 인정)로 3/3. */
    fun streakFifthWeekDone(f: SampleFactory): SampleBundle =
        streak(f, pastWeeks = (1L..4L).associateWith { 3 }, thisWeek = 3, failedChallengeLast = true)

    /** quickstart 19: 5·4주 전 3/3 뒤 3주 동안 기록 없음. */
    fun streakGapThreeWeeks(f: SampleFactory): SampleBundle = streak(f, pastWeeks = mapOf(5L to 3, 4L to 3), thisWeek = 0)

    /**
     * 012 연속 기록 샘플(quickstart 10~23). [pastWeeks]는 이번 주에서 몇 주 전인지 → 그 주 인정 run 수, [thisWeek]는 이번 주 인정 run 수다.
     * 지난 주들의 run은 기록 유지로 화·목·토 07:00에, 이번 주 run은 지금 직전에 한 시간 간격으로 둔다.
     * 012는 run이 그 주 마감 전에 이 기기에 들어왔을 때만 세므로, 모든 run이 끝난 시각에 들어온 것으로 남긴다.
     *
     * @param sundayNightLast 한 주 전의 마지막 run을 일요일 23:50에 시작해 월요일에 끝낸다(quickstart 18)
     * @param failedChallengeLast 이번 주 마지막 run을 목표 시간은 채웠지만 통과하지 못한 도전으로 둔다(quickstart 13)
     */
    private fun streak(
        f: SampleFactory,
        pastWeeks: Map<Long, Int>,
        thisWeek: Int,
        sundayNightLast: Boolean = false,
        failedChallengeLast: Boolean = false,
    ): SampleBundle {
        val currentWeek = WeekCalendar.weekOf(f.now, f.zone)
        val saved = savedSetup(f, assessmentWeek = currentWeek.minusWeeks((pastWeeks.keys.maxOrNull() ?: 1L)))
        val past = pastWeekRuns(f, saved, pastWeeks, sundayNightLast)
        val current =
            (0 until thisWeek).map { index ->
                val startedAt = f.now.minusSeconds(3_600L * (thisWeek - index))
                if (failedChallengeLast && index == thisWeek - 1) {
                    val run = completedRun(f, saved, RunKind.CHALLENGE, startedAt)
                    // 목표 시간은 채웠지만 목표 페이스 구간 비율이 모자라 미통과다. 004는 완료로 인정한다.
                    run.copy(report = requireNotNull(run.report).copy(passed = false, inRangeTimeRatio = 0.42))
                } else {
                    completedRun(f, saved, RunKind.MAINTENANCE, startedAt)
                }
            }
        val judged = judge(f, saved, past + current)
        return bundle(f, saved, judged.runs, state = judged.state, weeklyGuides = judged.guides)
            .copy(runArrivals = arrivedOnFinish(judged.runs))
    }

    /** [weeks]: 이번 주에서 몇 주 전 → 그 주 기록 유지 run 수(최대 3). */
    private fun pastWeekRuns(
        f: SampleFactory,
        saved: SavedSetup,
        weeks: Map<Long, Int>,
        sundayNightLast: Boolean = false,
    ): List<RunRecord> {
        val currentWeek = WeekCalendar.weekOf(f.now, f.zone)
        return weeks.entries.sortedByDescending { it.key }.flatMap { (weeksAgo, count) ->
            require(count in 0..PAST_RUN_DAYS.size) { "한 주에 기록 유지 run은 ${PAST_RUN_DAYS.size}개까지 둔다" }
            val monday = currentWeek.minusWeeks(weeksAgo)
            (0 until count).map { index ->
                val startedAt =
                    if (sundayNightLast && weeksAgo == 1L && index == count - 1) {
                        f.at(monday.plusDays(6), 23, 50)
                    } else {
                        f.at(monday.plusDays(PAST_RUN_DAYS[index]), 7)
                    }
                completedRun(f, saved, RunKind.MAINTENANCE, startedAt)
            }
        }
    }

    private fun arrivedOnFinish(runs: List<RunRecord>): Map<Id, Instant> = runs.associate { it.id to requireNotNull(it.endedAt) }

    // 화·목·토.
    private val PAST_RUN_DAYS = listOf(1L, 3L, 5L)

    // 여정 표본 run의 페이스를 범위 중심보다 이만큼 빠르게 둔다(초/km). 범위 폭 ±15초 안이다.
    private const val JOURNEY_PACE_MARGIN_SEC_PER_KM = 5.0

    /**
     * 30분 늘리기 여정(최종 5km) 마지막 바로 아래 단계에서 기록 유지 하나를 마치고 마지막 단계 도전을 통과했다(2/3).
     * 도전 대상이 없어 "다음 목표 정하기"를 기다리고, 세 번째 기본 배치인 도전 차례는 기록 유지로 시작한다(FR-039, FR-044).
     */
    fun journeyComplete(f: SampleFactory): SampleBundle {
        val saved = savedSetup(f, currentStage = null, stagesBeforeLast = 1)
        val maintenance = completedRun(f, saved, RunKind.MAINTENANCE, f.now.minusSeconds(7_200))
        val challenge = completedRun(f, saved, RunKind.CHALLENGE, f.now.minusSeconds(3_600))
        val judged = judge(f, saved, listOf(maintenance, challenge))
        return bundle(f, saved, judged.runs, state = judged.state, weeklyGuides = judged.guides)
    }

    /** 3km/20분 측정, 30분 고정·최종 5km → 늘리기 1단계 3.97km, 19단계(stage-interfaces §8). */
    fun firstJourneyExtend(f: SampleFactory): SampleBundle =
        bundle(f, savedSetup(f, profileGoal = Goal(Axis.DURATION, durationMs = 30L * 60_000, distanceMeters = 5_000.0), currentStage = 1))

    /** 4km/26분 측정, 10km 고정 → 줄이기 1단계 75:59, 2단계 73:31. */
    fun firstJourneyReduce(f: SampleFactory): SampleBundle =
        bundle(
            f,
            savedSetup(f, profileGoal = Goal(Axis.DISTANCE, distanceMeters = 10_000.0), measured = 4_000.0 to 1_560_000L, currentStage = 1),
        )

    /** 1.1km/10분 측정, 30분 고정 → 1단계 페이스가 걷기 기준보다 느려 버티기 9분 → 30분, 2단계 9분 37초. */
    fun firstJourneyHold(f: SampleFactory): SampleBundle =
        bundle(
            f,
            savedSetup(f, profileGoal = Goal(Axis.DURATION, durationMs = 30L * 60_000), measured = 1_100.0 to 600_000L, currentStage = 1),
        )

    private data class SavedSetup(
        val setup: StageSetup,
        val ladder: StageLadder,
    )

    private data class JudgedSamples(
        val state: StageState,
        val runs: List<RunRecord>,
        val guides: List<WeeklyRunGuide>,
    )

    /** 시계가 월요일 새벽이어도 이전 주에 시작한 표본은 저장된 소속 주에 남긴다. */
    private fun judge(
        f: SampleFactory,
        saved: SavedSetup,
        runs: List<RunRecord>,
        finalizedAt: (RunRecord) -> Instant = { it.endedAt!!.plusSeconds(2) },
    ): JudgedSamples {
        var state = saved.setup.state
        val currentGuide = guide(f, saved.ladder.axis)
        val guides = linkedMapOf(currentGuide.weekStart to currentGuide)
        val judged =
            runs.map { run ->
                val week = run.start.belongingWeek
                val weeklyGuide =
                    guides.getOrPut(week) {
                        val createdAt = week.atStartOfDay(f.zone).toInstant()
                        currentGuide.copy(weekStart = week, createdAt = createdAt, updatedAt = createdAt)
                    }
                val decision = JudgementRule().apply(state, run, JudgementContext(saved.ladder, weeklyGuide, finalizedAt(run)))
                state = decision.stageState ?: state
                decision.weeklyGuide?.let { guides[week] = it }
                run.copy(judgement = decision.judgement)
            }
        return JudgedSamples(state, judged, guides.values.sortedBy { it.weekStart })
    }

    /**
     * stage-2.0.0 첫 여정 표본. 측정값([measured] = 쉬지 않고 달린 거리·시간)으로 `JourneyRules.firstJourney`를 부르고,
     * 그 결과를 담은 예약으로 `createInitialLadder`가 만든 사다리·001 Journey를 그대로 쓴다. [currentStage]가 null이면 마지막 단계에서
     * [stagesBeforeLast]만큼 아래 단계다.
     * 측정 run 궤적은 001 표본 그대로 두고 측정 결과의 거리·시간만 spec 예시 값으로 맞춘다.
     */
    private fun savedSetup(
        f: SampleFactory,
        profileGoal: Goal = Goal(Axis.DURATION, durationMs = 30L * 60_000, distanceMeters = 5_000.0),
        measured: Pair<Double, Long> = 3_000.0 to 1_200_000L,
        currentStage: Int? = 5,
        assessmentWeek: LocalDate = f.lastMonday.minusWeeks(1),
        stagesBeforeLast: Int = 0,
    ): SavedSetup {
        val axis = profileGoal.axis
        val placeholder =
            JourneySpec(
                kind = if (axis == Axis.DURATION) JourneyKind.EXTEND else JourneyKind.REDUCE,
                fixedGoal =
                    if (axis == Axis.DURATION) {
                        Goal(Axis.DURATION, durationMs = profileGoal.durationMs)
                    } else {
                        Goal(Axis.DISTANCE, distanceMeters = profileGoal.distanceMeters)
                    },
                stageCount = Journey.MAX_STAGE_COUNT,
            )
        val base = f.stageSetup(currentStage = 1, assessmentWeek = assessmentWeek, journeySpec = placeholder, goal = profileGoal)
        val (distance, sustainedMs) = measured
        val measurement =
            base.assessment.measurement.copy(
                distanceMeters = distance,
                sustainedMs = sustainedMs,
                comfortablePaceSecPerKm = sustainedMs / distance,
            )
        val preview = DefaultJourneyRules().firstJourney(measurement, requireNotNull(ProfileStageTarget.of(base.profile)))
        val reservation =
            base.reservation.copy(
                recommendedFirstGoal = preview.firstStageGoal,
                selectedFirstGoal = preview.firstStageGoal,
                recommendedPace = preview.firstPaceRange,
                journeyKind = preview.kind,
            )
        val appliedAt = requireNotNull(reservation.appliedAt)
        val initial =
            StageRuleEngineImpl().createInitialLadder(
                reservation,
                LadderChoice.DEFAULT,
                requireNotNull(base.profile.weeklyFrequency),
                FixedClock(appliedAt, f.zone),
            )
        val ladder = initial.ladder
        val journey = requireNotNull(initial.journey)
        val calculator = LadderCalculator()
        val stage = currentStage ?: (ladder.maxStageNumber - stagesBeforeLast)
        val step = requireNotNull(calculator.stepAt(ladder, stage))
        return SavedSetup(
            base.copy(
                assessment = base.assessment.copy(measurement = measurement),
                reservation = reservation.copy(appliedLadderId = ladder.id, appliedJourneyId = journey.id),
                state =
                    base.state.copy(
                        currentStageNumber = stage,
                        reachedAt = if (stage == 1) appliedAt else f.at(f.lastMonday.minusDays(2), 8),
                        ladderId = ladder.id,
                        firstStageGoal = ladder.firstStageGoal,
                        maintenanceGoal = step.maintenanceGoal,
                        challengeGoal = step.challengeGoal,
                        targetPace = step.paceRange,
                        belongingWeek = WeekCalendar.weekOf(f.now, f.zone),
                        journeyId = journey.id,
                        journeyKind = journey.kind,
                    ),
                goalFor = { n -> requireNotNull(calculator.stepAt(ladder, n)).maintenanceGoal },
                journey = journey,
            ),
            ladder,
        )
    }

    /** stage-1.0.0 고정 폭 사다리 표본. 교체 규칙을 쓰는 목표 변경·재측정 표본만 쓴다. */
    private fun legacySetup(
        f: SampleFactory,
        axis: Axis = Axis.DURATION,
        currentStage: Int = 5,
        firstGoal: Goal = Goal(Axis.DURATION, durationMs = 12L * 60_000),
        assessmentWeek: LocalDate = f.lastMonday.minusWeeks(1),
    ): SavedSetup {
        val setup = f.stageSetup(axis = axis, currentStage = currentStage, assessmentWeek = assessmentWeek)
        val pace =
            if (axis == Axis.RECORD) {
                val center = firstGoal.targetTimeMs!!.toDouble() / firstGoal.distanceMeters!!
                PaceRange(center - 15.0, center + 15.0)
            } else {
                setup.reservation.recommendedPace
            }
        val reservation = setup.reservation.copy(recommendedFirstGoal = firstGoal, selectedFirstGoal = firstGoal, recommendedPace = pace)
        val calculator = LadderCalculator()
        val ladder =
            calculator.create(
                source = LadderSource.FIRST_ASSESSMENT,
                axis = axis,
                targetDistanceMeters = if (axis == Axis.RECORD) firstGoal.distanceMeters else null,
                firstGoal = firstGoal,
                firstPace = pace,
                firstStageNumber = 1,
                basis =
                    LadderBasis(
                        userId = f.owner,
                        ladderReservationId = reservation.id,
                        basisMeasurementId = setup.assessment.measurement.id,
                    ),
                clock = FixedClock(reservation.appliedAt!!, f.zone),
            )
        val step = requireNotNull(calculator.stepAt(ladder, currentStage))
        return SavedSetup(
            setup.copy(
                reservation = reservation.copy(appliedLadderId = ladder.id),
                state =
                    setup.state.copy(
                        ladderId = ladder.id,
                        firstStageGoal = ladder.firstStageGoal,
                        maintenanceGoal = step.maintenanceGoal,
                        challengeGoal = step.challengeGoal,
                        targetPace = step.paceRange,
                        belongingWeek = WeekCalendar.weekOf(f.now, f.zone),
                    ),
                goalFor = { n -> requireNotNull(calculator.stepAt(ladder, n)).maintenanceGoal },
            ),
            ladder,
        )
    }

    /** 001의 표본 궤적을 재사용하고 시작 목표·페이스·연속 완료 근거를 저장된 사다리에 맞춘다. */
    private fun completedRun(
        f: SampleFactory,
        saved: SavedSetup,
        kind: RunKind,
        startedAt: Instant,
        stage: StageSelection = StageSelection.Current,
        paceSecPerKm: Double? = null,
    ): RunRecord {
        val target =
            requireNotNull(
                SelectionPolicy()
                    .resolve(saved.setup.state, saved.ladder, RunSelection(RunSlotKind.valueOf(kind.name), stage), saved.setup.profile)
                    .getOrNull(),
            )
        val goal = target.goal
        val durationGoal = goal.durationMs
        val center = (target.paceRange.fastSecPerKm + target.paceRange.slowSecPerKm) / 2.0
        // 여정 표본은 목표 페이스 범위 안에서 조금 빠르게 달려 늘리기는 고정 시간 안 거리, 줄이기는 목표 기록을 넘긴다.
        val journeyRun = saved.setup.journey != null
        val pace = paceSecPerKm ?: if (journeyRun) center - JOURNEY_PACE_MARGIN_SEC_PER_KM else center
        val goalDistance = goal.distanceMeters
        val distance =
            when {
                journeyRun && durationGoal != null && goalDistance != null -> goalDistance * 1.2
                goalDistance != null -> goalDistance
                else -> durationGoal!!.toDouble() / pace * 1.1
            }
        val run =
            f
                .stageRun(
                    setup = saved.setup,
                    kind = kind,
                    stage = target.selectedStageNumber,
                    spec = TrackSpec(startedAt = startedAt, distanceMeters = distance, paceSecPerKm = pace, withGap = false),
                ).run
        return run.copy(
            start =
                run.start.copy(
                    currentStageNumber = target.currentStageNumber,
                    selectedStageNumber = target.selectedStageNumber,
                    challengeStageNumber = target.challengeStageNumber,
                    challengeGoal = target.challengeGoal,
                    targetPace = target.paceRange,
                ),
            tracking =
                if (durationGoal != null) {
                    run.tracking.copy(
                        maxContinuousMovingMs = run.tracking.movingMs,
                        durationGoalAchieved = run.tracking.movingMs >= durationGoal,
                        goalCompletedAt = startedAt.plusMillis(durationGoal),
                    )
                } else {
                    run.tracking
                },
            judgement = Judgement.initial(),
        )
    }

    private fun guide(
        f: SampleFactory,
        axis: Axis,
    ): WeeklyRunGuide =
        WeeklyRunGuide(
            userId = f.owner,
            weekStart = WeekCalendar.weekOf(f.now, f.zone),
            zoneId = f.zone,
            weeklyFrequency = 3,
            axis = axis,
            slotKinds = WeeklyPlanner().slotKinds(3),
            recognizedRunIds = emptySet(),
            lowerStageSuggestedAt = null,
            createdAt = WeekCalendar.weekOf(f.now, f.zone).atStartOfDay(f.zone).toInstant(),
            revision = 0,
            updatedAt = f.now,
        )

    private fun bundle(
        f: SampleFactory,
        saved: SavedSetup,
        runs: List<RunRecord> = emptyList(),
        state: StageState = saved.setup.state,
        weeklyGuides: List<WeeklyRunGuide> = listOf(guide(f, saved.ladder.axis)),
    ): SampleBundle =
        f.stageBundle(saved.setup, runs, state = state).copy(stageLadders = listOf(saved.ladder), weeklyRunGuides = weeklyGuides)

    /**
     * stage-1.0.0 사다리 5단계 새 주 표본. core/data `JudgementApplierTest`가 이 표본 위에 stage-1.0.0 재측정 교체 사다리를
     * 이어 붙여 검증하므로, 교체가 여정 전환(FR-041)으로 옮겨 갈 때 여정 표본으로 바꾼다.
     */
    fun week3xFresh(f: SampleFactory): SampleBundle {
        val setup = f.stageSetup(axis = Axis.DURATION, currentStage = 5)
        val calculator = LadderCalculator()
        val ladder =
            calculator.create(
                source = LadderSource.FIRST_ASSESSMENT,
                axis = setup.state.axis,
                targetDistanceMeters = null,
                firstGoal = setup.reservation.selectedFirstGoal!!,
                firstPace = setup.reservation.recommendedPace,
                firstStageNumber = 1,
                basis =
                    LadderBasis(
                        userId = f.owner,
                        ladderReservationId = setup.reservation.id,
                        basisMeasurementId = setup.assessment.measurement.id,
                    ),
                clock = FixedClock(setup.reservation.appliedAt!!, f.zone),
            )
        val current = checkNotNull(calculator.stepAt(ladder, 5))
        val frequency = requireNotNull(setup.profile.weeklyFrequency)
        val guide =
            WeeklyRunGuide(
                userId = f.owner,
                weekStart = WeekCalendar.weekOf(f.now, f.zone),
                zoneId = f.zone,
                weeklyFrequency = frequency,
                axis = ladder.axis,
                slotKinds = WeeklyPlanner().slotKinds(frequency),
                recognizedRunIds = emptySet(),
                lowerStageSuggestedAt = null,
                createdAt = f.now,
                revision = 0,
                updatedAt = f.now,
            )
        return f
            .stageBundle(
                setup = setup,
                stageRuns = emptyList(),
                state =
                    setup.state.copy(
                        ladderId = ladder.id,
                        firstStageGoal = ladder.firstStageGoal,
                        maintenanceGoal = current.maintenanceGoal,
                        challengeGoal = current.challengeGoal,
                        targetPace = current.paceRange,
                        belongingWeek = guide.weekStart,
                    ),
                reservations = listOf(setup.reservation.copy(appliedLadderId = ladder.id)),
            ).copy(stageLadders = listOf(ladder), weeklyRunGuides = listOf(guide))
    }
}
